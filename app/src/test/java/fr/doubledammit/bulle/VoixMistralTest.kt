package fr.doubledammit.bulle

import fr.doubledammit.bulle.audio.MistralTts
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.cleanApiKey
import fr.doubledammit.bulle.ai.Http
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoixMistralTest {
    @Test
    fun marieChangeDEmotionAvecBulle() {
        assertEquals("fr_marie_happy", MistralTts.voiceIdFor(MistralTts.MARIE_EMOTIONS, Expression.HAPPY))
        assertEquals("fr_marie_sad", MistralTts.voiceIdFor(MistralTts.MARIE_EMOTIONS, Expression.UNSURE))
        assertEquals("fr_marie_curious", MistralTts.voiceIdFor(MistralTts.MARIE_EMOTIONS, Expression.CURIOUS))
        assertEquals("fr_marie_excited", MistralTts.voiceIdFor(MistralTts.MARIE_EMOTIONS, Expression.TEASING))
        assertEquals("fr_marie_neutral", MistralTts.voiceIdFor(MistralTts.MARIE_EMOTIONS, Expression.INTENT))
        // Une voix fixe reste la même quelle que soit l'émotion.
        assertEquals("voice_3137", MistralTts.voiceIdFor("voice_3137", Expression.HAPPY))
    }

    @Test
    fun requeteMistral() {
        val b = MistralTts.body("voxtral-mini-tts-2603", "Coucou !", "fr_marie_happy")
        assertEquals("voxtral-mini-tts-2603", b.getString("model"))
        assertEquals("Coucou !", b.getString("input"))
        assertEquals("fr_marie_happy", b.getString("voice_id"))
        assertEquals("mp3", b.getString("response_format"))
    }

    @Test
    fun choixDuMoteur() {
        val s = AppSettings()
        assertEquals("Mistral par défaut", Speaker.Engine.MISTRAL, Speaker.chooseNatural(s, ApiKeys(gemini = "g", mistral = "m"))?.engine)
        assertEquals("repli sur Gemini sans clé Mistral", Speaker.Engine.GEMINI, Speaker.chooseNatural(s, ApiKeys(gemini = "g"))?.engine)
        assertEquals(Speaker.Engine.GEMINI, Speaker.chooseNatural(s.copy(voiceEngine = "GEMINI"), ApiKeys(gemini = "g", mistral = "m"))?.engine)
        assertEquals(Speaker.Engine.MISTRAL, Speaker.chooseNatural(s.copy(voiceEngine = "GEMINI"), ApiKeys(mistral = "m"))?.engine)
        assertNull("aucune clé : voix Android", Speaker.chooseNatural(s, ApiKeys()))
        assertNull(Speaker.chooseNatural(s.copy(naturalVoice = false), ApiKeys(mistral = "m")))
        assertEquals("fr_marie", Speaker.chooseNatural(s, ApiKeys(mistral = "m"))?.voice)
    }

    @Test
    fun cleNettoyeeEtVraiMessage() {
        assertEquals("abcDEF123", cleanApiKey("  Bearer abc\u200BDEF 123\n"))
        assertEquals("Invalid API Key", Http.errorMessage(JSONObject("""{"detail":"Invalid API Key"}""")))
        assertEquals("No access to model", Http.errorMessage(JSONObject("""{"message":"No access to model","type":"x"}""")))
        assertEquals("quota", Http.errorMessage(JSONObject("""{"error":{"message":"quota"}}""")))
    }
}
