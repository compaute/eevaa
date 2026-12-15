package fr.doubledammit.bulle

import fr.doubledammit.bulle.audio.Archive
import fr.doubledammit.bulle.audio.Heard
import fr.doubledammit.bulle.audio.MistralStt
import fr.doubledammit.bulle.audio.ModelStore
import fr.doubledammit.bulle.audio.OfflineModel
import fr.doubledammit.bulle.audio.Pcm
import fr.doubledammit.bulle.audio.VoiceGate
import fr.doubledammit.bulle.command.WakeWord
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.sin

class EcouteHorsLigneTest {
    private val rnd = java.util.Random(3)

    private fun noise(amplitude: Int) = ShortArray(VoiceGate.FRAME_SAMPLES) { (rnd.nextGaussian() * amplitude).toInt().toShort() }

    private fun voice(amplitude: Int) = ShortArray(VoiceGate.FRAME_SAMPLES) { i ->
        (sin(2 * PI * 220 * i / VoiceGate.SAMPLE_RATE) * amplitude + rnd.nextGaussian() * 30).toInt().toShort()
    }

    @Test
    fun portePourLaVoixSeulement() {
        val gate = VoiceGate()
        repeat(40) { assertTrue(gate.push(noise(40)).feed.isEmpty()) }
        assertFalse(gate.isOpen)
        // Une trame de voix ne suffit pas, deux ouvrent la porte avec les trames d'avant (début du mot).
        assertFalse(gate.push(voice(4000)).started)
        val open = gate.push(voice(4000))
        assertTrue(open.started)
        assertEquals(8, open.feed.size)
        repeat(20) { assertTrue(gate.push(voice(4000)).feed.size == 1) }
        assertTrue(gate.voiceLevel > 0.5)
        // Silence : fermeture après le délai de tolérance (700 ms = 14 trames).
        var ended = false
        var frames = 0
        while (!ended && frames < 40) {
            ended = gate.push(noise(40)).ended
            frames++
        }
        assertTrue(ended)
        assertEquals(14, frames)
        assertFalse(gate.isOpen)
    }

    @Test
    fun bruitDeFondAppris() {
        val gate = VoiceGate()
        // Ventilateur régulier : au bout de quelques secondes il devient le bruit de fond, la porte se ferme…
        repeat(400) { gate.push(noise(600)) }
        assertFalse(gate.isOpen)
        assertTrue(gate.floorDb > -40)
        // … et ne s'ouvre plus pour lui.
        repeat(100) { assertFalse(gate.push(noise(600)).started) }
        // Une voix bien au-dessus du ventilateur ouvre quand même.
        gate.push(voice(9000))
        assertTrue(gate.push(voice(9000)).started)
    }

    @Test
    fun phraseTropLongueCoupee() {
        val gate = VoiceGate(maxSegmentMs = 2_000)
        repeat(10) { gate.push(noise(40)) }
        gate.push(voice(5000))
        assertTrue(gate.push(voice(5000)).started)
        var ended = false
        repeat(60) { if (gate.push(voice(5000)).ended) ended = true }
        assertTrue(ended)
    }

    @Test
    fun sonBrutEtWav() {
        val pcm = Pcm.fromFloats(floatArrayOf(0f, 1f, -1f, 2f, -0.5f))
        assertArrayEquals(shortArrayOf(0, 32767, -32767, 32767, -16383), pcm)
        val wav = Pcm.wav(shortArrayOf(1, -2), 16_000)
        assertEquals(48, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("data", String(wav, 36, 4))
        assertEquals(1, wav[44].toInt())
        assertEquals(-2, (wav[46].toInt() and 0xFF) or (wav[47].toInt() shl 8))
        val joined = Pcm.concat(listOf(shortArrayOf(1, 2), shortArrayOf(3)))
        assertArrayEquals(shortArrayOf(1, 2, 3), joined)
        assertArrayEquals(shortArrayOf(3), Pcm.from(joined, 2.0 / 16_000, 16_000))
        assertEquals(0, Pcm.from(joined, 10.0, 16_000).size)
    }

    @Test
    fun resultatsDeVoskDecodes() {
        val r = Heard.parse("""{"result":[{"conf":0.97,"end":0.81,"start":0.42,"word":"bulle"},{"conf":1.0,"end":1.2,"start":0.9,"word":"[unk]"}],"text":"bulle [unk]"}""")
        assertEquals("bulle", r.text)
        assertEquals(2, r.words.size)
        assertEquals(0.81, r.words[0].end, 1e-9)
        assertEquals("quel temps", Heard.parse("""{"partial":"quel temps"}""").text)
        assertEquals("", Heard.parse("""{"text":""}""").text)
        assertEquals("", Heard.parse("pas du json").text)
        assertEquals("", Heard.parse(null).text)
    }

    /** Sorties réelles de la grammaire de veille sur les phrases de test (voix de synthèse). */
    @Test
    fun motBulleDansLaGrammaire() {
        val min = WakeWord.minConfidence(1)
        val appels = listOf(
            """{"result":[{"conf":0.776895,"end":0.9,"start":0.5,"word":"bulle"}],"text":"bulle"}""",
            """{"result":[{"conf":1.0,"end":0.6,"start":0.4,"word":"hé"},{"conf":0.97199,"end":1.0,"start":0.6,"word":"bulle"},{"conf":0.97,"end":2.0,"start":1.1,"word":"[unk]"}],"text":"hé bulle [unk]"}""",
            """{"result":[{"conf":1.0,"end":0.6,"start":0.4,"word":"dis"},{"conf":0.971238,"end":1.0,"start":0.6,"word":"bulle"}],"text":"dis bulle [unk]"}""",
            """{"result":[{"conf":0.719583,"end":0.9,"start":0.5,"word":"bulle"}],"text":"bulle"}""",
        )
        for (json in appels) assertNotNull(json, WakeWord.inGrammarResult(Heard.parse(json), min))
        val autres = listOf(
            """{"result":[{"conf":0.921672,"end":0.9,"start":0.5,"word":"boule"},{"conf":0.66,"end":1.2,"start":1.0,"word":"dis"}],"text":"boule dis [unk]"}""",
            """{"result":[{"conf":0.949466,"end":0.5,"start":0.3,"word":"hé"},{"conf":0.395082,"end":0.9,"start":0.6,"word":"bus"}],"text":"hé bus [unk]"}""",
            """{"result":[{"conf":1.0,"end":0.5,"start":0.3,"word":"nul"}],"text":"nul [unk]"}""",
            """{"result":[{"conf":1.0,"end":2.5,"start":0.3,"word":"[unk]"}],"text":"[unk]"}""",
        )
        for (json in autres) assertNull(json, WakeWord.inGrammarResult(Heard.parse(json), min))
        // Un « bulle » peu sûr ne réveille pas en sensibilité basse.
        val doute = Heard.parse("""{"result":[{"conf":0.6,"end":0.9,"start":0.5,"word":"bulle"}],"text":"bulle"}""")
        assertNull(WakeWord.inGrammarResult(doute, WakeWord.minConfidence(0)))
        assertNotNull(WakeWord.inGrammarResult(doute, WakeWord.minConfidence(2)))
        assertTrue(WakeWord.inPartial("hé bulle"))
        assertFalse(WakeWord.inPartial("ébullition"))
    }

    @Test
    fun bulleRetireeEnTete() {
        assertEquals("allume la lampe", WakeWord.stripLeading("et bulle allume la lampe"))
        assertEquals("quel temps fait-il demain", WakeWord.stripLeading("dit bulle quel temps fait-il demain"))
        assertEquals("quelle heure est-il", WakeWord.stripLeading("bulles quelle heure est-il"))
        assertEquals("", WakeWord.stripLeading("bulle"))
        assertEquals("bonjour comment ça va", WakeWord.stripLeading("bonjour comment ça va"))
        assertEquals("j'ai acheté une boule de pain", WakeWord.stripLeading("j'ai acheté une boule de pain"))
    }

    @Test
    fun cheminsDArchiveSurs() {
        assertEquals("am/final.mdl", ModelStore.stripTop("vosk-model-small-fr-0.22/am/final.mdl"))
        assertEquals("", ModelStore.stripTop("vosk-model-small-fr-0.22/"))
        assertEquals("voice.bin", ModelStore.stripTop("./voice.bin").let { ModelStore.stripTop("x/$it") })
        val root = Files.createTempDirectory("modeles").toFile()
        assertNotNull(ModelStore.safeFile(root, "am/final.mdl"))
        assertNull("sortie du dossier refusée", ModelStore.safeFile(root, "../../etc/passwd"))
        assertNull(ModelStore.safeFile(root, ""))
    }

    private val modeleTest = OfflineModel("test", "Test", "https://exemple.invalid/m", "", 1, Archive.ZIP, listOf("am/final.mdl", "conf/model.conf"))

    @Test
    fun extractionZip() {
        val dir = Files.createTempDirectory("zip").toFile()
        val zip = File(dir, "m.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("vosk-model/"))
            z.closeEntry()
            for (name in listOf("vosk-model/am/final.mdl", "vosk-model/conf/model.conf", "vosk-model/../../evil.txt")) {
                z.putNextEntry(ZipEntry(name))
                z.write(name.toByteArray())
                z.closeEntry()
            }
        }
        val target = File(dir, "out")
        var read = 0L
        ModelStore.extract(zip, Archive.ZIP, target) { read = it }
        assertEquals(zip.length(), read)
        assertTrue(File(target, "am/final.mdl").isFile)
        assertFalse(File(dir, "evil.txt").exists())
        assertFalse(ModelStore.isComplete(target, modeleTest))
        ModelStore.seal(target, modeleTest)
        assertTrue(ModelStore.isComplete(target, modeleTest))
    }

    @Test
    fun extractionTarBz2EtArchiveIncomplete() {
        val dir = Files.createTempDirectory("tar").toFile()
        val archive = File(dir, "m.tar.bz2")
        TarArchiveOutputStream(BZip2CompressorOutputStream(archive.outputStream())).use { tar ->
            for (name in listOf("supertonic/tts.json", "supertonic/voice.bin")) {
                val bytes = name.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        val target = File(dir, "out")
        ModelStore.extract(archive, Archive.TAR_BZ2, target) {}
        assertEquals("supertonic/voice.bin", File(target, "voice.bin").readText())
        val modele = modeleTest.copy(required = listOf("tts.json", "voice.bin", "vocoder.int8.onnx"))
        val e = runCatching { ModelStore.seal(target, modele) }.exceptionOrNull()
        assertNotNull("il manque le vocodeur : pas de marqueur", e)
        assertFalse(ModelStore.isComplete(target, modele))
        assertEquals(64, ModelStore.sha256(archive).length)
    }

    @Test
    fun requeteDeTranscription() {
        val body = String(
            MistralStt.multipart("XYZ", linkedMapOf("model" to "voxtral-mini-latest", "language" to "fr"), "q.wav", "audio/wav", byteArrayOf(65, 66)),
            Charsets.ISO_8859_1,
        )
        assertTrue(body.startsWith("--XYZ\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nvoxtral-mini-latest\r\n"))
        assertTrue(body.contains("name=\"language\"\r\n\r\nfr\r\n"))
        assertTrue(body.contains("filename=\"q.wav\"\r\nContent-Type: audio/wav\r\n\r\nAB\r\n"))
        assertTrue(body.endsWith("--XYZ--\r\n"))
    }
}
