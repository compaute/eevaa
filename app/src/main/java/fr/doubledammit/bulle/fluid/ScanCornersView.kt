package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Zone
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Effet de capture / analyse, tout en liquide :
 *  - coins lumineux aux angles arrondis et balayage vert néon ondulant pendant l'analyse ;
 *  - gouttelettes aspirées depuis les bords vers la masse, étirées en larmes ;
 *  - agglutination sur la zone d'intérêt : les coins viennent l'encadrer et un liseré liquide
 *    ondulant s'y accroche, puis redéploiement vers la masse et disparition (voir [Agglutination]) ;
 *  - onde radar et contour d'alerte lisses.
 */
class ScanCornersView(context: Context) : View(context), Choreographer.FrameCallback {
    private val density = resources.displayMetrics.density

    /** Taille de référence d'une gouttelette (px). */
    private val unit = 5 * density
    private val ink = LiquidPaint()
    private val path = Path()
    private val box = RectF()
    private var lastNanos = 0L
    private var running = false
    private val flow = Agglutination().also { it.cell = (unit * 2.4).toDouble() }
    private var sized = false
    private var onDone: (() -> Unit)? = null
    private var sinkSet = false

    /** Traînée du balayage : dégradé vertical (transparent → vert néon) placé à chaque image. */
    private val trailShader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0x00FFFFFF, 0xFFFFFFFF.toInt()), null, Shader.TileMode.CLAMP)
    private val trailPaint = Paint().apply {
        style = Paint.Style.FILL
        shader = trailShader
        colorFilter = PorterDuffColorFilter(Palette.NEON_GREEN, PorterDuff.Mode.SRC_IN)
    }
    private val trailMatrix = Matrix()
    private val clingX = FloatArray(CLING_POINTS)
    private val clingY = FloatArray(CLING_POINTS)

    /** Position de la masse (px de cette vue) : là où les gouttelettes sont aspirées. */
    fun setSink(x: Float, y: Float) {
        flow.sinkX = x.toDouble()
        flow.sinkY = y.toDouble()
        sinkSet = true
    }

    /** Zone d'intérêt (px de cette vue) ou null (repli autour de la masse) ; `done` à la fin du redéploiement. */
    fun focus(zone: RectF?, done: () -> Unit) {
        onDone = done
        flow.focus(zone?.let { Zone(it.left.toDouble(), it.top.toDouble(), it.right.toDouble(), it.bottom.toDouble()) })
    }

    /** Échec : onde d'alerte rouge (#FF003C) puis `done`. */
    fun fail(done: () -> Unit) {
        onDone = done
        flow.fail()
    }

    /** Fin sans zone : redéploiement vers la masse puis `done`. */
    fun release(done: () -> Unit) {
        onDone = done
        flow.release()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!sized && w > 0 && h > 0) {
            sized = true
            flow.reset(w.toDouble(), h.toDouble())
            // Position de la masse inconnue : le centre de l'écran.
            if (!sinkSet) {
                flow.sinkX = w / 2.0
                flow.sinkY = h / 2.0
            }
        }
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
        if (sized && dt > 0) flow.step(dt)
        invalidate()
        if (flow.phase == Agglutination.Phase.DONE) {
            val cb = onDone
            onDone = null
            cb?.invoke()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        if (!sized) return
        val time = flow.time
        val phase = flow.phase
        val fade = when (phase) {
            Agglutination.Phase.RELEASE -> 0.5
            Agglutination.Phase.DONE -> 0.0
            else -> 1.0
        }
        val failing = phase == Agglutination.Phase.FAIL
        val f = flow.frame

        // Liseré liquide accroché à la zone d'intérêt pendant la lecture (#39).
        flow.target?.let { z -> if (flow.cling > 0.01) drawCling(canvas, z, flow.cling, time) }

        // Coins : déploiement pendant 0,4 s, puis pulsation ; en échec, ils virent au rouge et s'estompent.
        val grow = (time / 0.4).coerceIn(0.0, 1.0)
        val arm = min(unit * 12 * grow.toFloat(), (f.width / 3).toFloat()).coerceAtLeast(unit)
        val pulse = (0.65 + 0.35 * sin(time * 6)) * fade * (1 - flow.failProgress)
        val color = if (failing) Palette.ALERT else Palette.NEON_GREEN
        if (fade > 0) {
            val inset = unit * 0.8f
            corner(canvas, (f.left + inset).toFloat(), (f.top + inset).toFloat(), 1f, 1f, arm, pulse, color)
            corner(canvas, (f.right - inset).toFloat(), (f.top + inset).toFloat(), -1f, 1f, arm, pulse, color)
            corner(canvas, (f.left + inset).toFloat(), (f.bottom - inset).toFloat(), 1f, -1f, arm, pulse, color)
            corner(canvas, (f.right - inset).toFloat(), (f.bottom - inset).toFloat(), -1f, -1f, arm, pulse, color)
        }

        // Onde d'alerte : contour rouge arrondi autour de l'écran, qui s'estompe (#48).
        if (failing) {
            box.set(unit * 0.8f, unit * 0.8f, width - unit * 0.8f, height - unit * 0.8f)
            path.rewind()
            path.addRoundRect(box, unit * 5, unit * 5, Path.Direction.CW)
            ink.glowPath(canvas, path, Palette.ALERT, unit * 0.8f, 0.9 * (1 - flow.failProgress))
        }

        // Onde radar : anneau lumineux qui part de la masse pendant l'analyse (#45).
        flow.radar()?.let { (radius, strength) ->
            if (radius > unit * 2) {
                ink.glowRing(canvas, flow.sinkX.toFloat(), flow.sinkY.toFloat(), radius.toFloat(), Palette.NEON_GREEN, unit * 0.5f, 0.45 * strength)
            }
        }

        // Balayage vertical liquide avec traînée, seulement pendant l'analyse de tout l'écran (#38).
        if (grow >= 1 && phase == Agglutination.Phase.ABSORB) drawSweep(canvas, f, time)

        // Gouttelettes : lueur, cœur coloré, reflet ; étirées en larmes quand elles filent.
        for (g in flow.grains) {
            if (g.alpha <= 0.01) continue
            ink.drop(canvas, g.x.toFloat(), g.y.toFloat(), g.vx, g.vy, unit * 60.0, unit * 0.55f, toneColor(g.tone), g.alpha)
        }
    }

    /** Coin en L aux angles arrondis, goutte citron au coude et gouttelettes au bout des bras. */
    private fun corner(canvas: Canvas, x0: Float, y0: Float, dx: Float, dy: Float, arm: Float, pulse: Double, color: Int) {
        val r = min(arm * 0.35f, unit * 3)
        path.rewind()
        path.moveTo(x0 + dx * arm, y0)
        path.lineTo(x0 + dx * r, y0)
        path.quadTo(x0, y0, x0, y0 + dy * r)
        path.lineTo(x0, y0 + dy * arm)
        ink.glowPath(canvas, path, color, unit * 0.7f, pulse)
        val joint = if (color == Palette.ALERT) Palette.ALERT else Palette.LIME
        ink.fill.color = Palette.withAlpha(joint, pulse)
        canvas.drawCircle(x0 + dx * r * 0.3f, y0 + dy * r * 0.3f, unit * 0.6f, ink.fill)
        ink.fill.color = Palette.withAlpha(color, pulse)
        canvas.drawCircle(x0 + dx * arm, y0, unit * 0.5f, ink.fill)
        canvas.drawCircle(x0, y0 + dy * arm, unit * 0.5f, ink.fill)
    }

    /** Ligne de balayage : surface liquide ondulante et traînée en dégradé au-dessus. */
    private fun drawSweep(canvas: Canvas, f: Zone, time: Double) {
        val p = (time % SWEEP_S) / SWEEP_S
        val y = (f.top + f.height * p).toFloat()
        val trail = unit * 9
        val top = maxOf(f.top.toFloat(), y - trail)
        if (y > top) {
            trailMatrix.setScale(1f, trail)
            trailMatrix.postTranslate(0f, y - trail)
            trailShader.setLocalMatrix(trailMatrix)
            trailPaint.alpha = 70
            canvas.drawRect(f.left.toFloat(), top, f.right.toFloat(), y, trailPaint)
        }
        path.rewind()
        val n = 48
        for (k in 0..n) {
            val x = (f.left + f.width * k / n).toFloat()
            val yy = y + (sin(k * 0.7 + time * 9) * unit * 0.35).toFloat()
            if (k == 0) path.moveTo(x, yy) else path.lineTo(x, yy)
        }
        ink.glowPath(canvas, path, Palette.NEON_GREEN, unit * 0.45f, 0.85)
    }

    /** Liseré liquide ondulant autour de la zone ciblée : les gouttelettes s'y fondent. */
    private fun drawCling(canvas: Canvas, z: Zone, amount: Double, time: Double) {
        val cx = z.centerX
        val cy = z.centerY
        val hw = (z.width / 2).coerceAtLeast(1.0)
        val hh = (z.height / 2).coerceAtLeast(1.0)
        for (k in 0 until CLING_POINTS) {
            val u = k.toDouble() / CLING_POINTS
            val (px, py) = Agglutination.perimeter(z, u)
            // Normale approchée (depuis le centre, ramenée aux proportions de la zone).
            val nx = (px - cx) / hw
            val ny = (py - cy) / hh
            val len = hypot(nx, ny).coerceAtLeast(1e-6)
            val wob = (sin(u * 2 * PI * 9 + time * 3) * 0.6 + sin(u * 2 * PI * 4 - time * 1.7) * 0.4) * unit * 0.6 * amount + unit * 0.9
            clingX[k] = (px + nx / len * wob).toFloat()
            clingY[k] = (py + ny / len * wob).toFloat()
        }
        // Boucle lissée : courbes quadratiques passant par les milieux (angles arrondis).
        val n = CLING_POINTS
        path.rewind()
        path.moveTo((clingX[n - 1] + clingX[0]) / 2, (clingY[n - 1] + clingY[0]) / 2)
        for (k in 0 until n) {
            val j = if (k + 1 < n) k + 1 else 0
            path.quadTo(clingX[k], clingY[k], (clingX[k] + clingX[j]) / 2, (clingY[k] + clingY[j]) / 2)
        }
        path.close()
        ink.glowPath(canvas, path, Palette.NEON_GREEN, unit * 0.5f, 0.8 * amount)
    }

    private fun toneColor(tone: Int) = when (tone) {
        Agglutination.TONE_LIME -> Palette.LIME
        Agglutination.TONE_VIOLET -> Palette.VIOLET_DEEP
        Agglutination.TONE_ORANGE -> Palette.ORANGE
        else -> Palette.NEON_GREEN
    }

    private companion object {
        const val SWEEP_S = 1.6
        const val CLING_POINTS = 96
    }
}
