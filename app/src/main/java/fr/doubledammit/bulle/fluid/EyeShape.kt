package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Styles de regard, choisis selon l'état et le ton de la réponse. */
enum class EyeStyle {
    /** Grands yeux ronds avec reflet (repos, promenade). */
    SOFT,

    /** Encore plus grands, pupilles dilatées (écoute, « je te regarde », curieux). */
    WIDE,

    /** Pupilles levées, paupière à peine baissée (réflexion). */
    THINK,

    /** Yeux rieurs en arc ^^ (réponse joyeuse). */
    HAPPY,

    /** Paupière vert néon à mi-hauteur, regard droit (concentré, code). */
    FOCUS,

    /** Sourcils tombants, petites pupilles basses, paupière inclinée (perplexe, « je ne sais pas »). */
    SAD,

    /** Regard en biais, paupière un peu baissée (taquine). */
    SIDE,

    /** Œil taquin plissé : paupière bien baissée, paupière basse relevée, pupille dans le coin. */
    SMIRK,

    /** Yeux > < (erreur). */
    ERROR,

    /** Paupières fermées (clignement). */
    CLOSED,
}

/**
 * Forme d'un œil vectoriel (calcul pur). Unité : demi-largeur d'un œil normal ouvert ;
 * x vers la droite de l'écran, y vers le bas, origine au centre de l'œil.
 * Le blanc visible est l'ellipse (rx, ry) moins ce qui est au-dessus de la paupière haute
 * (y < upperY + upperSlope·x) et au-dessous de la paupière basse (y > lowerY + lowerSlope·x).
 */
class EyeShape(
    val style: EyeStyle,
    val rx: Double,
    val ry: Double,
    val upperY: Double,
    val upperSlope: Double,
    val lowerY: Double,
    val lowerSlope: Double,
    val pupilX: Double,
    val pupilY: Double,
    val pupilR: Double,
    /** Liseré vert néon sur le bord de la paupière (concentré, taquin, plissé). */
    val neonLid: Boolean,
    /** Sourcil tombant (perplexe). */
    val brow: Boolean,
    /** Décalage vertical de l'œil (tête inclinée quand elle est curieuse). */
    val dy: Double,
) {
    /** Paupières jointes : on dessine le trait de l'œil fermé. */
    val closed get() = style == EyeStyle.CLOSED || upperY >= lowerY - 0.1 * ry

    /** Œil ouvert avec pupille (ni ^^, ni > <, ni fermé). */
    val hasPupil get() = !closed && style != EyeStyle.HAPPY && style != EyeStyle.ERROR
}

/** Choix du regard et calcul des formes des deux yeux d'après l'état de la masse (calcul pur). */
object EyeLook {
    /** Demi-largeur d'un œil normal, en fraction du rayon de la masse. */
    const val UNIT = 0.155

    /** Écart du centre de chaque œil au centre du regard (en unités d'œil). */
    const val SPACING = 1.62

    fun forState(mode: BubbleMode, expression: Expression, eyeOpen: Double, alert: Boolean): EyeStyle = when {
        eyeOpen < 0.35 -> EyeStyle.CLOSED
        alert -> EyeStyle.ERROR
        mode == BubbleMode.LISTENING -> EyeStyle.WIDE
        mode == BubbleMode.THINKING -> EyeStyle.THINK
        expression == Expression.UNSURE -> EyeStyle.SAD
        // Je te regarde : grands yeux ouverts, pas de « ^^ » même en parlant.
        expression == Expression.INTENT -> EyeStyle.WIDE
        // Taquine : base ronde, l'œil plissé et le regard en biais viennent ensuite.
        expression == Expression.TEASING -> EyeStyle.SOFT
        expression == Expression.FOCUSED -> EyeStyle.FOCUS
        expression == Expression.CURIOUS -> EyeStyle.WIDE
        expression == Expression.HAPPY -> EyeStyle.HAPPY
        mode == BubbleMode.SPEAKING -> EyeStyle.HAPPY
        else -> EyeStyle.SOFT
    }

    /** Alerte visible dans les yeux : chauffe maximale hors réflexion (erreur, tâche en échec). */
    fun alert(s: FluidSwarm) = s.heat > 0.95 && s.mood != BubbleMode.THINKING

    /** Style de l'œil [side] (-1 gauche, 1 droit), plissements et regard taquin compris. */
    fun styleOf(s: FluidSwarm, side: Int): EyeStyle {
        val base = forState(s.mood, s.expression, 1.0, alert(s))
        // « Je te regarde » : les yeux s'agrandissent quand le regard se verrouille.
        val main = if (s.lock > 0.6 && base == EyeStyle.SOFT) EyeStyle.WIDE else base
        val teasing = s.expression == Expression.TEASING && (base == EyeStyle.SOFT || base == EyeStyle.HAPPY)
        // L'œil le plus plissé est celui opposé au regard en biais.
        val smirkSide = -s.teaseDir
        return when {
            teasing && s.teasePhase == 1 -> if (side == smirkSide) EyeStyle.SMIRK else EyeStyle.SIDE
            // Te regarde avec un œil plissé, l'air de dire « hmm, vraiment ? ».
            teasing -> if (side == smirkSide) EyeStyle.FOCUS else EyeStyle.SOFT
            // Œil plissé curieux de la micro-vie.
            s.life.squintSide == side && (main == EyeStyle.SOFT || main == EyeStyle.WIDE) -> EyeStyle.FOCUS
            else -> main
        }
    }

    /** Forme de l'œil [side] : style, fermeture continue (clignement, clin d'œil), pupille qui suit le regard. */
    fun shape(s: FluidSwarm, side: Int): EyeShape {
        val open = if (side < 0) s.eyeOpenLeft else s.eyeOpenRight
        // Clin d'œil quand la tête dépasse du bord : l'œil droit se ferme.
        val closure = if (side > 0 && s.winking) 1.0 else (1 - open).coerceIn(0.0, 1.0)
        val tilt = side * s.tilt * 0.35 * sin(s.time * 1.6)
        return build(styleOf(s, side), closure, s.lookX, s.lookY, s.teaseDir, side, tilt)
    }

    /**
     * Forme d'un œil : [closure] 0 (ouvert) … 1 (fermé) abaisse la paupière haute et relève la
     * basse jusqu'à les joindre ; le regard ([lookX], [lookY] dans -1..1) déplace la pupille
     * sans qu'elle sorte du blanc.
     */
    fun build(style: EyeStyle, closure: Double, lookX: Double, lookY: Double, teaseDir: Int, side: Int, dy: Double = 0.0): EyeShape {
        var rx = 1.0
        var ry = 1.28
        var pupilR = 0.66
        var upper = 0.0
        var slant = 0.0
        var lower = 0.0
        var neon = false
        var brow = false
        var biasY = 0.0
        var sideways = false
        when (style) {
            EyeStyle.SOFT, EyeStyle.HAPPY, EyeStyle.ERROR -> Unit
            EyeStyle.CLOSED -> upper = 1.0
            EyeStyle.WIDE -> {
                rx = 1.1
                ry = 1.42
                pupilR = 0.72
            }
            EyeStyle.THINK -> {
                upper = 0.08
                biasY = -0.4
            }
            EyeStyle.FOCUS -> {
                upper = 0.5
                neon = true
            }
            EyeStyle.SAD -> {
                upper = 0.25
                slant = 0.35
                pupilR = 0.52
                biasY = 0.35
                brow = true
            }
            EyeStyle.SIDE -> {
                upper = 0.3
                neon = true
                sideways = true
                biasY = 0.15
            }
            EyeStyle.SMIRK -> {
                upper = 0.6
                lower = 0.2
                neon = true
                sideways = true
                biasY = 0.1
            }
        }
        val c = closure.coerceIn(0.0, 1.0)
        val coverUp = upper + (1 - upper) * c
        val coverLow = lower + (1 - lower) * c
        // Paupière haute : de -ry (ouverte) à 0,25·ry (fermée) ; basse : de ry à 0,25·ry.
        val upperY = -ry + 1.25 * ry * coverUp
        val lowerY = ry - 0.75 * ry * coverLow
        // Coin extérieur plus bas (perplexe) : l'extérieur est du côté du visage où est l'œil.
        val upperSlope = slant * side * (1 - c)
        val lowerSlope = if (lower > 0) -0.12 * side * (1 - c) else 0.0
        // Pupille : suit le regard, reste dans le blanc (centre ramené dans l'ellipse intérieure,
        // y compris en diagonale) ; en biais, collée au coin.
        val maxX = (rx - pupilR) * 0.92
        val maxY = (ry - pupilR) * 0.85
        var gx = if (sideways) teaseDir.toDouble() else lookX.coerceIn(-1.0, 1.0)
        var gy = if (sideways) biasY else (lookY + biasY).coerceIn(-1.0, 1.0)
        val reach = sqrt(gx * gx + gy * gy)
        if (reach > 1) {
            gx /= reach
            gy /= reach
        }
        return EyeShape(style, rx, ry, upperY, upperSlope, lowerY, lowerSlope, gx * maxX, gy * maxY, pupilR, neon, brow, dy)
    }
}

/**
 * Contours polygonaux d'un œil (calcul pur, réutilisable sans allocation) : ellipse ou cercle
 * découpés par les deux paupières (Sutherland–Hodgman sur deux demi-plans). Le rendu en fait
 * des chemins anticrénelés, sans masque de découpe.
 */
class EyeGeometry(private val segments: Int = 40) {
    val xs = DoubleArray(segments + 8)
    val ys = DoubleArray(segments + 8)
    var count = 0
        private set
    private val tx = DoubleArray(segments + 8)
    private val ty = DoubleArray(segments + 8)

    /** Blanc visible de l'œil [e]. */
    fun white(e: EyeShape) {
        ellipse(0.0, 0.0, e.rx, e.ry)
        clipLids(e)
    }

    /** Pupille de l'œil [e], cachée en partie par les paupières. */
    fun pupil(e: EyeShape) {
        ellipse(e.pupilX, e.pupilY, e.pupilR, e.pupilR)
        clipLids(e)
    }

    /** Cercle quelconque (reflet, iris) découpé par les paupières de [e]. */
    fun disc(e: EyeShape, cx: Double, cy: Double, r: Double) {
        ellipse(cx, cy, r, r)
        clipLids(e)
    }

    /** Aire du polygone courant. */
    fun area(): Double {
        var a = 0.0
        for (i in 0 until count) {
            val j = (i + 1) % count
            a += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return abs(a) / 2
    }

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double) {
        for (i in 0 until segments) {
            val a = i * 2 * PI / segments
            xs[i] = cx + cos(a) * rx
            ys[i] = cy + sin(a) * ry
        }
        count = segments
    }

    private fun clipLids(e: EyeShape) {
        // Garder ce qui est sous la paupière haute, puis au-dessus de la paupière basse.
        clip(e.upperY, e.upperSlope, keepBelow = true)
        clip(e.lowerY, e.lowerSlope, keepBelow = false)
    }

    private fun clip(a: Double, b: Double, keepBelow: Boolean) {
        if (count == 0) return
        var n = 0
        for (i in 0 until count) {
            val j = if (i + 1 == count) 0 else i + 1
            val di = if (keepBelow) ys[i] - (a + b * xs[i]) else (a + b * xs[i]) - ys[i]
            val dj = if (keepBelow) ys[j] - (a + b * xs[j]) else (a + b * xs[j]) - ys[j]
            if (di >= 0) {
                tx[n] = xs[i]
                ty[n] = ys[i]
                n++
            }
            if ((di >= 0) != (dj >= 0)) {
                val t = di / (di - dj)
                tx[n] = xs[i] + t * (xs[j] - xs[i])
                ty[n] = ys[i] + t * (ys[j] - ys[i])
                n++
            }
        }
        for (k in 0 until n) {
            xs[k] = tx[k]
            ys[k] = ty[k]
        }
        count = if (n < 3) 0 else n
    }
}
