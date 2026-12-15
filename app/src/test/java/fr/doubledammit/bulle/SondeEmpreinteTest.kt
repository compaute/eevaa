package fr.doubledammit.bulle

import org.junit.Test
import java.net.URL
import java.security.MessageDigest

/** Sonde temporaire (retirée avant fusion) : empreinte SHA-256 du modèle Vosk français, à figer dans l'appli. */
class SondeEmpreinteTest {
    @Test
    fun empreinteModeleVosk() {
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var size = 0L
            URL("https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip").openStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    size += n
                }
            }
            println("SONDE|vosk-model-small-fr-0.22.zip|$size|" + md.digest().joinToString("") { "%02x".format(it) })
        } catch (e: Exception) {
            println("SONDE|erreur ${e.message}")
        }
    }
}
