package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.CommandParser
import fr.doubledammit.bulle.command.Command
import fr.doubledammit.bulle.command.ContactMatcher
import fr.doubledammit.bulle.command.PhoneAction
import fr.doubledammit.bulle.command.Spoken
import fr.doubledammit.bulle.core.FailureLog
import fr.doubledammit.bulle.core.ShoppingList
import fr.doubledammit.bulle.system.Weather
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ActionsResultatsTest {
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun phrasesDites() {
        assertEquals("10 minutes", Spoken.duration(600))
        assertEquals("1 heure 30", Spoken.duration(5400))
        assertEquals("1 minute 30", Spoken.duration(90))
        assertEquals("45 secondes", Spoken.duration(45))
        assertEquals("7 h 30", Spoken.clock(7, 30))
        assertEquals("7 h 05", Spoken.clock(7, 5))
        assertEquals("midi", Spoken.clock(12, 0))
        assertEquals("le lundi 14 décembre 2026", Spoken.date(today))
        assertEquals("le mardi 1er décembre 2026", Spoken.date(LocalDate.of(2026, 12, 1)))
        assertEquals("demain à 14 h", Spoken.moment(today.plusDays(1).atTime(14, 0), today))
        assertEquals("vendredi 18 décembre", Spoken.relativeDay(LocalDate.of(2026, 12, 18), today))
        assertEquals("du lait, des œufs et du pain", Spoken.list(listOf("du lait", "des œufs", "du pain")))
        assertEquals("en semaine", Spoken.repeat(listOf(2, 3, 4, 5, 6)))
        assertEquals("tous les jours", Spoken.repeat((1..7).toList()))
        assertEquals("33612345678", Spoken.international("06 12 34 56 78"))
        assertEquals("33612345678", Spoken.international("+33 6 12 34 56 78"))
        assertEquals("lait", Spoken.key("du Lait"))
        assertEquals("oeufs", Spoken.key("des oeufs"))
    }

    @Test
    fun contactLePlusProche() {
        val contacts = listOf(
            ContactMatcher.Contact("Maman", "0601"), ContactMatcher.Contact("Papa ❤", "0602"),
            ContactMatcher.Contact("Jean-Pierre Martin", "0603"), ContactMatcher.Contact("Léa Dubois", "0604"),
            ContactMatcher.Contact("Plombier Durand", "0605"),
        )
        assertEquals("0601", ContactMatcher.best("maman", contacts)?.number)
        assertEquals("0602", ContactMatcher.best("papa", contacts)?.number)
        assertEquals("0603", ContactMatcher.best("Jean-Pierre", contacts)?.number)
        assertEquals("0604", ContactMatcher.best("lea", contacts)?.number)
        assertEquals("0605", ContactMatcher.best("le plombier", contacts)?.number)
        assertNull(ContactMatcher.best("Zébulon", contacts))
    }

    @Test
    fun listeDeCourses() {
        val (l1, added) = ShoppingList.add(listOf("du lait"), listOf("lait", "des œufs", "Des oeufs"))
        assertEquals(listOf("du lait", "des œufs"), l1)
        assertEquals(listOf("des œufs"), added)
        val (l2, removed) = ShoppingList.remove(l1, "les œufs")
        assertEquals("des œufs", removed)
        assertEquals(listOf("du lait"), l2)
        assertNull(ShoppingList.remove(l2, "chocolat").second)
    }

    @Test
    fun refusDeLIADetecte() {
        assertTrue(FailureLog.looksLikeRefusal("Désolée, je ne peux pas régler d'alarme sur ton téléphone."))
        assertTrue(FailureLog.looksLikeRefusal("Je n'ai pas accès à tes contacts."))
        assertTrue(FailureLog.looksLikeRefusal("Malheureusement je ne suis pas en mesure de lancer Spotify."))
        assertFalse(FailureLog.looksLikeRefusal("Paris est la capitale de la France."))
        assertFalse(FailureLog.looksLikeRefusal("Je ne sais pas si tu aimeras, mais essaie !"))
        val report = FailureLog.report(listOf(FailureLog.Entry(0L, "allume la télé", "pas compris")))
        assertTrue(report.contains("« allume la télé »"))
    }

    @Test
    fun meteoDite() {
        val place = Weather.parsePlace(JSONObject("""{"results":[{"name":"Tours","latitude":47.39,"longitude":0.68,"country":"France"}]}"""))!!
        assertEquals("Tours", place.name)
        val json = JSONObject(
            """{"current":{"temperature_2m":8.4,"apparent_temperature":5.6,"weather_code":3,"wind_speed_10m":12.0},
            "daily":{"time":["2026-12-14","2026-12-15","2026-12-16"],"weather_code":[3,63,0],
            "temperature_2m_max":[10.2,9.0,7.5],"temperature_2m_min":[3.1,4.4,-1.6],
            "precipitation_probability_max":[20,80,5]}}""",
        )
        assertEquals(
            "À Tours, il fait 8 degrés (ressenti 6), temps couvert. Aujourd'hui entre 3 et 10 degrés, 20 % de risque de pluie.",
            Weather.sentence(place, json, 0, false, today),
        )
        assertEquals("Demain à Tours : pluie, entre 4 et 9 degrés, 80 % de risque de pluie.", Weather.sentence(place, json, 1, false, today))
        assertEquals(
            "Demain à Tours, 80 % de risque de pluie (pluie) : prends un parapluie.",
            Weather.sentence(place, json, 1, true, today),
        )
        assertEquals("Après-demain à Tours : ciel dégagé, entre -2 et 8 degrés, 5 % de risque de pluie.", Weather.sentence(place, json, 2, false, today))
        assertNull(Weather.parsePlace(JSONObject("""{"generationtime_ms":0.5}""")))
    }

    @Test
    fun actionsAvantLaPosture() {
        assertTrue(CommandParser.parse("monte le son") is Command.Phone)
        assertTrue(CommandParser.parse("Réveille-moi à 7 h") is Command.Phone)
        assertEquals(Command.Phone(PhoneAction.Torch(true)), CommandParser.parse("allume la lampe"))
        // Les ordres de la bulle restent les siens.
        assertTrue(CommandParser.parse("reste en haut à gauche") is Command.SetPosture)
        assertTrue(CommandParser.parse("monte") is Command.SetPosture)
        assertTrue(CommandParser.parse("Lance YouTube") is Command.LaunchApp)
        assertTrue(CommandParser.parse("calme-toi") is Command.SetLiveliness)
        assertTrue(CommandParser.parse("Écris une fonction Kotlin qui trie une liste") is Command.Ask)
    }
}
