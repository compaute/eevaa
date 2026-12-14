package fr.doubledammit.bulle.system

import fr.doubledammit.bulle.core.BubbleMode

/**
 * Cadence d'animation et budget de particules selon l'état (calcul pur, testable) :
 *  - FULL  (60 i/s) : écoute, réflexion, parole, glisser, transitions, promenade, tête qui dépasse, scan ;
 *  - ECO   (24 i/s, particules allégées) : replié sur le bord, posture statique, repos prolongé, mode discret ;
 *  - SLEEP (10 i/s, très peu de particules) : replié et inactif depuis longtemps (sommeil profond).
 */
object PowerProfile {
    enum class Level(val fps: Int, val particles: Double) {
        FULL(60, 1.0),
        ECO(24, 0.6),
        SLEEP(10, 0.35),
    }

    data class State(
        val mode: BubbleMode,
        val docked: Boolean = false,
        val staticPosture: Boolean = false,
        val idleMs: Long = 0,
        val interacting: Boolean = false,
        val moving: Boolean = false,
        val scanning: Boolean = false,
        val discreet: Boolean = false,
    )

    const val IDLE_ECO_MS = 60_000L
    const val DOCK_SLEEP_MS = 180_000L

    fun level(s: State): Level = when {
        s.interacting || s.moving || s.scanning -> Level.FULL
        s.mode == BubbleMode.LISTENING || s.mode == BubbleMode.THINKING || s.mode == BubbleMode.SPEAKING -> Level.FULL
        s.docked && s.idleMs >= DOCK_SLEEP_MS -> Level.SLEEP
        s.docked || s.staticPosture || s.discreet || s.idleMs >= IDLE_ECO_MS -> Level.ECO
        else -> Level.FULL
    }
}
