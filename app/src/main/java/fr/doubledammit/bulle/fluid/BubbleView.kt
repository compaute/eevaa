package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.system.EdgeLife
import kotlin.math.min

/**
 * Vue animée (jusqu'à 60 i/s via Choreographer) de la masse liquide.
 * Selon l'état : masse libre, nappe écrasée en haut, tête qui dépasse du bord, ou goutte
 * aplatie contre le bord (repli).
 */
class BubbleView(context: Context, coreDiameterPx: Float, playIntro: Boolean = true) : View(context), Choreographer.FrameCallback {

    val swarm = FluidSwarm(radius = coreDiameterPx / 2.0, intro = playIntro)
    private val renderer = LiquidRenderer()
    private var lastFrameNanos = 0L
    private var running = false

    /** État courant, mis à jour par le contrôleur ou la session. */
    var visuals = Visuals(BubbleMode.IDLE)

    /** Repli sur un bord : dessine la goutte aplatie contre le bord au lieu de la masse. */
    var dockLeft: Boolean? = null

    /** Tête qui dépasse du bord (gauche = true) : la masse est centrée près du bord de la vue. */
    var peekLeft: Boolean? = null

    /** Vie du bord (réveil, frisson, bouderie, notification…) pour la goutte de repli. */
    var edge: EdgeLife? = null

    /** Numéros des animations actives à afficher (vérification), null = rien. */
    var animationIds: List<Int>? = null

    private val idsPaint = android.graphics.Paint().apply {
        color = fr.doubledammit.bulle.core.Palette.NEON_GREEN
        textSize = 9f * resources.displayMetrics.scaledDensity
        isAntiAlias = true
    }

    /** Fermeture (#50) : 0..1 pendant l'animation, null sinon. */
    private var collapseT: Double? = null
    private var onCollapsed: (() -> Unit)? = null

    /** La masse s'écrase en un trait net puis s'éteint en un point, puis `done`. */
    fun collapse(done: () -> Unit) {
        onCollapsed = done
        collapseT = 0.0
        if (!running) done()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    /** Cadence visée (i/s) : 60 en interaction, moins au repos (voir PowerProfile). */
    var targetFps = 60

    /** Budget de particules 0..1 (économie d'énergie). */
    var particleBudget: Double
        get() = swarm.particleBudget
        set(value) {
            swarm.particleBudget = value
        }

    /** Écran éteint : plus aucune image calculée ni dessinée. */
    var paused = false
        set(value) {
            if (field == value) return
            field = value
            if (!value && running) {
                lastFrameNanos = 0L
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

    private var pendingDt = 0.0

    override fun doFrame(frameTimeNanos: Long) {
        if (!running || paused) return
        val dt = if (lastFrameNanos == 0L) 0.0 else ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.05)
        lastFrameNanos = frameTimeNanos
        pendingDt += dt
        // Cadence réduite : on n'anime et ne redessine qu'une image sur plusieurs (le temps est cumulé).
        collapseT?.let { c ->
            val next = c + dt / COLLAPSE_S
            if (next >= 1.0) {
                collapseT = null
                val cb = onCollapsed
                onCollapsed = null
                cb?.invoke()
                return
            }
            collapseT = next
            // Le trait final s'éteint : opacité de la vue (hors du dessin, pas d'effet de bord dans onDraw).
            alpha = collapseScale(next).third.toFloat()
        }
        if (pendingDt >= 1.0 / targetFps - 0.002 || dt == 0.0 || collapseT != null) {
            swarm.bandHalfWidth = width / 2.0
            swarm.bandHalfHeight = height / 2.0
            swarm.update(min(pendingDt, 0.1), visuals)
            pendingDt = 0.0
            invalidate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        val dock = dockLeft
        if (dock != null) {
            renderer.drawDock(canvas, width.toFloat(), height.toFloat(), dock, swarm.time, visuals.heat >= 0.99, edge)
            return
        }
        collapseT?.let { c ->
            val (sx, sy, _) = collapseScale(c)
            canvas.save()
            canvas.scale(sx.toFloat(), sy.toFloat(), width / 2f, height / 2f)
            renderer.drawSwarm(canvas, swarm, width / 2f, height / 2f, width / 2f, height / 2f)
            canvas.restore()
            return
        }
        val peek = peekLeft
        if (peek != null) {
            // Seule une petite tête sort du bord : le centre de la masse est collé au bord de l'écran.
            val cx = if (peek) width * 0.2f else width * 0.8f
            renderer.drawSwarm(canvas, swarm, cx, height / 2f, width.toFloat(), height / 2f)
            return
        }
        renderer.drawSwarm(canvas, swarm, width / 2f, height / 2f, width / 2f, height / 2f)
        animationIds?.let { ids ->
            if (ids.isNotEmpty()) canvas.drawText(ids.joinToString(" "), 4f, height - 4f, idsPaint)
        }
    }

    private companion object {
        const val COLLAPSE_S = 0.6
    }
}
