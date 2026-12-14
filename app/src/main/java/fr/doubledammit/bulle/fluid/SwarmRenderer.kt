package fr.doubledammit.bulle.fluid

import android.graphics.Canvas
import android.graphics.Paint
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Dessine le tas de pixels liquide et ses variantes (ondulation de bord). */
class SwarmRenderer {
    private val fluidPaint = Paint().apply {
        isAntiAlias = false
        strokeCap = Paint.Cap.SQUARE
        style = Paint.Style.STROKE
    }
    private val freePaint = Paint().apply { isAntiAlias = false }
    private var buffer = FloatArray(0)

    private fun haloColor(swarm: FluidSwarm) = when {
        swarm.heat > 0.75 -> Palette.ALERT
        swarm.heat > 0.35 || swarm.orangeMix > 0.6 -> Palette.ORANGE
        else -> Palette.NEON_GREEN
    }

    // Couleurs pures de la palette : les mélanges se font pixel par pixel.
    private fun color(tone: PixelTone, swarm: FluidSwarm) = when (tone) {
        PixelTone.CORE_DARK -> Palette.METAL_DARK
        PixelTone.CORE -> Palette.VIOLET_DARK
        PixelTone.CORE_LIGHT -> Palette.VIOLET_DEEP
        PixelTone.ENERGY -> Palette.NEON_GREEN
        PixelTone.ACCENT -> Palette.LIME
        PixelTone.HALO -> Palette.withAlpha(haloColor(swarm), 0.22)
        PixelTone.VIOLET -> Palette.VIOLET_DEEP
        PixelTone.ORANGE -> Palette.ORANGE
        PixelTone.ALERT -> Palette.ALERT
    }

    /** Dessine le tas centré en (cx, cy) dans une zone de demi-taille (halfW, halfH). */
    fun drawSwarm(canvas: Canvas, swarm: FluidSwarm, cx: Float, cy: Float, halfW: Float, halfH: Float) {
        val frame = swarm.rasterize(halfW.toDouble(), halfH.toDouble())
        val cell = swarm.cell.toFloat()
        canvas.save()
        canvas.translate(cx, cy)
        // Pixels jointifs : la masse reste fluide, sans quadrillage.
        fluidPaint.strokeWidth = cell + 0.6f
        for (tone in PixelTone.entries) {
            val pts = frame.pointsOf(tone)
            if (pts.isEmpty()) continue
            if (buffer.size < pts.size) buffer = FloatArray(pts.size * 2)
            for (k in pts.indices) buffer[k] = pts[k]
            fluidPaint.color = color(tone, swarm)
            canvas.drawPoints(buffer, 0, pts.size, fluidPaint)
        }
        if (swarm.eyesVisible) drawEyes(canvas, swarm)
        for (p in swarm.pixels) {
            freePaint.color = Palette.withAlpha(color(p.tone, swarm), p.alpha)
            val s = (cell * 0.92f * p.size.toFloat()) / 2
            val x = ((p.x / swarm.cell).roundToInt() * swarm.cell).toFloat()
            val y = ((p.y / swarm.cell).roundToInt() * swarm.cell).toFloat()
            canvas.drawRect(x - s, y - s, x + s, y + s, freePaint)
        }
        canvas.restore()
    }

    /**
     * Deux petits yeux en pixels au milieu du tas : 3×4 pixels chacun, pupille
     * qui suit le regard, clignements, yeux écarquillés à l'écoute.
     */
    private fun drawEyes(canvas: Canvas, swarm: FluidSwarm) {
        val c = swarm.cell
        fun snap(v: Double) = (Math.round(v / c) * c).toFloat()
        val cx = swarm.eyeCenterX
        val cy = swarm.eyeCenterY - c * 0.5
        val rows = if (swarm.eyeOpen < 0.25) 1 else max(2, (4 * swarm.eyeOpen + swarm.eyeWide).roundToInt())
        val cols = 3
        val sclera = Palette.TEXT
        val pupil = when {
            swarm.heat > 0.95 && swarm.mood != BubbleMode.THINKING -> Palette.ALERT
            swarm.mood == BubbleMode.THINKING -> Palette.NEON_GREEN
            else -> Palette.METAL_DARK
        }
        val s = c.toFloat() + 0.6f
        for (side in listOf(-1, 1)) {
            val ex = cx + side * c * 2.5
            val left = ex - c * (cols - 1) / 2.0
            val top = cy - c * (rows - 1) / 2.0
            freePaint.color = sclera
            for (r in 0 until rows) for (k in 0 until cols) {
                val x = snap(left + k * c)
                val y = snap(top + r * c)
                canvas.drawRect(x - s / 2, y - s / 2, x + s / 2, y + s / 2, freePaint)
            }
            if (rows >= 2) {
                // Pupille 1×2 qui se déplace dans l'œil selon le regard.
                val pc = ((swarm.lookX + 1) / 2 * (cols - 1)).roundToInt().coerceIn(0, cols - 1)
                val pr = ((swarm.lookY + 1) / 2 * (rows - 2)).roundToInt().coerceIn(0, rows - 2)
                freePaint.color = pupil
                for (r in pr..pr + 1) {
                    val x = snap(left + pc * c)
                    val y = snap(top + r * c)
                    canvas.drawRect(x - s / 2, y - s / 2, x + s / 2, y + s / 2, freePaint)
                }
            }
        }
    }

    /** Tas aplati contre un bord latéral : fine ondulation de pixels verts qui pulse. */
    fun drawDockRipple(canvas: Canvas, width: Float, height: Float, left: Boolean, time: Double, cell: Float, alert: Boolean) {
        val t = time * 2 * PI / 1.8
        val pulse = 0.55 + 0.45 * sin(t)
        val color = if (alert) Palette.ALERT else Palette.NEON_GREEN
        val rows = (height / cell).toInt()
        for (r in 0 until rows) {
            val y = r * cell
            // Profil de goutte aplatie : épaisse au milieu, effilée aux extrémités.
            val u = r.toDouble() / max(1, rows - 1) * 2 - 1
            val thickness = sqrt(max(0.0, 1 - u * u))
            val wave = sin(r * 0.55 - t * 2) * 1.2 + sin(r * 0.21 + t) * 0.8
            val cols = (thickness * (2.2 + wave * 0.6)).coerceIn(0.0, 4.0).roundToInt()
            for (k in 0..cols) {
                val x = if (left) k * cell else width - (k + 1) * cell
                val inner = k == 0
                freePaint.color = if (inner) Palette.withAlpha(Palette.VIOLET_DARK, 0.9)
                else Palette.withAlpha(color, (pulse * (1 - k / (cols + 1.5))).coerceIn(0.15, 1.0))
                canvas.drawRect(x, y, x + cell * 0.95f, y + cell * 0.95f, freePaint)
            }
            if ((r * 7 + (time * 11).toInt()) % 9 == 0) {
                val x = if (left) (cols + 2) * cell else width - (cols + 3) * cell
                freePaint.color = Palette.withAlpha(color, 0.25 * pulse)
                canvas.drawRect(x, y, x + cell * 0.95f, y + cell * 0.95f, freePaint)
            }
        }
    }
}
