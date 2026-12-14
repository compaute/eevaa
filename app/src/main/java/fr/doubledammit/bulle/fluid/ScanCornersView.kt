package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.Palette
import kotlin.math.sin

/**
 * Effet de capture / analyse : bordures de pixels aux 4 coins de l'écran
 * (ou de la zone cible) et balayage vert néon qui parcourt l'écran.
 */
class ScanCornersView(context: Context) : View(context), Choreographer.FrameCallback {
    private val paint = Paint().apply { isAntiAlias = false }
    private val density = resources.displayMetrics.density
    private val cell = 5 * density
    private var startNanos = 0L
    private var time = 0.0
    private var running = false

    /** Zone cible (sinon : tout l'écran). */
    var target: RectF? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        startNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (startNanos == 0L) startNanos = frameTimeNanos
        time = (frameTimeNanos - startNanos) / 1e9
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        val r = target ?: RectF(cell * 2, cell * 2, width - cell * 2, height - cell * 2)
        // Déploiement : les bordures grandissent pendant 0,4 s.
        val grow = (time / 0.4).coerceIn(0.0, 1.0)
        val arm = (12 * grow).toInt().coerceAtLeast(1)
        val pulse = 0.65 + 0.35 * sin(time * 6)
        corner(canvas, r.left, r.top, 1f, 1f, arm, pulse)
        corner(canvas, r.right - cell, r.top, -1f, 1f, arm, pulse)
        corner(canvas, r.left, r.bottom - cell, 1f, -1f, arm, pulse)
        corner(canvas, r.right - cell, r.bottom - cell, -1f, -1f, arm, pulse)

        // Balayage vertical avec traînée qui s'estompe.
        if (grow >= 1) {
            val period = 1.6
            val phase = (time % period) / period
            val y = r.top + (r.height() - cell) * phase.toFloat()
            for (trail in 0 until 6) {
                val ty = y - trail * cell * 1.4f
                if (ty < r.top) break
                paint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.7 * (1 - trail / 6.0))
                var x = r.left
                var col = 0
                while (x < r.right - cell) {
                    if (trail == 0 || (col + trail) % 2 == 0) canvas.drawRect(x, ty, x + cell * 0.9f, ty + cell * 0.9f, paint)
                    x += cell
                    col++
                }
            }
        }
    }

    private fun corner(canvas: Canvas, x0: Float, y0: Float, dx: Float, dy: Float, arm: Int, pulse: Double) {
        for (k in 0 until arm) {
            val a = 1 - k / (arm + 2.0)
            paint.color = Palette.withAlpha(if (k == 0) Palette.LIME else Palette.NEON_GREEN, pulse * a)
            // Branche horizontale et branche verticale, sur deux pixels d'épaisseur.
            for (w in 0..1) {
                val hx = x0 + dx * k * cell
                val hy = y0 + dy * w * cell
                canvas.drawRect(hx, hy, hx + cell * 0.9f, hy + cell * 0.9f, paint)
                val vx = x0 + dx * w * cell
                val vy = y0 + dy * k * cell
                canvas.drawRect(vx, vy, vx + cell * 0.9f, vy + cell * 0.9f, paint)
            }
        }
    }
}
