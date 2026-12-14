package fr.doubledammit.bulle

import fr.doubledammit.bulle.system.AppMatcher
import fr.doubledammit.bulle.system.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppMatcherTest {
    private val apps = listOf(
        InstalledApp("YouTube", "com.google.android.youtube"),
        InstalledApp("YouTube Music", "com.google.android.apps.youtube.music"),
        InstalledApp("WhatsApp", "com.whatsapp"),
        InstalledApp("Galerie", "com.sec.android.gallery3d"),
        InstalledApp("Ma Banque", "fr.creditagricole.androidapp"),
    )

    @Test
    fun correspondanceExactePrioritaire() {
        assertEquals("com.google.android.youtube", AppMatcher.best("youtube", apps)?.packageName)
        assertEquals("com.google.android.apps.youtube.music", AppMatcher.best("YouTube Music", apps)?.packageName)
        assertEquals("fr.creditagricole.androidapp", AppMatcher.best("ma banque", apps)?.packageName)
    }

    @Test
    fun fautesDeDictee() {
        assertEquals("com.whatsapp", AppMatcher.best("watsapp", apps)?.packageName)
        assertEquals("com.sec.android.gallery3d", AppMatcher.best("galeri", apps)?.packageName)
    }

    @Test
    fun appliInconnue() {
        assertNull(AppMatcher.best("netflix", apps))
    }
}
