package fr.doubledammit.bulle.ai

import fr.doubledammit.bulle.core.Capabilities
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.MainProvider

enum class AiTarget { MAIN, CLAUDE }

/** Destination choisie, ou raison du blocage. */
data class RouteDecision(val target: AiTarget?, val problem: String? = null)

object AiRouter {
    private val codeSignals = Regex(
        "```|\\b(code|coder|script|fonction|function|classe|class|méthode|bug|bugs|débog\\w*|debug\\w*|" +
            "compil\\w*|exception|stack ?trace|traceback|regex|sql|json|yaml|python|javascript|typescript|" +
            "kotlin|java|dart|flutter|rust|golang|html|css|bash|shell|powershell|git|refactor\\w*|algorithme|" +
            "architecture|analyse (détaillée|approfondie|complète)|excel|vba|macro)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Vrai si la demande ressemble à du code, du débogage ou une analyse lourde. */
    fun looksComplex(text: String): Boolean {
        val t = text.trim()
        return t.length > 600 || Regex("[{};]\\s*\\n").containsMatchIn(t) || codeSignals.containsMatchIn(t)
    }

    fun decide(text: String, settings: AppSettings, keys: ApiKeys, forceClaude: Boolean = false, hasImage: Boolean = false): RouteDecision {
        val hasMain = keys.forMain(settings.mainProvider).isNotBlank()
        if (forceClaude) {
            return if (keys.hasClaude) RouteDecision(AiTarget.CLAUDE)
            else RouteDecision(null, "Ajoute une clé Anthropic dans les paramètres pour envoyer à Claude.")
        }
        // Images : l'assistant principal (vision rapide), Claude seulement si la demande est technique.
        if (keys.hasClaude && settings.autoRouteToClaude && looksComplex(text)) return RouteDecision(AiTarget.CLAUDE)
        if (hasMain) return RouteDecision(AiTarget.MAIN)
        if (keys.hasClaude) return RouteDecision(AiTarget.CLAUDE)
        val what = if (hasImage) "pour analyser l'image" else ""
        return RouteDecision(
            null,
            "Aucune clé API ${settings.mainProvider.label} ni Anthropic $what. Appui long sur la bulle → Paramètres.".replace("  ", " "),
        )
    }

    fun client(target: AiTarget, s: AppSettings, k: ApiKeys, hasImage: Boolean = false): AiClient = when (target) {
        AiTarget.CLAUDE -> ClaudeClient(k.anthropic, s.claudeModel)
        AiTarget.MAIN -> when (s.mainProvider) {
            MainProvider.OPENAI -> OpenAiClient(k.openAi, s.openAiModel)
            MainProvider.GEMINI -> GeminiClient(k.gemini, s.geminiModel)
            // Melious : un modèle texte et un modèle vision distincts.
            MainProvider.MELIOUS -> OpenAiClient(
                k.melious,
                if (hasImage) s.meliousVisionModel else s.meliousModel,
                AppSettings.MELIOUS_BASE_URL,
                "Melious",
            )
        }
    }
}

object Prompts {
    /** Règles de l'assistant principal (la personnalité est ajoutée devant, voir [forMain]). */
    const val MAIN = "Tu es Bulle, un assistant vocal sur un téléphone Android. Réponds en français, " +
        "de façon claire et brève (2 à 4 phrases), sans tableaux ni mise en forme lourde : ta réponse peut " +
        "être lue à voix haute. Si on te demande du code ou une analyse longue, réponds en quelques phrases " +
        "et propose d'envoyer la demande à Claude.\n" +
        "Tu pilotes aussi le compagnon à l'écran et le téléphone, pour de vrai : réveils, minuteurs, rappels, appels, " +
        "SMS, itinéraires, musique, lampe, volume, réglages, météo, notes, liste de courses, agenda, photos. Ne dis " +
        "JAMAIS que tu ne peux pas faire l'une de ces choses : utilise la ligne ACTION. Si la demande est un ordre de ce type, " +
        "commence ta réponse par UNE ligne « ACTION: » suivie exactement d'une de ces formes : " +
        "« minuteur <durée> » (ex. minuteur 10 minutes), « réveille-moi à <heure> » (ex. réveille-moi demain à 7 h 30), " +
        "« rappelle-moi de <chose> dans <durée> » ou « rappelle-moi de <chose> à <heure> », « appelle <contact ou numéro> », " +
        "« envoie un message à <contact> disant <texte> », « itinéraire pour <lieu> », « mets de la musique de <artiste> », " +
        "« joue <titre> », « pause », « chanson suivante », « cherche <recherche> sur YouTube », « cherche <recherche> sur internet », " +
        "« allume la lampe », « éteins la lampe », « monte le son », « baisse le son », « mets le volume à <nombre> », " +
        "« ouvre le wifi », « ouvre le bluetooth », « ouvre les paramètres », « quelle heure est-il », « quel jour on est », " +
        "« batterie », « météo à <ville> » (ou « météo demain à <ville> »), « note que <texte> », " +
        "« ajoute <articles> à la liste de courses », « lis la liste de courses », « ajoute un rendez-vous <titre> <jour> à <heure> », " +
        "« prends une photo », « ouvre <nom de l'appli> », « reste en haut à gauche », « reste en haut à droite », " +
        "« reste en bas à gauche », « reste en bas à droite », « range-toi en haut », « range-toi en bas », " +
        "« écrase-toi en haut », « promène-toi », « cache-toi à gauche », « cache-toi à droite », " +
        "« reviens au centre », « ne bouge plus », « plein écran », « quitte le plein écran », « mode discret », " +
        "« calme-toi », « analyse l'écran », « analyse une image ». " +
        "Ajoute ensuite une phrase courte de confirmation. Sinon, pas de ligne ACTION.\n" +
        "Ensuite (après l'éventuelle ligne ACTION), écris TOUJOURS une ligne « TON: <mot> » qui décrit le ton " +
        "de ta réponse, avec un seul de ces mots : taquin (ironique, provocateur, malicieux), appuye (tu regardes " +
        "la personne droit dans les yeux pour insister ou répondre sérieusement en face), enthousiaste, curieux, " +
        "concentre, perplexe (tu ne sais pas, tu es désolée), alerte (vrai problème ou danger à signaler), neutre. Cette ligne pilote tes yeux : elle n'est ni " +
        "affichée ni lue."

    /** Question posée à la voix : la réponse sera dite, pas lue. */
    const val SPOKEN = "La question t'a été posée à voix haute et ta réponse sera dite par synthèse vocale : " +
        "la transcription peut contenir des mots mal reconnus, devine l'intention la plus probable sans le faire remarquer ; " +
        "réponds comme à l'oral, sans listes, sans symboles ni émojis, en une à trois phrases " +
        "(sauf pour présenter tes capacités : là, tout dire). " +
        "La conversation peut continuer : tu te souviens de ce qui vient d'être dit."

    /** Analyse d'image demandée à la voix : réponse dite (les lignes ZONE / RECHERCHE restent, elles ne sont pas lues). */
    const val SPOKEN_VISION = "La demande a été faite à voix haute et ta réponse sera dite par synthèse vocale : " +
        "réponds comme à l'oral, en deux ou trois phrases, sans listes ni symboles, sans recopier tout le texte de l'image " +
        "(seulement ce qui répond à la demande). Garde quand même les lignes techniques demandées à la fin."

    private const val MAIN_IDENTITY = "Tu es Bulle, un assistant vocal sur un téléphone Android."

    /** Prompt principal avec la personnalité choisie à la place de l'identité neutre. */
    fun forMain(persona: String, spoken: Boolean): String {
        val base = MAIN.replace(MAIN_IDENTITY, persona) + "\n" + Capabilities.promptText()
        return if (spoken) base + "\n" + SPOKEN else base
    }

    /** Vision et Claude gardent leurs règles ; la personnalité colore seulement le ton. */
    fun withPersona(rules: String, persona: String) = rules + "\nTon et caractère à adopter : " + persona

    const val CLAUDE = "Tu es appelé par Bulle, un assistant mobile, pour une tâche complexe (code, débogage, " +
        "analyse). Réponds en français. Va à l'essentiel : la réponse s'affiche sur un écran de téléphone. " +
        "Mets tout code dans des blocs ``` en précisant le langage, et donne du code complet et directement utilisable."

    const val VISION = "Tu reçois une capture d'écran ou une photo prise par l'utilisateur de Bulle, un assistant " +
        "Android. Réponds en français, brièvement : décris ce que montre l'image, extrais le texte important, puis " +
        "réponds précisément à sa demande. Termine TOUJOURS par une dernière ligne de la forme " +
        "« RECHERCHE: <requête web courte> » utile pour approfondir ce que montre l'image."

    /**
     * Capture d'écran : la vision indique en plus où se trouve l'élément dont elle parle.
     * C'est une estimation (Android ne donne pas la position des éléments des autres applis).
     */
    const val VISION_SCREEN = VISION + " Juste avant cette ligne RECHERCHE, ajoute une ligne " +
        "« ZONE: x1,y1,x2,y2 » : le rectangle de l'élément de l'écran le plus pertinent pour la demande, " +
        "en millièmes de la largeur et de la hauteur de l'image (0 = haut/gauche, 1000 = bas/droite). " +
        "Si aucun élément précis n'est concerné, écris « ZONE: aucune »."
}
