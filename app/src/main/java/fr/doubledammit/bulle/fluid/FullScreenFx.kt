package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mode plein écran (calcul pur, testable) :
 *  - #36 ouverture en essaim : des gouttelettes partent de la bulle et vont encadrer l'écran ;
 *  - #40 cadre d'écoute : les bords pulsent vert / orange avec la voix ;
 *  - #41 champ de réflexion : des comètes liquides circulent le long des marges ;
 *  - #43 ambiance selon le ton (enthousiaste, taquin, sérieux, perplexe, alerte) ;
 *  - #44 mise en avant d'un bloc de code (rectangle qui pulse) ;
 *  - #46 / #47 rétraction vers un coin ou vers le bord, avec un dernier reflet vert ;
 *  - #48 onde d'alerte : contour rouge bref ;
 *  - #49 mode calme / lecture : agitation minimale quand la réponse est affichée.
 */
class FullScreenFx(private val rng: Random = Random.Default) {
    enum class Phase { OPENING, ACTIVE, CLOSING, DONE }

    /** Couleur dominante du cadre. */
    enum class Tint { GREEN, GREEN_ORANGE, ORANGE_LIME, VIOLET, RED }

    class Grain(var x: Double, var y: Double, val slot: Double, val orange: Boolean) {
        var tx = x
        var ty = y
    }

    var phase = Phase.DONE
        private set
    val grains = ArrayList<Grain>()
    var w = 1080.0
        private set
    var h = 2400.0
        private set
    var time = 0.0
        private set
    private var phaseTime = 0.0
    private var targetX = 0.0
    private var targetY = 0.0

    /** Dernier reflet vert au point de rétraction (s restantes). */
    var flash = 0.0
        private set
    var flashX = 0.0
        private set
    var flashY = 0.0
        private set

    /** Onde d'alerte (s restantes). */
    var alert = 0.0
        private set

    /** Intensité du cadre 0..1 et sa teinte, selon l'état et le ton. */
    var intensity = 0.0
        private set
    var tint = Tint.GREEN
        private set

    /** Flux de réflexion le long des marges : décalage 0..1 le long du périmètre, 0 si inactif. */
    var flow = 0.0
        private set
    var flowing = false
        private set

    /** Lecture : réponse affichée, tout se calme. */
    var reading = false
        private set

    fun open(fromX: Double, fromY: Double, width: Double, height: Double) {
        w = width
        h = height
        grains.clear()
        repeat(GRAINS) { i -> grains += Grain(fromX, fromY, i.toDouble() / GRAINS, rng.nextDouble() < 0.2) }
        phase = Phase.OPENING
        phaseTime = 0.0
    }

    /** Rétraction vers un point (coin choisi, bord, ou position de la bulle). */
    fun close(toX: Double, toY: Double) {
        if (phase == Phase.DONE) return
        targetX = toX
        targetY = toY
        phase = Phase.CLOSING
        phaseTime = 0.0
    }

    fun alarm() {
        alert = ALERT_S
    }

    fun step(dt: Double, mode: BubbleMode, audio: Double, expression: Expression, replyShown: Boolean) {
        time += dt
        phaseTime += dt
        alert = (alert - dt).coerceAtLeast(0.0)
        flash = (flash - dt).coerceAtLeast(0.0)
        when (phase) {
            Phase.OPENING -> {
                if (phaseTime >= OPEN_S) {
                    phase = Phase.ACTIVE
                    phaseTime = 0.0
                }
            }
            Phase.CLOSING -> {
                if (phaseTime >= CLOSE_S) {
                    phase = Phase.DONE
                    grains.clear()
                    flash = FLASH_S
                    flashX = targetX
                    flashY = targetY
                }
            }
            Phase.ACTIVE, Phase.DONE -> Unit
        }
        reading = replyShown && mode != BubbleMode.LISTENING && mode != BubbleMode.THINKING
        flowing = mode == BubbleMode.THINKING && phase == Phase.ACTIVE
        if (flowing) flow = (flow + dt * 0.18) % 1.0
        val (targetIntensity, t) = when {
            alert > 0 || expression == Expression.ALERT -> 1.0 to Tint.RED
            mode == BubbleMode.LISTENING -> (0.45 + 0.55 * audio.coerceIn(0.0, 1.0)) to Tint.GREEN_ORANGE
            mode == BubbleMode.THINKING -> 0.5 to Tint.GREEN
            reading -> 0.18 to Tint.GREEN
            expression == Expression.HAPPY -> 0.75 to Tint.GREEN_ORANGE
            expression == Expression.TEASING -> 0.7 to Tint.ORANGE_LIME
            expression == Expression.UNSURE -> 0.35 to Tint.VIOLET
            expression == Expression.INTENT || expression == Expression.FOCUSED -> 0.6 to Tint.GREEN
            else -> 0.4 to Tint.GREEN
        }
        tint = t
        val active = if (phase == Phase.DONE) 0.0 else 1.0
        intensity += (targetIntensity * active - intensity) * (1 - exp(-dt * 6))
        for (g in grains) {
            when (phase) {
                Phase.OPENING, Phase.ACTIVE -> {
                    val (px, py) = perimeter(w, h, g.slot)
                    // Lecture : immobiles ; sinon, légère respiration le long du cadre.
                    val sway = if (reading) 0.0 else sin(time * 2 + g.slot * 30) * 6
                    g.tx = px + sway
                    g.ty = py - sway
                }
                Phase.CLOSING -> {
                    g.tx = targetX
                    g.ty = targetY
                }
                Phase.DONE -> Unit
            }
            val k = 1 - exp(-dt * if (phase == Phase.CLOSING) 7.0 else 5.0)
            g.x += (g.tx - g.x) * k
            g.y += (g.ty - g.y) * k
        }
    }

    /** Distance moyenne (px) des gouttelettes au cadre (ouverture) ou au point de rétraction (fermeture). */
    fun meanDistanceToTargets(): Double = if (grains.isEmpty()) 0.0 else grains.sumOf { hypot(it.x - it.tx, it.y - it.ty) } / grains.size

    companion object {
        const val GRAINS = 160
        const val OPEN_S = 0.7
        const val CLOSE_S = 0.7
        const val FLASH_S = 0.35
        const val ALERT_S = 0.8

        /** Point du périmètre (sens horaire depuis le coin haut-gauche), u dans 0..1. */
        fun perimeter(w: Double, h: Double, u: Double): Pair<Double, Double> {
            var d = (u % 1.0) * 2 * (w + h)
            if (d < w) return d to 0.0
            d -= w
            if (d < h) return w to d
            d -= h
            if (d < w) return w - d to h
            d -= w
            return 0.0 to min(h, h - d)
        }
    }
}

/**
 * #50 fermeture / mise en veille : la masse s'écrase en un trait net, puis le trait se réduit à
 * un point et s'éteint. t dans 0..1 → (échelle x, échelle y, opacité).
 */
fun collapseScale(t: Double): Triple<Double, Double, Double> {
    val u = t.coerceIn(0.0, 1.0)
    return if (u < 0.5) {
        val k = u / 0.5
        Triple(1.0 + 0.25 * k, 1.0 - 0.94 * k, 1.0)
    } else {
        val k = (u - 0.5) / 0.5
        Triple(1.25 * (1 - k) + 0.02, 0.06, 1.0 - k)
    }
}
