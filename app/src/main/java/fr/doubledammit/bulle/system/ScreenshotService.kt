package fr.doubledammit.bulle.system

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi

/**
 * Capture sans aucune fenêtre de confirmation (option) : service d'accessibilité
 * qui sert uniquement à prendre une capture d'écran à la demande (Android 11+,
 * `takeScreenshot`). Il ne lit pas le contenu des fenêtres et ne réagit à aucun
 * événement. L'utilisateur l'active une fois dans Paramètres > Accessibilité
 * (pour une appli installée hors Play Store, Android 13+ demande d'abord
 * « Autoriser les paramètres restreints » dans les infos de l'appli).
 */
class ScreenshotService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    @RequiresApi(30)
    private fun shoot(onResult: (Bitmap?) -> Unit) {
        takeScreenshot(
            Display.DEFAULT_DISPLAY, mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val bitmap = runCatching {
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    }.getOrNull()
                    buffer.close()
                    onResult(bitmap)
                }

                override fun onFailure(errorCode: Int) = onResult(null)
            },
        )
    }

    companion object {
        @Volatile
        private var instance: ScreenshotService? = null

        /** Service activé et connecté (et Android assez récent). */
        val isAvailable get() = Build.VERSION.SDK_INT >= 30 && instance != null

        /** Capture immédiate ; null si le service n'est pas actif ou si Android refuse. */
        fun capture(onResult: (Bitmap?) -> Unit) {
            val s = instance
            if (s == null || Build.VERSION.SDK_INT < 30) onResult(null) else s.shoot(onResult)
        }
    }
}
