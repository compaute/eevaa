package fr.doubledammit.bulle.fluid

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import fr.doubledammit.bulle.core.Palette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Outils de dessin liquide partagés par les calques plein écran : traits lumineux à halo
 * (traits translucides superposés, sans flou matériel) et gouttelettes brillantes étirées
 * dans le sens de leur mouvement.
 */
internal class LiquidPaint {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val oval = RectF()

    /** Trait lumineux : large halo pâle, halo moyen, puis trait net. */
    fun glowPath(canvas: Canvas, path: Path, color: Int, width: Float, alpha: Double) {
        if (alpha <= 0.01) return
        stroke.color = Palette.withAlpha(color, 0.12 * alpha)
        stroke.strokeWidth = width * 4f
        canvas.drawPath(path, stroke)
        stroke.color = Palette.withAlpha(color, 0.28 * alpha)
        stroke.strokeWidth = width * 2f
        canvas.drawPath(path, stroke)
        stroke.color = Palette.withAlpha(color, alpha)
        stroke.strokeWidth = width
        canvas.drawPath(path, stroke)
    }

    /** Cercle lumineux (anneau d'onde) avec son halo. */
    fun glowRing(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, width: Float, alpha: Double) {
        if (alpha <= 0.01) return
        stroke.color = Palette.withAlpha(color, 0.12 * alpha)
        stroke.strokeWidth = width * 4f
        canvas.drawCircle(x, y, radius, stroke)
        stroke.color = Palette.withAlpha(color, alpha)
        stroke.strokeWidth = width
        canvas.drawCircle(x, y, radius, stroke)
    }

    /**
     * Gouttelette brillante de rayon [r] en (x, y) : lueur, cœur coloré, reflet ; étirée en larme
     * vers l'arrière quand elle file à la vitesse (vx, vy) — [fast] est la vitesse d'étirement double.
     */
    fun drop(canvas: Canvas, x: Float, y: Float, vx: Double, vy: Double, fast: Double, r: Float, color: Int, alpha: Double) {
        if (alpha <= 0.01 || r <= 0f) return
        val stretch = min(2.6, 1 + hypot(vx, vy) / fast).toFloat()
        canvas.save()
        canvas.translate(x, y)
        if (stretch > 1.06f) canvas.rotate((atan2(vy, vx) * 180 / PI).toFloat())
        val back = r * (2 * stretch - 1)
        val thin = r / sqrt(stretch)
        val g = r * 1.1f
        oval.set(-back - g, -thin - g, r + g, thin + g)
        fill.color = Palette.withAlpha(color, 0.16 * alpha)
        canvas.drawOval(oval, fill)
        oval.set(-back, -thin, r, thin)
        fill.color = Palette.withAlpha(color, 0.95 * alpha)
        canvas.drawOval(oval, fill)
        if (r > 2.5f) {
            fill.color = Palette.withAlpha(Palette.TEXT, 0.5 * alpha)
            canvas.drawCircle(r * 0.15f, -thin * 0.35f, r * 0.3f, fill)
        }
        canvas.restore()
    }
}
