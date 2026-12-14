package fr.doubledammit.bulle.audio

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Coupe le « bip » que la reconnaissance vocale de Google / Samsung joue au début et à la fin
 * de chaque écoute : les flux son (médias, notifications, système) sont mis en sourdine juste
 * le temps du bip, puis rétablis. Seuls les flux coupés par Bulle sont rétablis ; un drapeau
 * enregistré permet de tout rétablir au redémarrage si l'appli s'était arrêtée en pleine sourdine.
 */
class BeepSilencer(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs = context.getSharedPreferences("bulle_audio", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val muted = HashSet<Int>()
    private val restore = Runnable { unmuteNow() }

    /** Réglage « Couper le bip du micro ». */
    var enabled = true

    init {
        // Arrêt brutal pendant une sourdine : on rétablit ce que Bulle avait coupé.
        prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.forEach { stream ->
            runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        }
        prefs.edit().remove(KEY).apply()
    }

    /** Sourdine pour `durationMs`, puis rétablissement automatique. */
    fun muteFor(durationMs: Long) {
        if (!enabled) return
        main.removeCallbacks(restore)
        for (stream in STREAMS) {
            if (stream in muted || audio.isStreamMute(stream)) continue
            // Les notifications peuvent être protégées par « Ne pas déranger » : on ignore ce cas.
            if (runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0) }.isSuccess) muted += stream
        }
        prefs.edit().putStringSet(KEY, muted.map { it.toString() }.toSet()).apply()
        main.postDelayed(restore, durationMs)
    }

    /** Rétablit le son tout de suite (avant que Bulle parle). */
    fun unmuteNow() {
        main.removeCallbacks(restore)
        if (muted.isEmpty()) return
        for (stream in muted) runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        muted.clear()
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "muted_streams"
        val STREAMS = intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
    }
}
