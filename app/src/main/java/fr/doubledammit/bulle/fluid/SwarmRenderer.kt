package fr.doubledammit.bulle.fluid

import android.graphics.Canvas
import android.graphics.Paint
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.system.EdgeLife
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Dessine le tas de pixels liquide et ses variantes (ondulation de bord). */
class SwarmRenderer {
    private companion object {
        val EYE_WHITE = 0xFFF2FFE6.toInt()
        val EYE_OUTLINE = 0xFF120A22.toInt()
    }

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
        // Nappe écrasée en haut : reflet vert néon net sur toute la crête (#18).
        if (swarm.squash > 0.8) drawBandHighlight(canvas, frame, cell)
        // Orbite de pixels verts autour du noyau (#2).
        freePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.85)
        for (i in 0 until swarm.orbiterCount) {
            val x = ((swarm.orbiters[i * 2] / swarm.cell).roundToInt() * swarm.cell).toFloat()
            val y = ((swarm.orbiters[i * 2 + 1] / swarm.cell).roundToInt() * swarm.cell).toFloat()
            canvas.drawRect(x - cell * 0.4f, y - cell * 0.4f, x + cell * 0.4f, y + cell * 0.4f, freePaint)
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

    /** Pixel le plus haut de chaque colonne de la nappe, en vert néon. */
    private fun drawBandHighlight(canvas: Canvas, frame: SwarmFrame, cell: Float) {
        val top = HashMap<Int, Float>()
        for (tone in PixelTone.entries) {
            if (tone == PixelTone.HALO) continue
            val pts = frame.pointsOf(tone)
            var i = 0
            while (i + 1 < pts.size) {
                val col = (pts[i] / cell).roundToInt()
                val y = pts[i + 1]
                val cur = top[col]
                if (cur == null || y < cur) top[col] = y
                i += 2
            }
        }
        freePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.95)
        val h = cell / 2
        for ((col, y) in top) {
            val x = col * cell
            canvas.drawRect(x - h, y - h, x + h, y + h, freePaint)
        }
    }

    /**
     * Deux yeux en pixels (grille d'un demi-pixel de fluide) au milieu du tas :
     * un sprite par expression, contour sombre, pupilles qui suivent le regard.
     */
    private fun drawEyes(canvas: Canvas, swarm: FluidSwarm) {
        val alert = swarm.heat > 0.95 && swarm.mood != BubbleMode.THINKING
        // Fermés seulement si les deux yeux le sont ; sinon chaque œil se ferme à son tour (clignement décalé).
        val base = EyeSprites.forState(swarm.mood, swarm.expression, max(swarm.eyeOpenLeft, swarm.eyeOpenRight), alert)
        // « Je te regarde » : yeux plus grands (léger zoom) quand le regard est verrouillé.
        val sprite = if (swarm.lock > 0.6 && base === EyeSprites.SOFT) EyeSprites.WIDE else base
        val hc = swarm.cell / 2
        val gap = 2.0
        // Décalage des pupilles selon le regard (un demi-pixel max).
        val px = swarm.lookX.roundToInt().coerceIn(-1, 1)
        val py = swarm.lookY.roundToInt().coerceIn(-1, 1)
        val cells = ArrayList<Triple<Double, Double, Char>>()
        // Inclinaison de la tête (curieux) : un œil un peu plus haut que l'autre.
        val tiltCells = (swarm.tilt * 1.6 * sin(swarm.time * 1.6)).roundToInt()
        val teasing = swarm.expression == Expression.TEASING && (base === EyeSprites.SOFT || base === EyeSprites.HAPPY)
        // Œil le plus plissé quand elle est taquine : celui du côté opposé à son regard en biais.
        val smirkSide = -swarm.teaseDir
        for (side in listOf(-1, 1)) {
            // Clin d'œil (tête qui dépasse) ou clignement décalé : cet œil seul est fermé (trait de paupière).
            val thisOpen = if (side < 0) swarm.eyeOpenLeft else swarm.eyeOpenRight
            val closedHere = (side > 0 && swarm.winking) || (thisOpen < 0.35 && sprite !== EyeSprites.CLOSED)
            // Paupière à mi-hauteur : œil plissé curieux, ou « mise au point » à l'entrée du regard fixe.
            val halfLid = (swarm.life.squintSide == side || thisOpen < 0.75) && (sprite === EyeSprites.SOFT || sprite === EyeSprites.WIDE)
            // Sprite de cet œil et sens de lecture (le droit est le miroir du gauche, sauf regard en biais).
            val s: List<String>
            var mirror = side > 0
            var shift = true
            when {
                closedHere -> s = sprite
                teasing && swarm.teasePhase == 1 -> {
                    // Regard en biais : pupilles sur le côté, paupières baissées, une plus que l'autre.
                    s = if (side == smirkSide) EyeSprites.SMIRK else EyeSprites.SIDE
                    mirror = swarm.teaseDir > 0
                    shift = false
                }
                // Te regarde avec un œil plissé, l'air de dire « hmm, vraiment ? ».
                teasing -> s = if (side == smirkSide) EyeSprites.FOCUS else EyeSprites.SOFT
                halfLid -> s = EyeSprites.FOCUS
                else -> s = sprite
            }
            val rows = s.size
            val cols = s[0].length
            val grid = if (closedHere) {
                Array(rows) { r ->
                    CharArray(cols) { k ->
                        when {
                            r == rows / 2 -> '#'
                            r == rows / 2 + 1 && k in 1 until cols - 1 -> '#'
                            else -> '.'
                        }
                    }
                }
            } else {
                Array(rows) { r -> CharArray(cols) { k -> s[r][if (mirror) cols - 1 - k else k] } }
            }
            if (shift) EyeSprites.shiftPupils(grid, px, py)
            val x0 = if (side < 0) -(cols + gap) * hc else gap * hc
            for (r in 0 until rows) for (k in 0 until cols) {
                val ch = grid[r][k]
                if (ch == '.') continue
                val x = Math.round((swarm.eyeCenterX + x0 + k * hc) / hc) * hc
                val y = Math.round((swarm.eyeCenterY + (r - rows / 2.0 + side * tiltCells) * hc) / hc) * hc
                cells += Triple(x, y, ch)
            }
        }
        // Contour sombre pour détacher les yeux de la masse violette ; regard verrouillé : il s'allume
        // en vert néon et pulse doucement (présence affirmée, micro-ajustements lumineux).
        val glow = swarm.lock * (0.35 + 0.2 * sin(swarm.time * 5.0))
        freePaint.color = blend(EYE_OUTLINE, Palette.NEON_GREEN, glow)
        val o = (hc * 1.5).toFloat()
        for ((x, y, _) in cells) canvas.drawRect((x - o).toFloat(), (y - o).toFloat(), (x + o).toFloat(), (y + o).toFloat(), freePaint)
        val h = (hc / 2 + 0.3).toFloat()
        for ((x, y, ch) in cells) {
            freePaint.color = when (ch) {
                'o' -> if (swarm.mood == BubbleMode.THINKING) Palette.VIOLET_DARK else Palette.METAL_DARK
                'g' -> Palette.NEON_GREEN
                else -> if (alert) Palette.ALERT else EYE_WHITE
            }
            canvas.drawRect(x.toFloat() - h, y.toFloat() - h, x.toFloat() + h, y.toFloat() + h, freePaint)
        }
        // Petites joues orangées sous les yeux : air doux.
        if (base !== EyeSprites.ERROR) {
            freePaint.color = Palette.withAlpha(Palette.ORANGE, 0.45)
            for (side in listOf(-1, 1)) {
                // Position des joues : d'après le sprite de base (les deux yeux ont la même taille).
                val bx = swarm.eyeCenterX + side * (sprite[0].length / 2.0 + gap / 2) * hc
                val by = swarm.eyeCenterY + (sprite.size / 2.0 + 1) * hc
                for (d in -1..1) {
                    val x = Math.round((bx + d * hc) / hc) * hc
                    val y = Math.round(by / hc) * hc
                    canvas.drawRect(x.toFloat() - h, y.toFloat() - h, x.toFloat() + h, y.toFloat() + h, freePaint)
                }
            }
        }
    }

    /** Mélange de deux couleurs ARGB opaques (t = 0 → a, 1 → b). */
    private fun blend(a: Int, b: Int, t: Double): Int {
        val u = t.coerceIn(0.0, 1.0)
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - u) + ((b shr shift) and 0xFF) * u).toInt() and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Tas aplati contre un bord latéral : fine ondulation de pixels verts qui pulse. */
    /**
     * Tas aplati contre un bord latéral : fine ondulation de pixels qui pulse (#21), enrichie par
     * la vie du bord ([edge]) : réveil au toucher, micro-vagues de voix, clignement de surveillance,
     * frisson d'impatience, bouderie, onde d'aplatissement, notification orange, alerte rouge, sommeil.
     */
    fun drawDockRipple(
        canvas: Canvas, width: Float, height: Float, left: Boolean, time: Double, cell: Float, alert: Boolean,
        edge: EdgeLife? = null,
    ) {
        val sleep = edge?.sleep ?: 0.0
        // Sommeil profond : souffle beaucoup plus lent et plus faible.
        val period = 1.8 + 3.5 * sleep
        val t = time * 2 * PI / period
        val glow = edge?.touchGlow ?: 0.0
        val pulse = ((0.55 + 0.45 * sin(t)) * (1 - 0.6 * sleep) * (edge?.watchBlink ?: 1.0) + 0.5 * glow).coerceIn(0.1, 1.0)
        val alarmed = alert || (edge?.alert ?: 0.0) > 0
        val sulking = (edge?.sulk ?: 0.0) > 0
        val color = when {
            alarmed -> Palette.ALERT
            sulking -> Palette.VIOLET_DEEP
            else -> Palette.NEON_GREEN
        }
        val voice = edge?.voice ?: 0.0
        val enter = ((edge?.enter ?: 0.0) / EdgeLife.ENTER_S).coerceIn(0.0, 1.0)
        val shiver = (edge?.shiver ?: 0.0) > 0
        val notifyRow = edge?.notify
        val rows = (height / cell).toInt()
        for (r in 0 until rows) {
            val y = r * cell
            // Profil de goutte aplatie : épaisse au milieu, effilée aux extrémités.
            val u = r.toDouble() / max(1, rows - 1) * 2 - 1
            val thickness = sqrt(max(0.0, 1 - u * u))
            val wave = sin(r * 0.55 - t * 2) * (1.2 + 2.0 * voice) + sin(r * 0.21 + t) * 0.8
            val cols = (thickness * (2.2 + wave * 0.6 + glow * 1.5 + enter * 3)).coerceIn(0.0, 6.0).roundToInt()
            // Frisson : les rangées tremblent d'un pixel, en alternance.
            val jitter = if (shiver && (r + (time * 30).toInt()) % 2 == 0) cell * (if (left) 1 else -1) else 0f
            // Notification : quelques rangées orange qui parcourent le bord de haut en bas.
            val notifying = notifyRow != null && kotlin.math.abs(r - notifyRow * rows) < 3
            for (k in 0..cols) {
                val x = (if (left) k * cell else width - (k + 1) * cell) + jitter
                val inner = k == 0
                freePaint.color = when {
                    inner -> Palette.withAlpha(Palette.VIOLET_DARK, 0.9)
                    notifying -> Palette.withAlpha(Palette.ORANGE, 0.95)
                    // Voix perçue : micro-vagues vert / orange sur la tranche.
                    voice > 0.15 && (r + k + (time * 8).toInt()) % 4 == 0 -> Palette.withAlpha(Palette.ORANGE, 0.5 + 0.5 * voice)
                    sulking && k % 2 == 0 -> Palette.withAlpha(Palette.LIME, 0.25)
                    else -> Palette.withAlpha(color, (pulse * (1 - k / (cols + 1.5))).coerceIn(0.12, 1.0))
                }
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
