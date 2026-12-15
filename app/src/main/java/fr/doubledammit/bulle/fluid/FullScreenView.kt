package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Visuals
import kotlin.math.PI
import kotlin.math.sin

/**
 * Calque plein écran (fenêtre non tactile), tout en liquide : film lumineux qui épouse les bords
 * de l'écran et ondule selon l'état et le ton, comètes de réflexion, mise en avant du code,
 * essaim de gouttelettes à l'ouverture et à la rétraction, dernier reflet et onde d'alerte
 * (voir [FullScreenFx]).
 */
class FullScreenView(context: Context) : View(context), Choreographer.FrameCallback {
    val fx = FullScreenFx()

    /** Unité de taille (px). */
    private val unit = 6 * resources.displayMetrics.density
    private val ink = LiquidPaint()
    private val film = Path()
    private val edge = Path()
    private val box = RectF()
    private val innerX = FloatArray(FILM_POINTS)
    private val innerY = FloatArray(FILM_POINTS)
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
        drawFilm(canvas, t)
        if (fx.flowing) drawFlow(canvas)
        highlight?.let { if (fx.phase == FullScreenFx.Phase.ACTIVE) drawHighlight(canvas, it, t) }
        // Essaim de gouttelettes (ouverture, rétraction), étirées vers leur destination.
        for (g in fx.grains) {
            ink.drop(
                canvas, g.x.toFloat(), g.y.toFloat(), (g.tx - g.x) * 6, (g.ty - g.y) * 6, unit * 60.0,
                unit * 0.5f, if (g.orange) Palette.ORANGE else Palette.NEON_GREEN, 0.9,
            )
        }
        if (fx.flash > 0) drawFlash(canvas)
    }

    /**
     * Film liquide le long des quatre bords (#40, #43, #48, #49) : son bord intérieur ondule
     * (plus ample à l'écoute, presque immobile en lecture), teinté selon l'état, avec des gouttes
     * lumineuses de la teinte secondaire qui le parcourent.
     */
    private fun drawFilm(canvas: Canvas, t: Double) {
        val base = fx.intensity
        if (base < 0.02) return
        val speed = if (fx.reading) 1.2 else 5.0
        val pulse = 0.65 + 0.35 * sin(t * speed)
        val w = width.toDouble()
        val h = height.toDouble()
        val (main, second) = tints()
        val calm = if (fx.reading) 0.3 else 1.0
        for (k in 0 until FILM_POINTS) {
            val u = k.toDouble() / FILM_POINTS
            val (px, py) = FullScreenFx.perimeter(w, h, u)
            val thick = unit * (1.1 + 0.9 * base + 0.6 * calm * sin(u * 2 * PI * 14 + t * 2.2) + 0.3 * calm * sin(u * 2 * PI * 5 - t * 1.3))
            val (nx, ny) = inward(u, w, h)
            innerX[k] = (px + nx * thick).toFloat()
            innerY[k] = (py + ny * thick).toFloat()
        }
        // Film : entre le bord de l'écran et la courbe intérieure lissée.
        edge.rewind()
        val n = FILM_POINTS
        edge.moveTo((innerX[n - 1] + innerX[0]) / 2, (innerY[n - 1] + innerY[0]) / 2)
        for (k in 0 until n) {
            val j = if (k + 1 < n) k + 1 else 0
            edge.quadTo(innerX[k], innerY[k], (innerX[k] + innerX[j]) / 2, (innerY[k] + innerY[j]) / 2)
        }
        edge.close()
        film.rewind()
        film.fillType = Path.FillType.EVEN_ODD
        film.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        film.addPath(edge)
        ink.fill.color = Palette.withAlpha(main, 0.35 * base * pulse)
        canvas.drawPath(film, ink.fill)
        ink.glowPath(canvas, edge, main, unit * 0.4f, base * pulse)
        // Gouttes de la teinte secondaire qui glissent le long du film.
        if (second != main) {
            for (k in 0 until 8) {
                val u = (t * 0.05 + k / 8.0) % 1.0
                val i = (u * n).toInt().coerceIn(0, n - 1)
                ink.drop(canvas, innerX[i], innerY[i], 0.0, 0.0, 1.0, unit * 0.7f, second, base * pulse)
            }
        }
    }

    /** Teinte principale et secondaire du film selon l'état et le ton (#43). */
    private fun tints(): Pair<Int, Int> = when (fx.tint) {
        FullScreenFx.Tint.GREEN -> Palette.NEON_GREEN to Palette.NEON_GREEN
        FullScreenFx.Tint.GREEN_ORANGE -> Palette.NEON_GREEN to Palette.ORANGE
        FullScreenFx.Tint.ORANGE_LIME -> Palette.ORANGE to Palette.LIME
        FullScreenFx.Tint.VIOLET -> Palette.VIOLET_DEEP to Palette.LIME
        FullScreenFx.Tint.RED -> Palette.ALERT to Palette.ALERT
    }

    /** Direction vers l'intérieur de l'écran au point u du périmètre (sens horaire depuis le haut-gauche). */
    private fun inward(u: Double, w: Double, h: Double): Pair<Double, Double> {
        val d = (u % 1.0) * 2 * (w + h)
        return when {
            d < w -> 0.0 to 1.0
            d < w + h -> -1.0 to 0.0
            d < 2 * w + h -> 0.0 to -1.0
            else -> 1.0 to 0.0
        }
    }

    /** Champ de réflexion : six comètes liquides qui circulent le long des marges (#41). */
    private fun drawFlow(canvas: Canvas) {
        val m = unit * 2.5
        val w = width.toDouble() - 2 * m
        val h = height.toDouble() - 2 * m
        for (d in 0 until 6) {
            val color = if (d % 2 == 0) Palette.NEON_GREEN else Palette.ORANGE
            for (k in 9 downTo 0) {
                val u = fx.flow + d / 6.0 - k * 0.003
                val (x, y) = FullScreenFx.perimeter(w, h, ((u % 1.0) + 1.0) % 1.0)
                ink.fill.color = Palette.withAlpha(color, 0.9 * (1 - k / 10.0))
                canvas.drawCircle((x + m).toFloat(), (y + m).toFloat(), unit * 0.7f * (1 - k / 12f), ink.fill)
            }
        }
    }

    /** Mise en avant d'un bloc de code / résultat : cadre liquide vert néon qui pulse doucement (#44). */
    private fun drawHighlight(canvas: Canvas, r: RectF, t: Double) {
        box.set(r.left - unit, r.top - unit * 1.2f, r.right + unit, r.bottom + unit * 0.8f)
        edge.rewind()
        edge.addRoundRect(box, unit * 2, unit * 2, Path.Direction.CW)
        ink.glowPath(canvas, edge, Palette.NEON_GREEN, unit * 0.45f, 0.35 + 0.35 * sin(t * 3))
    }

    /** Dernier reflet vert à l'endroit où le plein écran s'est replié : goutte qui s'étale et s'éteint (#46, #47). */
    private fun drawFlash(canvas: Canvas) {
        val a = fx.flash / FullScreenFx.FLASH_S
        val r = unit * (3 + (1 - a) * 4).toFloat()
        val x = fx.flashX.toFloat()
        val y = fx.flashY.toFloat()
        ink.fill.color = Palette.withAlpha(Palette.NEON_GREEN, 0.15 * a)
        canvas.drawCircle(x, y, r * 1.6f, ink.fill)
        ink.fill.color = Palette.withAlpha(Palette.NEON_GREEN, 0.35 * a)
        canvas.drawCircle(x, y, r, ink.fill)
        ink.fill.color = Palette.withAlpha(Palette.LIME, 0.9 * a)
        canvas.drawCircle(x, y, r * 0.35f, ink.fill)
        ink.glowRing(canvas, x, y, r, Palette.NEON_GREEN, unit * 0.3f, 0.6 * a)
    }

    private companion object {
        const val FILM_POINTS = 160
    }
}
