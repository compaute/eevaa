package fr.doubledammit.bulle.fluid

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import fr.doubledammit.bulle.core.Zone

/**
 * Agglutination liquide pendant l'analyse de l'écran (calcul pur, testable) :
 *  1. ABSORB  : pendant la capture/analyse, des gouttelettes naissent sur les bords
 *               et le balayage, puis coulent vers la masse (point « puits ») ;
 *  2. GATHER  : la zone d'intérêt est connue → les gouttelettes convergent et
 *               s'étirent sur son contour, les coins viennent l'encadrer ;
 *  3. HOLD    : elles restent agglutinées en ondulant le temps de la lecture ;
 *  4. RELEASE : elles se redéploient vers la masse et s'estompent → DONE.
 * Sans zone connue, la convergence se fait en anneau autour du puits.
 */
class Agglutination(private val rng: Random = Random.Default) {
    enum class Phase { ABSORB, GATHER, HOLD, RELEASE, FAIL, DONE }

    class Grain(var x: Double, var y: Double, val tone: Int) {
        var vx = 0.0
        var vy = 0.0
        var tx = x
        var ty = y
        var alpha = 0.0
        var slot = 0.0
    }

    var phase = Phase.ABSORB
        private set
    val grains = ArrayList<Grain>()
    var time = 0.0
        private set
    private var phaseTime = 0.0
    private var spawnAcc = 0.0

    var screenW = 1080.0
    var screenH = 2400.0

    /** Point où se trouve la masse (les gouttelettes y sont aspirées puis y retournent). */
    var sinkX = 540.0
    var sinkY = 1200.0

    /** Cadre des coins : l'écran pendant le scan, puis la zone ciblée. */
    var frame = Zone(0.0, 0.0, 1080.0, 2400.0)
        private set
    private var frameFrom = frame
    var target: Zone? = null
        private set

    /** Taille de référence d'une gouttelette (px), pour les seuils et les distances. */
    var cell = 12.0

    fun reset(w: Double, h: Double) {
        screenW = w
        screenH = h
        frame = Zone(cell * 2, cell * 2, w - cell * 2, h - cell * 2)
        frameFrom = frame
        grains.clear()
        target = null
        phase = Phase.ABSORB
        phaseTime = 0.0
        time = 0.0
    }

    /** Zone d'intérêt connue (null : repli autour de la masse). */
    fun focus(zone: Zone?) {
        if (phase == Phase.RELEASE || phase == Phase.DONE) return
        val z = zone ?: Zone(sinkX - cell * 7, sinkY - cell * 7, sinkX + cell * 7, sinkY + cell * 7)
        target = z
        frameFrom = frame
        phase = Phase.GATHER
        phaseTime = 0.0
        // Renfort : une giclée de gouttelettes sort de la masse vers la cible.
        repeat(70) { grains += Grain(sinkX + rng.nextDouble(-1.0, 1.0) * cell * 3, sinkY + rng.nextDouble(-1.0, 1.0) * cell * 3, tone()) }
        val n = grains.size
        grains.forEachIndexed { i, g -> g.slot = i.toDouble() / n }
    }

    /** Avancement de l'onde d'échec 0..1 (0 hors échec). */
    val failProgress get() = if (phase == Phase.FAIL) (phaseTime / FAIL_S).coerceIn(0.0, 1.0) else 0.0

    /**
     * Prise du liseré liquide autour de la cible 0..1 : il se forme pendant la convergence,
     * reste plein pendant la lecture, puis se défait au redéploiement.
     */
    val cling: Double
        get() = when (phase) {
            Phase.GATHER -> (phaseTime / GATHER_S).coerceIn(0.0, 1.0)
            Phase.HOLD -> 1.0
            Phase.RELEASE -> if (target != null) (1 - phaseTime / RELEASE_S).coerceIn(0.0, 1.0) else 0.0
            else -> 0.0
        }

    /** Échec (capture, recherche, appel d'API) : bref contour rouge, les gouttelettes se dispersent et s'éteignent. */
    fun fail() {
        if (phase == Phase.DONE) return
        phase = Phase.FAIL
        phaseTime = 0.0
    }

    /**
     * Onde radar pendant l'analyse (recherche visuelle / lecture du texte) : rayon courant
     * (px) et intensité 0..1, ou null hors analyse.
     */
    fun radar(): Pair<Double, Double>? {
        if (phase != Phase.ABSORB) return null
        val u = (time % RADAR_S) / RADAR_S
        return u * hypot(screenW, screenH) * 0.6 to (1 - u)
    }

    /** Fin de l'analyse sans cible : les gouttelettes se redéploient vers la masse. */
    fun release() {
        if (phase == Phase.DONE) return
        phase = Phase.RELEASE
        phaseTime = 0.0
    }

    fun step(dt: Double) {
        time += dt
        phaseTime += dt
        when (phase) {
            Phase.ABSORB -> {
                spawnAcc += dt * 45
                while (spawnAcc >= 1 && grains.size < MAX) {
                    spawnAcc -= 1
                    spawnOnEdge()
                }
            }
            Phase.GATHER -> if (phaseTime >= GATHER_S) {
                phase = Phase.HOLD
                phaseTime = 0.0
            }
            Phase.HOLD -> if (phaseTime >= HOLD_S) release()
            Phase.RELEASE -> if (phaseTime >= RELEASE_S || grains.isEmpty()) {
                phase = Phase.DONE
                grains.clear()
            }
            Phase.FAIL -> if (phaseTime >= FAIL_S) {
                phase = Phase.DONE
                grains.clear()
            }
            Phase.DONE -> return
        }
        // Cadre des coins : glisse vers la cible.
        val tz = target
        if (tz != null && (phase == Phase.GATHER || phase == Phase.HOLD)) {
            val e = ease(min(1.0, if (phase == Phase.GATHER) phaseTime / GATHER_S else 1.0))
            frame = Zone(
                lerp(frameFrom.left, tz.left, e), lerp(frameFrom.top, tz.top, e),
                lerp(frameFrom.right, tz.right, e), lerp(frameFrom.bottom, tz.bottom, e),
            )
        }

        val it = grains.iterator()
        while (it.hasNext()) {
            val g = it.next()
            assignTarget(g)
            // Ressort amorti : convergence liquide, sans téléportation.
            val stiffness = if (phase == Phase.HOLD) 30.0 else 14.0
            val damping = if (phase == Phase.HOLD) 9.0 else 5.0
            g.vx += ((g.tx - g.x) * stiffness - g.vx * damping) * dt
            g.vy += ((g.ty - g.y) * stiffness - g.vy * damping) * dt
            g.x += g.vx * dt
            g.y += g.vy * dt
            val fadeIn = min(1.0, g.alpha + dt * 3)
            g.alpha = when (phase) {
                Phase.RELEASE -> min(fadeIn, max(0.0, 1 - phaseTime / RELEASE_S))
                Phase.FAIL -> min(fadeIn, max(0.0, 1 - phaseTime / FAIL_S))
                else -> fadeIn
            }
            val dSink = hypot(g.x - sinkX, g.y - sinkY)
            // Absorbée par la masse : elle disparaît (puis d'autres naissent pendant le scan).
            if ((phase == Phase.ABSORB || phase == Phase.RELEASE) && dSink < cell * 2.5) it.remove()
        }
    }

    private fun assignTarget(g: Grain) {
        when (phase) {
            Phase.ABSORB, Phase.RELEASE, Phase.DONE -> {
                g.tx = sinkX
                g.ty = sinkY
            }
            Phase.FAIL -> {
                // Les gouttelettes s'écartent de la masse, comme repoussées, puis s'éteignent.
                val dx = g.x - sinkX
                val dy = g.y - sinkY
                val d = hypot(dx, dy).coerceAtLeast(1.0)
                g.tx = g.x + dx / d * cell * 6
                g.ty = g.y + dy / d * cell * 6
            }
            Phase.GATHER, Phase.HOLD -> {
                val z = target ?: return
                // Contour de la zone (70 %) et quelques gouttelettes à l'intérieur (30 %).
                val wave = sin(time * 3 + g.slot * 40) * cell * 0.5
                if (g.slot < 0.7) {
                    val (px, py) = perimeter(z, g.slot / 0.7)
                    g.tx = px + wave
                    g.ty = py - wave
                } else {
                    val a = g.slot * 97.0
                    g.tx = z.centerX + cos(a) * z.width * 0.35 * ((g.slot * 7) % 1.0)
                    g.ty = z.centerY + sin(a) * z.height * 0.35 * ((g.slot * 13) % 1.0) + wave
                }
            }
        }
    }


    private fun spawnOnEdge() {
        val side = rng.nextInt(4)
        val u = rng.nextDouble()
        val (x, y) = when (side) {
            0 -> u * screenW to 0.0
            1 -> screenW to u * screenH
            2 -> u * screenW to screenH
            else -> 0.0 to u * screenH
        }
        val g = Grain(x, y, tone())
        // Départ légèrement tangent : la coulée s'enroule vers la masse.
        val a = rng.nextDouble() * 2 * PI
        g.vx = cos(a) * cell * 4
        g.vy = sin(a) * cell * 4
        grains += g
    }

    private fun tone(): Int {
        val r = rng.nextDouble()
        return when {
            r < 0.55 -> TONE_GREEN
            r < 0.8 -> TONE_LIME
            r < 0.94 -> TONE_VIOLET
            else -> TONE_ORANGE
        }
    }

    private fun ease(t: Double) = 1 - exp(-5 * t) * (1 - t)
    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

    companion object {
        /** Point du contour de [z] (sens horaire depuis le coin haut-gauche), u dans 0..1. */
        fun perimeter(z: Zone, u: Double): Pair<Double, Double> {
            val p = 2 * (z.width + z.height)
            var d = (((u % 1.0) + 1.0) % 1.0) * p
            if (d < z.width) return z.left + d to z.top
            d -= z.width
            if (d < z.height) return z.right to z.top + d
            d -= z.height
            if (d < z.width) return z.right - d to z.bottom
            d -= z.width
            return z.left to z.bottom - d
        }

        const val TONE_GREEN = 0
        const val TONE_LIME = 1
        const val TONE_VIOLET = 2
        const val TONE_ORANGE = 3
        const val MAX = 220
        const val GATHER_S = 0.8
        const val HOLD_S = 1.6
        const val RELEASE_S = 0.9
        const val FAIL_S = 0.8
        const val RADAR_S = 1.6
    }
}
