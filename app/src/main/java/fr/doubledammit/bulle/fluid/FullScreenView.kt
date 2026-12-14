package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Visuals
import kotlin.math.floor
import kotlin.math.sin

/**
 * Calque plein écran (fenêtre non tactile) : cadre de pixels, flux de réflexion, ambiance selon le
 * ton, mise en avant du code, rétractions et onde d'alerte (voir [FullScreenFx]).
 */
class FullScreenView(context: Context) : View(context), Choreographer.FrameCallback {
    val fx = FullScreenFx()
    private val paint = Paint().apply { isAntiAlias = false }
    private val cell = 6 * resources.displayMetrics.density
    private var running = false
    private var lastNanos = 0L
    private var opened = false
    private var openFrom: Pair<Float, Float>? = null

    /** État de la bulle (mode, voix, ton), recopié à chaque image par le contrôleur. */
    var visuals = Visuals(BubbleMode.IDLE)

    /** Réponse affichée (lecture calme) et zone d'un bloc de code à mettre en avant (px de cette vue). */
    var replyShown = false
    var highlight: RectF? = null

    private var onClosed: (() -> Unit)? = null

    /** Ouverture en essaim depuis la bulle (px de cette vue). */
    fun openFrom(x: Float, y: Float) {
        openFrom = x to y
        if (width > 0) startOpen()
    }

    /** Rétraction vers un point puis `done` (fenêtre retirée). */
    fun closeTo(x: Float, y: Float, done: () -> Unit) {
        onClosed = done
        fx.close(x.toDouble(), y.toDouble())
    }

    private fun startOpen() {
        val (x, y) = openFrom ?: return
        fx.open(x.toDouble(), y.toDouble(), width.toDouble(), height.toDouble())
        opened = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!opened && w > 0) startOpen()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastNanos == 0L) 0.0 else ((frameTimeNanos - lastNanos) / 1e9).coerceIn(0.0, 0.05)
        lastNanos = frameTimeNanos
        if (opened) {
            fx.step(dt, visuals.mode, visuals.audioLevel, visuals.expression, replyShown)
            if (visuals.heat >= 0.99 && fx.alert <= 0 && fx.phase == FullScreenFx.Phase.ACTIVE) fx.alarm()
        }
        invalidate()
        if (fx.phase == FullScreenFx.Phase.DONE && fx.flash <= 0 && onClosed != null) {
            val cb = onClosed
            onClosed = null
            cb?.invoke()
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        if (!opened) return
        val t = fx.time
        drawFrame(canvas, t)
        if (fx.flowing) drawFlow(canvas)
        highlight?.let { if (fx.phase == FullScreenFx.Phase.ACTIVE) drawHighlight(canvas, it, t) }
        for (g in fx.grains) {
            paint.color = Palette.withAlpha(if (g.orange) Palette.ORANGE else Palette.NEON_GREEN, 0.85)
            val x = snap(g.x)
            val y = snap(g.y)
            canvas.drawRect(x, y, x + cell * 0.9f, y + cell * 0.9f, paint)
        }
        if (fx.flash > 0) drawFlash(canvas)
    }

    /** Cadre de pixels sur les quatre bords, teinté et pulsant selon l'état (#40, #43, #48, #49). */
    private fun drawFrame(canvas: Canvas, t: Double) {
        val base = fx.intensity
        if (base < 0.02) return
        val speed = if (fx.reading) 1.2 else 5.0
        val pulse = 0.65 + 0.35 * sin(t * speed)
        val w = width.toFloat()
        val h = height.toFloat()
        val n = ((2 * (w + h)) / cell).toInt()
        for (i in 0 until n) {
            val (x, y) = FullScreenFx.perimeter(w.toDouble() - cell, h.toDouble() - cell, i.toDouble() / n)
            paint.color = Palette.withAlpha(tintColor(i, t), base * pulse)
            canvas.drawRect(snap(x), snap(y), snap(x) + cell * 0.9f, snap(y) + cell * 0.9f, paint)
        }
    }

    private fun tintColor(i: Int, t: Double): Int {
        val beat = (i / 4 + (t * 6).toInt()) % 3 == 0
        return when (fx.tint) {
            FullScreenFx.Tint.GREEN -> Palette.NEON_GREEN
            FullScreenFx.Tint.GREEN_ORANGE -> if (beat) Palette.ORANGE else Palette.NEON_GREEN
            FullScreenFx.Tint.ORANGE_LIME -> if (beat) Palette.LIME else Palette.ORANGE
            FullScreenFx.Tint.VIOLET -> if (beat) Palette.LIME else Palette.VIOLET_DEEP
            FullScreenFx.Tint.RED -> Palette.ALERT
        }
    }

    /** Champ de réflexion : six traits lumineux qui circulent le long des marges (#41). */
    private fun drawFlow(canvas: Canvas) {
        val w = width.toDouble() - cell * 3
        val h = height.toDouble() - cell * 3
        for (d in 0 until 6) {
            for (k in 0 until 10) {
                val u = fx.flow + d / 6.0 + k * 0.002
                val (x, y) = FullScreenFx.perimeter(w, h, u)
                paint.color = Palette.withAlpha(if (d % 2 == 0) Palette.NEON_GREEN else Palette.ORANGE, 0.9 * (1 - k / 10.0))
                canvas.drawRect(snap(x + cell * 1.5), snap(y + cell * 1.5), snap(x + cell * 1.5) + cell * 0.9f, snap(y + cell * 1.5) + cell * 0.9f, paint)
            }
        }
    }

    /** Mise en avant d'un bloc de code / résultat : cadre vert néon qui pulse doucement (#44). */
    private fun drawHighlight(canvas: Canvas, r: RectF, t: Double) {
        paint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.35 + 0.35 * sin(t * 3))
        var x = r.left - cell
        while (x <= r.right + cell) {
            canvas.drawRect(snap(x.toDouble()), snap(r.top - cell * 1.5), snap(x.toDouble()) + cell * 0.9f, snap(r.top - cell * 1.5) + cell * 0.9f, paint)
            canvas.drawRect(snap(x.toDouble()), snap(r.bottom + cell * 0.5), snap(x.toDouble()) + cell * 0.9f, snap(r.bottom + cell * 0.5) + cell * 0.9f, paint)
            x += cell * 2
        }
    }

    /** Dernier reflet vert à l'endroit où le plein écran s'est replié (#46, #47). */
    private fun drawFlash(canvas: Canvas) {
        val a = fx.flash / FullScreenFx.FLASH_S
        paint.color = Palette.withAlpha(Palette.NEON_GREEN, a)
        val r = (3 + (1 - a) * 4).toInt()
        for (dx in -r..r) for (dy in -r..r) {
            if (dx * dx + dy * dy > r * r) continue
            val x = snap(fx.flashX + dx * cell)
            val y = snap(fx.flashY + dy * cell)
            canvas.drawRect(x, y, x + cell * 0.9f, y + cell * 0.9f, paint)
        }
    }

    private fun snap(v: Double) = (floor(v / cell) * cell).toFloat()
    private fun snap(v: Float) = snap(v.toDouble())
}
