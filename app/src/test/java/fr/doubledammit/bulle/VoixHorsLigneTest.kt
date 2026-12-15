package fr.doubledammit.bulle

import fr.doubledammit.bulle.audio.FrenchSpeech
import fr.doubledammit.bulle.audio.Speaker
import fr.doubledammit.bulle.core.ApiKeys
import fr.doubledammit.bulle.core.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoixHorsLigneTest {
    @Test
    fun nombresEnToutesLettres() {
        val attendu = mapOf(
            0L to "zéro", 1L to "un", 16L to "seize", 17L to "dix-sept", 21L to "vingt-et-un", 70L to "soixante-dix",
            71L to "soixante-et-onze", 77L to "soixante-dix-sept", 80L to "quatre-vingts", 81L to "quatre-vingt-un",
            91L to "quatre-vingt-onze", 99L to "quatre-vingt-dix-neuf", 100L to "cent", 101L to "cent un",
            200L to "deux cents", 201L to "deux cent un", 1000L to "mille", 1999L to "mille neuf cent quatre-vingt-dix-neuf",
            2026L to "deux mille vingt-six", 80_000L to "quatre-vingt mille", 200_000L to "deux cent mille",
            1_000_000L to "un million", 2_500_000L to "deux millions cinq cent mille", -3L to "moins trois",
        )
        for ((n, mots) in attendu) assertEquals("$n", mots, FrenchSpeech.number(n))
        assertEquals("premier", FrenchSpeech.ordinal(1))
        assertEquals("deuxième", FrenchSpeech.ordinal(2))
        assertEquals("cinquième", FrenchSpeech.ordinal(5))
        assertEquals("neuvième", FrenchSpeech.ordinal(9))
        assertEquals("onzième", FrenchSpeech.ordinal(11))
        assertEquals("vingt-et-unième", FrenchSpeech.ordinal(21))
        assertEquals("millième", FrenchSpeech.ordinal(1000))
    }

    @Test
    fun texteLuParLaVoixHorsLigne() {
        val cas = mapOf(
            "Il est 14h30 et il fait 12°C." to "Il est quatorze heures trente et il fait douze degrés.",
            "Batterie à 85 %." to "Batterie à quatre-vingt-cinq pour cent.",
            "Ça coûte 2,50 €." to "Ça coûte deux euros cinquante.",
            "Le 1er janvier 2027." to "Le premier janvier deux mille vingt-sept.",
            "Rendez-vous à 1h, ou 21h." to "Rendez-vous à une heure, ou vingt-et-une heures.",
            "Il fait -3°C ce matin." to "Il fait moins trois degrés ce matin.",
            "Version 1.0.31 installée." to "Version un point zéro point trente-et-un installée.",
            "1 500 habitants." to "mille cinq cents habitants.",
            "Appelle le 06 12 34 56 78." to "Appelle le zéro six douze trente-quatre cinquante-six soixante-dix-huit.",
            "Voir https://exemple.fr/page pour plus." to "Voir le lien pour plus.",
            "Encore 21 minutes." to "Encore vingt-et-une minutes.",
            "Au 2e étage." to "Au deuxième étage.",
            "3,5 km à pied." to "trois virgule cinq kilomètres à pied.",
            "Le 15/12/2026 à 7h." to "Le quinze décembre deux mille vingt-six à sept heures.",
            "M. Dupont et Mme Durand, etc." to "monsieur Dupont et madame Durand, et cetera.",
            "J'ai 1 alarme et 1 minute." to "J'ai une alarme et une minute.",
            "Vitesse 90 km/h." to "Vitesse quatre-vingt-dix kilomètres heure.",
            "C'est 1/2 litre." to "C'est un demi litre.",
            "Taux de 4,5 % en 2025." to "Taux de quatre virgule cinq pour cent en deux mille vingt-cinq.",
            "La 3ème fois." to "La troisième fois.",
            "Coût : 10 €." to "Coût: dix euros.",
        )
        for ((avant, apres) in cas) assertEquals(avant, apres, FrenchSpeech.normalize(avant))
        assertEquals("Bonjour!", FrenchSpeech.normalize("Bonjour 😀 !"))
    }

    @Test
    fun voixHorsLigneParDefaut() {
        val s = AppSettings()
        val dir = File("modele")
        assertEquals("hors ligne par défaut", Speaker.Engine.LOCAL, s.voiceEngine.let { Speaker.chooseNatural(s, ApiKeys(mistral = "m"), dir)?.engine })
        val local = Speaker.chooseNatural(s.copy(localVoice = 7, localVoiceSpeed = 110), ApiKeys(), dir)!!
        assertEquals("7", local.voice)
        assertEquals(1.1f, local.speed, 1e-6f)
        assertEquals(dir, local.modelDir)
        // Modèle pas encore installé : la voix en ligne prend le relais, sinon la voix Android.
        assertEquals(Speaker.Engine.MISTRAL, Speaker.chooseNatural(s, ApiKeys(mistral = "m"), null)?.engine)
        assertNull(Speaker.chooseNatural(s, ApiKeys(), null))
        // Choix explicite d'une voix en ligne, avec repli hors ligne sans clé.
        assertEquals(Speaker.Engine.GEMINI, Speaker.chooseNatural(s.copy(voiceEngine = "GEMINI"), ApiKeys(gemini = "g"), dir)?.engine)
        assertEquals(Speaker.Engine.LOCAL, Speaker.chooseNatural(s.copy(voiceEngine = "MISTRAL"), ApiKeys(), dir)?.engine)
        assertNull(Speaker.chooseNatural(s.copy(naturalVoice = false), ApiKeys(), dir))
    }

    @Test
    fun morceauxDeLaVoixHorsLigne() {
        assertEquals(listOf("Coucou !", "Il fait beau.", "On sort ?"), Speaker.localChunks("Coucou ! Il fait beau. On sort ?"))
        val longue = (1..40).joinToString(", ") { "élément numéro $it" } + "."
        val morceaux = Speaker.localChunks(longue)
        assertTrue(morceaux.size > 1)
        assertTrue(morceaux.all { it.length <= Speaker.LOCAL_CHUNK })
        assertEquals(longue, morceaux.joinToString(" "))
    }
}
