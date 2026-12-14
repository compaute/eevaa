package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.AiRouter
import fr.doubledammit.bulle.ai.AiTarget
import fr.doubledammit.bulle.ai.ChatTurn
import fr.doubledammit.bulle.ai.ClaudeClient
import fr.doubledammit.bulle.ai.GeminiClient
import fr.doubledammit.bulle.ai.ImageData
import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.ai.OpenAiClient
import fr.doubledammit.bulle.ai.Role
import fr.doubledammit.bulle.ai.Segment
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.MainProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTest {
    private val settings = AppSettings()
    private val keys = ApiKeys(openAi = "sk", anthropic = "ant")

    @Test
    fun routage() {
        assertEquals(AiTarget.MAIN, AiRouter.decide("Quel temps fait-il ?", settings, keys).target)
        assertEquals(AiTarget.CLAUDE, AiRouter.decide("Écris une fonction Python", settings, keys).target)
        assertEquals(AiTarget.MAIN, AiRouter.decide("Écris une fonction Python", settings.copy(autoRouteToClaude = false), keys).target)
        assertEquals(AiTarget.CLAUDE, AiRouter.decide("bonjour", settings, ApiKeys(anthropic = "k")).target)
        val blocked = AiRouter.decide("bonjour", settings, ApiKeys())
        assertNull(blocked.target)
        assertTrue(blocked.problem!!.contains("Paramètres"))
        assertNull(AiRouter.decide("x", settings, ApiKeys(openAi = "sk"), forceClaude = true).target)
    }

    @Test
    fun melious() {
        val s = settings.copy(mainProvider = MainProvider.MELIOUS)
        val k = ApiKeys(melious = "sk-mel-x")
        val d = AiRouter.decide("Quel temps fait-il ?", s, k)
        assertEquals(AiTarget.MAIN, d.target)
        assertEquals("Melious", AiRouter.client(AiTarget.MAIN, s, k).label)
        assertNull(AiRouter.decide("bonjour", s, ApiKeys(openAi = "sk")).target)
    }

    @Test
    fun decoupageCodeEtRecherche() {
        val reply = "Voici :\n```kotlin\nfun main() {}\n```\nFin.\nRECHERCHE: chat orange mignon"
        val segs = MessageParser.parse(MessageParser.withoutSearchLine(reply))
        assertEquals(3, segs.size)
        assertEquals("fun main() {}", (segs[1] as Segment.Code).code)
        assertEquals("kotlin", (segs[1] as Segment.Code).language)
        assertEquals("chat orange mignon", MessageParser.searchQuery(reply))
        assertEquals("Oui voir x et doc.", MessageParser.speakable("**Oui** voir `x` et [doc](https://a.b)."))
    }

    @Test
    fun ordreDetecteParLIa() {
        val reply = "ACTION: ouvre YouTube\nJ'ouvre YouTube pour toi."
        assertEquals("ouvre YouTube", MessageParser.action(reply))
        assertEquals("J'ouvre YouTube pour toi.", MessageParser.withoutSearchLine(reply))
        assertNull(MessageParser.action("Il fait beau."))
    }

    private val turns = listOf(ChatTurn(Role.USER, "Que vois-tu ?", ImageData("QUJD")))

    @Test
    fun corpsOpenAiAvecImage() {
        val body = OpenAiClient.buildBody("m", "sys", turns)
        val user = body.getJSONArray("messages").getJSONObject(1)
        val parts = user.getJSONArray("content")
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,QUJD", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))
        val parsed = OpenAiClient.parse(JSONObject("""{"choices":[{"message":{"content":" Salut "}}]}"""))
        assertEquals("Salut", parsed)
    }

    @Test
    fun corpsGeminiAvecImage() {
        val body = GeminiClient.buildBody("sys", turns)
        val parts = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals("QUJD", parts.getJSONObject(1).getJSONObject("inline_data").getString("data"))
        val parsed = GeminiClient.parse(JSONObject("""{"candidates":[{"content":{"parts":[{"text":"A"},{"text":"B"}]}}]}"""))
        assertEquals("AB", parsed)
    }

    @Test
    fun corpsClaudeAvecImage() {
        val body = ClaudeClient.buildBody("claude-x", "sys", turns)
        assertEquals("sys", body.getString("system"))
        val content = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("image", content.getJSONObject(0).getString("type"))
        assertEquals("base64", content.getJSONObject(0).getJSONObject("source").getString("type"))
        val parsed = ClaudeClient.parse(JSONObject("""{"content":[{"type":"text","text":"P1"},{"type":"text","text":"P2"}]}"""))
        assertEquals("P1\nP2", parsed)
    }
}
