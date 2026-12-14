package fr.doubledammit.bulle

import fr.doubledammit.bulle.system.Updater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {
    @Test
    fun numeroDeBuildDansLeTag() {
        assertEquals(12, Updater.buildFromTag("v1.0.12"))
        assertNull(Updater.buildFromTag("sans-numero"))
    }

    @Test
    fun lectureDeLaRelease() {
        val json = JSONObject(
            """{"tag_name":"v1.0.9","assets":[{"name":"notes.txt","browser_download_url":"x"},
               {"name":"app-release.apk","browser_download_url":"https://github.com/a.apk"}]}""",
        )
        val info = Updater.parseLatest(json)!!
        assertEquals(9, info.build)
        assertEquals("https://github.com/a.apk", info.apkUrl)
        assertNull(Updater.parseLatest(JSONObject("""{"tag_name":"v1.0.9","assets":[]}""")))
    }
}
