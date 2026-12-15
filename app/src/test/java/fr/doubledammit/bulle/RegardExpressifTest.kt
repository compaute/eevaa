package fr.doubledammit.bulle

import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.ai.ToneDetector
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.EyeGeometry
import fr.doubledammit.bulle.fluid.EyeLook
import fr.doubledammit.bulle.fluid.EyeStyle
import fr.doubledammit.bulle.fluid.FluidSwarm
import fr.doubledammit.bulle.fluid.LiquidTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class RegardExpressifTest {
    private val dt = 1.0 / 60

    private fun settled(seed: Int = 3) = FluidSwarm(30.0, intro = false, rng = Random(seed)).also { run(it, Visuals(BubbleMode.IDLE), 1.0) }

    private fun run(s: FluidSwarm, v: Visuals, seconds: Double) {
        var t = 0.0
        while (t < seconds) {
            s.update(dt, v)
            t += dt
        }
    }

    @Test
    fun tonAnnonceParLIA() {
        val answer = "TON: taquin\nTu crois vraiment que j'allais oublier ? Hihi."
        assertEquals(Expression.TEASING, MessageParser.tone(answer))
        assertFalse(MessageParser.withoutSearchLine(answer).contains("TON"))
        assertFalse(MessageParser.speakable(answer).contains("TON"))
        assertEquals(Expression.INTENT, MessageParser.tone("ACTION: ouvre YouTube\nTON: appuyé\nJ'ouvre YouTube."))
        assertEquals(Expression.UNSURE, MessageParser.tone("TON: perplexe\nJe ne sais pas."))
        assertNull(MessageParser.tone("Pas de ligne de ton."))
        assertNull(MessageParser.tone("TON: bizarre\nx"))
    }

    @Test
    fun tonDevineSansLigne() {
        assertEquals(Expression.TEASING, ToneDetector.detect("Ah bon, tu crois ça ? ;)"))
        assertEquals(Expression.TEASING, ToneDetector.detect("Pas mal pour un humain."))
        assertEquals(Expression.INTENT, ToneDetector.detect("Écoute-moi bien : c'est important de dormir."))
        // Question directe à Bulle, réponse neutre : elle te regarde en répondant.
        assertEquals(Expression.INTENT, ToneDetector.forReply("Je suis faite de pixels liquides.", "Tu es faite de quoi ?"))
        assertEquals(Expression.NEUTRAL, ToneDetector.forReply("Paris est la capitale.", "Quelle est la capitale de la France ?"))
        assertEquals(Expression.HAPPY, ToneDetector.forReply("TON: enthousiaste\nGénial !", "Tu aimes ça ?"))
    }

    @Test
    fun tonPhraseParPhrase() {
        assertEquals(Expression.INTENT, ToneDetector.forSentence("La réponse est quatre.", Expression.INTENT))
        assertEquals(Expression.TEASING, ToneDetector.forSentence("Hihi, je plaisante.", Expression.INTENT))
        assertEquals(Expression.UNSURE, ToneDetector.forSentence("Mais je ne sais pas tout.", Expression.HAPPY))
        // Une question en fin de phrase garde le ton de fond s'il est marqué.
        assertEquals(Expression.TEASING, ToneDetector.forSentence("Et toi ?", Expression.TEASING))
    }

    @Test
    fun phrasesAnnonceesAuBonMoment() {
        val tl = Speaker.sentenceTimeline("Un. Deux deux. Trois trois trois.", 3000)
        assertEquals(3, tl.size)
        assertEquals(0L, tl[0].first)
        assertTrue(tl[1].first in 1L until tl[2].first)
        assertTrue(tl[2].first < 3000)
    }

    @Test
    fun jeTeRegardeVerrouilleEtVivant() {
        val s = settled()
        var minOpen = 1.0
        var looks = HashSet<Int>()
        var t = 0.0
        while (t < 3.0) {
            s.update(dt, Visuals(BubbleMode.SPEAKING, expression = Expression.INTENT))
            if (t < 0.4) minOpen = minOf(minOpen, s.eyeOpen)
            if (t > 1.0) looks += (s.lookX * 10).toInt()
            t += dt
        }
        assertTrue("regard verrouillé", s.lock > 0.95)
        assertTrue("mise au point à l'entrée (paupières resserrées)", minOpen < 0.75)
        assertTrue("regard vers toi", abs(s.lookX) < 0.4 && abs(s.lookY) < 0.4)
        assertTrue("micro-ajustements, pas figé", looks.size >= 3)
        assertEquals(EyeStyle.WIDE, EyeLook.forState(BubbleMode.SPEAKING, Expression.INTENT, 1.0, alert = false))
        assertTrue("grands yeux quand le regard est verrouillé", listOf(-1, 1).any { EyeLook.styleOf(s, it) == EyeStyle.WIDE })
        // Sortie douce.
        run(s, Visuals(BubbleMode.IDLE), 0.2)
        assertTrue("sortie progressive", s.lock in 0.2..0.8)
        run(s, Visuals(BubbleMode.IDLE), 2.0)
        assertTrue(s.lock < 0.05)
    }

    @Test
    fun miseAuPointPuisYeuxGrandsOuverts() {
        // « Je te regarde » : les paupières se resserrent un instant puis se rouvrent en grand
        // (elles ne restent pas mi-closes jusqu'au clignement suivant).
        val life = fr.doubledammit.bulle.fluid.MicroLife(Random(1))
        life.squeeze()
        var minOpen = 1.0
        repeat(9) {
            life.update(dt, calm = 0.7, lock = 1.0)
            minOpen = minOf(minOpen, life.openLeft)
        }
        assertTrue(minOpen < 0.75)
        repeat(20) { life.update(dt, calm = 0.7, lock = 1.0) }
        assertEquals(1.0, life.openLeft, 1e-9)
        assertEquals(1.0, life.openRight, 1e-9)
    }

    @Test
    fun ecouteRegardeAussi() {
        val s = settled()
        run(s, Visuals(BubbleMode.LISTENING), 1.0)
        assertTrue(s.lock > 0.9)
    }

    @Test
    fun taquineRegardEnBiaisEtSursaut() {
        val s = settled(5)
        var sideEye = false
        var atYou = false
        var orange = false
        var maxSide = 0.0
        var asymmetric = false
        var t = 0.0
        while (t < 8.0) {
            s.update(dt, Visuals(BubbleMode.SPEAKING, expression = Expression.TEASING))
            if (s.teasePhase == 1) sideEye = true else atYou = true
            if (s.teasePhase == 1) maxSide = maxOf(maxSide, abs(s.lookX))
            // Regard en biais : l'œil opposé au biais est plissé, l'autre regarde de côté.
            if (s.teasePhase == 1 && EyeLook.styleOf(s, -s.teaseDir) == EyeStyle.SMIRK && EyeLook.styleOf(s, s.teaseDir) == EyeStyle.SIDE) asymmetric = true
            if (s.droplets.any { it.tone == LiquidTone.ORANGE }) orange = true
            t += dt
        }
        assertTrue("regard en biais", sideEye && maxSide > 0.8)
        assertTrue("retour vers toi", atYou)
        assertTrue("plissement asymétrique", asymmetric)
        assertTrue("petit glissement de gouttelettes orange", orange)
    }

    @Test
    fun yeuxTaquinsVectoriels() {
        // Œil plissé plus fermé que l'œil en biais ; les deux pupilles collées du côté du biais, liseré néon.
        val g = EyeGeometry()
        val smirk = EyeLook.build(EyeStyle.SMIRK, 0.0, 0.0, 0.0, teaseDir = 1, side = -1)
        val side = EyeLook.build(EyeStyle.SIDE, 0.0, 0.0, 0.0, teaseDir = 1, side = 1)
        g.white(smirk)
        val smirkArea = g.area()
        g.white(side)
        assertTrue(smirkArea < g.area() * 0.8)
        assertTrue(smirk.pupilX > 0 && side.pupilX > 0)
        assertTrue(smirk.neonLid && side.neonLid)
        assertTrue("paupière basse relevée (plissement)", smirk.lowerY < smirk.ry * 0.95)
        assertEquals(EyeStyle.SOFT, EyeLook.forState(BubbleMode.SPEAKING, Expression.TEASING, 1.0, alert = false))
    }
}
