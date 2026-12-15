package fr.doubledammit.bulle.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Reconnaissance vocale. Un seul SpeechRecognizer est gardé et réutilisé :
 * le recréer à chaque écoute provoque des déconnexions du service (erreur 11).
 * La reconnaissance sur l'appareil (plus rapide) est préférée quand elle existe.
 * À utiliser sur le thread principal.
 */
class VoiceInput(private val context: Context) {
    interface Listener {
        fun onLevel(level: Double)
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var onDeviceFailed = false
    private var retries = 0
    private var lastCancel = 0L
    private var locale = "fr-FR"
    private var listener: Listener? = null

    var isListening = false
        private set

    /** Coupe le bip de début / fin d'écoute (voir [BeepSilencer]). */
    val silencer = BeepSilencer(context)

    private fun obtain(): SpeechRecognizer {
        recognizer?.let { return it }
        val useOnDevice = !onDeviceFailed && Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        onDevice = useOnDevice
        val r = if (useOnDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(callbacks)
        recognizer = r
        return r
    }

    private fun reset() {
        recognizer?.destroy()
        recognizer = null
    }

    fun start(locale: String, listener: Listener) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("Reconnaissance vocale indisponible sur ce téléphone.")
            return
        }
        this.locale = locale
        this.listener = listener
        retries = 0
        isListening = true
        // Relancer juste après une annulation fait échouer le service (erreur 5) : petite pause.
        val wait = 450 - (android.os.SystemClock.uptimeMillis() - lastCancel)
        if (wait > 0) main.postDelayed({ if (isListening) begin() }, wait) else begin()
    }

    private fun begin() {
        isListening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Fin de phrase détectée plus vite (moins d'attente après la dernière parole).
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }
        // Bip de début : sourdine jusqu'à ce que le micro soit prêt (rétablie dans onReadyForSpeech).
        silencer.muteFor(1500)
        obtain().startListening(intent)
    }

    /** Arrête l'écoute sans renvoyer de résultat (aucun rappel tardif vers le prochain écouteur). */
    fun stop() {
        if (isListening) {
            recognizer?.cancel()
            lastCancel = android.os.SystemClock.uptimeMillis()
        }
        isListening = false
        main.removeCallbacksAndMessages(null)
        // Annulation : certains téléphones jouent aussi un bip ; court silence.
        silencer.muteFor(400)
    }

    fun destroy() {
        isListening = false
        reset()
        silencer.unmuteNow()
    }

    private val callbacks = object : RecognitionListener {
        // Le bip de début est joué juste avant « prêt » : on rend le son un peu après.
        override fun onReadyForSpeech(params: Bundle?) = silencer.muteFor(350)
        override fun onBeginningOfSpeech() = Unit

        // Android renvoie un niveau RMS d'environ -2 à 10 dB : ramené à 0..1.
        override fun onRmsChanged(rmsdB: Float) {
            listener?.onLevel(((rmsdB + 2) / 12.0).coerceIn(0.0, 1.0))
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        // Bip de fin : joué entre la fin de la parole et le résultat.
        override fun onEndOfSpeech() = silencer.muteFor(1200)
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { listener?.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            silencer.muteFor(350)
            listener?.onFinal(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
        }

        override fun onError(error: Int) {
            isListening = false
            silencer.muteFor(350)
            when {
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> listener?.onFinal("")
                // Reconnaissance sur l'appareil indisponible ou instable : on repasse à celle de Google.
                onDevice && (error == ERROR_LANGUAGE_NOT_SUPPORTED || error == ERROR_LANGUAGE_UNAVAILABLE || error in RETRYABLE) -> {
                    onDeviceFailed = true
                    reset()
                    main.postDelayed({ begin() }, 150)
                }
                // Service déconnecté / client / occupé : on recrée le recognizer et on réessaie une fois.
                retries < 2 && error in RETRYABLE -> {
                    retries++
                    reset()
                    isListening = true
                    main.postDelayed({ begin() }, 500L * retries)
                }
                else -> {
                    reset()
                    listener?.onError(describe(error))
                }
            }
        }
    }

    private fun describe(error: Int) = when (error) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Reconnaissance vocale : réseau indisponible."
        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Micro inaccessible : autorise-le dans l'application."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Le micro est déjà utilisé par une autre appli."
        SpeechRecognizer.ERROR_CLIENT, ERROR_SERVER_DISCONNECTED, 10 -> "Je n'ai pas réussi à t'écouter. Touche-moi pour réessayer."
        else -> "Erreur de reconnaissance vocale ($error)."
    }

    private companion object {
        // Codes ajoutés dans les versions récentes d'Android (valeurs stables).
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
        val RETRYABLE = setOf(SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, ERROR_SERVER_DISCONNECTED, 10)
    }
}

/**
 * Synthèse vocale.
 *  - Voix hors ligne (par défaut dès que son modèle est installé) : voix neuronale Supertonic sur
 *    le téléphone, gratuite et sans réseau ; chaque phrase est générée pendant que la précédente
 *    est lue.
 *  - Voix IA en ligne (au choix, avec une clé) : Mistral (Voxtral) ou Gemini TTS, guidée par un style
 *    (personnalité + émotion de la réponse). La première phrase part seule pour parler vite,
 *    la suite est générée pendant la lecture. En cas d'échec : repli sur la voix Android.
 *  - Voix Android : moteur Google (voix naturelles hors ligne / réseau), meilleure voix
 *    française ou celle choisie, courtes pauses entre les phrases.
 */
class Speaker(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var pending: (() -> Unit)? = null
    private var lastUtterance = ""

    /** Moteur de voix naturelle : hors ligne (Supertonic), Gemini TTS ou Mistral (Voxtral). */
    enum class Engine { LOCAL, GEMINI, MISTRAL }

    /**
     * Voix naturelle (null = voix Android). Hors ligne : `voice` = numéro de voix, `modelDir` = modèle
     * installé, `speed` = vitesse ; en ligne : clé et nom de voix du fournisseur.
     */
    data class Natural(
        val apiKey: String,
        val voice: String,
        val engine: Engine = Engine.GEMINI,
        val modelDir: File? = null,
        val speed: Float = 1f,
    )

    var natural: Natural? = null

    /** Dernière erreur de la voix naturelle (affichée dans les paramètres), null si tout va bien. */
    var lastNaturalError: String? = null
        private set

    /** Appelé quand la lecture complète est terminée (thread principal). */
    var onDone: (() -> Unit)? = null

    /**
     * Voix IA seule : si Gemini TTS échoue malgré les réessais, ne pas basculer sur la voix Android
     * (voix différente, déroutante) ; la partie non dite est passée à [onNaturalFailed].
     */
    var naturalOnly = true

    /** Appelé juste avant chaque lecture audio (le son coupé pour le bip du micro est rendu). */
    var beforePlayback: (() -> Unit)? = null

    /** Vrai dès qu'une réponse est en préparation ou en lecture (bloque la sourdine du bip). */
    val isBusy get() = naturalActive || (ready && tts.isSpeaking)

    /** Texte qui n'a pas pu être dit par la voix IA (thread principal). */
    var onNaturalFailed: ((String) -> Unit)? = null

    private val tts: TextToSpeech = TextToSpeech(app, { status -> onInit(status) }, GOOGLE_TTS)
    private val worker = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var player: MediaPlayer? = null
    private val queue = ArrayDeque<File>()

    /** Texte de chaque morceau audio en attente (même ordre que [queue]). */
    private val queueTexts = ArrayDeque<String>()

    /** Texte de chaque énoncé de la voix Android, par identifiant. */
    private val utteranceTexts = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Phrase en train d'être dite (thread principal) : permet aux yeux de jouer avec le texte.
     * Voix IA : chaque phrase est annoncée à son moment estimé dans le morceau audio.
     */
    var onSegment: ((String) -> Unit)? = null
    private var producing = false
    private var naturalActive = false

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    val text = utteranceTexts.remove(utteranceId ?: return) ?: return
                    main.post { onSegment?.invoke(text) }
                }
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == lastUtterance) main.post { onDone?.invoke() }
                }

                @Deprecated("Remplacé par onError(String, Int)")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == lastUtterance) main.post { onDone?.invoke() }
                }
            })
        }
        pending?.invoke()
        pending = null
    }

    val isSpeaking get() = naturalActive || (ready && tts.isSpeaking)

    /** Voix Android disponibles pour une langue, la meilleure en premier. */
    fun voices(locale: String): List<Voice> {
        if (!ready) return emptyList()
        val lang = Locale.forLanguageTag(locale).language
        return runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == lang && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(
                compareByDescending<Voice> { it.quality }
                    .thenByDescending { it.isNetworkConnectionRequired }
                    .thenBy { it.name },
            )
    }

    /** `style` : consigne d'intonation pour la voix naturelle (ignorée par la voix Android). */
    /** Émotion de la réponse en cours (Mistral : choisit la variante de voix). */
    private var expression = fr.doubledammit.bulle.core.Expression.NEUTRAL

    fun speak(
        text: String, locale: String, voiceName: String = "", style: String = "",
        expression: fr.doubledammit.bulle.core.Expression = fr.doubledammit.bulle.core.Expression.NEUTRAL,
    ) {
        this.expression = expression
        if (text.isBlank()) return
        stop()
        val n = natural
        if (n != null) speakNatural(text, locale, voiceName, style, n) else speakAndroid(text, locale, voiceName)
    }

    // ------------------------------------------------------------ Voix naturelle

    /** Au moins un morceau de la réponse en cours a été dit par la voix IA. */
    private var spokeSomething = false

    private fun speakNatural(text: String, locale: String, voiceName: String, style: String, n: Natural) {
        val gen = ++generation
        spokeSomething = false
        main.removeCallbacks(releaseLocal)
        // Hors ligne : phrase par phrase (chacune est prête bien avant la fin de la précédente).
        val chunks = if (n.engine == Engine.LOCAL) localChunks(text) else naturalChunks(text)
        naturalActive = true
        producing = true
        worker.execute {
            val gemini = if (n.engine == Engine.GEMINI) GeminiTts(n.apiKey) else null
            val mistral = if (n.engine == Engine.MISTRAL) MistralTts(n.apiKey) else null
            val mood = expression
            val ext = if (n.engine == Engine.MISTRAL) "mp3" else "wav"
            val localVoice = n.voice.toIntOrNull() ?: fr.doubledammit.bulle.core.AppSettings.DEFAULT_LOCAL_VOICE
            for ((i, chunk) in chunks.withIndex()) {
                if (gen != generation) return@execute
                // Réessais : limite de débit (429), panne passagère (5xx) ou réseau lent → même voix, pas l'ancienne.
                var result: Result<File> = Result.failure(IllegalStateException())
                for (attempt in 0 until MAX_ATTEMPTS) {
                    if (gen != generation) return@execute
                    result = runCatching {
                        val audio = when (n.engine) {
                            Engine.LOCAL -> LocalTts.synthesize(n.modelDir ?: error("Modèle de voix absent."), chunk, localVoice, n.speed)
                            Engine.MISTRAL -> mistral!!.synthesize(chunk, n.voice, mood)
                            Engine.GEMINI -> gemini!!.synthesize(chunk, n.voice, style)
                        }
                        File(app.cacheDir, "voix_${gen}_$i.$ext").also { it.writeBytes(audio) }
                    }
                    val e = result.exceptionOrNull() ?: break
                    // Hors ligne, un échec n'est pas passager : pas de nouvel essai.
                    if (n.engine == Engine.LOCAL || !isRetryable(e)) break
                    Thread.sleep(RETRY_DELAYS_MS[attempt])
                }
                main.post {
                    if (gen != generation) return@post
                    result.onSuccess { file ->
                        lastNaturalError = null
                        queue.addLast(file)
                        queueTexts.addLast(chunks[i])
                        if (player == null) playNext(gen)
                    }.onFailure { e ->
                        lastNaturalError = e.message ?: e.javaClass.simpleName
                        producing = false
                        val rest = chunks.drop(i).joinToString(" ")
                        // Voix IA seule (par défaut) : jamais l'ancienne voix, la suite est montrée en texte.
                        // Sinon : la suite est lue par la voix Android.
                        fallbackRest = rest to (locale to voiceName)
                        if (player == null && queue.isEmpty()) playNext(gen)
                    }
                }
                if (result.isFailure) return@execute
            }
            main.post { if (gen == generation) { producing = false; if (player == null) playNext(gen) } }
        }
    }

    /** Texte restant à dire par la voix Android après un échec en cours de lecture. */
    private var fallbackRest: Pair<String, Pair<String, String>>? = null

    private fun playNext(gen: Int) {
        if (gen != generation) return
        val file = queue.removeFirstOrNull()
        if (file != null) spokeSomething = true
        val chunkText = queueTexts.removeFirstOrNull().orEmpty()
        if (file == null) {
            if (producing) return
            naturalActive = false
            if (natural?.engine == Engine.LOCAL) {
                main.removeCallbacks(releaseLocal)
                main.postDelayed(releaseLocal, LOCAL_IDLE_MS)
            }
            val rest = fallbackRest
            fallbackRest = null
            when {
                rest == null -> onDone?.invoke()
                // Voix IA seule, mais rien n'a encore été dit : on parle quand même (voix Android)
                // plutôt que de rester muette ; si l'échec arrive en cours de route, la suite s'affiche.
                naturalOnly && spokeSomething -> {
                    onNaturalFailed?.invoke(rest.first)
                    onDone?.invoke()
                }
                else -> speakAndroid(rest.first, rest.second.first, rest.second.second)
            }
            return
        }
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                it.release()
                file.delete()
                if (player === it) player = null
                playNext(gen)
            }
            mp.prepare()
            beforePlayback?.invoke()
            mp.start()
            announceSentences(gen, chunkText, mp.duration)
        } catch (e: Exception) {
            mp.release()
            file.delete()
            player = null
            lastNaturalError = "Lecture audio impossible (${e.javaClass.simpleName})."
            playNext(gen)
        }
    }

    /** Voix hors ligne inutilisée depuis un moment : mémoire rendue (rechargée à la phrase suivante). */
    private val releaseLocal = Runnable {
        runCatching { worker.execute { LocalTts.releaseIfIdle(LOCAL_IDLE_MS - 1000) } }
    }

    /**
     * Prépare la voix hors ligne pendant que l'IA réfléchit : le moteur est chargé avant la réponse,
     * la première phrase part sans attendre.
     */
    fun warmUp() {
        val n = natural ?: return
        val dir = n.modelDir ?: return
        if (n.engine != Engine.LOCAL) return
        main.removeCallbacks(releaseLocal)
        runCatching { worker.execute { runCatching { LocalTts.warm(dir) } } }
    }

    /** Annonce chaque phrase d'un morceau audio au moment estimé (au prorata du nombre de caractères). */
    private fun announceSentences(gen: Int, text: String, durationMs: Int) {
        for ((offset, sentence) in sentenceTimeline(text, durationMs)) {
            main.postDelayed({ if (gen == generation) onSegment?.invoke(sentence) }, offset)
        }
    }

    // ------------------------------------------------------------ Voix Android

    private fun speakAndroid(text: String, locale: String, voiceName: String) {
        if (!ready) {
            pending = { speakAndroid(text, locale, voiceName) }
            return
        }
        val voice = voices(locale).let { list -> list.firstOrNull { it.name == voiceName } ?: list.firstOrNull() }
        if (voice != null) tts.voice = voice else tts.language = Locale.forLanguageTag(locale)
        beforePlayback?.invoke()
        tts.setSpeechRate(1.0f)
        tts.setPitch(1.03f)
        // Découpage par phrases avec une courte respiration entre elles : diction moins mécanique.
        val chunks = sentences(text).flatMap { it.chunked(MAX_CHUNK) }
        chunks.forEachIndexed { i, chunk ->
            val id = "bulle-${System.nanoTime()}-$i"
            if (i > 0) tts.playSilentUtterance(140, TextToSpeech.QUEUE_ADD, "pause-$id")
            if (i == chunks.lastIndex) lastUtterance = id
            utteranceTexts[id] = chunk
            tts.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun stop() {
        generation++
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        queue.forEach { it.delete() }
        queue.clear()
        queueTexts.clear()
        utteranceTexts.clear()
        producing = false
        naturalActive = false
        fallbackRest = null
        pending = null
        if (ready) tts.stop()
    }

    fun shutdown() {
        stop()
        main.removeCallbacks(releaseLocal)
        worker.shutdownNow()
        tts.shutdown()
    }

    companion object {
        /**
         * Moteur de voix naturelle retenu : celui choisi s'il est disponible (modèle installé ou clé),
         * sinon le premier disponible dans l'ordre hors ligne → Mistral → Gemini, sinon aucun (voix Android).
         * `localDir` : dossier du modèle de voix hors ligne s'il est installé, sinon null.
         */
        fun chooseNatural(
            s: fr.doubledammit.bulle.core.AppSettings,
            k: fr.doubledammit.bulle.core.ApiKeys,
            localDir: File? = null,
        ): Natural? {
            if (!s.naturalVoice) return null
            val local = localDir?.let { Natural("", s.localVoice.toString(), Engine.LOCAL, it, s.localVoiceSpeed / 100f) }
            val mistral = if (k.mistral.isNotBlank()) Natural(k.mistral, s.mistralVoice, Engine.MISTRAL) else null
            val gemini = if (k.gemini.isNotBlank()) Natural(k.gemini, s.geminiVoice, Engine.GEMINI) else null
            return when (s.voiceEngine) {
                Engine.GEMINI.name -> gemini ?: mistral ?: local
                Engine.MISTRAL.name -> mistral ?: gemini ?: local
                else -> local ?: mistral ?: gemini
            }
        }

        /** Après 5 minutes sans parler, la voix hors ligne rend sa mémoire. */
        private const val LOCAL_IDLE_MS = 5 * 60_000L

        /** Longueur maximale d'un morceau de la voix hors ligne (une phrase, coupée aux virgules si besoin). */
        const val LOCAL_CHUNK = 220

        /** Morceaux de la voix hors ligne : une phrase chacun, les phrases trop longues coupées aux virgules. */
        fun localChunks(text: String, max: Int = LOCAL_CHUNK): List<String> = sentences(text).flatMap { sentence ->
            if (sentence.length <= max) {
                listOf(sentence)
            } else {
                pack(sentence.split(Regex("(?<=[,;:])\\s+")), max).flatMap { part ->
                    if (part.length <= max) listOf(part) else pack(part.split(' '), max)
                }
            }
        }

        /** Regroupe des morceaux sans dépasser `max` caractères (un morceau trop long reste seul). */
        private fun pack(parts: List<String>, max: Int): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            for (p in parts.map { it.trim() }.filter { it.isNotEmpty() }) {
                if (cur.isNotEmpty() && cur.length + 1 + p.length > max) {
                    out += cur.toString()
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(p)
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out
        }

        private const val MAX_ATTEMPTS = 3
        private val RETRY_DELAYS_MS = longArrayOf(700, 1800, 0)

        /** Erreur passagère : limite de débit, serveur indisponible, réseau (pas de code HTTP). */
        fun isRetryable(e: Throwable): Boolean {
            val status = (e as? fr.doubledammit.bulle.ai.AiException)?.status
            return status == null || status == 408 || status == 429 || status in 500..599
        }

        private const val GOOGLE_TTS = "com.google.android.tts"
        private const val MAX_CHUNK = 3500

        /** Moment de départ estimé (ms) de chaque phrase d'un morceau qui dure `durationMs`. */
        fun sentenceTimeline(text: String, durationMs: Int): List<Pair<Long, String>> {
            val parts = sentences(text)
            val total = parts.sumOf { it.length }.coerceAtLeast(1)
            var before = 0
            return parts.map { p ->
                val at = if (durationMs > 0) durationMs.toLong() * before / total else 0L
                before += p.length
                at to p
            }
        }

        fun sentences(text: String) = text.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }

        /**
         * Morceaux pour la voix naturelle : la première phrase seule (la voix démarre vite),
         * puis le reste en un seul morceau (jusqu'à ~1200 caractères) : peu de requêtes,
         * donc moins de risque d'atteindre la limite de débit de Gemini.
         */
        const val NATURAL_CHUNK = 1200

        fun naturalChunks(text: String, max: Int = NATURAL_CHUNK): List<String> {
            val s = sentences(text)
            if (s.isEmpty()) return emptyList()
            val out = mutableListOf(s.first())
            val cur = StringBuilder()
            for (sentence in s.drop(1)) {
                if (cur.isNotEmpty() && cur.length + sentence.length + 1 > max) {
                    out += cur.toString()
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(sentence)
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out.flatMap { it.chunked(MAX_CHUNK) }
        }
    }
}
