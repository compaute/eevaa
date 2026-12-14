package fr.doubledammit.bulle.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Dernière version publiée dans les Releases GitHub. */
data class UpdateInfo(val build: Int, val tag: String, val apkUrl: String)

/**
 * Mise à jour depuis les Releases GitHub : le workflow publie `v1.0.N` dont
 * l'APK a pour numéro de build N, comparé au numéro installé.
 */
object Updater {
    const val REPOSITORY = "compaute/eevaa"

    fun buildFromTag(tag: String): Int? = Regex("(\\d+)$").find(tag.trim())?.value?.toIntOrNull()

    /** Analyse la réponse JSON de l'API GitHub (`releases/latest`). */
    fun parseLatest(json: JSONObject): UpdateInfo? {
        val tag = json.optString("tag_name").ifBlank { return null }
        val build = buildFromTag(tag) ?: return null
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name").endsWith(".apk")) {
                val url = a.optString("browser_download_url").ifBlank { return null }
                return UpdateInfo(build, tag, url)
            }
        }
        return null
    }

    /** Appel réseau bloquant : null si à jour ou si GitHub est injoignable. */
    fun check(installedBuild: Int): UpdateInfo? = runCatching {
        val conn = (URL("https://api.github.com/repos/$REPOSITORY/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode != 200) return@runCatching null
            val info = parseLatest(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
            info?.takeIf { it.build > installedBuild }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /** Téléchargement bloquant de l'APK, avec progression 0..100. */
    fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "bulle-${info.build}.apk")
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 60_000
        }
        try {
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val p = (read * 100 / total).toInt()
                            if (p != last) {
                                last = p
                                onProgress(p)
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return file
    }

    /** Peut-on installer ? Sinon il faut autoriser « Installer des applis inconnues ». */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Ouvre l'installeur Android (une confirmation « Installer » reste obligatoire). */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
