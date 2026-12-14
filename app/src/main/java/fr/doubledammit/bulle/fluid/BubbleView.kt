package fr.doubledammit.bulle.fluid

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Visuals

/**
 * Vue animée (60 FPS via Choreographer) du tas de pixels liquide.
 * Selon l'état : tas libre, nappe écrasée en haut, ou ondulation de bord.
 */
class BubbleView(context: Context, coreDiameterPx: Float, playIntro: Boolean = true) : View(context), Choreographer.FrameCallback {

    val swarm = FluidSwarm(radius = coreDiameterPx / 2.0, intro = playIntro)
    private val renderer = SwarmRenderer()
    private var lastFrameNanos = 0L
    private var running = false

    /** État courant, mis à jour par le contrôleur ou la session. */
    var visuals = Visuals(BubbleMode.IDLE)

    /** Repli sur un bord : dessine l'ondulation au lieu du tas. */
    var dockLeft: Boolean? = null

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

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNanos == 0L) 0.0 else ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.05)
        lastFrameNanos = frameTimeNanos
        swarm.bandHalfWidth = width / 2.0
        swarm.update(dt, visuals)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        val dock = dockLeft
        if (dock != null) {
            renderer.drawDockRipple(
                canvas, width.toFloat(), height.toFloat(), dock, swarm.time,
                swarm.cell.toFloat() * 1.1f, visuals.heat >= 0.99,
            )
            return
        }
        renderer.drawSwarm(canvas, swarm, width / 2f, height / 2f, width / 2f, height / 2f)
    }
}
