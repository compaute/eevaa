package fr.doubledammit.bulle.system

import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.BubbleView

/**
 * Bulle « miroir » affichée en grand sur l'écran verrouillé : les fenêtres flottantes
 * n'apparaissent pas au-dessus du verrouillage, alors une activité dédiée
 * ([fr.doubledammit.bulle.ui.LockScreenActivity]) affiche une grande bulle qui reçoit
 * à chaque image l'état de la bulle principale (écoute, réflexion, voix, expression).
 */
object BubbleMirror {
    @Volatile
    var view: BubbleView? = null

    val isShowing get() = view != null

    fun publish(v: Visuals) {
        // Grande bulle centrée : pas d'étirement de déplacement ni de tête au bord.
        view?.visuals = v.copy(motionX = 0.0, motionY = 0.0, peeking = false, gazeX = null, gazeY = null)
    }
}
