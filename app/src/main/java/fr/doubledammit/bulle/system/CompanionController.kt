package fr.doubledammit.bulle.system

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Corner
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Liveliness
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.BubbleView
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** Ce qui porte le compagnon : fenêtre flottante ou calque dans l'appli. */
interface BubbleHost {
    val screenWidth: Int
    val screenHeight: Int
    val topInset: Int
    val bottomInset: Int
    fun moveBubble(box: Box)
    fun showCloseTarget(show: Boolean, active: Boolean)
    fun onTap()
    fun onLongPress()
    fun onCloseRequested()
}

/**
 * Cerveau du placement : postures, glisser-déposer, aimantation, repli,
 * promenade, nappe écrasée, chauffe pendant la réflexion. Commun à la
 * fenêtre flottante et au mode intégré.
 */
/**
 * `touchTarget` : vue qui reçoit les gestes. Dans la bulle flottante, c'est une petite fenêtre
 * transparente limitée au noyau (voir [touchBox]) pour laisser passer les touchers ailleurs.
 */
class CompanionController(
    private val host: BubbleHost,
    val view: BubbleView,
    private val touchTarget: View = view,
) : Choreographer.FrameCallback {
    private val density = view.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()

    val size = dp(132f)
    private val layout
        get() = PostureLayout(
            host.screenWidth, host.screenHeight, size, dp(6f), host.topInset, host.bottomInset,
            dockW = dp(24f), dockH = dp(96f), bandH = dp(58f),
        )

    var posture: Posture = Posture.Free
        private set
    var box: Box = layout.start()
        private set

    private var sessionMode = BubbleMode.IDLE
    private var heavy = false
    private var error = false
    private var heat = 0.0
    private var audioLevel = 0.0
    private var wandering = false
    private var dragging = false
    private val brain = WanderBrain()

    /** Poste à retrouver après une promenade spontanée. */
    private var homeBox: Box? = null

    /** Tête qui dépasse du bord (appel ou réaction pendant le repli). */
    var peeking = false
        private set

    /** Sorti du repli pour répondre : y retourner ensuite (côté gauche = true). */
    private var returnToDock: Boolean? = null

    /** Visite d'une zone analysée : position à retrouver et regard vers la cible. */
    private var visitReturn: Box? = null
    private var visitGazeX: Double? = null
    private var visitGazeY: Double? = null

    private var expression = Expression.NEUTRAL
    private var expressionUntil = 0L

    /** Expressivité choisie (intensité, regards taquins, mode discret). */
    var liveliness = Liveliness()
        private set

    fun setLiveliness(l: Liveliness) {
        liveliness = l
        // Mode discret : elle arrête de se promener et reste à sa place.
        if (!l.wanderAllowed && wandering && posture != Posture.Wander) wandering = false
    }
    var wanderingEnabled = true
    var wanderDelayMs = 120_000L
    private var lastInteraction = SystemClock.uptimeMillis()

    // Animation de position (aimantation, changements de posture).
    private var animFrom: Box? = null
    private var animTo: Box? = null
    private var animStart = 0L
    private var animDuration = 1L

    private var fx = box.x.toDouble()
    private var fy = box.y.toDouble()
    private var motionX = 0.0
    private var motionY = 0.0
    private var lastFrame = 0L
    private var running = false
    private val rng = Random.Default

    /** À appeler une fois l'hôte mesuré : place le compagnon au bord droit. */
    fun start() {
        box = layout.start()
        fx = box.x.toDouble()
        fy = box.y.toDouble()
        host.moveBubble(box)
        if (!running) {
            running = true
            lastFrame = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
        attachTouch()
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    /** Écran éteint : plus de calcul de position ni d'animation (reprise à l'allumage). */
    fun pause() {
        if (!running) return
        Choreographer.getInstance().removeFrameCallback(this)
        view.paused = true
        paused = true
    }

    fun resume() {
        if (!paused) return
        paused = false
        view.paused = false
        lastFrame = 0L
        if (running) Choreographer.getInstance().postFrameCallback(this)
    }

    private var paused = false

    /** Analyse d'écran en cours (cadence pleine). */
    var scanning = false

    /** Niveau d'économie d'énergie actuel (pour les tests sur l'appareil). */
    var powerLevel = PowerProfile.Level.FULL
        private set

    // ----------------------------------------------------------- Session

    fun setSessionMode(mode: BubbleMode, heavy: Boolean, error: Boolean) {
        val docked = posture as? Posture.Docked
        if (mode != BubbleMode.IDLE) {
            // Promenade spontanée interrompue : retour propre à son poste pour écouter / répondre.
            if (wandering && posture == Posture.Free) returnHome()
            touch()
            when {
                // Appelée pendant le repli : seule la tête sort du bord, elle jette un œil et écoute.
                docked != null && (mode == BubbleMode.LISTENING || mode == BubbleMode.THINKING) -> if (!peeking) enterPeek(docked.left)
                // Elle a quelque chose à dire : elle sort complètement, puis retournera se cacher.
                docked != null -> {
                    returnToDock = docked.left
                    exitPeek(toDock = false)
                    applyPosture(Posture.Free)
                }
                posture == Posture.SquashedTop -> applyPosture(Posture.Free)
            }
        } else {
            if (peeking && docked != null) exitPeek(toDock = true)
            returnToDock?.let { left ->
                returnToDock = null
                applyPosture(Posture.Docked(left))
            }
            endVisit()
        }
        if (mode == BubbleMode.THINKING && sessionMode != BubbleMode.THINKING) heat = 0.0
        sessionMode = mode
        this.heavy = heavy
        this.error = error
        if (mode != BubbleMode.LISTENING) audioLevel = 0.0
    }

    /** Ton de la réponse : gardé pendant la réponse puis quelques secondes. */
    fun setExpression(e: Expression) {
        expression = liveliness.filter(e)
        expressionUntil = SystemClock.uptimeMillis() + 3000
    }

    // ------------------------------------------------- Tête qui dépasse

    private fun peekBox(left: Boolean): Box {
        val w = dp(84f)
        val h = dp(120f)
        val y = (box.centerY - h / 2).coerceIn(host.topInset, host.screenHeight - host.bottomInset - h)
        return Box(if (left) 0 else host.screenWidth - w, y, w, h)
    }

    private fun enterPeek(left: Boolean) {
        peeking = true
        view.dockLeft = null
        view.peekLeft = left
        jumpTo(peekBox(left))
    }

    private fun exitPeek(toDock: Boolean) {
        if (!peeking) return
        peeking = false
        view.peekLeft = null
        val left = (posture as? Posture.Docked)?.left ?: false
        if (toDock) {
            view.dockLeft = left
            jumpTo(layout.docked(left, box.centerY))
        }
    }

    // ------------------------------------------- Zone analysée à l'écran

    /**
     * Va se coller à côté de la zone d'intérêt (px écran) en la regardant, sans la masquer.
     * Elle revient à sa place quand l'échange se termine.
     */
    fun visit(target: Box) {
        if (posture is Posture.Docked || posture == Posture.SquashedTop) applyPosture(Posture.Free)
        val l = layout
        val gap = dp(8f)
        val right = target.x + target.w + gap
        val left = target.x - gap - size
        val x = when {
            right + size <= host.screenWidth -> right
            left >= 0 -> left
            else -> target.centerX - size / 2
        }
        val beside = right + size <= host.screenWidth || left >= 0
        val y = if (beside) target.centerY - size / 2
        else if (target.y + target.h + gap + size <= host.screenHeight - host.bottomInset) target.y + target.h + gap
        else target.y - gap - size
        if (visitReturn == null) visitReturn = box
        val dest = l.free(x, y)
        animateTo(dest, 900)
        val dx = (target.centerX - dest.centerX).toDouble()
        val dy = (target.centerY - dest.centerY).toDouble()
        val d = hypot(dx, dy).coerceAtLeast(1.0)
        visitGazeX = dx / d
        visitGazeY = dy / d
    }

    private fun endVisit() {
        val back = visitReturn ?: return
        visitReturn = null
        visitGazeX = null
        visitGazeY = null
        animateTo(back, 800)
    }

    private fun returnHome() {
        val home = homeBox ?: return
        homeBox = null
        wandering = false
        animateTo(layout.snap(home.x, home.y), 700)
    }

    fun setAudioLevel(level: Double) {
        audioLevel += (level.coerceIn(0.0, 1.0) - audioLevel) * 0.5
    }

    // ----------------------------------------------------------- Postures

    fun applyPosture(p: Posture) {
        if (peeking) {
            peeking = false
            view.peekLeft = null
        }
        posture = p
        wandering = p == Posture.Wander
        if (wandering) brain.reset(box.x.toDouble(), box.y.toDouble())
        homeBox = null
        touch()
        val l = layout
        val target = when (p) {
            is Posture.Pinned -> l.pinned(p.corner)
            is Posture.Edge -> l.pinned(
                when {
                    p.top && box.centerX < host.screenWidth / 2 -> Corner.TOP_LEFT
                    p.top -> Corner.TOP_RIGHT
                    box.centerX < host.screenWidth / 2 -> Corner.BOTTOM_LEFT
                    else -> Corner.BOTTOM_RIGHT
                },
            )
            Posture.Center -> l.center()
            Posture.SquashedTop -> l.squashedTop()
            is Posture.Docked -> l.docked(p.left, box.centerY)
            Posture.Wander -> l.free(box.x, box.y)
            Posture.Free -> if (box.w != size) l.snap(box.centerX - size / 2, box.centerY - size / 2) else l.snap(box.x, box.y)
        }
        view.dockLeft = (p as? Posture.Docked)?.left
        // Changement de forme (nappe, bande) : saut direct ; sinon glissement animé.
        if (target.w != box.w || target.h != box.h) jumpTo(target) else animateTo(target, 380)
    }

    private fun jumpTo(b: Box) {
        animFrom = null
        animTo = null
        box = b
        fx = b.x.toDouble()
        fy = b.y.toDouble()
        host.moveBubble(b)
    }

    private fun animateTo(target: Box, durationMs: Long) {
        animFrom = box
        animTo = target
        animStart = SystemClock.uptimeMillis()
        animDuration = durationMs
    }

    private fun touch() {
        lastInteraction = SystemClock.uptimeMillis()
        if (posture != Posture.Wander) wandering = false
    }

    // ------------------------------------------------------------ Tactile

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouch() {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        val handler = Handler(Looper.getMainLooper())
        var downRawX = 0f
        var downRawY = 0f
        var startBox = box
        var longPressed = false
        val longPress = Runnable {
            longPressed = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.onLongPress()
        }
        touchTarget.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = e.rawX
                    downRawY = e.rawY
                    startBox = box
                    dragging = false
                    longPressed = false
                    touch()
                    animTo = null
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downRawX
                    val dy = e.rawY - downRawY
                    if (!dragging && !longPressed && hypot(dx, dy) > slop) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                        // Sortir d'une posture fixe : le compagnon redevient un tas libre sous le doigt.
                        // L'utilisateur reprend la main : plus de retour automatique (poste, repli, zone visitée).
                        homeBox = null
                        returnToDock = null
                        visitReturn = null
                        visitGazeX = null
                        visitGazeY = null
                        if (box.w != size || box.h != size) {
                            posture = Posture.Free
                            peeking = false
                            view.peekLeft = null
                            view.dockLeft = null
                            startBox = Box(
                                (e.rawX - size / 2).toInt(), (e.rawY - size / 2).toInt(), size, size,
                            )
                            downRawX = e.rawX
                            downRawY = e.rawY
                        }
                        host.showCloseTarget(true, false)
                    }
                    if (dragging) {
                        val nb = Box(
                            startBox.x + (e.rawX - downRawX).toInt(),
                            startBox.y + (e.rawY - downRawY).toInt(),
                            size, size,
                        )
                        box = nb
                        fx = nb.x.toDouble()
                        fy = nb.y.toDouble()
                        host.moveBubble(nb)
                        host.showCloseTarget(true, layout.inCloseZone(nb))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        host.showCloseTarget(false, false)
                        onDragEnd()
                    } else if (!longPressed && e.actionMasked == MotionEvent.ACTION_UP) {
                        // Repliée : un tap l'appelle (la tête sort du bord et elle écoute).
                        host.onTap()
                    }
                }
            }
            true
        }
    }

    private fun onDragEnd() {
        dragging = false
        touch()
        val l = layout
        when {
            l.inCloseZone(box) -> {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                host.onCloseRequested()
            }
            l.pushedSide(box.x) != null -> applyPosture(Posture.Docked(l.pushedSide(box.x)!!))
            else -> {
                posture = if (posture == Posture.Wander) Posture.Wander else Posture.Free
                animateTo(l.snap(box.x, box.y), 260)
            }
        }
    }

    // ---------------------------------------------------------- Animation

    override fun doFrame(frameTimeNanos: Long) {
        if (!running || paused) return
        val dt = if (lastFrame == 0L) 0.0 else ((frameTimeNanos - lastFrame) / 1e9).coerceIn(0.0, 0.05)
        lastFrame = frameTimeNanos
        if (dt > 0) step(dt)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun step(dt: Double) {
        val prevX = fx
        val prevY = fy

        // Chauffe : vert → orange (réflexion) → rouge (tâche lourde / erreur).
        val heatTarget = when {
            error || expression == Expression.ALERT -> 1.0
            sessionMode == BubbleMode.THINKING -> if (heavy) 1.0 else 0.45
            else -> 0.0
        }
        heat += (heatTarget - heat) * min(1.0, dt * 0.8)

        val now = SystemClock.uptimeMillis()
        val canWander = sessionMode == BubbleMode.IDLE && animTo == null && !dragging &&
            (posture == Posture.Wander || (posture == Posture.Free && wanderingEnabled && liveliness.wanderAllowed && now - lastInteraction >= wanderDelayMs))
        if (canWander && !wandering) {
            wandering = true
            brain.reset(fx, fy)
            // Promenade spontanée : on retiendra le poste pour y revenir.
            if (posture == Posture.Free && homeBox == null) homeBox = box
        }
        if (!canWander && posture != Posture.Wander) wandering = false

        val anim = animTo
        val from = animFrom
        if (anim != null && from != null) {
            val t = ((now - animStart).toDouble() / animDuration).coerceIn(0.0, 1.0)
            val e = 1 - (1 - t) * (1 - t) * (1 - t)
            fx = from.x + (anim.x - from.x) * e
            fy = from.y + (anim.y - from.y) * e
            if (t >= 1) {
                animTo = null
                animFrom = null
            }
            moveTo(fx, fy, anim.w, anim.h)
        } else if (wandering && !dragging && sessionMode == BubbleMode.IDLE && box.w == size) {
            // Promenade vivante : trajets courbes, freinage, pauses d'observation.
            val lo = layout.wanderTarget(0.0, 0.0)
            val hi = layout.wanderTarget(1.0, 1.0)
            brain.step(
                dt,
                lo.x.toDouble(), hi.x.toDouble(), lo.y.toDouble(), hi.y.toDouble(),
                WANDER_SPEED_DP * density,
            )
            fx = brain.x
            fy = brain.y
            moveTo(fx, fy, size, size)
        }

        // Vitesse lissée (en dp/s) pour étirer le tas dans le sens du mouvement.
        val k = 1 - exp(-dt * 10)
        motionX += ((fx - prevX) / dt / density - motionX) * k
        motionY += ((fy - prevY) / dt / density - motionY) * k

        val mode = when {
            sessionMode != BubbleMode.IDLE -> sessionMode
            posture is Posture.Docked -> BubbleMode.DOCKED
            posture == Posture.SquashedTop -> BubbleMode.SQUASHED
            wandering -> BubbleMode.WANDERING
            else -> BubbleMode.IDLE
        }
        if (expression != Expression.NEUTRAL && sessionMode == BubbleMode.IDLE && now > expressionUntil) {
            expression = Expression.NEUTRAL
        }
        // Regard : vers la zone visitée, vers le centre de l'écran quand la tête dépasse, ou pendant les pauses.
        val gazeX: Double?
        val gazeY: Double?
        when {
            visitGazeX != null -> {
                gazeX = visitGazeX
                gazeY = visitGazeY
            }
            peeking -> {
                gazeX = if (view.peekLeft == true) 1.0 else -1.0
                gazeY = ((host.screenHeight / 2 - box.centerY).toDouble() / host.screenHeight * 2).coerceIn(-1.0, 1.0)
            }
            wandering && brain.paused -> {
                gazeX = brain.gazeX
                gazeY = brain.gazeY
            }
            else -> {
                gazeX = null
                gazeY = null
            }
        }
        // Les déplacements sont en px écran ; le tas raisonne en px de la vue (même échelle).
        view.visuals = Visuals(
            mode, audioLevel, heat, motionX * density, motionY * density,
            expression = expression,
            gazeX = gazeX,
            gazeY = gazeY,
            peeking = peeking,
            liveliness = liveliness.factor,
        )
        // Cadence et particules selon l'état : pleine fluidité en interaction, économie au repos / sur le bord.
        powerLevel = PowerProfile.level(
            PowerProfile.State(
                mode = sessionMode,
                docked = posture is Posture.Docked && !peeking,
                staticPosture = posture is Posture.Pinned || posture == Posture.Center,
                idleMs = now - lastInteraction,
                interacting = dragging,
                moving = animTo != null || peeking || (wandering && !brain.paused),
                scanning = scanning,
                discreet = liveliness.discreet,
            ),
        )
        view.targetFps = powerLevel.fps
        view.particleBudget = powerLevel.particles
        BubbleMirror.publish(view.visuals)
    }

    private fun moveTo(x: Double, y: Double, w: Int, h: Int) {
        val b = Box(x.toInt(), y.toInt(), w, h)
        if (b != box) {
            box = b
            host.moveBubble(b)
        }
    }

    private companion object {
        const val WANDER_SPEED_DP = 42.0
    }
}
