package fr.doubledammit.bulle.command

import fr.doubledammit.bulle.core.Corner
import fr.doubledammit.bulle.core.Posture
import java.text.Normalizer

/** Intention extraite d'une phrase (voix ou clavier). */
sealed interface Command {
    data class SetPosture(val posture: Posture, val confirmation: String) : Command
    data class CaptureScreen(val question: String) : Command
    data class PickImage(val question: String) : Command
    data class Ask(val text: String) : Command
}

/**
 * Parseur local des commandes de posture et des demandes visuelles :
 * instantané, hors ligne, sans appel d'API. Tout le reste part à l'IA.
 */
object CommandParser {
    private const val MAX_POSTURE_LENGTH = 70
    private const val MAX_VISUAL_LENGTH = 160

    fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noAccents.replace(Regex("[’'\\-_,.!?;:]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    fun parse(text: String): Command {
        val raw = text.trim()
        val t = normalize(raw)
        if (t.isEmpty()) return Command.Ask(raw)
        if (t.length <= MAX_POSTURE_LENGTH) posture(t)?.let { return it }
        if (t.length <= MAX_VISUAL_LENGTH) visual(t, raw)?.let { return it }
        return Command.Ask(raw)
    }

    private fun has(t: String, pattern: String) = Regex(pattern).containsMatchIn(t)

    private fun posture(t: String): Command.SetPosture? {
        if (has(t, "\\b(ecrase|aplatis|etale|colle)s?\\b") && (has(t, "\\bhaut\\b") || has(t, "\\b(ecrase|aplatis)s? toi$"))) {
            return Command.SetPosture(Posture.SquashedTop, "Je m'écrase en haut.")
        }
        if (has(t, "\\b(cache|replie|range|planque)s?\\b")) {
            val left = has(t, "\\bgauche\\b")
            return Command.SetPosture(Posture.Docked(left), "Je me cache sur le bord.")
        }
        if (has(t, "\\b(promene|balade|vadrouille)s?\\b|\\bbouge partout\\b|\\bdeplace toi partout\\b")) {
            return Command.SetPosture(Posture.Wander, "Je me promène.")
        }
        val vertical = Regex("\\b(haut|bas)\\b").find(t)?.value
        val horizontal = Regex("\\b(gauche|droite)\\b").find(t)?.value
        val positional = has(t, "\\b(reste|restes|mets|place|va|vas|bouge|deplace|statique|fixe|immobile|ancre|coin|pose)\\b")
        if (vertical != null && horizontal != null && positional) {
            val corner = when {
                vertical == "haut" && horizontal == "gauche" -> Corner.TOP_LEFT
                vertical == "haut" -> Corner.TOP_RIGHT
                horizontal == "gauche" -> Corner.BOTTOM_LEFT
                else -> Corner.BOTTOM_RIGHT
            }
            return Command.SetPosture(Posture.Pinned(corner), "Je reste ${corner.label}.")
        }
        if (has(t, "\\b(centre|milieu)\\b") && has(t, "\\b(reviens|reviens|va|vas|mets|place|reste|centre toi|au)\\b")) {
            return Command.SetPosture(Posture.Center, "Je reviens au centre.")
        }
        if (has(t, "\\barrete de (te promener|bouger|te balader)\\b|\\bne bouge plus\\b|\\breste (la|ici)\\b|\\bressors\\b|\\bsors\\b")) {
            return Command.SetPosture(Posture.Free, "Je reste là.")
        }
        return null
    }

    private fun visual(t: String, raw: String): Command? {
        val screen = has(t, "\\bcapture d ecran\\b|\\bscreenshot\\b") ||
            (has(t, "\\becran\\b") && has(t, "\\b(capture|analyse|scanne|scan|lis|regarde|decris|explique|traduis|resume|cherche|recherche|vois|quoi)\\b"))
        if (screen) return Command.CaptureScreen(raw)
        val image = has(t, "\\b(image|photo|galerie)\\b") &&
            has(t, "\\b(choisis|choisir|importe|importer|ouvre|ouvrir|analyse|analyser|prends|selectionne|envoie|regarde|recherche)\\b")
        if (image) return Command.PickImage(raw)
        return null
    }
}
