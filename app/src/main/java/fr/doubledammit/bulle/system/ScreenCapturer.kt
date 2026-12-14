package fr.doubledammit.bulle.system

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Partage d'écran gardé ouvert (MediaProjection) : Android impose sa fenêtre
 * « Partager votre écran ? » à chaque nouvelle projection (et interdit depuis
 * Android 14 de réutiliser un accord). On garde donc la projection et son
 * écran virtuel actifs tant que la bulle tourne : l'accord n'est demandé
 * qu'une fois, les captures suivantes sont immédiates.
 * La projection s'arrête si l'utilisateur coupe le partage (puce / notification
 * système), si le téléphone se verrouille selon la version d'Android, ou à la
 * fermeture de la bulle : l'accord sera alors redemandé à la capture suivante.
 */
class ScreenCapturer(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var latest: Image? = null
    private var width = 0
    private var height = 0
    private var pending: ((Bitmap?) -> Unit)? = null
    private var requestedAt = 0L
    private var onStopped: (() -> Unit)? = null

    val isActive get() = projection != null

    @SuppressLint("WrongConstant")
    fun start(p: MediaProjection, onStopped: () -> Unit) {
        stop()
        this.onStopped = onStopped
        val metrics = context.resources.displayMetrics
        width = metrics.widthPixels
        height = metrics.heightPixels
        val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (projection === p) {
                    release(stopProjection = false)
                    this@ScreenCapturer.onStopped?.invoke()
                }
            }
        }, handler)
        r.setOnImageAvailableListener({ ir ->
            val img = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val cb = pending
            // Image arrivée après la demande (la bulle a eu le temps de se cacher) : on la livre.
            if (cb != null && SystemClock.uptimeMillis() - requestedAt >= MIN_DELAY_MS) {
                deliver(img, cb)
            } else {
                latest?.close()
                latest = img
            }
        }, handler)
        projection = p
        reader = r
        display = p.createVirtualDisplay(
            "bulle-capture", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )
    }

    /**
     * Capture de l'écran actuel. À appeler une fois la bulle cachée : la prochaine image
     * fraîche est livrée ; si l'écran ne bouge plus, la dernière image reçue l'est au bout de 0,7 s.
     */
    fun capture(onResult: (Bitmap?) -> Unit) {
        if (projection == null) {
            onResult(null)
            return
        }
        pending = onResult
        requestedAt = SystemClock.uptimeMillis()
        handler.postDelayed({
            val cb = pending ?: return@postDelayed
            val img = latest
            latest = null
            if (img != null) deliver(img, cb) else {
                pending = null
                cb(null)
            }
        }, FALLBACK_MS)
    }

    private fun deliver(img: Image, cb: (Bitmap?) -> Unit) {
        pending = null
        val bitmap = try {
            val plane = img.planes[0]
            val rowPadding = plane.rowStride - plane.pixelStride * width
            val full = Bitmap.createBitmap(width + rowPadding / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(plane.buffer)
            Bitmap.createBitmap(full, 0, 0, width, height)
        } catch (e: Exception) {
            null
        } finally {
            img.close()
        }
        cb(bitmap)
    }

    fun stop() = release(stopProjection = true)

    private fun release(stopProjection: Boolean) {
        val p = projection
        projection = null
        pending?.let { cb ->
            pending = null
            cb(null)
        }
        latest?.close()
        latest = null
        display?.release()
        display = null
        reader?.close()
        reader = null
        if (stopProjection) runCatching { p?.stop() }
    }

    private companion object {
        const val MIN_DELAY_MS = 150L
        const val FALLBACK_MS = 700L
    }
}
