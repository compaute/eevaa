package fr.doubledammit.bulle.audio

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Format de l'archive d'un modèle. */
enum class Archive { ZIP, TAR_BZ2 }

/** Modèle hors ligne téléchargé une seule fois dans le stockage privé de l'appli. */
data class OfflineModel(
    /** Dossier : filesDir/modeles/<id>. */
    val id: String,
    val label: String,
    val url: String,
    /** Empreinte SHA-256 de l'archive : un fichier modifié ou corrompu est refusé. */
    val sha256: String,
    val sizeMb: Int,
    val archive: Archive,
    /** Fichiers qui doivent exister après l'extraction (chemins relatifs). */
    val required: List<String>,
)

/** Modèles proposés : gratuits, sous licence libre, utilisés sans réseau une fois installés. */
object OfflineModels {
    /** Reconnaissance vocale française de Vosk (Apache-2.0), petit modèle pour téléphone. */
    val LISTEN = OfflineModel(
        id = "vosk-fr",
        label = "Écoute hors ligne",
        url = "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip",
        sha256 = "cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad",
        sizeMb = 41,
        archive = Archive.ZIP,
        required = listOf("am/final.mdl", "conf/model.conf"),
    )

    /** Voix neuronale Supertonic 3 (31 langues dont le français, 10 voix), version int8 de sherpa-onnx. */
    val VOICE = OfflineModel(
        id = "voix-supertonic-3",
        label = "Voix neuronale hors ligne",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        sha256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427",
        sizeMb = 129,
        archive = Archive.TAR_BZ2,
        required = listOf(
            "duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
            "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin",
        ),
    )

    val ALL = listOf(LISTEN, VOICE)
}

/** Emplacement, vérification et extraction des modèles. */
object ModelStore {
    private const val MARKER = ".complet"

    fun base(context: Context) = File(context.filesDir, "modeles")

    fun dir(context: Context, model: OfflineModel) = File(base(context), model.id)

    /** Installé = extraction terminée (marqueur) et fichiers indispensables présents. */
    fun isInstalled(context: Context, model: OfflineModel): Boolean = isComplete(dir(context, model), model)

    fun isComplete(dir: File, model: OfflineModel): Boolean =
        File(dir, MARKER).exists() && model.required.all { File(dir, it).isFile }

    /** Chemin dans l'archive sans son dossier racine (« vosk-model-small-fr-0.22/am/x » → « am/x »). */
    fun stripTop(name: String): String {
        val clean = name.replace('\\', '/').trimStart('/')
        val i = clean.indexOf('/')
        return if (i < 0) clean else clean.substring(i + 1)
    }

    /** Fichier de destination, refusé s'il sortirait du dossier (archive piégée, « ../ »). */
    fun safeFile(root: File, relative: String): File? {
        if (relative.isBlank()) return null
        val out = File(root, relative).canonicalFile
        val base = root.canonicalFile
        return if (out.path.startsWith(base.path + File.separator)) out else null
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Extrait l'archive dans `target` (vidé d'abord). `onBytes` reçoit les octets compressés lus. */
    fun extract(archiveFile: File, archive: Archive, target: File, onBytes: (Long) -> Unit) {
        target.deleteRecursively()
        target.mkdirs()
        val counted = CountingStream(archiveFile.inputStream().buffered(1 shl 16), onBytes)
        counted.use { raw ->
            when (archive) {
                Archive.ZIP -> ZipInputStream(raw).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        writeEntry(target, e.name, e.isDirectory, zip)
                    }
                }
                Archive.TAR_BZ2 -> TarArchiveInputStream(BZip2CompressorInputStream(raw)).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        if (!e.isDirectory && !e.isFile) continue
                        writeEntry(target, e.name, e.isDirectory, tar)
                    }
                }
            }
        }
    }

    private fun writeEntry(target: File, name: String, isDirectory: Boolean, input: InputStream) {
        val out = safeFile(target, stripTop(name)) ?: return
        if (isDirectory) {
            out.mkdirs()
            return
        }
        out.parentFile?.mkdirs()
        out.outputStream().buffered(1 shl 16).use { input.copyTo(it, 1 shl 16) }
    }

    /** Marque le dossier comme complet si les fichiers indispensables y sont. */
    fun seal(dir: File, model: OfflineModel) {
        val missing = model.required.filterNot { File(dir, it).isFile }
        if (missing.isNotEmpty()) throw IOException("Archive incomplète (manque ${missing.first()}).")
        File(dir, MARKER).writeText(model.url)
    }

    private class CountingStream(input: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) onBytes(++count)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                count += n
                onBytes(count)
            }
            return n
        }
    }
}

/**
 * Téléchargements des modèles (un à la fois, en arrière-plan), avec reprise après coupure, vérification
 * de l'empreinte puis extraction. État partagé par le service et les paramètres (même processus).
 */
object ModelDownloads {
    sealed interface State {
        data object Idle : State
        data class Running(val percent: Int, val step: String) : State
        data class Failed(val message: String) : State
    }

    private val states = HashMap<String, State>()
    private val queue = ArrayDeque<OfflineModel>()
    private var worker: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    /** Appelé sur le thread principal quand un modèle vient d'être installé. */
    var onInstalled: ((OfflineModel) -> Unit)? = null

    @Synchronized
    fun state(model: OfflineModel): State = states[model.id] ?: State.Idle

    /** Met le modèle en file (sans effet s'il est déjà installé, en cours ou en attente). */
    @Synchronized
    fun start(context: Context, model: OfflineModel) {
        val app = context.applicationContext
        if (ModelStore.isInstalled(app, model)) return
        if (queue.any { it.id == model.id } || states[model.id] is State.Running) return
        states[model.id] = State.Running(0, "en attente")
        queue.addLast(model)
        if (worker?.isAlive != true) {
            worker = Thread({ drain(app) }, "bulle-modeles").apply {
                isDaemon = true
                start()
            }
        }
    }

    /**
     * Téléchargement automatique des modèles manquants, seulement en Wi-Fi (réseau non facturé) et
     * pas après un échec récent : pas de surprise sur le forfait mobile.
     */
    fun autoStart(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        if (cm.activeNetwork == null || cm.isActiveNetworkMetered) return
        for (m in OfflineModels.ALL) {
            if (state(m) is State.Failed) continue
            start(context, m)
        }
    }

    private fun drain(context: Context) {
        while (true) {
            val model = synchronized(this) { queue.removeFirstOrNull() } ?: break
            val result = runCatching { install(context, model) }
            synchronized(this) {
                states[model.id] = result.fold({ State.Idle }, { State.Failed(it.message ?: it.javaClass.simpleName) })
            }
            if (result.isSuccess) main.post { onInstalled?.invoke(model) }
        }
        synchronized(this) { worker = null }
    }

    private fun progress(model: OfflineModel, percent: Int, step: String) {
        synchronized(this) { states[model.id] = State.Running(percent.coerceIn(0, 100), step) }
    }

    private fun install(context: Context, model: OfflineModel) {
        val base = ModelStore.base(context).apply { mkdirs() }
        val part = File(base, "${model.id}.part")
        val needed = model.sizeMb * 1024L * 1024L * 3
        if (base.usableSpace in 1 until needed) {
            throw IOException("Espace insuffisant : il faut environ ${model.sizeMb * 3} Mo libres.")
        }
        download(model, part)
        progress(model, 80, "vérification")
        if (model.sha256.isNotEmpty() && ModelStore.sha256(part) != model.sha256) {
            part.delete()
            throw IOException("Fichier corrompu ou modifié (empreinte inattendue) : supprimé, réessaie.")
        }
        val tmp = File(base, "${model.id}.tmp")
        val total = part.length().coerceAtLeast(1)
        ModelStore.extract(part, model.archive, tmp) { read ->
            progress(model, 80 + (read * 20 / total).toInt(), "installation")
        }
        ModelStore.seal(tmp, model)
        val dir = ModelStore.dir(context, model)
        dir.deleteRecursively()
        if (!tmp.renameTo(dir)) throw IOException("Installation impossible (renommage du dossier).")
        part.delete()
    }

    /** Téléchargement avec reprise (en-tête Range) : une coupure ne fait pas tout recommencer. */
    private fun download(model: OfflineModel, part: File) {
        var attempt = 0
        while (true) {
            try {
                downloadOnce(model, part)
                return
            } catch (e: IOException) {
                if (++attempt >= 4) throw IOException("Téléchargement interrompu (${e.message}).", e)
                Thread.sleep(2000L * attempt)
            }
        }
    }

    private fun downloadOnce(model: OfflineModel, part: File) {
        val already = if (part.exists()) part.length() else 0L
        val conn = (URL(model.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            if (already > 0) setRequestProperty("Range", "bytes=$already-")
        }
        try {
            val code = conn.responseCode
            if (code == 416 && already > 0) return // déjà entièrement téléchargé
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            val append = code == 206
            val total = (if (append) already else 0L) + conn.contentLengthLong.coerceAtLeast(0)
            var done = if (append) already else 0L
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, append).buffered(1 shl 16).use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(model, (done * 80 / total).toInt(), "téléchargement")
                    }
                }
            }
            if (total > 0 && done < total) throw IOException("fichier incomplet")
        } finally {
            conn.disconnect()
        }
    }
}
