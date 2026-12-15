package fr.doubledammit.bulle

import fr.doubledammit.bulle.command.ActionParser
import fr.doubledammit.bulle.command.FrenchNumbers
import fr.doubledammit.bulle.command.PhoneAction
import fr.doubledammit.bulle.command.PhoneAction.Alarm
import fr.doubledammit.bulle.command.PhoneAction.CalendarEvent
import fr.doubledammit.bulle.command.PhoneAction.Call
import fr.doubledammit.bulle.command.PhoneAction.Media
import fr.doubledammit.bulle.command.PhoneAction.MediaKey
import fr.doubledammit.bulle.command.PhoneAction.Message
import fr.doubledammit.bulle.command.PhoneAction.NeedMore
import fr.doubledammit.bulle.command.PhoneAction.Panel
import fr.doubledammit.bulle.command.PhoneAction.Timer
import fr.doubledammit.bulle.command.PhoneAction.Weather
import fr.doubledammit.bulle.command.TimeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ActionsTelephoneTest {
    /** Lundi 14 décembre 2026. */
    private val today = LocalDate.of(2026, 12, 14)

    private fun parse(s: String) = ActionParser.parse(s, today)

    @Test
    fun nombresDits() {
        fun n(s: String) = FrenchNumbers.parseAt(s.split(' '), 0)?.first
        assertEquals(21, n("vingt et un"))
        assertEquals(71, n("soixante et onze"))
        assertEquals(77, n("soixante dix sept"))
        assertEquals(80, n("quatre vingt"))
        assertEquals(99, n("quatre vingt dix neuf"))
        assertEquals(18, n("dix huit"))
        assertEquals(250, n("deux cent cinquante"))
        assertEquals(1999, n("mille neuf cent quatre vingt dix neuf"))
        assertEquals(2026, n("deux mille vingt six"))
        assertEquals(2, n("deux trois"))
        assertEquals("dans 10 minutes et 30 secondes", FrenchNumbers.digitize("dans dix minutes et trente secondes"))
        assertEquals("0612345678", FrenchNumbers.phoneDigits("zero six douze trente quatre cinquante six soixante dix huit"))
        assertEquals("0612345678", FrenchNumbers.phoneDigits("06 12 34 56 78"))
        assertEquals("112", FrenchNumbers.phoneDigits("cent douze"))
        assertNull(FrenchNumbers.phoneDigits("maman"))
    }

    @Test
    fun dureesEtHeures() {
        assertEquals(600, TimeParser.duration("dix minutes"))
        assertEquals(5400, TimeParser.duration("une heure et demie"))
        assertEquals(5400, TimeParser.duration("1h30"))
        assertEquals(900, TimeParser.duration("un quart d heure"))
        assertEquals(1800, TimeParser.duration("une demi heure"))
        assertEquals(90, TimeParser.duration("une minute et demie"))
        assertEquals(45, TimeParser.duration("45 secondes"))
        assertEquals(7200 + 600, TimeParser.duration("2 heures 10"))
        assertNull(TimeParser.duration("appelle maman"))
        assertEquals(TimeParser.Clock(7, 30), TimeParser.clock("a sept heures et demie"))
        assertEquals(TimeParser.Clock(7, 30), TimeParser.clock("a cette heure et demie"))
        assertEquals(TimeParser.Clock(18, 0), TimeParser.clock("a 18h"))
        assertEquals(TimeParser.Clock(6, 45), TimeParser.clock("sept heures moins le quart"))
        assertEquals(TimeParser.Clock(7, 50), TimeParser.clock("huit heures moins dix"))
        assertEquals(TimeParser.Clock(12, 30), TimeParser.clock("midi et demie"))
        assertEquals(TimeParser.Clock(0, 0), TimeParser.clock("minuit"))
        assertEquals(TimeParser.Clock(20, 0), TimeParser.clock("a huit heures du soir"))
        assertEquals(TimeParser.Clock(14, 15), TimeParser.clock("14 h 15"))
        assertEquals(TimeParser.Clock(7, 0), TimeParser.clock("reveille moi a 7"))
        assertEquals(today.plusDays(1), TimeParser.day("demain matin", today))
        assertEquals(today.plusDays(2), TimeParser.day("apres demain", today))
        assertEquals(LocalDate.of(2026, 12, 18), TimeParser.day("vendredi", today))
        assertEquals(LocalDate.of(2026, 12, 20), TimeParser.day("le 20 decembre", today))
        assertEquals(LocalDate.of(2027, 1, 3), TimeParser.day("le trois janvier", today))
        assertEquals(LocalDate.of(2026, 12, 25), TimeParser.day("le 25", today))
        assertNull(TimeParser.day("appelle maman", today))
    }

    @Test
    fun reveilMinuteurRappel() {
        assertEquals(Alarm(7, 30, null), parse("Réveille-moi à 7h30"))
        assertEquals(Alarm(7, 30, null, tomorrow = true), parse("réveil moi demain à cette heure et demie"))
        assertEquals(Alarm(6, 0, null), parse("Mets une alarme à 6 heures"))
        assertEquals(Alarm(7, 0, null, listOf(2, 3, 4, 5, 6)), parse("mets une alarme à 7h en semaine"))
        assertEquals(Alarm(8, 15, null, (1..7).toList()), parse("alarme tous les jours à 8h15"))
        assertTrue(parse("mets une alarme") is NeedMore)
        assertEquals(PhoneAction.DismissAlarm, parse("annule l'alarme"))
        assertEquals(PhoneAction.ShowAlarms, parse("montre-moi mes alarmes"))
        assertEquals(Timer(600, null), parse("Mets un minuteur de 10 minutes"))
        assertEquals(Timer(600, null), parse("mais un minuteur de dix minutes"))
        assertEquals(Timer(300, null), parse("minuteur 5 minutes"))
        assertEquals(Timer(30, null), parse("lance un compte à rebours de trente secondes"))
        assertEquals(Timer(1200, null), parse("préviens-moi dans 20 minutes"))
        assertEquals(Timer(1200, null), parse("réveille-moi dans vingt minutes"))
        assertEquals(Timer(600, "les pâtes"), parse("minuteur pour les pâtes de 10 minutes"))
        assertTrue(parse("mets un minuteur") is NeedMore)
        assertEquals(PhoneAction.DismissTimer, parse("arrête le minuteur"))
        assertEquals(Timer(1200, "sortir le linge"), parse("Rappelle-moi de sortir le linge dans 20 minutes"))
        assertEquals(Alarm(18, 0, "appeler maman"), parse("rappel moi d'appeler maman à dix huit heures"))
        assertEquals(Alarm(9, 0, "prendre le pain", tomorrow = true), parse("rappelle-moi demain à 9h de prendre le pain"))
        assertEquals(Alarm(15, 0, "aller à la poste"), parse("Rappelle-moi d'aller à la poste à 15h"))
        val sansHeure = parse("rappelle-moi d'acheter des piles")
        assertTrue(sansHeure is NeedMore && sansHeure.prefix.contains("acheter des piles"))
        assertTrue(parse(((sansHeure as NeedMore).prefix) + "dans une heure") is Timer)
    }

    @Test
    fun appelsEtMessages() {
        assertEquals(Call("maman", null), parse("Appelle maman"))
        assertEquals(Call("maman", null), parse("appel maman"))
        assertEquals(Call("Jean-Pierre", null), parse("Bulle, appelle Jean-Pierre s'il te plaît"))
        assertEquals(Call(null, "0612345678"), parse("appelle le 06 12 34 56 78"))
        assertEquals(Call(null, "0612345678"), parse("appel le zéro six douze trente quatre cinquante six soixante dix huit"))
        assertEquals(Call(null, "15"), parse("fais le 15"))
        assertEquals(Call("Léa", null, whatsapp = true), parse("appelle Léa sur WhatsApp"))
        assertEquals(Call("maman", null), parse("rappelle maman"))
        assertNull(parse("appelle-moi Bubu"))
        assertEquals(Message("Paul", null, "Je suis en retard"), parse("Envoie un message à Paul pour lui dire que je suis en retard"))
        assertEquals(Message("maman", null, "J'arrive dans 10 minutes"), parse("écris à maman que j'arrive dans 10 minutes"))
        assertEquals(Message("Léa", null, "Coucou", whatsapp = true), parse("envoie un message WhatsApp à Léa disant coucou"))
        assertTrue(parse("envoie un SMS à Léa") is NeedMore)
        val suite = (parse("envoie un SMS à Léa") as NeedMore).prefix + "je pars maintenant"
        assertEquals(Message("Léa", null, "Je pars maintenant"), parse(suite))
    }

    @Test
    fun itineraireMusiqueRecherches() {
        assertEquals(PhoneAction.Navigate("la gare"), parse("Emmène-moi à la gare"))
        assertEquals(PhoneAction.Navigate("Chambray-lès-Tours"), parse("itinéraire pour Chambray-lès-Tours"))
        assertEquals(PhoneAction.Navigate("la Tour Eiffel"), parse("comment aller à la Tour Eiffel"))
        assertEquals(PhoneAction.PlayMusic(""), parse("mets de la musique"))
        assertEquals(PhoneAction.PlayMusic("Daft Punk"), parse("joue du Daft Punk"))
        assertEquals(PhoneAction.PlayMusic("Stromae", "spotify"), parse("mets du Stromae sur Spotify"))
        assertEquals(PhoneAction.PlayMusic("Bohemian Rhapsody de Queen"), parse("joue Bohemian Rhapsody de Queen"))
        assertEquals(PhoneAction.PlayMusic("chill"), parse("lance la playlist chill"))
        assertNull(parse("joue avec moi"))
        assertEquals(Media(MediaKey.PAUSE), parse("mets en pause"))
        assertEquals(Media(MediaKey.NEXT), parse("chanson suivante"))
        assertEquals(Media(MediaKey.PLAY), parse("reprends la musique"))
        assertEquals(PhoneAction.YouTube("chats qui dansent"), parse("mets la vidéo de chats qui dansent sur YouTube"))
        assertEquals(PhoneAction.YouTube("recette de crêpes"), parse("cherche recette de crêpes sur youtube"))
        assertEquals(PhoneAction.WebSearch("horaires de la piscine"), parse("cherche horaires de la piscine sur internet"))
    }

    @Test
    fun lampeVolumeReglages() {
        assertEquals(PhoneAction.Torch(true), parse("Allume la lampe torche"))
        assertEquals(PhoneAction.Torch(true), parse("peux-tu allumer la lampe ?"))
        assertEquals(PhoneAction.Torch(false), parse("éteins la lampe"))
        assertEquals(PhoneAction.Volume(steps = 2), parse("monte le son"))
        assertEquals(PhoneAction.Volume(steps = -2), parse("parle moins fort"))
        assertEquals(PhoneAction.Volume(percent = 50), parse("mets le volume à cinquante pour cent"))
        assertEquals(PhoneAction.Volume(percent = 100), parse("mets le son à fond"))
        assertEquals(PhoneAction.Volume(mute = true), parse("coupe le son"))
        assertEquals(PhoneAction.Ringer(vibrate = true), parse("mode silencieux"))
        assertEquals(PhoneAction.OpenSettings(Panel.WIFI), parse("active le wifi"))
        assertEquals(PhoneAction.OpenSettings(Panel.BLUETOOTH), parse("ouvre le Bluetooth"))
        assertEquals(PhoneAction.OpenSettings(Panel.ALL), parse("ouvre les paramètres"))
        assertEquals(PhoneAction.OpenSettings(Panel.BULLE), parse("ouvre tes paramètres"))
        assertEquals(PhoneAction.OpenSettings(Panel.AIRPLANE), parse("mets le mode avion"))
        // Les ordres de la bulle elle-même ne sont pas volés.
        assertNull(parse("monte"))
        assertNull(parse("passe en plein écran"))
        assertNull(parse("reste en haut à gauche"))
        assertNull(parse("analyse l'écran"))
        assertNull(parse("ouvre YouTube"))
    }

    @Test
    fun heureDateBatterieMeteo() {
        assertEquals(PhoneAction.TellTime, parse("Quelle heure est-il ?"))
        assertEquals(PhoneAction.TellTime, parse("il est quelle heure"))
        assertNull(parse("à quelle heure ferme la poste ?"))
        assertEquals(PhoneAction.TellDate, parse("on est quel jour ?"))
        assertEquals(PhoneAction.TellBattery, parse("il me reste combien de batterie"))
        assertEquals(Weather(null, 0, false), parse("météo"))
        assertEquals(Weather("paris", 1, false), parse("quel temps fait-il à paris demain"))
        assertEquals(Weather("Lyon", 0, false), parse("la météo de Lyon"))
        assertEquals(Weather("Chambray-lès-Tours", 0, true), parse("est-ce qu'il va pleuvoir à Chambray-lès-Tours"))
        assertEquals(Weather("La Rochelle", 0, false), parse("quelle température à La Rochelle"))
        assertEquals(Weather(null, 0, true), parse("est-ce que je prends un parapluie"))
        assertEquals(Weather("Lyon", 0, false), parse("météo de la semaine à Lyon"))
    }

    @Test
    fun notesListeAgendaPhoto() {
        assertEquals(PhoneAction.Note("Je dois appeler le plombier"), parse("note que je dois appeler le plombier"))
        assertEquals(PhoneAction.Note("Ma voiture est au niveau 2"), parse("retiens que ma voiture est au niveau 2"))
        assertEquals(PhoneAction.ReadNotes, parse("lis-moi mes notes"))
        assertEquals(PhoneAction.ClearNotes, parse("efface mes notes"))
        assertEquals(PhoneAction.ListAdd(listOf("du lait")), parse("ajout du lait à la liste course"))
        assertEquals(PhoneAction.ListAdd(listOf("des œufs", "du pain", "des pommes")), parse("ajoute des œufs, du pain et des pommes à la liste de courses"))
        assertEquals(PhoneAction.ListRead, parse("qu'est-ce qu'il y a sur ma liste de courses"))
        assertEquals(PhoneAction.ListRemove("le pain"), parse("enlève le pain de la liste"))
        assertEquals(PhoneAction.ListClear, parse("vide la liste de courses"))
        val rdv = parse("ajoute un rendez-vous chez le dentiste demain à 14h")
        assertEquals(CalendarEvent("Rendez-vous chez le dentiste", today.plusDays(1).atTime(14, 0)), rdv)
        assertEquals(CalendarEvent("Réunion", LocalDate.of(2026, 12, 18).atTime(10, 0)), parse("crée une réunion vendredi à 10 heures"))
        assertEquals(PhoneAction.ShowAgenda, parse("ouvre mon agenda"))
        assertEquals(PhoneAction.Camera(false), parse("prends une photo"))
        assertEquals(PhoneAction.Camera(false), parse("fais un selfie"))
        assertEquals(PhoneAction.Camera(true), parse("filme"))
        assertNull(parse("prends une photo de la galerie et analyse-la"))
    }

    @Test
    fun questionsLaisseesALIA() {
        for (q in listOf(
            "c'est quoi la capitale du Pérou", "explique-moi la relativité", "raconte-moi une blague",
            "quel est le meilleur film de 2025", "comment faire une pâte à crêpes", "je suis fatigué",
        )) {
            assertNull(q, parse(q))
        }
    }
}
