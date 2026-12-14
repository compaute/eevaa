package fr.doubledammit.bulle.audio

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Coupe le « bip » que la reconnaissance vocale de Google joue au début et à la fin de chaque
 * écoute : le flux médias (celui du bip sur les Android récents) est mis en sourdine juste le
 * temps du bip, puis rétabli.
 *
 * Garde-fous (v1.0.26, après la v1.0.25 qui coupait aussi notifications et système, ce qui
 * pouvait faire basculer les Samsung en vibreur et rendre Bulle muette) :
 *  - seul le flux médias est touché, jamais les notifications ni la sonnerie ;
 *  - jamais de sourdine pendant que Bulle parle ou s'apprête à parler ([blocked]) ;
 *  - sourdine limitée à 1,2 s, toujours rétablie ; rétablie aussi avant chaque lecture vocale ;
 *  - si l'appli s'arrête en pleine sourdine, le son est rendu au démarrage suivant.
 */
class BeepSilencer(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs = context.getSharedPreferences("bulle_audio", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val muted = HashSet<Int>()
    private val restore = Runnable { unmuteNow() }

    /** Réglage « Couper le bip du micro ». */
    var enabled = true
        set(value) {
            field = value
            if (!value) unmuteNow()
        }

    /** Vrai quand Bulle parle ou prépare sa voix : aucune sourdine dans ce cas. */
    var blocked: () -> Boolean = { false }

    /** Sourdine en cours (diagnostic). */
    val isMuting get() = muted.isNotEmpty()

    init {
        // Arrêt brutal pendant une sourdine : on rétablit ce que Bulle avait coupé.
        prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.forEach { stream ->
            runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        }
        prefs.edit().remove(KEY).apply()
        // Réparation unique après la v1.0.25 : rend le son des flux qu'elle a pu laisser coupés.
        if (!prefs.getBoolean(KEY_REPAIRED, false)) {
            restoreAll()
            prefs.edit().putBoolean(KEY_REPAIRED, true).apply()
        }
    }

    /**
     * Rend le son de tous les flux que Bulle a pu couper, et repasse la sonnerie en mode normal
     * si elle est en vibreur (bouton « Rétablir le son » du diagnostic).
     */
    fun restoreAll() {
        unmuteNow()
        for (stream in LEGACY_STREAMS) runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
        if (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE) runCatching { audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
    }

    /** Sourdine pour `durationMs`, puis rétablissement automatique. */
    fun muteFor(durationMs: Long) {
        if (!enabled || blocked()) {
            unmuteNow()
            return
        }
        main.removeCallbacks(restore)
        for (stream in STREAMS) {
            if (stream in muted || audio.isStreamMute(stream)) continue
            // Les notifications peuvent être protégées par « Ne pas déranger » : on ignore ce cas.
            if (runCatching { audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0) }.isSuccess) muted += stream
        }
        prefs.edit().putStringSet(KEY, muted.map { it.toString() }.toSet()).apply()
        main.postDelayed(restore, durationMs.coerceAtMost(MAX_MUTE_MS))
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
        const val KEY_REPAIRED = "repaired_v1_0_25"
        const val MAX_MUTE_MS = 1200L
        val STREAMS = intArrayOf(AudioManager.STREAM_MUSIC)

        /** Flux que l'ancienne version (v1.0.25) pouvait couper : rétablis une fois au démarrage. */
        val LEGACY_STREAMS = intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
    }
}
