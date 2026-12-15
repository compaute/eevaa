package fr.doubledammit.bulle.core

import android.content.Context

enum class MainProvider(val label: String) { OPENAI("OpenAI"), GEMINI("Gemini"), MELIOUS("Melious") }

/** Réglages non secrets. */
data class AppSettings(
    val mainProvider: MainProvider = MainProvider.OPENAI,
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val claudeModel: String = DEFAULT_CLAUDE_MODEL,
    val meliousModel: String = DEFAULT_MELIOUS_MODEL,
    val meliousVisionModel: String = DEFAULT_MELIOUS_VISION_MODEL,
    val autoRouteToClaude: Boolean = true,
    val wanderingEnabled: Boolean = true,
    val wanderDelayMinutes: Int = 2,
    val micEnabled: Boolean = true,
    val ttsEnabled: Boolean = true,
    val speechLocale: String = "fr-FR",
    /** Voix de synthèse choisie (vide = la meilleure voix française disponible). */
    val voiceName: String = "",
    /** Dire « Bulle » active l'écoute (micro en écoute permanente quand la bulle est affichée). */
    val wakeWordEnabled: Boolean = true,
    /** Après une réponse lue à voix haute (question posée à la voix), le micro reste ouvert pour enchaîner. */
    val followUpListening: Boolean = true,
    /** Voix naturelle par IA (Gemini TTS) ; sinon, ou sans clé Gemini, voix Android. */
    val naturalVoice: Boolean = true,
    val geminiVoice: String = DEFAULT_GEMINI_VOICE,
    /** Moteur de voix préféré : "LOCAL" (gratuit, hors ligne), "MISTRAL" (Voxtral) ou "GEMINI". */
    val voiceEngine: String = "LOCAL",
    /** Voix Mistral : "fr_marie" (Marie avec émotions) ou un identifiant de voix (voice_592…). */
    val mistralVoice: String = "fr_marie",
    val personality: Personality = Personality.DEFAULT,
    /** Traits de caractère ajoutés par l'utilisateur (texte libre, optionnel). */
    val personalityCustom: String = "",
    /** Garder le partage d'écran ouvert après la première capture (accord Android demandé une seule fois). */
    val keepScreenShare: Boolean = true,
    /** Dire « Bulle » téléphone verrouillé / écran éteint : l'écran s'allume et elle apparaît en grand. */
    val lockScreenWake: Boolean = true,
    /** Coupe le bip de la reconnaissance vocale au début et à la fin de chaque écoute. */
    val muteMicBeep: Boolean = true,
    /** Si la voix IA échoue malgré les réessais : voix Android (true) ou texte affiché (false, par défaut). */
    val androidVoiceFallback: Boolean = false,
    /** Expressivité : intensité, regards taquins, mode discret. */
    val intensity: Intensity = Intensity.STANDARD,
    val teasingEyes: Boolean = true,
    val discreet: Boolean = false,
    /** Affiche les numéros des animations actives sous la bulle (vérification sur l'appareil). */
    val showAnimationIds: Boolean = false,
    /** Écoute hors ligne (Vosk) dès que son modèle est installé : micro ouvert en continu, sans bip. */
    val offlineListening: Boolean = true,
    /** Sensibilité du mot « Bulle » en écoute hors ligne : 0 basse, 1 normale, 2 haute. */
    val wakeSensitivity: Int = 1,
    /** Reconnaissance de la question : "OFFLINE" (Vosk, sans bip) ou "GOOGLE" (Android, en ligne). */
    val questionEngine: String = QUESTION_OFFLINE,
    /** Avec une clé Mistral : la question captée hors ligne est retranscrite plus précisément par Mistral. */
    val preciseTranscription: Boolean = true,
    /** Voix hors ligne (Supertonic) : numéro de voix (0-4 féminines, 5-9 masculines) et vitesse en %. */
    val localVoice: Int = DEFAULT_LOCAL_VOICE,
    val localVoiceSpeed: Int = 100,
    /** Ville pour la météo quand on ne la précise pas (la dernière demandée est retenue). */
    val weatherCity: String = "",
) {
    val liveliness get() = Liveliness(intensity, teasingEyes, discreet)

    companion object {
        const val QUESTION_OFFLINE = "OFFLINE"
        const val QUESTION_GOOGLE = "GOOGLE"

        /** Voix hors ligne par défaut : féminine, la plus aiguë des cinq (F4). */
        const val DEFAULT_LOCAL_VOICE = 3
        const val DEFAULT_OPENAI_MODEL = "gpt-5-mini"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"

        /** Voix Gemini TTS proposées (nom → caractère, d'après la documentation Google). */
        const val DEFAULT_GEMINI_VOICE = "Leda"
        val GEMINI_VOICES = linkedMapOf(
            "Leda" to "jeune",
            "Aoede" to "légère",
            "Sulafat" to "chaleureuse",
            "Vindemiatrix" to "douce",
            "Achernar" to "tendre",
            "Laomedeia" to "enjouée",
            "Kore" to "assurée",
            "Puck" to "pétillante",
        )

        /** Modèles retirés par les fournisseurs : remplacés au chargement. */
        val RETIRED_MODELS = setOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
        const val DEFAULT_CLAUDE_MODEL = "claude-sonnet-5-5"

        // Melious (API compatible OpenAI, modèles open-weight hébergés en Europe).
        const val MELIOUS_BASE_URL = "https://api.melious.ai/v1"
        const val DEFAULT_MELIOUS_MODEL = "gpt-oss-120b"
        const val DEFAULT_MELIOUS_VISION_MODEL = "mistral-small-3.2-24b-instruct"
    }
}

/** Clés API (jamais dans le code : stockées chiffrées, voir [SecureKeys]). */
data class ApiKeys(
    val openAi: String = "",
    val gemini: String = "",
    val anthropic: String = "",
    val melious: String = "",
    /** Jeton GitHub optionnel (droits « Issues » du dépôt uniquement) pour « Améliore-toi ». */
    val github: String = "",
    /** Clé Mistral (voix naturelle Voxtral). */
    val mistral: String = "",
) {
    fun forMain(p: MainProvider) = when (p) {
        MainProvider.OPENAI -> openAi
        MainProvider.GEMINI -> gemini
        MainProvider.MELIOUS -> melious
    }
    val hasClaude get() = anthropic.isNotBlank()
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("bulle_settings", Context.MODE_PRIVATE)
    private val keys = SecureKeys(context)

    fun load(): AppSettings {
        // Lecture vocale activée par défaut, y compris pour les réglages déjà enregistrés (une seule fois).
        if (!prefs.getBoolean("migration_tts_on", false)) {
            prefs.edit().putBoolean("ttsEnabled", true).putBoolean("migration_tts_on", true).apply()
        }
        // Voix gratuite hors ligne par défaut, y compris pour les réglages déjà enregistrés (une seule fois) :
        // Mistral / Gemini restent au choix dans les paramètres.
        if (!prefs.getBoolean("migration_voix_locale_v1", false)) {
            prefs.edit().putString("voiceEngine", "LOCAL").putBoolean("migration_voix_locale_v1", true).apply()
        }
        val d = AppSettings()
        fun str(k: String, def: String) = prefs.getString(k, null)?.takeIf { it.isNotBlank() } ?: def
        return AppSettings(
            mainProvider = runCatching { MainProvider.valueOf(str("mainProvider", d.mainProvider.name)) }
                .getOrDefault(d.mainProvider),
            openAiModel = str("openAiModel", d.openAiModel),
            geminiModel = str("geminiModel", d.geminiModel).let { if (it in AppSettings.RETIRED_MODELS) d.geminiModel else it },
            claudeModel = str("claudeModel", d.claudeModel),
            meliousModel = str("meliousModel", d.meliousModel),
            meliousVisionModel = str("meliousVisionModel", d.meliousVisionModel),
            autoRouteToClaude = prefs.getBoolean("autoRouteToClaude", d.autoRouteToClaude),
            wanderingEnabled = prefs.getBoolean("wanderingEnabled", d.wanderingEnabled),
            wanderDelayMinutes = prefs.getInt("wanderDelayMinutes", d.wanderDelayMinutes).coerceIn(1, 60),
            micEnabled = prefs.getBoolean("micEnabled", d.micEnabled),
            ttsEnabled = prefs.getBoolean("ttsEnabled", d.ttsEnabled),
            speechLocale = str("speechLocale", d.speechLocale),
            voiceName = prefs.getString("voiceName", "").orEmpty(),
            wakeWordEnabled = prefs.getBoolean("wakeWordEnabled", d.wakeWordEnabled),
            followUpListening = prefs.getBoolean("followUpListening", d.followUpListening),
            naturalVoice = prefs.getBoolean("naturalVoice", d.naturalVoice),
            geminiVoice = str("geminiVoice", d.geminiVoice),
            voiceEngine = str("voiceEngine", d.voiceEngine),
            mistralVoice = str("mistralVoice", d.mistralVoice),
            personality = Personality.of(prefs.getString("personality", null)),
            personalityCustom = prefs.getString("personalityCustom", "").orEmpty(),
            keepScreenShare = prefs.getBoolean("keepScreenShare", d.keepScreenShare),
            lockScreenWake = prefs.getBoolean("lockScreenWake", d.lockScreenWake),
            muteMicBeep = prefs.getBoolean("muteMicBeep", d.muteMicBeep),
            androidVoiceFallback = prefs.getBoolean("androidVoiceFallback", d.androidVoiceFallback),
            intensity = Intensity.of(prefs.getString("intensity", null)),
            teasingEyes = prefs.getBoolean("teasingEyes", d.teasingEyes),
            discreet = prefs.getBoolean("discreet", d.discreet),
            showAnimationIds = prefs.getBoolean("showAnimationIds", d.showAnimationIds),
            offlineListening = prefs.getBoolean("offlineListening", d.offlineListening),
            wakeSensitivity = prefs.getInt("wakeSensitivity", d.wakeSensitivity).coerceIn(0, 2),
            questionEngine = str("questionEngine", d.questionEngine),
            preciseTranscription = prefs.getBoolean("preciseTranscription", d.preciseTranscription),
            localVoice = prefs.getInt("localVoice", d.localVoice).coerceIn(0, 9),
            localVoiceSpeed = prefs.getInt("localVoiceSpeed", d.localVoiceSpeed).coerceIn(70, 140),
            weatherCity = prefs.getString("weatherCity", "").orEmpty(),
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("mainProvider", s.mainProvider.name)
            .putString("openAiModel", s.openAiModel)
            .putString("geminiModel", s.geminiModel)
            .putString("claudeModel", s.claudeModel)
            .putString("meliousModel", s.meliousModel)
            .putString("meliousVisionModel", s.meliousVisionModel)
            .putBoolean("autoRouteToClaude", s.autoRouteToClaude)
            .putBoolean("wanderingEnabled", s.wanderingEnabled)
            .putInt("wanderDelayMinutes", s.wanderDelayMinutes)
            .putBoolean("micEnabled", s.micEnabled)
            .putBoolean("ttsEnabled", s.ttsEnabled)
            .putString("speechLocale", s.speechLocale)
            .putString("voiceName", s.voiceName)
            .putBoolean("wakeWordEnabled", s.wakeWordEnabled)
            .putBoolean("followUpListening", s.followUpListening)
            .putBoolean("naturalVoice", s.naturalVoice)
            .putString("geminiVoice", s.geminiVoice)
            .putString("voiceEngine", s.voiceEngine)
            .putString("mistralVoice", s.mistralVoice)
            .putString("personality", s.personality.name)
            .putString("personalityCustom", s.personalityCustom)
            .putBoolean("keepScreenShare", s.keepScreenShare)
            .putBoolean("lockScreenWake", s.lockScreenWake)
            .putBoolean("muteMicBeep", s.muteMicBeep)
            .putBoolean("androidVoiceFallback", s.androidVoiceFallback)
            .putString("intensity", s.intensity.name)
            .putBoolean("teasingEyes", s.teasingEyes)
            .putBoolean("discreet", s.discreet)
            .putBoolean("showAnimationIds", s.showAnimationIds)
            .putBoolean("offlineListening", s.offlineListening)
            .putInt("wakeSensitivity", s.wakeSensitivity)
            .putString("questionEngine", s.questionEngine)
            .putBoolean("preciseTranscription", s.preciseTranscription)
            .putInt("localVoice", s.localVoice)
            .putInt("localVoiceSpeed", s.localVoiceSpeed)
            .putString("weatherCity", s.weatherCity)
            .apply()
    }

    fun loadKeys() = ApiKeys(keys.get("openai"), keys.get("gemini"), keys.get("anthropic"), keys.get("melious"), keys.get("github"), keys.get("mistral"))

    fun saveKeys(k: ApiKeys) {
        keys.put("openai", k.openAi.trim())
        keys.put("gemini", k.gemini.trim())
        keys.put("anthropic", k.anthropic.trim())
        keys.put("melious", k.melious.trim())
        keys.put("github", k.github.trim())
        keys.put("mistral", cleanApiKey(k.mistral))
    }
}

/** Clé collée telle quelle : espaces, retours à la ligne, caractères invisibles et « Bearer » retirés. */
fun cleanApiKey(raw: String): String =
    raw.replace(Regex("[\\s\\u200B-\\u200D\\uFEFF]"), "").removePrefix("Bearer").removePrefix("bearer")
