package fr.doubledammit.bulle.system

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper

/**
 * Capture d'écran unique via MediaProjection : l'utilisateur donne son accord
 * à chaque capture (exigence d'Android 14+), une seule image est lue puis la
 * projection est arrêtée.
 */
class ScreenCapturer(private val context: Context) {
    @SuppressLint("WrongConstant")
    fun captureOnce(projection: MediaProjection, onResult: (Bitmap?) -> Unit) {
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val handler = Handler(Looper.getMainLooper())
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        var display: VirtualDisplay? = null
        var done = false

        fun finish(bitmap: Bitmap?) {
            if (done) return
            done = true
            display?.release()
            reader.close()
            projection.stop()
            onResult(bitmap)
        }

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = finish(null)
        }, handler)

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            val bitmap = try {
                val plane = image.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * w
                val full = Bitmap.createBitmap(w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                Bitmap.createBitmap(full, 0, 0, w, h)
            } finally {
                image.close()
            }
            finish(bitmap)
        }, handler)

        display = projection.createVirtualDisplay(
            "bulle-capture", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler,
        )
        // Sécurité : abandon si aucune image n'arrive.
        handler.postDelayed({ finish(null) }, 4000)
    }
}
