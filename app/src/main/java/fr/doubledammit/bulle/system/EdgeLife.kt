package fr.doubledammit.bulle.system

import kotlin.random.Random

/**
 * Vie de la bulle repliée sur un bord (calcul pur, testable). Tous les temps en secondes.
 *  - coup d'œil en douce : de temps en temps, la tête sort un instant, regarde l'écran de gauche
 *    à droite puis se retire (#23, #24) ;
 *  - réveil au toucher : le filet s'illumine quand on touche la bordure (#25) ;
 *  - voix perçue : micro-vagues vert/orange quand on parle près d'elle (#26) ;
 *  - clignement de surveillance : le halo s'assombrit lentement de temps en temps (#28) ;
 *  - impatience : petit frisson si on l'appelle puis qu'on l'ignore (#29) ;
 *  - bouderie : halo terne après une question sans réponse (#30) ;
 *  - aspiration : onde d'aplatissement en arrivant contre le bord (#31) ;
 *  - notification : impulsion orange qui parcourt le bord quand une réponse est prête (#33) ;
 *  - alerte : liseré rouge bref si une erreur survient (#34) ;
 *  - sommeil profond : souffle très lent et faible après une longue inactivité (#35).
 */
class EdgeLife(private val rng: Random = Random.Default) {
    var time = 0.0
        private set

    /** Intensité du réveil au toucher 0..1. */
    var touchGlow = 0.0
        private set

    /** Niveau de voix perçu pendant l'écoute passive 0..1. */
    var voice = 0.0
        private set

    /** Frisson d'impatience restant (s). */
    var shiver = 0.0
        private set

    /** Bouderie restante (s). */
    var sulk = 0.0
        private set

    /** Onde d'aplatissement (s restantes). */
    var enter = 0.0
        private set

    /** Impulsion de notification : position 0..1 le long du bord, null si aucune. */
    var notify: Double? = null
        private set

    /** Liseré d'alerte restant (s). */
    var alert = 0.0
        private set

    /** Sommeil profond 0..1 (lissé). */
    var sleep = 0.0
        private set

    /** Coup d'œil en douce : temps restant (s) ; regard horizontal du balayage -1..1. */
    var peekLeft = 0.0
        private set
    var peekGazeX = 0.0
        private set

    private var peekTimer = nextPeekDelay()
    private var notifyT = -1.0

    /** Atténuation du clignement de surveillance (1 = halo normal, plus bas = paupière qui descend). */
    val watchBlink: Double
        get() {
            val period = 7.0
            val u = (time % period) / period
            // Clignement lent : 0,6 s sur 7 s, seulement quand elle veille (pas en sommeil profond).
            return if (u > 0.91 && sleep < 0.5) 1 - 0.6 * kotlin.math.sin((u - 0.91) / 0.09 * Math.PI) else 1.0
        }

    val peeking get() = peekLeft > 0

    fun step(dt: Double, docked: Boolean, idleSec: Double, spontaneousPeeks: Boolean) {
        time += dt
        touchGlow = (touchGlow - dt * 1.2).coerceAtLeast(0.0)
        voice *= kotlin.math.exp(-dt * 6)
        shiver = (shiver - dt).coerceAtLeast(0.0)
        sulk = (sulk - dt).coerceAtLeast(0.0)
        enter = (enter - dt).coerceAtLeast(0.0)
        alert = (alert - dt).coerceAtLeast(0.0)
        val sleepTarget = if (docked && idleSec >= SLEEP_AFTER_S) 1.0 else 0.0
        sleep += (sleepTarget - sleep) * (1 - kotlin.math.exp(-dt * 0.8))
        if (notifyT >= 0) {
            notifyT += dt
            notify = (notifyT / NOTIFY_S).coerceAtMost(1.0)
            if (notifyT >= NOTIFY_S) {
                notifyT = -1.0
                notify = null
            }
        }
        if (peekLeft > 0) {
            peekLeft -= dt
            // Balayage du regard depuis le bord : de gauche à droite puis retour.
            peekGazeX = kotlin.math.sin((PEEK_S - peekLeft) / PEEK_S * 2 * Math.PI)
            if (peekLeft <= 0) peekLeft = 0.0
        } else if (docked && spontaneousPeeks && sleep < 0.5) {
            peekTimer -= dt
            if (peekTimer <= 0) {
                peekLeft = PEEK_S
                peekTimer = nextPeekDelay()
            }
        } else if (!docked) {
            peekTimer = nextPeekDelay()
        }
    }

    fun touched() {
        touchGlow = 1.0
        sleep = 0.0
    }

    fun heard(level: Double) {
        voice = maxOf(voice, level.coerceIn(0.0, 1.0))
    }

    fun ignored() {
        shiver = SHIVER_S
    }

    fun sulkFor(seconds: Double = SULK_S) {
        sulk = seconds
    }

    fun flattened() {
        enter = ENTER_S
    }

    fun notifyReady() {
        notifyT = 0.0
        notify = 0.0
    }

    fun alarm() {
        alert = ALERT_S
    }

    fun cancelPeek() {
        peekLeft = 0.0
    }

    private fun nextPeekDelay() = 25.0 + rng.nextDouble() * 35.0

    companion object {
        const val PEEK_S = 1.6
        const val SHIVER_S = 0.7
        const val SULK_S = 30.0
        const val ENTER_S = 0.45
        const val NOTIFY_S = 1.0
        const val ALERT_S = 1.2
        const val SLEEP_AFTER_S = 180.0
    }
}
