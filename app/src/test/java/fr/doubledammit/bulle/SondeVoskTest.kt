package fr.doubledammit.bulle

import org.junit.Test
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Sonde temporaire (retirée avant fusion) : comment le petit modèle français de Vosk entend
 * « Bulle » et quelques phrases, en dictée libre et avec une grammaire réduite. Ne fait jamais
 * échouer le build : sans réseau, elle se contente de le signaler.
 */
class SondeVoskTest {
    @Test
    fun sonde() {
        val root = File(System.getProperty("java.io.tmpdir"), "vosk-sonde")
        val modelDir = File(root, "vosk-model-small-fr-0.22")
        try {
            if (!File(modelDir, "conf").exists()) download(root)
        } catch (e: Exception) {
            println("SONDE: modèle indisponible (${e.message})")
            return
        }
        val wavs = File("src/test/resources/sonde").listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
        val grammars = linkedMapOf(
            "LIBRE" to null,
            "G1" to "[\"bulle\", \"[unk]\"]",
            "G2" to "[\"bulle\", \"hé bulle\", \"dis bulle\", \"ok bulle\", \"boule\", \"bus\", \"bu\", \"nul\", \"pull\", \"bulles\", \"[unk]\"]",
        )
        Model(modelDir.absolutePath).use { model ->
            for (wav in wavs) {
                val pcm = wav.readBytes().copyOfRange(44, wav.length().toInt())
                for ((name, grammar) in grammars) {
                    val t0 = System.nanoTime()
                    val rec = if (grammar == null) Recognizer(model, 16000f) else Recognizer(model, 16000f, grammar)
                    rec.use { r ->
                        r.setWords(true)
                        val partials = ArrayList<String>()
                        val results = ArrayList<String>()
                        var i = 0
                        while (i < pcm.size) {
                            val n = minOf(3200, pcm.size - i)
                            val chunk = pcm.copyOfRange(i, i + n)
                            if (r.acceptWaveForm(chunk, n)) results += compact(r.result) else {
                                val p = compact(r.partialResult)
                                if (p.isNotBlank() && partials.lastOrNull() != p) partials += p
                            }
                            i += n
                        }
                        results += compact(r.finalResult)
                        val ms = (System.nanoTime() - t0) / 1_000_000
                        println("SONDE|${wav.nameWithoutExtension}|$name|${ms}ms|RES=${results.joinToString(" || ")}|PART=${partials.joinToString(" > ")}")
                    }
                }
            }
        }
    }

    private fun compact(json: String) = json.replace(Regex("\\s+"), " ").replace(Regex("\"(start|end)\" : [0-9.]+,? ?"), "").trim()

    private fun download(root: File) {
        root.mkdirs()
        val url = URL("https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip")
        ZipInputStream(url.openStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val out = File(root, e.name).canonicalFile
                require(out.path.startsWith(root.canonicalPath))
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
    }
}
