package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Zone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Effet de capture / analyse :
 *  - bordures de pixels aux 4 coins et balayage vert néon pendant l'analyse ;
 *  - pixels liquides aspirés depuis les bords vers le tas ;
 *  - agglutination sur la zone d'intérêt (coins qui l'encadrent), puis
 *    redéploiement vers le tas et disparition (voir [Agglutination]).
 */
class ScanCornersView(context: Context) : View(context), Choreographer.FrameCallback {
    private val paint = Paint().apply { isAntiAlias = false }
    private val density = resources.displayMetrics.density
    private val cell = 5 * density
    private var lastNanos = 0L
    private var running = false
    private val flow = Agglutination().also { it.cell = (cell * 2.4).toDouble() }
    private var sized = false
    private var onDone: (() -> Unit)? = null
    private var sinkSet = false

    /** Position du tas (px de cette vue) : là où les pixels sont aspirés. */
    fun setSink(x: Float, y: Float) {
        flow.sinkX = x.toDouble()
        flow.sinkY = y.toDouble()
        sinkSet = true
    }

    /** Zone d'intérêt (px de cette vue) ou null (repli autour du tas) ; `done` à la fin du redéploiement. */
    fun focus(zone: RectF?, done: () -> Unit) {
        onDone = done
        flow.focus(zone?.let { Zone(it.left.toDouble(), it.top.toDouble(), it.right.toDouble(), it.bottom.toDouble()) })
    }

    /** Échec : onde d'alerte rouge (#FF003C) puis `done`. */
    fun fail(done: () -> Unit) {
        onDone = done
        flow.fail()
    }

    /** Fin sans zone : redéploiement vers le tas puis `done`. */
    fun release(done: () -> Unit) {
        onDone = done
        flow.release()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!sized && w > 0 && h > 0) {
            sized = true
            flow.reset(w.toDouble(), h.toDouble())
            // Position du tas inconnue : le centre de l'écran.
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
        val r = RectF(f.left.toFloat(), f.top.toFloat(), f.right.toFloat(), f.bottom.toFloat())

        // Coins : déploiement pendant 0,4 s, puis pulsation.
        val grow = (time / 0.4).coerceIn(0.0, 1.0)
        val arm = (12 * grow).toInt().coerceAtLeast(1).coerceAtMost(((r.width() / cell) / 3).toInt().coerceAtLeast(2))
        // En échec, les coins virent au rouge et s'estompent avec l'onde.
        val pulse = (0.65 + 0.35 * sin(time * 6)) * fade * (1 - flow.failProgress)
        cornerColor = if (failing) Palette.ALERT else 0
        if (fade > 0) {
            corner(canvas, r.left, r.top, 1f, 1f, arm, pulse)
            corner(canvas, r.right - cell, r.top, -1f, 1f, arm, pulse)
            corner(canvas, r.left, r.bottom - cell, 1f, -1f, arm, pulse)
            corner(canvas, r.right - cell, r.bottom - cell, -1f, -1f, arm, pulse)
        }

        // Onde d'alerte : contour rouge complet qui s'estompe.
        if (failing) drawFailContour(canvas)

        // Onde radar : anneau de pixels qui part du tas pendant l'analyse (lecture / recherche visuelle).
        flow.radar()?.let { (radius, strength) -> drawRadar(canvas, radius, strength) }

        // Balayage vertical avec traînée, seulement pendant l'analyse de tout l'écran.
        if (grow >= 1 && phase == Agglutination.Phase.ABSORB) {
            val period = 1.6
            val p = (time % period) / period
            val y = r.top + (r.height() - cell) * p.toFloat()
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

        // Pixels liquides, alignés sur la grille, étirés dans le sens de leur vitesse.
        for (g in flow.grains) {
            if (g.alpha <= 0.01) continue
            paint.color = Palette.withAlpha(toneColor(g.tone), g.alpha)
            val gx = snap(g.x)
            val gy = snap(g.y)
            canvas.drawRect(gx, gy, gx + cell * 0.9f, gy + cell * 0.9f, paint)
            val speed = hypot(g.vx, g.vy)
            if (speed > cell * 25) {
                // Traînée : un pixel en arrière, plus pâle (étirement liquide).
                paint.color = Palette.withAlpha(toneColor(g.tone), g.alpha * 0.45)
                val bx = snap(g.x - g.vx / speed * cell * 1.2)
                val by = snap(g.y - g.vy / speed * cell * 1.2)
                if (abs(bx - gx) + abs(by - gy) > 0.5f) canvas.drawRect(bx, by, bx + cell * 0.9f, by + cell * 0.9f, paint)
            }
        }
    }

    private fun snap(v: Double) = (floor(v / cell) * cell).toFloat()

    private fun toneColor(tone: Int) = when (tone) {
        Agglutination.TONE_LIME -> Palette.LIME
        Agglutination.TONE_VIOLET -> Palette.VIOLET_DEEP
        Agglutination.TONE_ORANGE -> Palette.ORANGE
        else -> Palette.NEON_GREEN
    }

    /** Couleur imposée aux coins (0 = vert habituel). */
    private var cornerColor = 0

    private fun drawFailContour(canvas: Canvas) {
        val alpha = 0.9 * (1 - flow.failProgress)
        paint.color = Palette.withAlpha(Palette.ALERT, alpha)
        val w = width.toFloat()
        val h = height.toFloat()
        var x = 0f
        while (x < w) {
            canvas.drawRect(x, 0f, x + cell * 0.9f, cell * 0.9f, paint)
            canvas.drawRect(x, h - cell, x + cell * 0.9f, h - cell * 0.1f, paint)
            x += cell
        }
        var y = 0f
        while (y < h) {
            canvas.drawRect(0f, y, cell * 0.9f, y + cell * 0.9f, paint)
            canvas.drawRect(w - cell, y, w - cell * 0.1f, y + cell * 0.9f, paint)
            y += cell
        }
    }

    private fun drawRadar(canvas: Canvas, radius: Double, strength: Double) {
        if (radius < cell * 2) return
        val steps = (2 * Math.PI * radius / (cell * 1.6)).toInt().coerceIn(12, 400)
        paint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.45 * strength)
        for (i in 0 until steps) {
            val a = i * 2 * Math.PI / steps
            val x = snap(flow.sinkX + kotlin.math.cos(a) * radius)
            val y = snap(flow.sinkY + kotlin.math.sin(a) * radius)
            canvas.drawRect(x, y, x + cell * 0.9f, y + cell * 0.9f, paint)
        }
    }

    private fun corner(canvas: Canvas, x0: Float, y0: Float, dx: Float, dy: Float, arm: Int, pulse: Double) {
        for (k in 0 until arm) {
            val a = 1 - k / (arm + 2.0)
            val base = if (cornerColor != 0) cornerColor else if (k == 0) Palette.LIME else Palette.NEON_GREEN
            paint.color = Palette.withAlpha(base, pulse * a)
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
