package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.ai.Prompts
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.Capabilities
import fr.doubledammit.bulle.core.Personality
import fr.doubledammit.bulle.core.personaText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BipVoixCapacitesTest {
    @Test
    fun capacitesCompletesDansLePrompt() {
        val p = Prompts.forMain(personaText(Personality.ESPIEGLE, ""), spoken = true)
        for (c in Capabilities.ALL) assertTrue(c.what, p.contains(c.what))
        // Les fonctions phares sont bien listées.
        listOf("écran", "galerie", "applis", "Claude", "verrouillé", "améliore-toi", "promène", "personnalité")
            .forEach { assertTrue(it, p.lowercase().contains(it.lowercase())) }
        assertTrue(p.contains("TOUTES"))
        assertTrue("règles d'action toujours là", p.contains("ACTION:"))
    }

    @Test
    fun reessaisDeLaVoixIA() {
        assertTrue(Speaker.isRetryable(AiException("quota", 429)))
        assertTrue(Speaker.isRetryable(AiException("panne", 503)))
        assertTrue(Speaker.isRetryable(AiException("réseau")))
        assertTrue(Speaker.isRetryable(IOException("timeout")))
        assertFalse(Speaker.isRetryable(AiException("clé refusée", 403)))
        assertFalse(Speaker.isRetryable(AiException("requête", 400)))
    }

    @Test
    fun peuDeRequetesParReponse() {
        val reply = "Oh, bonne question ! " + "Voici une phrase de réponse normale. ".repeat(12)
        assertEquals(2, Speaker.naturalChunks(reply).size)
        assertEquals(1, Speaker.naturalChunks("Coucou !").size)
    }

    @Test
    fun reglagesParDefaut() {
        val s = AppSettings()
        assertTrue("bip coupé par défaut", s.muteMicBeep)
        assertFalse("pas d'ancienne voix par défaut", s.androidVoiceFallback)
    }
}
