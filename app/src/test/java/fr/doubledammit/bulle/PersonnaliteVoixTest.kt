package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.Prompts
import fr.doubledammit.bulle.audio.GeminiTts
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.command.FollowUp
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Personality
import fr.doubledammit.bulle.core.personaText
import fr.doubledammit.bulle.core.voiceStyle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonnaliteVoixTest {
    @Test
    fun personnaliteDansLePromptPrincipal() {
        val persona = personaText(Personality.ESPIEGLE, "")
        val p = Prompts.forMain(persona, spoken = false)
        assertTrue(p.startsWith("Tu es Bulle, une petite créature"))
        assertTrue("règles d'action conservées", p.contains("ACTION:"))
        assertFalse(p.contains("assistant vocal sur un téléphone Android. Réponds"))
        val spoken = Prompts.forMain(persona, spoken = true)
        assertTrue(spoken.endsWith(Prompts.SPOKEN))
        val custom = personaText(Personality.DOUCE, "fan de jeux vidéo")
        assertTrue(custom.contains("fan de jeux vidéo"))
        assertTrue(Prompts.withPersona(Prompts.VISION, custom).contains("RECHERCHE"))
    }

    @Test
    fun reglagesParDefaut() {
        val s = AppSettings()
        assertTrue(s.followUpListening && s.naturalVoice && s.keepScreenShare)
        assertTrue(Prompts.SPOKEN_VISION.contains("oral"))
        assertEquals(Personality.ESPIEGLE, s.personality)
        assertTrue(s.geminiVoice in AppSettings.GEMINI_VOICES)
        assertEquals(Personality.ESPIEGLE, Personality.of("INCONNUE"))
        assertEquals(Personality.SOBRE, Personality.of("SOBRE"))
    }

    @Test
    fun styleDeVoixSelonLEmotion() {
        assertTrue(voiceStyle(Personality.ESPIEGLE, Expression.UNSURE).contains("hésitante"))
        assertTrue(voiceStyle(Personality.ESPIEGLE, Expression.HAPPY).contains("sourire"))
        assertTrue(voiceStyle(Personality.DOUCE, Expression.NEUTRAL).startsWith(Personality.DOUCE.voiceStyle))
    }

    @Test
    fun finDeConversation() {
        listOf("Merci", "merci Bulle !", "c'est tout", "Non merci", "ça ira", "laisse tomber", "rien").forEach {
            assertTrue(it, FollowUp.isEnding(it))
        }
        listOf("merci, et demain il fait quel temps ?", "non mais explique encore", "c'est quoi un trou noir").forEach {
            assertFalse(it, FollowUp.isEnding(it))
        }
    }

    @Test
    fun decoupagePourLaVoixNaturelle() {
        val text = "Oh, bonne question ! " + "Voici une phrase assez longue pour remplir. ".repeat(20)
        val chunks = Speaker.naturalChunks(text)
        assertEquals("Oh, bonne question !", chunks.first())
        assertTrue(chunks.drop(1).all { it.length <= Speaker.NATURAL_CHUNK })
        assertEquals(
            Speaker.sentences(text).joinToString(" "),
            chunks.joinToString(" "),
        )
        assertTrue(Speaker.naturalChunks("   ").isEmpty())
    }

    @Test
    fun requeteGeminiTts() {
        val b = GeminiTts.body("gemini-3.8-flash-tts", "Salut !", "Leda", "chaleureuse")
        assertEquals("gemini-3.8-flash-tts", b.getString("model"))
        val item = b.getJSONArray("input").getJSONObject(0).getJSONArray("content").getJSONObject(0)
        assertEquals("Salut !", item.getString("text"))
        assertEquals("chaleureuse", item.getJSONArray("annotations").getJSONObject(0).getString("style"))
        assertEquals("audio", b.getJSONObject("response_format").getString("type"))
        assertEquals("Leda", b.getJSONObject("generation_config").getJSONArray("speech_config").getJSONObject(0).getString("voice"))
        assertFalse(GeminiTts.body("m", "x", "Leda", "").getJSONArray("input").getJSONObject(0)
            .getJSONArray("content").getJSONObject(0).has("annotations"))
    }

    @Test
    fun audioTrouveDansLesDeuxFormats() {
        val interactions = JSONObject(
            """{"steps":[{"type":"thought","content":[{"type":"text","text":"…"}]},
               {"type":"model_output","content":[{"type":"audio","mime_type":"audio/wav","data":"QUJD"}]}]}""",
        )
        assertEquals("QUJD", GeminiTts.findAudio(interactions))
        val legacy = JSONObject(
            """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;rate=24000","data":"WFla"}}]}}]}""",
        )
        assertEquals("WFla", GeminiTts.findAudio(legacy))
        assertEquals(null, GeminiTts.findAudio(JSONObject("""{"steps":[]}""")))
    }

    @Test
    fun pcmEmballeEnWav() {
        val pcm = ByteArray(480) { it.toByte() }
        val wav = GeminiTts.asWav(pcm)
        assertEquals(524, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        // Fréquence 24 000 Hz (octets 24..27, petit-boutiste).
        val rate = (wav[24].toInt() and 0xFF) or ((wav[25].toInt() and 0xFF) shl 8) or ((wav[26].toInt() and 0xFF) shl 16)
        assertEquals(24_000, rate)
        assertTrue("un WAV complet reste tel quel", GeminiTts.asWav(wav).contentEquals(wav))
    }
}
