package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Styles de regard, choisis selon l'état et le ton de la réponse : chacun a sa forme propre. */
enum class EyeStyle {
    /** Yeux doux en amande haute, iris lumineux, sourcils détendus (repos, promenade, parole neutre). */
    SOFT,

    /** Grands yeux ronds, blanc bien visible, pupilles dilatées, sourcils levés (écoute). */
    WIDE,

    /** Regard fixe : paupière haute posée à plat, gros iris, pupille serrée, sourcils bas et droits (« je te regarde »). */
    INTENT,

    /** Curieux : un œil grand ouvert sous un sourcil très levé, l'autre plus petit et plissé. */
    CURIOUS,

    /** Réflexion : pupilles levées, un sourcil haut, l'autre bas, paupières un peu baissées. */
    THINK,

    /** Yeux rieurs en arc ^^ avec étincelles (réponse joyeuse). */
    HAPPY,

    /** Concentré : yeux plissés (paupières haute et basse), liseré néon, sourcils froncés vers le centre. */
    FOCUS,

    /** Perplexe / un peu triste : grands iris mouillés, paupières tombantes, sourcils inquiets, petite larme. */
    SAD,

    /** Regard en biais, paupière un peu baissée, sourcil levé (taquine). */
    SIDE,

    /** Œil taquin plissé : paupière bien baissée, paupière basse relevée, sourcil bas. */
    SMIRK,

    /** Yeux > < sous des sourcils froncés (erreur). */
    ERROR,

    /** Paupières fermées (clignement). */
    CLOSED,
}

/**
 * Forme d'un œil vectoriel (calcul pur). Unité : demi-largeur d'un œil normal ouvert ;
 * x vers la droite de l'écran, y vers le bas, origine au centre de l'œil.
 * Le blanc visible est l'ellipse (rx, ry) moins ce qui est au-dessus de la paupière haute
 * (y < upperY + upperSlope·x) et au-dessous de la paupière basse (y > lowerY + lowerSlope·x).
 * L'iris est le disque (pupilX, pupilY, pupilR) ; la pupille en occupe la fraction [pupilSize].
 * Le sourcil va du bout intérieur (côté nez) au bout extérieur, à [browInner] / [browOuter]
 * au-dessus du haut de l'œil, bombé de [browArch].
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
    /** Sourcil visible et sa position. */
    val brow: Boolean,
    /** Décalage vertical de l'œil (tête inclinée quand elle est curieuse). */
    val dy: Double,
    val pupilSize: Double = 0.45,
    val browInner: Double = 0.45,
    val browOuter: Double = 0.45,
    val browArch: Double = 0.15,
    /** Opacité du sourcil 0..1 (discret au repos, net quand l'expression est marquée). */
    val browAlpha: Double = 0.5,
    /** Œil mouillé (larme qui perle au coin, reflet sur la paupière basse). */
    val tear: Boolean = false,
    /** Étincelles autour de l'œil (joie). */
    val sparkle: Boolean = false,
) {
    /** Paupières jointes : on dessine le trait de l'œil fermé. */
    val closed get() = style == EyeStyle.CLOSED || upperY >= lowerY - 0.1 * ry

    /** Œil ouvert avec iris (ni ^^, ni > <, ni fermé). */
    val hasPupil get() = !closed && style != EyeStyle.HAPPY && style != EyeStyle.ERROR
}

/** Formes de bouche : elle change d'une expression à l'autre et bouge quand Bulle parle. */
enum class MouthKind { SMILE, GRIN, OPEN_O, FLAT, FROWN, SMIRK, WAVY, ZIGZAG }

/**
 * Petite bouche sous les yeux (calcul pur). Unités d'œil : [width] largeur totale, [open]
 * ouverture 0 (trait) … 1 (grande ouverte), [offsetX] décalage latéral, [lift] côté relevé
 * pour la moue taquine (-1 gauche, 1 droite).
 */
class MouthShape(val kind: MouthKind, val width: Double, val open: Double, val offsetX: Double = 0.0, val lift: Int = 0)

/** Choix du regard et calcul des formes des yeux et de la bouche d'après l'état de la masse (calcul pur). */
object EyeLook {
    /** Demi-largeur d'un œil normal, en fraction du rayon de la masse. */
    const val UNIT = 0.165

    /** Écart du centre de chaque œil au centre du regard (en unités d'œil). */
    const val SPACING = 1.58

    /** Hauteur de la bouche sous le centre des yeux (en unités d'œil). */
    const val MOUTH_Y = 2.45

    fun forState(mode: BubbleMode, expression: Expression, eyeOpen: Double, alert: Boolean): EyeStyle = when {
        eyeOpen < 0.35 -> EyeStyle.CLOSED
        alert -> EyeStyle.ERROR
        mode == BubbleMode.LISTENING -> EyeStyle.WIDE
        mode == BubbleMode.THINKING -> EyeStyle.THINK
        expression == Expression.UNSURE -> EyeStyle.SAD
        expression == Expression.INTENT -> EyeStyle.INTENT
        // Taquine : base douce, l'œil plissé et le regard en biais viennent ensuite.
        expression == Expression.TEASING -> EyeStyle.SOFT
        expression == Expression.FOCUSED -> EyeStyle.FOCUS
        expression == Expression.CURIOUS -> EyeStyle.CURIOUS
        expression == Expression.HAPPY -> EyeStyle.HAPPY
        else -> EyeStyle.SOFT
    }

    /** Alerte visible dans les yeux : chauffe maximale hors réflexion (erreur, tâche en échec). */
    fun alert(s: FluidSwarm) = s.heat > 0.95 && s.mood != BubbleMode.THINKING

    /** Style de l'œil [side] (-1 gauche, 1 droit), plissements et regard taquin compris. */
    fun styleOf(s: FluidSwarm, side: Int): EyeStyle {
        val base = forState(s.mood, s.expression, 1.0, alert(s))
        // « Je te regarde » : le regard se fixe dès que le verrouillage est franc.
        val main = if (s.lock > 0.6 && base == EyeStyle.SOFT) EyeStyle.INTENT else base
        val teasing = s.expression == Expression.TEASING && (base == EyeStyle.SOFT || base == EyeStyle.HAPPY)
        // L'œil le plus plissé est celui opposé au regard en biais.
        val smirkSide = -s.teaseDir
        return when {
            teasing && s.teasePhase == 1 -> if (side == smirkSide) EyeStyle.SMIRK else EyeStyle.SIDE
            // Te regarde avec un œil plissé, l'air de dire « hmm, vraiment ? ».
            teasing -> if (side == smirkSide) EyeStyle.SMIRK else EyeStyle.INTENT
            // Œil plissé curieux de la micro-vie.
            s.life.squintSide == side && (main == EyeStyle.SOFT || main == EyeStyle.WIDE) -> EyeStyle.FOCUS
            else -> main
        }
    }

    /** Forme de l'œil [side] : style, fermeture continue (clignement, clin d'œil), iris qui suit le regard. */
    fun shape(s: FluidSwarm, side: Int): EyeShape {
        val open = if (side < 0) s.eyeOpenLeft else s.eyeOpenRight
        // Clin d'œil quand la tête dépasse du bord : l'œil droit se ferme.
        val closure = if (side > 0 && s.winking) 1.0 else (1 - open).coerceIn(0.0, 1.0)
        val tilt = side * s.tilt * 0.35 * sin(s.time * 1.6)
        return build(styleOf(s, side), closure, s.lookX, s.lookY, s.teaseDir, side, tilt)
    }

    /**
     * Forme d'un œil : [closure] 0 (ouvert) … 1 (fermé) abaisse la paupière haute et relève la
     * basse jusqu'à les joindre ; le regard ([lookX], [lookY] dans -1..1) déplace l'iris
     * sans qu'il sorte du blanc. Chaque style a sa silhouette, son iris et son sourcil.
     */
    fun build(style: EyeStyle, closure: Double, lookX: Double, lookY: Double, teaseDir: Int, side: Int, dy: Double = 0.0): EyeShape {
        var rx = 1.0
        var ry = 1.25
        var irisR = 0.74
        var pupil = 0.45
        var upper = 0.0
        var slant = 0.0
        var lower = 0.0
        var neon = false
        var biasY = 0.0
        var sideways = false
        // Sourcil : intérieur, extérieur, bombé, opacité.
        var bi = 0.45
        var bo = 0.45
        var ba = 0.15
        var bAlpha = 0.45
        var tear = false
        var sparkle = false
        when (style) {
            EyeStyle.SOFT -> Unit
            EyeStyle.CLOSED -> upper = 1.0
            EyeStyle.WIDE -> {
                rx = 1.14
                ry = 1.46
                irisR = 0.62
                pupil = 0.52
                bi = 0.85
                bo = 0.75
                ba = 0.3
                bAlpha = 0.85
            }
            EyeStyle.INTENT -> {
                rx = 1.06
                ry = 1.2
                irisR = 0.82
                pupil = 0.28
                upper = 0.14
                bi = 0.28
                bo = 0.42
                ba = 0.0
                bAlpha = 0.95
            }
            EyeStyle.CURIOUS -> if (side > 0) {
                // L'œil « intrigué » : grand ouvert, sourcil très haut.
                rx = 1.16
                ry = 1.5
                irisR = 0.7
                pupil = 0.5
                bi = 0.9
                bo = 1.05
                ba = 0.35
                bAlpha = 0.95
            } else {
                rx = 0.9
                ry = 1.05
                irisR = 0.66
                upper = 0.22
                bi = 0.25
                bo = 0.3
                ba = 0.05
                bAlpha = 0.9
            }
            EyeStyle.THINK -> {
                upper = 0.16
                biasY = -0.45
                if (side < 0) {
                    bi = 0.8
                    bo = 0.65
                    ba = 0.3
                } else {
                    bi = 0.3
                    bo = 0.4
                    ba = 0.0
                }
                bAlpha = 0.9
            }
            EyeStyle.HAPPY -> {
                bi = 0.8
                bo = 0.75
                ba = 0.3
                bAlpha = 0.85
                sparkle = true
            }
            EyeStyle.FOCUS -> {
                upper = 0.48
                lower = 0.16
                neon = true
                irisR = 0.78
                pupil = 0.34
                bi = 0.08
                bo = 0.5
                ba = -0.05
                bAlpha = 1.0
            }
            EyeStyle.SAD -> {
                upper = 0.2
                slant = 0.38
                irisR = 0.84
                pupil = 0.56
                biasY = 0.3
                bi = 0.9
                bo = 0.18
                ba = -0.1
                bAlpha = 1.0
                tear = true
            }
            EyeStyle.SIDE -> {
                upper = 0.3
                neon = true
                sideways = true
                biasY = 0.15
                bi = 0.65
                bo = 0.85
                ba = 0.25
                bAlpha = 0.95
            }
            EyeStyle.SMIRK -> {
                upper = 0.6
                lower = 0.22
                neon = true
                sideways = true
                biasY = 0.1
                bi = 0.12
                bo = 0.28
                ba = 0.0
                bAlpha = 1.0
            }
            EyeStyle.ERROR -> {
                bi = 0.0
                bo = 0.6
                ba = -0.05
                bAlpha = 1.0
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
        // Iris : suit le regard, reste dans le blanc (centre ramené dans l'ellipse intérieure,
        // y compris en diagonale) ; en biais, collé au coin.
        val maxX = (rx - irisR) * 0.92
        val maxY = (ry - irisR) * 0.85
        var gx = if (sideways) teaseDir.toDouble() else lookX.coerceIn(-1.0, 1.0)
        var gy = if (sideways) biasY else (lookY + biasY).coerceIn(-1.0, 1.0)
        val reach = sqrt(gx * gx + gy * gy)
        if (reach > 1) {
            gx /= reach
            gy /= reach
        }
        return EyeShape(
            style, rx, ry, upperY, upperSlope, lowerY, lowerSlope, gx * maxX, gy * maxY, irisR, neon,
            brow = style != EyeStyle.CLOSED, dy = dy, pupilSize = pupil,
            browInner = bi, browOuter = bo, browArch = ba, browAlpha = bAlpha, tear = tear, sparkle = sparkle,
        )
    }

    /**
     * Bouche selon l'état : sourire au repos, « o » à l'écoute (s'ouvre avec la voix), vague en
     * réflexion, grand sourire joyeux, moue triste, moue en coin taquine, trait concentré,
     * zigzag d'erreur ; quand elle parle, la bouche s'ouvre et se ferme en rythme.
     */
    fun mouth(s: FluidSwarm): MouthShape {
        val talk = if (s.mood == BubbleMode.SPEAKING) 0.5 + 0.5 * sin(s.time * 11) * sin(s.time * 4.3 + 1.0) else 0.0
        val talking = talk.coerceIn(0.0, 1.0)
        return when {
            alert(s) -> MouthShape(MouthKind.ZIGZAG, 1.4, 0.0)
            s.mood == BubbleMode.THINKING -> MouthShape(MouthKind.WAVY, 1.1, 0.0, offsetX = 0.35)
            s.mood == BubbleMode.LISTENING -> MouthShape(MouthKind.OPEN_O, 0.5 + 0.4 * s.level, 0.4 + 0.6 * s.level)
            s.expression == Expression.UNSURE -> MouthShape(MouthKind.FROWN, 1.2, 0.35 * talking)
            s.expression == Expression.TEASING -> MouthShape(MouthKind.SMIRK, 1.2, 0.3 * talking, offsetX = 0.15 * s.teaseDir, lift = s.teaseDir)
            s.expression == Expression.HAPPY -> MouthShape(MouthKind.GRIN, 1.7, 0.55 + 0.45 * talking)
            s.expression == Expression.FOCUSED -> MouthShape(MouthKind.FLAT, 0.9, 0.3 * talking, offsetX = -0.2)
            s.expression == Expression.CURIOUS -> MouthShape(MouthKind.OPEN_O, 0.55, 0.55, offsetX = 0.3)
            s.expression == Expression.INTENT || s.lock > 0.6 -> MouthShape(MouthKind.FLAT, 1.05, 0.45 * talking)
            s.mood == BubbleMode.SPEAKING -> MouthShape(MouthKind.SMILE, 1.25, 0.15 + 0.65 * talking)
            else -> MouthShape(MouthKind.SMILE, 1.05, 0.0)
        }
    }

    /** Intensité des joues orangées 0..1 selon l'humeur (rosissent de joie, s'éteignent en alerte). */
    fun blush(s: FluidSwarm): Double = when {
        alert(s) -> 0.0
        s.expression == Expression.HAPPY -> 0.7
        s.expression == Expression.TEASING -> 0.55
        s.expression == Expression.UNSURE -> 0.15
        s.expression == Expression.FOCUSED || s.mood == BubbleMode.THINKING -> 0.2
        else -> 0.38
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
