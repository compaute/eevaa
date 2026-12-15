package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.AppSettings
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.MicroLife
import fr.doubledammit.bulle.improve.SelfImprove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import kotlin.math.abs
import kotlin.random.Random

class MicroVieEtAmeliorationTest {
    private val dt = 1.0 / 60

    @Test
    fun microVieVariee() {
        val life = MicroLife(Random(11))
        val kinds = HashSet<MicroLife.Blink>()
        var asymmetric = false
        var squint = false
        var glance = 0.0
        var minBreath = 0.0
        var maxBreath = 0.0
        var t = 0.0
        while (t < 120.0) {
            life.update(dt, 1.0)
            if (life.openLeft < 0.4 || life.openRight < 0.4) kinds += life.lastBlink
            if (abs(life.openLeft - life.openRight) > 0.5) asymmetric = true
            if (life.squintSide != 0) squint = true
            glance = maxOf(glance, abs(life.glanceX))
            minBreath = minOf(minBreath, life.breath)
            maxBreath = maxOf(maxBreath, life.breath)
            t += dt
        }
        assertTrue("clignements simples et doubles ($kinds)", kinds.containsAll(listOf(MicroLife.Blink.SINGLE, MicroLife.Blink.DOUBLE)))
        assertTrue("clignement décalé (un œil après l'autre)", asymmetric)
        assertTrue("œil plissé curieux", squint)
        assertTrue("coups d'œil sur le côté", glance > 0.5)
        assertTrue("respiration", maxBreath > 0.02 && minBreath < -0.02 && maxBreath < 0.04)
    }

    @Test
    fun jamaisFigeeAuRepos() {
        val s = FluidSwarm(30.0, intro = false, rng = Random(2))
        var t = 0.0
        val looks = HashSet<Int>()
        var shimmer = false
        while (t < 20.0) {
            s.update(dt, Visuals(BubbleMode.IDLE))
            looks += (s.lookX * 4).toInt()
            if (s.droplets.size > 0) shimmer = true
            t += dt
        }
        assertTrue("le regard bouge", looks.size >= 4)
        assertTrue("frémissements autour de la masse", shimmer)
        assertTrue("pas de nuée de gouttelettes au repos", s.droplets.size < 25)
    }

    @Test
    fun commandeAmeliorement() {
        val c = CommandParser.parse("Améliore-toi : ajoute un mode nuit plus doux")
        assertEquals(Command.Improve("ajoute un mode nuit plus doux"), c)
        assertEquals(Command.Improve("retiens mes séries préférées"), CommandParser.parse("Bulle, idée d'amélioration : retiens mes séries préférées"))
        assertEquals(Command.Improve(""), CommandParser.parse("améliore toi"))
        assertFalse(CommandParser.parse("comment améliorer mon CV ?") is Command.Improve)
    }

    @Test
    fun demandeGitHubSansSecret() {
        val d = SelfImprove.draft(
            "Ajoute un mode nuit. Ma clé est AIzaSyA1234567890abcdefghijklmnopqrstuv",
            "1.0.13", "Android 15", "samsung SM-S911B",
        )
        assertTrue(d.title.startsWith("[self-improve] Ajoute un mode nuit"))
        assertFalse(d.body.contains("AIzaSy"))
        assertTrue(d.body.contains("[clé masquée]"))
        assertTrue(d.body.contains("1.0.13") && d.body.contains("security-approved"))
        assertFalse(SelfImprove.redactSecrets("ghp_abcdefghijklmnopqrstuvwxyz0123456789AB").contains("ghp_"))
        assertFalse(SelfImprove.redactSecrets("sk-ant-api03-abcdefghijklmnop").contains("sk-ant"))
        val url = SelfImprove.newIssueUrl(d, "compaute/eevaa")
        assertTrue(url.startsWith("https://github.com/compaute/eevaa/issues/new?labels=self-improve&title="))
        assertTrue(URLDecoder.decode(url, "UTF-8").contains("Ajoute un mode nuit"))
        val body = SelfImprove.requestBody(d)
        assertEquals("self-improve", body.getJSONArray("labels").getString(0))
        val long = SelfImprove.draft("x".repeat(200), "1", "A", "B")
        assertTrue(long.title.length <= "[self-improve] ".length + 68)
    }

    @Test
    fun ecranVerrouilleActiveParDefaut() {
        assertTrue(AppSettings().lockScreenWake)
    }
}
