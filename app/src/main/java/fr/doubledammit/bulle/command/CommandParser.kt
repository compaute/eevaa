package fr.doubledammit.bulle.command

import fr.doubledammit.bulle.core.Corner
import fr.doubledammit.bulle.core.Intensity
import fr.doubledammit.bulle.core.Posture
import java.text.Normalizer

/** Intention extraite d'une phrase (voix ou clavier). */
sealed interface Command {
    data class SetPosture(val posture: Posture, val confirmation: String) : Command
    data class CaptureScreen(val question: String) : Command
    data class PickImage(val question: String) : Command
    data class LaunchApp(val appName: String) : Command
    data class Ask(val text: String) : Command

    /** Intensité d'animation, mode discret, regards taquins (null = inchangé). Instantané, sans IA. */
    data class SetLiveliness(
        val intensity: Intensity? = null,
        val discreet: Boolean? = null,
        val teasing: Boolean? = null,
        val confirmation: String,
    ) : Command

    /** « Améliore-toi : … » : demande d'amélioration envoyée au dépôt GitHub (voir `improve/`). */
    data class Improve(val request: String) : Command

    /** Action du téléphone (réveil, appel, musique, météo…), voir [ActionParser]. */
    data class Phone(val action: PhoneAction) : Command
}

/**
 * Parseur local des commandes de posture, des demandes visuelles et des actions du téléphone :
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
        improve.find(raw)?.let { return Command.Improve(it.groupValues[1].trim()) }
        if (t.length <= MAX_POSTURE_LENGTH) liveliness(t)?.let { return it }
        ActionParser.parse(raw)?.let { return Command.Phone(it) }
        if (t.length <= MAX_POSTURE_LENGTH) posture(t)?.let { return it }
        if (t.length <= MAX_VISUAL_LENGTH) visual(t, raw)?.let { return it }
        if (t.length <= MAX_POSTURE_LENGTH) launchApp(t)?.let { return it }
        return Command.Ask(raw)
    }

    private val improve = Regex(
        "^(?:bulle[\\s,]*)?(?:am[ée]liore[\\s-]*toi|auto[\\s-]*am[ée]lioration|(?:demande|suggestion|id[ée]e) d['’\\s]*am[ée]lioration|" +
            "propose une am[ée]lioration)\\s*[:,.-]?\\s*(.*)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /** Mode discret, calme, hyper-vivant, regards taquins : réglages d'expressivité à la voix. */
    private fun liveliness(t: String): Command.SetLiveliness? = when {
        has(t, "\\b(fin du|quitte le|sors du|arrete le|desactive le) mode discret\\b|\\b(reviens|redeviens|repasse) (a la )?normale?\\b|^mode normal$|^mode standard$") ->
            Command.SetLiveliness(Intensity.STANDARD, discreet = false, confirmation = "Je redeviens moi-même.")
        has(t, "\\bmode discret\\b|\\b(sois|fais toi|reste) discrete?\\b|\\bmode concentration\\b|\\bdiscretion\\b") ->
            Command.SetLiveliness(discreet = true, confirmation = "Mode discret : je me fais toute petite.")
        has(t, "\\b(calme toi|mode calme|moins d animations?|arrete de gigoter|bouge moins|sois calme)\\b") ->
            Command.SetLiveliness(Intensity.CALM, discreet = false, confirmation = "D'accord, je me calme.")
        has(t, "\\b(mode hyper|hyper vivante?|plus d animations?|sois plus vivante?|lache toi|plus vivante?)\\b") ->
            Command.SetLiveliness(Intensity.HYPER, discreet = false, confirmation = "Youpi, je me lâche !")
        has(t, "\\b(arrete de me taquiner|ne me taquine plus|plus de (regards? )?taquins?|arrete les regards? en biais)\\b") ->
            Command.SetLiveliness(teasing = false, confirmation = "Promis, plus de regards taquins.")
        has(t, "\\b(tu peux me taquiner|taquine moi|regards? taquins? (actives?|on))\\b") ->
            Command.SetLiveliness(teasing = true, confirmation = "Ah, tu vas voir…")
        else -> null
    }

    private fun has(t: String, pattern: String) = Regex(pattern).containsMatchIn(t)

    private val verb = "\\b(reste|restes|mets|place|va|vas|bouge|deplace|range|ranges|monte|descends|pose|file|statique|fixe|immobile|ancre|coin)\\b"

    private fun posture(t: String): Command.SetPosture? {
        if (has(t, "\\b(quitte|sors du|arrete|ferme) (le )?plein ecran\\b|\\b(reviens|redeviens|repasse) en petit\\b|\\brapetisse\\b")) {
            return Command.SetPosture(Posture.Free, "Je reprends ma petite taille.")
        }
        if (has(t, "\\bplein ecran\\b|\\b(mets toi|passe|affiche toi) en grand\\b|\\bagrandis toi\\b") &&
            !has(t, "\\b(capture|analyse|scanne|scan|regarde|lis)\\b")
        ) {
            return Command.SetPosture(Posture.FullScreen, "Je passe en plein écran.")
        }
        if (has(t, "\\b(ecrase|aplatis|etale|colle)s?\\b") && (has(t, "\\bhaut\\b") || has(t, "\\b(ecrase|aplatis)s? toi$"))) {
            return Command.SetPosture(Posture.SquashedTop, "Je m'écrase en haut.")
        }
        val vertical = Regex("\\b(haut|bas)\\b").find(t)?.value
        val horizontal = Regex("\\b(gauche|droite)\\b").find(t)?.value
        val positional = has(t, verb)
        if (vertical != null && horizontal != null && positional) {
            val corner = when {
                vertical == "haut" && horizontal == "gauche" -> Corner.TOP_LEFT
                vertical == "haut" -> Corner.TOP_RIGHT
                horizontal == "gauche" -> Corner.BOTTOM_LEFT
                else -> Corner.BOTTOM_RIGHT
            }
            return Command.SetPosture(Posture.Pinned(corner), "Je reste ${corner.label}.")
        }
        // « range-toi en haut », « va en bas », « monte » : coin du haut / du bas le plus proche.
        if (vertical != null && positional && !has(t, "\\b(cache|replie|planque)s?\\b")) {
            val top = vertical == "haut"
            return Command.SetPosture(Posture.Edge(top), if (top) "Je me range en haut." else "Je me range en bas.")
        }
        if (has(t, "^(monte|monte toi|remonte)$")) return Command.SetPosture(Posture.Edge(true), "Je me range en haut.")
        if (has(t, "^(descends|descend|redescends)$")) return Command.SetPosture(Posture.Edge(false), "Je me range en bas.")
        if (has(t, "\\b(cache|replie|planque)s?\\b") || has(t, "\\b(range|ranges) toi\\b") || has(t, "\\bsur (le|les) (bord|cote)s?\\b")) {
            val left = has(t, "\\bgauche\\b")
            return Command.SetPosture(Posture.Docked(left), "Je me cache sur le bord.")
        }
        if (has(t, "\\b(promene|balade|vadrouille)s?\\b|\\bbouge partout\\b|\\bdeplace toi partout\\b")) {
            return Command.SetPosture(Posture.Wander, "Je me promène.")
        }
        if (has(t, "\\b(centre|milieu)\\b") && has(t, "\\b(reviens|va|vas|mets|place|reste|centre toi|au)\\b")) {
            return Command.SetPosture(Posture.Center, "Je reviens au centre.")
        }
        if (has(t, "\\barrete de (te promener|bouger|te balader)\\b|\\bne bouge plus\\b|\\breste (la|ici)\\b|\\bressors\\b|\\bsors\\b")) {
            return Command.SetPosture(Posture.Free, "Je reste là.")
        }
        return null
    }

    /** « lance YouTube », « ouvre l'appli WhatsApp », « tu peux ouvrir Spotify ». */
    private val launch = Regex(
        "^(?:(?:est ce que )?(?:tu peux|peux tu|stp|s il te plait|bulle)\\s+)*" +
            "(?:lance|lancer|ouvre|ouvrir|demarre|demarrer|affiche|va sur)\\s+(?:moi\\s+)?" +
            "(?:l appli(?:cation)?\\s+|l\\s+|la\\s+|le\\s+|les\\s+)?(.+?)(?:\\s+(?:stp|s il te plait|merci))*$",
    )

    private fun launchApp(t: String): Command.LaunchApp? {
        val name = launch.find(t)?.groupValues?.get(1)?.trim().orEmpty()
        if (name.isEmpty() || name.split(" ").size > 4) return null
        return Command.LaunchApp(name)
    }

    private fun visual(t: String, raw: String): Command? {
        val screen = has(t, "\\bcapture d ecran\\b|\\bscreenshot\\b") ||
            (has(t, "\\becran\\b") && has(t, "\\b(capture|analyse|scanne|scan|lis|regarde|decris|explique|traduis|resume|cherche|recherche|vois|quoi)\\b"))
        if (screen) return Command.CaptureScreen(raw)
        // « ouvre la galerie » lance l'appli Galerie ; « analyse une photo de la galerie » importe une image.
        val image = (
            has(t, "\\b(image|photo)s?\\b") &&
                has(t, "\\b(choisis|choisir|importe|importer|ouvre|ouvrir|analyse|analyser|prends|selectionne|envoie|regarde|recherche)\\b")
            ) || (has(t, "\\bgalerie\\b") && has(t, "\\b(choisis|choisir|importe|importer|analyse|analyser|selectionne)\\b"))
        if (image) return Command.PickImage(raw)
        return null
    }
}
