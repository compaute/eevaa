package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.core.Corner
import fr.doubledammit.bulle.core.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    private fun posture(text: String) = (CommandParser.parse(text) as Command.SetPosture).posture

    @Test
    fun coinsStatiques() {
        assertEquals(Posture.Pinned(Corner.TOP_RIGHT), posture("Reste statique en haut à droite"))
        assertEquals(Posture.Pinned(Corner.BOTTOM_LEFT), posture("mets-toi dans le coin en bas à gauche"))
        assertEquals(Posture.Pinned(Corner.TOP_LEFT), posture("Va en haut à gauche !"))
    }

    @Test
    fun ecraseEnHaut() {
        assertEquals(Posture.SquashedTop, posture("Écrase-toi en haut"))
        assertEquals(Posture.SquashedTop, posture("aplatis-toi en haut de l'écran"))
    }

    @Test
    fun promenadeCacheCentre() {
        assertEquals(Posture.Wander, posture("Promène-toi"))
        assertEquals(Posture.Docked(left = false), posture("cache-toi sur le bord"))
        assertEquals(Posture.Docked(left = true), posture("replie-toi à gauche"))
        assertEquals(Posture.Center, posture("Reviens au centre"))
        assertEquals(Posture.Free, posture("ne bouge plus"))
    }

    @Test
    fun rangeToiEnHautEtEnBas() {
        assertEquals(Posture.Edge(top = true), posture("Range-toi en haut"))
        assertEquals(Posture.Edge(top = false), posture("mets-toi en bas"))
        assertEquals(Posture.Edge(top = true), posture("monte"))
        assertEquals(Posture.Docked(left = false), posture("range-toi"))
    }

    @Test
    fun lancerDesApplis() {
        assertEquals(Command.LaunchApp("youtube"), CommandParser.parse("Lance YouTube"))
        assertEquals(Command.LaunchApp("whatsapp"), CommandParser.parse("ouvre l'appli WhatsApp"))
        assertEquals(Command.LaunchApp("spotify"), CommandParser.parse("tu peux ouvrir Spotify s'il te plaît"))
        assertEquals(Command.LaunchApp("galerie"), CommandParser.parse("ouvre la galerie"))
    }

    @Test
    fun demandesVisuelles() {
        assertTrue(CommandParser.parse("Analyse l'écran") is Command.CaptureScreen)
        assertTrue(CommandParser.parse("fais une capture d'écran et traduis le texte") is Command.CaptureScreen)
        assertTrue(CommandParser.parse("Qu'est-ce que tu vois sur l'écran ?") is Command.CaptureScreen)
        assertTrue(CommandParser.parse("choisis une photo dans la galerie") is Command.PickImage)
        assertTrue(CommandParser.parse("analyse cette image") is Command.PickImage)
    }

    @Test
    fun questionsOrdinaires() {
        // La météo est désormais donnée localement (Open-Meteo), sans passer par l'IA.
        assertEquals(
            Command.Phone(fr.doubledammit.bulle.command.PhoneAction.Weather("Lyon", 1, false)),
            CommandParser.parse("Quel temps fait-il demain à Lyon ?"),
        )
        assertTrue(CommandParser.parse("Écris une fonction Kotlin qui trie une liste") is Command.Ask)
        val long = "Explique-moi en détail comment fonctionne la photosynthèse chez les plantes et pourquoi les feuilles sont vertes en été"
        assertTrue(CommandParser.parse(long) is Command.Ask)
    }
}
