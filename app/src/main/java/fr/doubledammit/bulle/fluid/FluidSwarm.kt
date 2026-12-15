package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Visuals
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Familles de couleur des gouttelettes et des reflets (résolues en couleurs EVA-01 par le rendu). */
enum class LiquidTone { ENERGY, ACCENT, HALO, VIOLET, ORANGE, ALERT }

/** Gouttelette libre : détachée de la masse, onde vocale, gerbe de lancement, vortex, coulure. */
class Droplet(
    var x: Double,
    var y: Double,
    var vx: Double,
    var vy: Double,
    var life: Double,
    val tone: LiquidTone,
    var attraction: Double = 0.0,
    val swirl: Double = 0.0,
    val size: Double = 1.0,
    /** Gravité vers le bas (gouttes qui « coulent » quand la masse est perplexe). */
    val gravity: Double = 0.0,
) {
    val maxLife = life
    val alpha get() = (life / maxLife).coerceIn(0.0, 1.0)
}

/**
 * Onde concentrique qui s'étale à la surface (écoute, enthousiasme, flash du lancement), centrée
 * sur la masse : même freinage que les gouttelettes qu'elle accompagne.
 */
class Ripple(private val start: Double, private val speed: Double, var life: Double, val tone: LiquidTone) {
    val maxLife = life
    var age = 0.0
        internal set
    val radius get() = start + speed * (1 - exp(-FluidSwarm.DRAG * age)) / FluidSwarm.DRAG
    val alpha get() = (life / maxLife).coerceIn(0.0, 1.0)
}

/**
 * Compagnon en fluide visqueux : un champ de métaballes (noyau, lobes inégaux, gouttes éloignées
 * qui se détachent et se refondent) dont la surface iso-1 forme une masse liquide continue,
 * plus des gouttelettes libres qui gravitent, déforment la surface en s'approchant (goulot,
 * renflement) puis s'y refondent. Le rendu ([LiquidRenderer]) en tire la silhouette lissée.
 *
 * Simulation pure (sans Android), coordonnées en px centrées sur la masse.
 * Tous les paramètres sont lissés : les passages Lancement → Repos → Écoute →
 * Réflexion → Réponse → Écrasé se font sans coupure.
 */
class FluidSwarm(
    /** Rayon de repos de la masse. */
    val radius: Double,
    intro: Boolean = true,
    private val rng: Random = Random.Default,
) : ScalarField {

    private class Blob(
        val anchorAngle: Double,
        val anchorDist: Double,
        val radius: Double,
        val phase: Double,
        val speed: Double,
        val reachAmp: Double,
    ) {
        var x = 0.0
        var y = 0.0
        var r = 0.0
    }

    private val blobs = ArrayList<Blob>()

    // Copie compacte des métaballes (position, rayon²) pour évaluer le champ sans allocation.
    private val bx = DoubleArray(BLOBS)
    private val by = DoubleArray(BLOBS)
    private val br2 = DoubleArray(BLOBS)

    val droplets = ArrayList<Droplet>()
    val ripples = ArrayList<Ripple>()

    // Gouttelettes assez proches pour déformer la surface (goulot puis fusion), les plus proches d'abord.
    private val mergeX = DoubleArray(MAX_MERGE)
    private val mergeY = DoubleArray(MAX_MERGE)
    private val mergeR2 = DoubleArray(MAX_MERGE)
    private val mergeD = DoubleArray(MAX_MERGE)

    /** Nombre de gouttelettes qui déforment la surface en ce moment. */
    var mergeCount = 0
        private set

    var time = 0.0
        private set
    private var introT: Double? = if (intro) 0.0 else null

    var scale = if (intro) 0.05 else 1.0
        private set
    private var spin = 0.25
    private var agitation = 0.08
    private var pulseAmp = 0.03
    private var pulseFreq = 1.4
    /** Vortex de réflexion 0..1 (lissé) : la masse s'enroule, les filaments d'énergie accélèrent. */
    var vortex = 0.0
        private set
    var level = 0.0
        private set
    var heat = 0.0
        private set
    private var orange = 0.0
    private var flash = 0.0
    private var stretchX = 0.0
    private var stretchY = 0.0
    private var angle = 0.0

    /** 0 = masse libre, 1 = nappe aplatie (écrasée en haut). */
    var squash = 0.0
        private set

    /** Demi-largeur et demi-hauteur de la zone de la nappe quand la masse est écrasée en haut. */
    var bandHalfWidth = radius * 4
    var bandHalfHeight = radius

    /** Phase des filaments d'énergie qui tournent dans la masse (accélèrent en réflexion). */
    var flowPhase = 0.0
        private set

    /** Pseudopode vers une zone analysée : direction lissée (norme = intensité 0..1). */
    var reachX = 0.0
        private set
    var reachY = 0.0
        private set

    // ------------------------------------------------------------- Yeux
    /** Micro-vie : clignements variés, coups d'œil, respiration, frémissements. */
    val life = MicroLife(rng)

    /** Calme 0..1 (1 au repos) : amplitude de la micro-vie. */
    private var calm = 1.0

    /** Ouverture des paupières 0 (fermées) .. 1 (ouvertes) : la plus fermée des deux. */
    var eyeOpen = 1.0
        private set
    val eyeOpenLeft get() = life.openLeft
    val eyeOpenRight get() = life.openRight

    /** Direction du regard, chaque composante dans -1..1. */
    var lookX = 0.0
        private set
    var lookY = 0.0
        private set

    /** Yeux écarquillés pendant l'écoute (0..1). */
    var eyeWide = 0.0
        private set
    var mood = BubbleMode.IDLE
        private set

    /** Expression courante (ton de la réponse) et ses effets lissés 0..1. */
    var expression = Expression.NEUTRAL
        private set
    var bounce = 0.0
        private set
    var sag = 0.0
        private set
    var tilt = 0.0
        private set
    var focus = 0.0
        private set

    /** « Je te regarde » : intensité du regard verrouillé sur l'utilisateur, 0..1 (lissée). */
    var lock = 0.0
        private set
    private var lockOn = false
    private var microTimer = 0.0
    private var microX = 0.0
    private var microY = 0.0

    /** Air taquin : 0 = te regarde avec un œil plissé, 1 = regard en biais. Côté du biais : -1 / 1. */
    var teasePhase = 0
        private set
    var teaseDir = 1
        private set
    private var teaseTimer = 0.0
    private var wasTeasing = false

    /** Petit sursaut nerveux (décalage vertical qui retombe vite). */
    private var jolt = 0.0

    /** Clin d'œil en cours (œil droit fermé) pendant que la tête dépasse du bord. */
    var winking = false
        private set
    private var winkTimer = 3.0
    private var winkLeft = 0.0
    private var expressionTimer = 0.0
    private var saccadeTimer = 1.5
    private var lookTargetX = 0.0
    private var lookTargetY = 0.0

    /**
     * Centre des deux yeux : ils suivent le noyau (qui porte déjà rebond, affaissement et
     * inclinaison, avec un léger retard liquide) ; écrasée, au milieu de l'épaisseur de la nappe.
     */
    val eyeCenterX get() = blobs[0].x * (1 - squash)
    val eyeCenterY get() = blobs[0].y * (1 - squash) + squash * bandHalfHeight * BAND_EYE_Y

    /** Position du noyau (point d'appui des reflets et des courants internes). */
    val coreX get() = blobs[0].x
    val coreY get() = blobs[0].y

    /** Décalage global de la masse (rebond, affaissement, inclinaison). */
    private var offsetX = 0.0
    private var offsetY = 0.0
    val eyesVisible get() = scale > 0.7

    private var waveTimer = 0.0
    private var detachTimer = 0.0
    private var spiralTimer = 0.0
    private var burstDone = false
    private var flashDone = false

    val isIntroPlaying get() = introT != null

    /** Part d'orange dans les reflets de la surface (écoute, flash de convergence). */
    val orangeMix get() = max(orange, flash)

    /** Chaleur des reflets 0..1 : vert néon → orange (chauffe, écoute, flash, enthousiasme). */
    val warmth get() = smooth(0.15, 0.5, max(heat, orangeMix * 0.85))

    /** Danger 0..1 : orange → rouge alerte (tâche lourde, erreur). */
    val danger get() = smooth(0.6, 0.9, heat)

    /** Teinte dominante du liseré lumineux : vert néon, orange (écoute, chauffe, flash) ou rouge (alerte). */
    val rimTone: LiquidTone
        get() = when {
            heat > 0.75 -> LiquidTone.ALERT
            heat > 0.35 || orangeMix > 0.6 -> LiquidTone.ORANGE
            else -> LiquidTone.ENERGY
        }

    /** Pas de l'échantillonnage invisible du champ : fixe au repos, plus fin pour le germe du lancement. */
    val sampleStep: Double
        get() = if (scale >= 0.5) radius / 9 else max(radius * max(scale, 0.05) / 4.5, 0.5)

    init {
        blobs += Blob(0.0, 0.0, 0.40, 0.0, 1.0, 0.0)
        // Lobes de tailles inégales et mal répartis : la masse n'est jamais ronde.
        for (i in 0 until 6) {
            blobs += Blob(
                anchorAngle = i / 6.0 * PI2 + (rng.nextDouble() - 0.5) * 0.9,
                anchorDist = 0.38 + rng.nextDouble() * 0.3,
                radius = 0.28 + rng.nextDouble() * 0.14,
                phase = rng.nextDouble() * PI2,
                speed = 0.7 + rng.nextDouble() * 0.6,
                reachAmp = 0.25,
            )
        }
        // Gouttelettes éloignées qui se détachent puis se refondent.
        for (i in 0 until 3) {
            blobs += Blob(
                anchorAngle = rng.nextDouble() * PI2,
                anchorDist = 0.78 + rng.nextDouble() * 0.17,
                radius = 0.17 + rng.nextDouble() * 0.07,
                phase = rng.nextDouble() * PI2,
                speed = 0.5 + rng.nextDouble() * 0.5,
                reachAmp = 0.45,
            )
        }
    }

    fun update(dt: Double, v: Visuals) {
        if (dt <= 0) return
        time += dt
        updateLevel(dt, v)
        updateParams(dt, v)
        updateIntro(dt)
        updateBlobs(dt)
        updateOrbiters(radius * scale * (1 + life.breath))
        spawn(dt, v)
        updateDroplets(dt)
        selectMerging()
        updateEyes(dt, v)
    }

    private fun updateEyes(dt: Double, v: Visuals) {
        mood = v.mode
        // Micro-vie : clignements naturels (simples, doubles, décalés, œil plissé), coups d'œil, respiration.
        calm = when (v.mode) {
            BubbleMode.IDLE, BubbleMode.WANDERING, BubbleMode.DOCKED, BubbleMode.SQUASHED -> 1.0
            BubbleMode.SPEAKING -> 0.7
            BubbleMode.LISTENING -> 0.5
            BubbleMode.THINKING -> 0.3
        }
        // Regard fixe : à l'écoute, sur demande, ou quand elle appuie son propos.
        val lockWanted = v.gazeLock || v.mode == BubbleMode.LISTENING || expression == Expression.INTENT ||
            (expression == Expression.TEASING && teasePhase == 0)
        if (lockWanted && !lockOn) life.squeeze()
        lockOn = lockWanted
        // Entrée progressive (≈ 0,3 s), sortie plus douce (≈ 0,6 s).
        lock += ((if (lockWanted) 1.0 else 0.0) - lock) * (1 - exp(-dt * if (lockWanted) 7.0 else 3.5))
        updateTease(dt)
        // Ancrée dans un coin : respiration contenue.
        life.vivacity = live * (1 - 0.5 * anchor)
        life.update(dt, calm, lock)
        eyeOpen = min(life.openLeft, life.openRight)
        // Clin d'œil quand la tête dépasse du bord (« coucou »).
        if (v.peeking) {
            if (winkLeft > 0) {
                winkLeft -= dt
            } else {
                winkTimer -= dt
                if (winkTimer <= 0) {
                    winkLeft = 0.35
                    winkTimer = 2.5 + rng.nextDouble() * 3
                }
            }
        } else {
            winkLeft = 0.0
        }
        winking = winkLeft > 0

        // Regard : imposé, vers le mouvement, en haut en réfléchissant, droit devant en écoutant, sinon il flâne.
        val speed = sqrt(v.motionX * v.motionX + v.motionY * v.motionY)
        val gx = v.gazeX
        val gy = v.gazeY
        when {
            gx != null && gy != null -> {
                lookTargetX = gx
                lookTargetY = gy
            }
            speed > 5 -> {
                lookTargetX = v.motionX / speed
                lookTargetY = v.motionY / speed
            }
            v.mode == BubbleMode.THINKING -> {
                lookTargetX = 0.8 * cos(time * 2.2)
                lookTargetY = -0.7
            }
            expression == Expression.TEASING && teasePhase == 1 -> {
                // Regard en biais, légèrement par en dessous.
                lookTargetX = teaseDir.toDouble()
                lookTargetY = 0.25
            }
            lock > 0.3 -> {
                // « Je te regarde » : droit vers toi, avec de petits ajustements vivants.
                microTimer -= dt
                if (microTimer <= 0) {
                    microTimer = 0.25 + rng.nextDouble() * 0.45
                    microX = (rng.nextDouble() - 0.5) * 0.5
                    microY = (rng.nextDouble() - 0.5) * 0.3
                }
                lookTargetX = microX
                lookTargetY = 0.05 + microY
            }
            expression == Expression.UNSURE -> {
                // Regard dubitatif : vers le bas et de côté.
                lookTargetX = 0.6 * sin(time * 0.8)
                lookTargetY = 0.8
            }
            v.mode == BubbleMode.LISTENING || v.mode == BubbleMode.SPEAKING -> {
                lookTargetX = 0.0
                lookTargetY = 0.1
            }
            else -> {
                saccadeTimer -= dt
                if (saccadeTimer <= 0) {
                    saccadeTimer = 1.2 + rng.nextDouble() * 2.5
                    lookTargetX = rng.nextDouble() * 2 - 1
                    lookTargetY = (rng.nextDouble() * 2 - 1) * 0.6
                }
            }
        }
        // Petits coups d'œil sur le côté (sauf regard imposé ou en mouvement), plus discrets en conversation.
        val glanceAmp = (1 - lock) * when {
            gx != null && gy != null -> 0.0
            speed > 5 -> 0.0
            v.mode == BubbleMode.IDLE || v.mode == BubbleMode.WANDERING || v.mode == BubbleMode.DOCKED -> 1.0
            v.mode == BubbleMode.THINKING -> 0.0
            else -> 0.5
        }
        val tx = (lookTargetX + life.glanceX * glanceAmp).coerceIn(-1.0, 1.0)
        val ty = (lookTargetY + life.glanceY * glanceAmp).coerceIn(-1.0, 1.0)
        val k = 1 - exp(-dt * 12)
        lookX += (tx - lookX) * k
        lookY += (ty - lookY) * k
        val wideTarget = if (v.mode == BubbleMode.LISTENING) 0.4 + 0.6 * level else 0.0
        eyeWide += (wideTarget - eyeWide) * (1 - exp(-dt * 8))
    }

    // ------------------------------------------------------------ Paramètres

    private fun updateLevel(dt: Double, v: Visuals) {
        val target = if (v.mode == BubbleMode.LISTENING) v.audioLevel.coerceIn(0.0, 1.0) else 0.0
        val rate = if (target > level) 18.0 else 4.0
        level += (target - level) * (1 - exp(-dt * rate))
    }

    private fun updateParams(dt: Double, v: Visuals) {
        // scale, spin, agitation, pulseAmp, pulseFreq, vortex, orange
        val p = when (v.mode) {
            BubbleMode.LISTENING -> doubleArrayOf(1.08 + 0.3 * level, 0.6 + 1.2 * level, 0.15 + 0.6 * level, 0.05 + 0.09 * level, 6.5, 0.0, 0.25 + 0.5 * level)
            BubbleMode.THINKING -> doubleArrayOf(0.95, 1.6 + 6.5 * v.heat, 0.12, 0.03, 9.0, 1.0, 0.0)
            BubbleMode.SPEAKING -> doubleArrayOf(1.05, 0.45, 0.1, 0.05, 3.2, 0.0, 0.0)
            BubbleMode.DOCKED -> doubleArrayOf(0.8, 0.2, 0.05, 0.03, 1.2, 0.0, 0.0)
            BubbleMode.SQUASHED -> doubleArrayOf(1.0, 0.3, 0.1, 0.04, 2.0, 0.0, 0.0)
            BubbleMode.IDLE, BubbleMode.WANDERING -> doubleArrayOf(1.0, 0.25, 0.08, 0.035, 1.4, 0.0, 0.0)
        }
        val k = 1 - exp(-dt * 5)
        if (introT == null) {
            val ks = if (v.mode == BubbleMode.LISTENING) 1 - exp(-dt * 14) else k
            scale += (p[0] - scale) * ks
        }
        spin += (p[1] - spin) * k
        agitation += (p[2] - agitation) * k
        pulseAmp += (p[3] - pulseAmp) * k
        pulseFreq += (p[4] - pulseFreq) * k
        vortex += (p[5] - vortex) * k
        orange += (p[6] - orange) * k
        heat += (v.heat - heat) * (1 - exp(-dt * 4))
        flash = max(0.0, flash - dt * 2.4)
        flowPhase += dt * (0.9 + 1.2 * vortex)
        // Pseudopode : la masse tend un bras liquide vers la zone analysée, puis le résorbe.
        val kr = 1 - exp(-dt * 3)
        reachX += (v.reachX - reachX) * kr
        reachY += (v.reachY - reachY) * kr
        updateExpression(dt, v)
        val squashTarget = if (v.mode == BubbleMode.SQUASHED) 1.0 else 0.0
        squash += (squashTarget - squash) * (1 - exp(-dt * 4))

        // Étirement dans le sens du mouvement (goutte qui glisse).
        val speed = sqrt(v.motionX * v.motionX + v.motionY * v.motionY)
        val s = if (speed < 1) 0.0 else min(radius * 0.9, speed * 0.35) / speed
        val kst = 1 - exp(-dt * 6)
        stretchX += (-v.motionX * s - stretchX) * kst
        stretchY += (-v.motionY * s - stretchY) * kst
        angle += spin * dt
    }

    /**
     * Effets de l'expression : rebond (enthousiaste), affaissement et lenteur
     * (perplexe), inclinaison (curieux, écoute), calme structuré (concentré).
     */
    /** Orbite (#2) : positions (x, y) des gouttelettes vert néon qui tournent autour du noyau. */
    val orbiters = DoubleArray(MAX_ORBITERS * 2)
    var orbiterCount = 0
        private set

    /** Ancrage (statique dans un coin) lissé 0..1. */
    private var anchor = 0.0
    private var leanSmooth = 0.0
    private var trailTimer = 0.0
    private var pulseTimer = 0.0

    /** Budget de particules 0..1 (économie d'énergie au repos / sur le bord). */
    var particleBudget = 1.0

    /** Intensité d'animation courante (réglage utilisateur). */
    var live = 1.0
        private set

    private fun updateExpression(dt: Double, v: Visuals) {
        live = v.liveliness.coerceIn(0.2, 1.6)
        expression = when {
            v.mode == BubbleMode.LISTENING && v.expression == Expression.NEUTRAL -> Expression.CURIOUS
            else -> v.expression
        }
        val k = 1 - exp(-dt * 4)
        bounce += ((if (expression == Expression.HAPPY) 1.0 else 0.0) - bounce) * k
        sag += ((if (expression == Expression.UNSURE) 1.0 else 0.0) - sag) * (1 - exp(-dt * 2))
        tilt += ((if (expression == Expression.CURIOUS) 1.0 else 0.0) - tilt) * k
        focus += ((if (expression == Expression.FOCUSED) 1.0 else 0.0) - focus) * k
        // Perplexe : tout ralentit ; concentré : mouvement posé et régulier.
        spin *= 1 - 0.5 * sag * min(1.0, dt * 10) - 0.4 * focus * min(1.0, dt * 10)
        agitation *= 1 - 0.6 * focus * min(1.0, dt * 10)
        orange = max(orange, 0.35 * bounce)

        val rad = radius * scale
        // Taquine : la masse penche un peu du côté de son regard en biais.
        anchor += ((if (v.anchored) 1.0 else 0.0) - anchor) * k
        leanSmooth += (v.lean.coerceIn(-1.0, 1.0) - leanSmooth) * (1 - exp(-dt * 3))
        // Taquine : la masse penche du côté de son regard en biais ; près d'un bord : mini-renflement vers lui.
        val lean = (if (expression == Expression.TEASING) teaseDir * rad * 0.07 * teasePhase else 0.0) + leanSmooth * rad * 0.14
        jolt *= exp(-dt * 14)
        offsetX = tilt * rad * 0.16 * sin(time * 1.6) + lean
        offsetY = -bounce * abs(sin(time * 6.5)) * rad * 0.18 + sag * rad * 0.16 - jolt
    }

    /**
     * Cycle taquin : te regarde avec un œil plissé (1–1,6 s), puis coup d'œil vif en biais
     * (0,7–1,1 s) accompagné d'un petit sursaut et d'un glissement de gouttelettes vert / orange, et retour.
     */
    private fun updateTease(dt: Double) {
        val teasing = expression == Expression.TEASING
        if (teasing && !wasTeasing) {
            teasePhase = 0
            teaseTimer = 0.6
            teaseDir = if (rng.nextBoolean()) 1 else -1
        }
        wasTeasing = teasing
        if (!teasing) {
            teasePhase = 0
            return
        }
        teaseTimer -= dt
        if (teaseTimer > 0) return
        if (teasePhase == 0) {
            teasePhase = 1
            teaseTimer = 0.7 + rng.nextDouble() * 0.4
            if (rng.nextDouble() < 0.35) teaseDir = -teaseDir
            tease()
        } else {
            teasePhase = 0
            teaseTimer = 1.0 + rng.nextDouble() * 0.6
        }
    }

    /** Gouttelettes vert néon qui gravitent autour du noyau sans s'éloigner (#2). */
    private fun updateOrbiters(rad: Double) {
        if (squash > 0.5 || scale < 0.7 || introT != null) {
            orbiterCount = 0
            return
        }
        val n = (2 + 2 * live * particleBudget).toInt().coerceIn(1, MAX_ORBITERS)
        orbiterCount = n
        for (i in 0 until n) {
            val a = time * 0.9 * (1 + i * 0.17) + i * PI2 / n
            val r = rad * (1.12 + 0.08 * sin(time * 1.3 + i)) * (1 - 0.15 * anchor)
            orbiters[i * 2] = cos(a) * r + offsetX
            orbiters[i * 2 + 1] = sin(a) * r * 0.85 + offsetY
        }
    }

    /** Impulsion structurée (#14) : gouttelettes qui partent du noyau en carré net, rythme « code ». */
    private fun squarePulse(rad: Double, tone: LiquidTone) {
        val n = 12
        for (i in 0 until n) {
            val u = i.toDouble() / n * 4
            val side = u.toInt()
            val f = u - side
            val (dx, dy) = when (side) {
                0 -> (f * 2 - 1) to -1.0
                1 -> 1.0 to (f * 2 - 1)
                2 -> (1 - f * 2) to 1.0
                else -> -1.0 to (1 - f * 2)
            }
            droplets += Droplet(
                dx * rad * 0.5 + offsetX, dy * rad * 0.5 + offsetY,
                dx * radius * 1.4, dy * radius * 1.4,
                life = 0.5, tone = tone,
            )
        }
    }

    /** Sursaut nerveux + quelques gouttelettes qui glissent du côté du regard. */
    private fun tease() {
        val rad = radius * scale
        jolt = rad * 0.12 * live
        repeat(6) { i ->
            val y = (rng.nextDouble() - 0.5) * rad * 0.8
            droplets += Droplet(
                teaseDir * rad * 0.7, y,
                teaseDir * radius * (1.2 + rng.nextDouble()), (rng.nextDouble() - 0.5) * radius * 0.3,
                life = 0.5 + rng.nextDouble() * 0.3,
                tone = if (i % 3 == 0) LiquidTone.ORANGE else LiquidTone.ENERGY,
                attraction = 2.5,
            )
        }
    }

    private fun updateIntro(dt: Double) {
        val t = introT ?: return
        val nt = t + dt
        introT = if (nt >= INTRO_DURATION) null else nt
        when {
            nt < 0.3 -> scale = 0.06 + 0.04 * abs(sin(nt * 40))
            nt < 1.15 -> {
                scale = 0.12
                if (!burstDone) {
                    burstDone = true
                    burst()
                }
                // Les gouttes de la gerbe sont rappelées de plus en plus fort, et fusionnent avec le germe.
                val pull = ((nt - 0.3) / 0.85) * 14
                for (p in droplets) if (p.tone == LiquidTone.VIOLET || p.tone == LiquidTone.ENERGY) p.attraction = pull
            }
            else -> {
                val g = ((nt - 1.15) / 0.45).coerceIn(0.0, 1.0)
                val u = g - 1
                scale = 0.12 + 0.88 * (1 + 2.4 * u * u * u + 1.4 * u * u)
                if (!flashDone && nt >= 1.45) {
                    flashDone = true
                    flash = 1.0
                    ring(18, 55.0 * radius / 30, LiquidTone.ORANGE, 0.45)
                }
            }
        }
        if (introT == null) scale = 1.0
    }

    private fun burst() {
        for (i in 0 until 72) {
            val a = rng.nextDouble() * PI2
            val sp = radius * (1.6 + rng.nextDouble() * 2.8)
            droplets += Droplet(
                0.0, 0.0, cos(a) * sp, sin(a) * sp,
                life = 1.3 + rng.nextDouble() * 0.4,
                tone = if (i % 2 == 0) LiquidTone.VIOLET else LiquidTone.ENERGY,
                size = if (rng.nextDouble() < 0.3) 1.4 else 1.0,
            )
        }
    }

    // ---------------------------------------------------------------- Gouttes

    private fun updateBlobs(dt: Double) {
        // Respiration lente : la masse gonfle et se relâche à peine.
        val rad = radius * scale * (1 + life.breath)
        val follow = 1 - exp(-dt * (6 + 10 * vortex))
        val n = blobs.size
        // Nappe : gouttes alignées sous le haut de l'écran ; leur rayon donne l'épaisseur voulue
        // (champ d'une rangée de gouttes ≈ π·r² / (espacement · distance)).
        val spacing = bandHalfWidth * 2 * BAND_SPAN / (n - 1)
        val bandR = sqrt(BAND_DEPTH * bandHalfHeight * spacing / PI)
        val reach = hypot(reachX, reachY)
        for ((i, b) in blobs.withIndex()) {
            var tx = 0.0
            var ty = 0.0
            if (i > 0) {
                val wobble = agitation * live * (1 - 0.7 * anchor) * (sin(time * 2.3 * b.speed + b.phase) + 0.6 * sin(time * 5.1 + b.phase * 2))
                val reach = 1 + b.reachAmp * sin(time * 0.9 * b.speed + b.phase * 1.7)
                val dist = b.anchorDist * (1 - 0.35 * vortex) * (1 + wobble) * reach * rad
                val a = b.anchorAngle + angle * b.speed * (1 + vortex) + 0.4 * sin(time * 0.7 * b.speed + b.phase)
                tx = cos(a) * dist
                ty = sin(a) * dist
            }
            // Les gouttes de queue traînent derrière le mouvement : la masse s'étire.
            val lag = if (i == 0) -0.25 else i.toDouble() / (n - 1)
            tx += stretchX * lag
            ty += stretchY * lag
            var r = rad * b.radius * (1 + pulseAmp * sin(time * pulseFreq + b.phase))

            // Pseudopode vers la zone analysée (#19) : deux gouttes s'alignent vers elle et forment
            // un bras liquide (goulot fin puis bout renflé) qui tâte la cible, puis se résorbe.
            val armAt = reachDistance(i)
            if (reach > 0.01 && armAt > 0) {
                val w = reach.coerceAtMost(1.0)
                val d = rad * armAt * (1 + 0.06 * sin(time * 4.2 + i))
                tx += (reachX / reach * d - tx) * w
                ty += (reachY / reach * d - ty) * w
                if (i == REACH_TIP) r *= 1 + 0.5 * w
            }

            if (squash > 0.001) {
                // Nappe : gouttes alignées sous le haut, légère houle ; le bas pend en festons visqueux.
                val sx = (i.toDouble() / (n - 1) * 2 - 1) * bandHalfWidth * BAND_SPAN
                val sy = -bandHalfHeight * BAND_LINE + sin(time * 1.7 + i * 0.9) * bandHalfHeight * 0.1
                tx += (sx - tx) * squash
                ty += (sy - ty) * squash
                r += (bandR - r) * squash
            }
            // Perplexe : la masse s'affaisse (plus large, plus basse).
            tx = tx * (1 + 0.12 * sag) + offsetX * (1 - squash)
            ty = ty * (1 - 0.28 * sag) + offsetY * (1 - squash)
            b.x += (tx - b.x) * follow
            b.y += (ty - b.y) * follow
            b.r = r
            bx[i] = b.x
            by[i] = b.y
            br2[i] = r * r
        }
    }

    /** Place (fraction du rayon) de la goutte [i] dans le pseudopode, 0 si elle n'en fait pas partie. */
    private fun reachDistance(i: Int) = when (i) {
        REACH_NECK -> 1.32
        REACH_TIP -> 1.75
        else -> 0.0
    }

    /**
     * Valeur du champ de métaballes en (x, y), gouttelettes proches comprises ; le fluide est là
     * où elle dépasse 1 (la surface est la courbe iso-1).
     */
    fun field(x: Double, y: Double): Double {
        var f = 0.0
        for (i in 0 until BLOBS) {
            val dx = x - bx[i]
            val dy = y - by[i]
            f += br2[i] / (dx * dx + dy * dy + 1e-3)
        }
        for (k in 0 until mergeCount) {
            val dx = x - mergeX[k]
            val dy = y - mergeY[k]
            f += mergeR2[k] / (dx * dx + dy * dy + 1e-3)
        }
        return f
    }

    override fun value(x: Double, y: Double) = field(x, y)

    /**
     * Rectangle (minX, minY, maxX, maxY dans [out]) hors duquel le champ reste sous [iso] :
     * si la somme des N termes atteint iso, l'un d'eux dépasse iso / N, donc le point est à
     * moins de r·√(N / iso) de son centre. Sert à n'échantillonner que la zone utile.
     */
    fun fieldBounds(iso: Double, out: DoubleArray) {
        val k = sqrt((BLOBS + mergeCount) / iso)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in 0 until BLOBS + mergeCount) {
            val x = if (i < BLOBS) bx[i] else mergeX[i - BLOBS]
            val y = if (i < BLOBS) by[i] else mergeY[i - BLOBS]
            val reach = sqrt(if (i < BLOBS) br2[i] else mergeR2[i - BLOBS]) * k
            minX = min(minX, x - reach)
            minY = min(minY, y - reach)
            maxX = max(maxX, x + reach)
            maxY = max(maxY, y + reach)
        }
        out[0] = minX
        out[1] = minY
        out[2] = maxX
        out[3] = maxY
    }

    // ------------------------------------------------------- Gouttelettes

    private fun spawn(dt: Double, v: Visuals) {
        if (introT != null || squash > 0.5) return
        val rad = radius * scale

        // Promenade : traînée de gouttelettes qui s'estompe derrière elle (#15).
        val speed = sqrt(v.motionX * v.motionX + v.motionY * v.motionY)
        if (speed > radius * 1.2) {
            trailTimer -= dt
            if (trailTimer <= 0) {
                trailTimer = 0.05 / particleBudget.coerceIn(0.3, 1.0)
                droplets += Droplet(
                    -v.motionX / speed * rad * 0.9 + (rng.nextDouble() - 0.5) * rad * 0.4,
                    -v.motionY / speed * rad * 0.9 + (rng.nextDouble() - 0.5) * rad * 0.4,
                    0.0, 0.0,
                    life = 0.45,
                    tone = if (rng.nextDouble() < 0.7) LiquidTone.ENERGY else LiquidTone.HALO,
                )
            }
        }

        // Délégation à Claude / tâche lourde : impulsions structurées vert / orange (#14).
        if (v.mode == BubbleMode.THINKING && v.heat > 0.6 || expression == Expression.FOCUSED && v.mode == BubbleMode.SPEAKING) {
            pulseTimer -= dt
            if (pulseTimer <= 0) {
                pulseTimer = 0.6
                squarePulse(rad, if (((time / 0.6).toInt()) % 2 == 0) LiquidTone.ENERGY else LiquidTone.ORANGE)
            }
        }

        // Micro-ondulations : de petites gouttes soulèvent la surface en permanence (frémissements).
        // Ancrée : plus aucune dérive.
        if (anchor > 0.8) return
        if (scale > 0.7) {
            // Économie d'énergie : le rythme des frémissements suit le budget de particules.
            repeat(life.shimmerCount(dt * particleBudget, calm)) {
                val a = rng.nextDouble() * PI2
                val r = rad * (0.82 + rng.nextDouble() * 0.18)
                val sp = radius * (0.15 + rng.nextDouble() * 0.2)
                droplets += Droplet(
                    cos(a) * r + offsetX, sin(a) * r + offsetY,
                    cos(a) * sp, sin(a) * sp,
                    life = 0.6 + rng.nextDouble() * 0.4,
                    tone = if (rng.nextDouble() < 0.6) LiquidTone.HALO else LiquidTone.ENERGY,
                    attraction = 2.0,
                )
            }
        }

        // Gouttes qui se détachent du bord, s'étirent en goulot puis retombent dans la masse.
        detachTimer -= dt
        if (detachTimer <= 0) {
            detachTimer = (if (v.mode == BubbleMode.LISTENING) 0.12 else 0.35 + rng.nextDouble() * 0.4) / particleBudget.coerceIn(0.2, 1.0)
            val a = rng.nextDouble() * PI2
            val sp = radius * (0.5 + rng.nextDouble() * 0.8 + level * 1.5)
            droplets += Droplet(
                cos(a) * rad * 0.9, sin(a) * rad * 0.9,
                cos(a) * sp + sin(a) * sp * 0.6, sin(a) * sp - cos(a) * sp * 0.6,
                life = 1.6,
                tone = if (rng.nextDouble() < 0.5) LiquidTone.VIOLET else heatTone(rng.nextDouble()),
                attraction = 3.2,
            )
        }

        // Écoute : ondes vert néon et orange au rythme de la voix.
        if (v.mode == BubbleMode.LISTENING) {
            waveTimer -= dt
            if (waveTimer <= 0) {
                waveTimer = 0.42 - 0.24 * level
                val count = (10 + 18 * level).roundToInt()
                ring(count, radius * (0.9 + 1.6 * level), LiquidTone.ENERGY, 0.55, rad)
                if (level > 0.35) ring(count / 2, radius * (1.3 + 1.6 * level), LiquidTone.ORANGE, 0.45, rad)
            }
        } else {
            waveTimer = 0.0
        }

        // Expressions : ondulations (curieux), impulsions vert/orange (enthousiaste), gouttes qui coulent (perplexe).
        expressionTimer -= dt
        if (expressionTimer <= 0) {
            when (expression) {
                Expression.CURIOUS -> {
                    expressionTimer = 0.9
                    ring(8, radius * 0.7, LiquidTone.ENERGY, 0.5, rad)
                }
                Expression.HAPPY -> {
                    expressionTimer = 0.45
                    ring(10, radius * 1.4, if (rng.nextBoolean()) LiquidTone.ENERGY else LiquidTone.ORANGE, 0.45, rad)
                }
                Expression.UNSURE -> {
                    expressionTimer = 0.3
                    val x = (rng.nextDouble() - 0.5) * rad
                    droplets += Droplet(
                        x + offsetX, rad * 0.75 + offsetY, 0.0, radius * 0.2,
                        life = 1.3,
                        tone = if (rng.nextDouble() < 0.7) LiquidTone.VIOLET else LiquidTone.ACCENT,
                        gravity = radius * 1.2,
                    )
                }
                Expression.INTENT -> {
                    // Présence affirmée : fine pulsation vert néon autour du noyau.
                    expressionTimer = 1.1
                    ring(8, radius * 0.35, LiquidTone.ENERGY, 0.45, rad * 0.9)
                }
                Expression.FOCUSED, Expression.NEUTRAL, Expression.TEASING, Expression.ALERT -> expressionTimer = 0.5
            }
        }

        // Réflexion : gouttelettes aspirées en spirale dans le vortex.
        if (vortex > 0.5) {
            spiralTimer -= dt
            if (spiralTimer <= 0) {
                spiralTimer = 0.09 - 0.05 * heat
                val a = rng.nextDouble() * PI2
                val d = rad * (1.5 + rng.nextDouble() * 0.4)
                droplets += Droplet(
                    cos(a) * d, sin(a) * d, 0.0, 0.0,
                    life = 1.2,
                    tone = heatTone(rng.nextDouble()),
                    attraction = 2.5 + 3 * heat,
                    swirl = radius * (2.5 + 4 * heat),
                )
            }
        }
    }

    /** Onde : couronne de gouttelettes et vague concentrique qui l'accompagne à la surface. */
    private fun ring(count: Int, speed: Double, tone: LiquidTone, life: Double, start: Double = 0.0) {
        val offset = rng.nextDouble() * PI2
        for (i in 0 until count) {
            val a = offset + i.toDouble() / count * PI2
            droplets += Droplet(cos(a) * start, sin(a) * start, cos(a) * speed, sin(a) * speed, life, tone)
        }
        ripples += Ripple(start, speed, life, tone)
        if (ripples.size > MAX_RIPPLES) ripples.removeAt(0)
    }

    private fun updateDroplets(dt: Double) {
        val drag = exp(-dt * DRAG)
        val absorb = radius * scale * 0.55
        for (p in droplets) {
            val d = sqrt(p.x * p.x + p.y * p.y) + 1e-3
            if (p.attraction > 0) {
                val pull = p.attraction * radius * dt * (d / radius + 0.5)
                p.vx -= p.x / d * pull
                p.vy -= p.y / d * pull
            }
            if (p.swirl != 0.0) {
                p.vx += -p.y / d * p.swirl * dt
                p.vy += p.x / d * p.swirl * dt
            }
            p.vy += p.gravity * dt
            p.vx *= drag
            p.vy *= drag
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.life -= dt
            // La goutte rappelée se refond dans la masse.
            if (p.attraction > 0 && d < absorb && p.life < p.maxLife - 0.25) p.life = 0.0
        }
        droplets.removeAll { it.life <= 0 }
        if (droplets.size > MAX_DROPLETS) droplets.subList(0, droplets.size - MAX_DROPLETS).clear()
        for (r in ripples) {
            r.age += dt
            r.life -= dt
        }
        ripples.removeAll { it.life <= 0 }
    }

    /**
     * Gouttelettes rappelées vers la masse et déjà proches : elles entrent dans le champ, ce qui
     * soulève la surface vers elles (renflement, goulot) avant la fusion. Au plus [MAX_MERGE],
     * les plus proches d'abord.
     */
    private fun selectMerging() {
        mergeCount = 0
        val rad = radius * scale
        val near = rad * 1.5
        for (p in droplets) {
            if (p.attraction <= 0) continue
            val dist = hypot(p.x - offsetX, p.y - offsetY)
            if (dist > near) continue
            var k: Int
            if (mergeCount == MAX_MERGE) {
                if (dist >= mergeD[MAX_MERGE - 1]) continue
                k = MAX_MERGE - 1
            } else {
                k = mergeCount
                mergeCount++
            }
            while (k > 0 && mergeD[k - 1] > dist) {
                mergeD[k] = mergeD[k - 1]
                mergeX[k] = mergeX[k - 1]
                mergeY[k] = mergeY[k - 1]
                mergeR2[k] = mergeR2[k - 1]
                k--
            }
            val r = radius * MERGE_SIZE * p.size * sqrt(p.alpha)
            mergeD[k] = dist
            mergeX[k] = p.x
            mergeY[k] = p.y
            mergeR2[k] = r * r
        }
    }

    /** Couleur d'énergie tirée goutte par goutte selon la chauffe : vert → orange → rouge. */
    private fun heatTone(h: Double): LiquidTone =
        if (heat < 0.5) (if (h < heat * 2) LiquidTone.ORANGE else LiquidTone.ENERGY)
        else (if (h < (heat - 0.5) * 2) LiquidTone.ALERT else LiquidTone.ORANGE)

    private fun smooth(a: Double, b: Double, x: Double): Double {
        val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    companion object {
        const val INTRO_DURATION = 1.9
        private const val PI2 = Math.PI * 2
        const val MAX_ORBITERS = 6

        /** Freinage des gouttelettes et des ondes (par seconde). */
        const val DRAG = 2.2

        /** Noyau + 6 lobes + 3 gouttes éloignées. */
        private const val BLOBS = 10
        private const val MAX_DROPLETS = 260
        private const val MAX_RIPPLES = 12

        /** Gouttelettes au plus dans le champ, et leur rayon de métaballe (fraction du rayon). */
        const val MAX_MERGE = 10
        const val MERGE_SIZE = 0.09

        /** Gouttes qui forment le pseudopode (goulot, bout). */
        private const val REACH_NECK = 8
        private const val REACH_TIP = 7

        /** Nappe : étendue des gouttes, hauteur de leur rangée et profondeur du bas (fractions de la zone). */
        private const val BAND_SPAN = 0.92
        private const val BAND_LINE = 0.45
        private const val BAND_DEPTH = 0.8
        private const val BAND_EYE_Y = -0.32
    }
}
