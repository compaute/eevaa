package fr.doubledammit.bulle.fluid

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.system.EdgeLife
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rendu liquide pur du compagnon. La silhouette est la courbe iso-1 du champ de métaballes
 * ([FluidSwarm.field]), extraite par [LiquidContour] puis lissée en courbes de Bézier :
 * aucune grille, aucun pixel carré. Par-dessus :
 *  - halo diffus (courbes iso plus basses), corps en dégradé violet profond → métal sombre
 *    éclairé d'en haut à gauche, noyau plus dense, courants internes et filaments d'énergie ;
 *  - liseré lumineux vert néon / orange / rouge selon l'état et reflet interne de bord ;
 *  - reflet spéculaire, nappe écrasée avec crête et reflet vert néon balayé ;
 *  - ondes concentriques, gouttelettes (étirées en larmes selon leur vitesse), orbite ;
 *  - yeux vectoriels ([EyeLook]) ; goutte aplatie contre le bord ([DockSliver]).
 * Pas de flou matériel (BlurMaskFilter n'est pas accéléré avant Android 9) : les lueurs sont des
 * traits translucides superposés. Objets réutilisés d'une image à l'autre.
 */
class LiquidRenderer {
    private val contour = LiquidContour()
    private val bounds = DoubleArray(4)
    private val bodyPath = Path()
    private val workPath = Path()
    private val eyePath = Path()
    private val geom = EyeGeometry()
    private val oval = RectF()
    private val matrix = Matrix()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Dégradés en coordonnées unité (cercle de rayon 1 / diagonale -1..1), placés par matrice
    // locale (une fois par image) ou par transformation du canevas (taches répétées).
    private val bodyShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Palette.VIOLET_DEEP, Palette.VIOLET_DARK, Palette.METAL_DARK),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    )
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = bodyShader
    }

    /** Tache douce : masque d'opacité radial teinté par un filtre de couleur. */
    private val softPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(0f, 0f, SPOT, intArrayOf(MASK, CLEAR), null, Shader.TileMode.CLAMP)
    }
    private val softTint = Tint(softPaint)

    /** Liseré : plus vif en haut à gauche (lumière), plus sourd en bas à droite. */
    private val rimShader = LinearGradient(-1f, -1f, 1f, 1f, intArrayOf(MASK, 0x59FFFFFF), null, Shader.TileMode.CLAMP)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        shader = rimShader
    }
    private val rimTint = Tint(rimPaint)

    /** Reflet interne du bord (lumière renvoyée en bas à droite), visible à l'intérieur seulement. */
    private val innerShader = LinearGradient(
        -1f, -1f, 1f, 1f, intArrayOf(CLEAR, CLEAR, MASK), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
    )
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        shader = innerShader
    }
    private val innerTint = Tint(innerPaint)

    // Goutte aplatie contre le bord.
    private val dockX = FloatArray(DOCK_SAMPLES + 1)
    private val dockY = FloatArray(DOCK_SAMPLES + 1)
    private var dockShader: LinearGradient? = null
    private var dockShaderKey = 0f
    private val dockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    // ------------------------------------------------------------ Masse

    /** Dessine la masse centrée en (cx, cy), dans une zone de demi-taille (halfW, halfH). */
    fun drawSwarm(canvas: Canvas, swarm: FluidSwarm, cx: Float, cy: Float, halfW: Float, halfH: Float) {
        val big = swarm.radius.toFloat()
        val rad = (swarm.radius * swarm.scale).toFloat()
        canvas.save()
        canvas.translate(cx, cy)
        sampleField(swarm, halfW, halfH)
        val rim = rimColor(swarm)

        // Halo : deux nappes de lueur qui épousent la surface, plus larges que le corps.
        fillContour(canvas, AURA_ISO, rim, 0.05)
        fillContour(canvas, AURA2_ISO, rim, 0.08)
        drawRipples(canvas, swarm, rim, big)

        contour.extract(1.0)
        contourPath(bodyPath)
        if (contour.loopCount > 0) {
            val sheetLeft = contour.minX().toFloat()
            val sheetRight = contour.maxX().toFloat()
            drawBody(canvas, swarm, rad)
            canvas.save()
            canvas.clipPath(bodyPath)
            drawInterior(canvas, swarm, rad, big, halfW, halfH)
            canvas.restore()
            drawRim(canvas, swarm, rad, big, rim)
            if (swarm.squash > 0.3) drawSheetCrest(canvas, swarm, big, halfH, sheetLeft, sheetRight)
        }
        if (swarm.scale < 0.35) drawSeed(canvas, swarm, rim, big)
        drawOrbiters(canvas, swarm, big)
        drawDroplets(canvas, swarm, rim, big)
        if (swarm.eyesVisible) drawEyes(canvas, swarm)
        canvas.restore()
    }

    /** Échantillonne le champ sur la zone utile (bornée par la vue). */
    private fun sampleField(swarm: FluidSwarm, halfW: Float, halfH: Float) {
        swarm.fieldBounds(AURA_ISO, bounds)
        val minX = max(bounds[0], -halfW.toDouble())
        val minY = max(bounds[1], -halfH.toDouble())
        val maxX = min(bounds[2], halfW.toDouble())
        val maxY = min(bounds[3], halfH.toDouble())
        if (minX >= maxX || minY >= maxY) contour.clear() else contour.sample(swarm, minX, minY, maxX, maxY, swarm.sampleStep)
    }

    /** Boucles du contour courant lissées : courbes quadratiques passant par les milieux. */
    private fun contourPath(path: Path) {
        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD
        for (k in 0 until contour.loopCount) {
            val s = contour.loopStart(k)
            val n = contour.loopSize(k)
            path.moveTo((contour.x(s + n - 1) + contour.x(s)) / 2, (contour.y(s + n - 1) + contour.y(s)) / 2)
            for (i in 0 until n) {
                val px = contour.x(s + i)
                val py = contour.y(s + i)
                val j = if (i + 1 < n) s + i + 1 else s
                path.quadTo(px, py, (px + contour.x(j)) / 2, (py + contour.y(j)) / 2)
            }
            path.close()
        }
    }

    private fun fillContour(canvas: Canvas, iso: Double, color: Int, alpha: Double) {
        contour.extract(iso)
        if (contour.loopCount == 0) return
        contourPath(workPath)
        fillPaint.color = Palette.withAlpha(color, alpha)
        canvas.drawPath(workPath, fillPaint)
    }

    /** Corps : dégradé violet profond → violet sombre → métal sombre, lumière en haut à gauche. */
    private fun drawBody(canvas: Canvas, s: FluidSwarm, rad: Float) {
        val sq = s.squash.toFloat()
        val gx = lerp(rad * 1.65f, (s.bandHalfWidth * 1.1).toFloat(), sq)
        val gy = lerp(rad * 1.65f, (s.bandHalfHeight * 1.5).toFloat(), sq)
        matrix.setScale(gx, gy)
        matrix.postTranslate((s.eyeCenterX - 0.3 * rad * (1 - sq)).toFloat(), (s.eyeCenterY - 0.38 * rad * (1 - sq)).toFloat())
        bodyShader.setLocalMatrix(matrix)
        canvas.drawPath(bodyPath, bodyPaint)
    }

    /** Intérieur (découpé à la silhouette) : noyau dense, courants, chauffe, filaments, reflets. */
    private fun drawInterior(canvas: Canvas, s: FluidSwarm, rad: Float, big: Float, halfW: Float, halfH: Float) {
        val sq = s.squash
        val ex = s.eyeCenterX.toFloat()
        val ey = s.eyeCenterY.toFloat()

        // Noyau plus dense : là où le fluide est épais, la gelée paraît plus claire.
        if (sq < 0.95) fillContour(canvas, CORE_ISO, Palette.VIOLET_DEEP, 0.32 * (1 - sq))

        // Courants internes : deux nappes plus claires qui dérivent lentement (étirées le long de la nappe).
        val spread = 1 + sq * (s.bandHalfWidth / rad - 1) * 0.5
        for (k in 0..1) {
            val x = ex + 0.38 * rad * cos(s.time * 0.7 + k * 2.1) * spread
            val y = ey + 0.3 * rad * sin(s.time * 0.9 + k * 1.3) * (1 - sq)
            softSpot(canvas, x.toFloat(), y.toFloat(), rad * 0.42f, rad * 0.42f, 0f, Palette.VIOLET_DEEP, 0.55)
        }

        // Chauffe : le cœur rougeoie (réflexion, tâche lourde), puis vire au rouge d'alerte.
        val warm = smoothstep(0.1, 0.6, s.heat)
        if (warm > 0.01) softSpot(canvas, ex, ey, rad * 0.8f, rad * 0.8f, 0f, Palette.ORANGE, 0.45 * warm)
        if (s.danger > 0.01) softSpot(canvas, ex, ey, rad * 0.7f, rad * 0.7f, 0f, Palette.ALERT, 0.5 * s.danger)

        drawFilaments(canvas, s, rad)

        // Reflet interne du bord : lumière renvoyée en bas à droite (vert / orange selon l'état).
        val refl = Palette.mix(Palette.mix(Palette.LIME, Palette.ORANGE, s.warmth), Palette.ALERT, s.danger)
        val gx = lerp(rad * 1.3f, (s.bandHalfWidth).toFloat(), sq.toFloat())
        val gy = lerp(rad * 1.3f, (s.bandHalfHeight * 1.2).toFloat(), sq.toFloat())
        matrix.setScale(gx, gy)
        matrix.postTranslate(ex, ey)
        innerShader.setLocalMatrix(matrix)
        innerTint.set(refl)
        innerPaint.alpha = (140 * (1 - 0.6 * sq)).toInt()
        innerPaint.strokeWidth = rad * 0.32f
        canvas.drawPath(bodyPath, innerPaint)

        // Reflet spéculaire : ovale de lumière en haut à gauche et petit point brillant.
        val spec = (1 - sq).toFloat()
        if (spec > 0.05f) {
            softSpot(canvas, ex - 0.3f * rad, ey - 0.42f * rad, rad * 0.16f, rad * 0.06f, -32f, Palette.TEXT, 0.55 * spec)
            fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.6 * spec)
            canvas.drawCircle(ex - 0.12f * rad, ey - 0.56f * rad, rad * 0.035f, fillPaint)
        }

        // Nappe écrasée : reflet vert néon parallèle au bord libre, et éclat qui balaie la surface.
        if (sq > 0.01) {
            canvas.save()
            canvas.translate(0f, (-0.3 * s.bandHalfHeight).toFloat())
            strokePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.55 * sq)
            strokePaint.strokeWidth = big * 0.035f
            canvas.drawPath(bodyPath, strokePaint)
            canvas.restore()
            val sweep = (((s.time * 0.35) % 1.0) * 2 - 1).toFloat() * halfW * 1.15f
            softSpot(canvas, sweep, (0.05 * halfH).toFloat(), big * 0.5f, big * 0.11f, 0f, Palette.LIME, 0.75 * sq)
        }
    }

    /** Filaments d'énergie en spirale autour du noyau : discrets au repos, vifs et rapides en réflexion. */
    private fun drawFilaments(canvas: Canvas, s: FluidSwarm, rad: Float) {
        val alpha = (0.12 + 0.6 * s.vortex + 0.25 * s.focus) * (1 - s.squash)
        if (alpha < 0.02) return
        val color = Palette.mix(Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, (s.heat * 2).coerceIn(0.0, 1.0)), Palette.ALERT, (s.heat * 2 - 1).coerceIn(0.0, 1.0))
        strokePaint.strokeWidth = max(1f, rad * 0.045f)
        val cx = s.coreX
        val cy = s.coreY
        for (m in 0 until 3) {
            for (piece in 0 until 3) {
                workPath.rewind()
                for (k in 0..4) {
                    val u = (piece * 4 + k) / 12.0
                    val d = rad * (0.12 + 0.72 * u)
                    val a = s.flowPhase + m * 2 * PI / 3 - 2.4 * u
                    val x = (cx + cos(a) * d).toFloat()
                    val y = (cy + sin(a) * d * 0.92).toFloat()
                    if (k == 0) workPath.moveTo(x, y) else workPath.lineTo(x, y)
                }
                strokePaint.color = Palette.withAlpha(color, alpha * (0.35 + 0.3 * piece))
                canvas.drawPath(workPath, strokePaint)
            }
        }
    }

    /** Liseré lumineux : lueur extérieure en traits superposés, puis trait net plus vif en haut à gauche. */
    private fun drawRim(canvas: Canvas, s: FluidSwarm, rad: Float, big: Float, rim: Int) {
        strokePaint.color = Palette.withAlpha(rim, 0.08)
        strokePaint.strokeWidth = big * 0.15f
        canvas.drawPath(bodyPath, strokePaint)
        strokePaint.color = Palette.withAlpha(rim, 0.18)
        strokePaint.strokeWidth = big * 0.075f
        canvas.drawPath(bodyPath, strokePaint)
        val sq = s.squash.toFloat()
        matrix.setScale(lerp(rad * 1.3f, s.bandHalfWidth.toFloat(), sq), lerp(rad * 1.3f, (s.bandHalfHeight * 1.2).toFloat(), sq))
        matrix.postTranslate(s.eyeCenterX.toFloat(), s.eyeCenterY.toFloat())
        rimShader.setLocalMatrix(matrix)
        rimTint.set(rim)
        rimPaint.alpha = 240
        rimPaint.strokeWidth = max(1.2f, big * 0.032f)
        canvas.drawPath(bodyPath, rimPaint)
    }

    /** Nappe écrasée en haut : crête vert néon nette le long du haut de l'écran (#18). */
    private fun drawSheetCrest(canvas: Canvas, s: FluidSwarm, big: Float, halfH: Float, left: Float, right: Float) {
        val a = ((s.squash - 0.3) / 0.7).coerceIn(0.0, 1.0)
        val y = -halfH + big * 0.03f
        strokePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.25 * a)
        strokePaint.strokeWidth = big * 0.12f
        canvas.drawLine(left + big * 0.2f, y, right - big * 0.2f, y, strokePaint)
        strokePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.95 * a)
        strokePaint.strokeWidth = big * 0.04f
        canvas.drawLine(left + big * 0.2f, y, right - big * 0.2f, y, strokePaint)
    }

    /** Germe lumineux du lancement, qui pulse avant que la gerbe ne se rassemble. */
    private fun drawSeed(canvas: Canvas, s: FluidSwarm, rim: Int, big: Float) {
        val a = ((0.35 - s.scale) / 0.25).coerceIn(0.0, 1.0)
        val pulse = (0.85 + 0.15 * sin(s.time * 18)).toFloat()
        val x = s.coreX.toFloat()
        val y = s.coreY.toFloat()
        softSpot(canvas, x, y, big * 0.34f * pulse, big * 0.34f * pulse, 0f, rim, 0.45 * a)
        fillPaint.color = Palette.withAlpha(Palette.LIME, 0.9 * a)
        canvas.drawCircle(x, y, big * 0.06f * pulse, fillPaint)
        fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.7 * a)
        canvas.drawCircle(x - big * 0.015f, y - big * 0.015f, big * 0.022f, fillPaint)
    }

    /** Ondes concentriques qui s'étalent depuis la surface (écoute, enthousiasme, flash). */
    private fun drawRipples(canvas: Canvas, s: FluidSwarm, rim: Int, big: Float) {
        for (r in s.ripples) {
            val a = r.alpha
            val color = toneColor(r.tone, rim)
            val radius = r.radius.toFloat()
            strokePaint.color = Palette.withAlpha(color, 0.1 * a)
            strokePaint.strokeWidth = big * 0.14f * (0.5f + 0.5f * a.toFloat())
            canvas.drawCircle(0f, 0f, radius, strokePaint)
            strokePaint.color = Palette.withAlpha(color, 0.35 * a)
            strokePaint.strokeWidth = big * 0.03f
            canvas.drawCircle(0f, 0f, radius, strokePaint)
        }
    }

    /** Orbite de gouttelettes vert néon autour du noyau (#2). */
    private fun drawOrbiters(canvas: Canvas, s: FluidSwarm, big: Float) {
        for (i in 0 until s.orbiterCount) {
            val x = s.orbiters[i * 2].toFloat()
            val y = s.orbiters[i * 2 + 1].toFloat()
            fillPaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.16)
            canvas.drawCircle(x, y, big * 0.085f, fillPaint)
            fillPaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.9)
            canvas.drawCircle(x, y, big * 0.034f, fillPaint)
            fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.6)
            canvas.drawCircle(x - big * 0.01f, y - big * 0.01f, big * 0.012f, fillPaint)
        }
    }

    /**
     * Gouttelettes : gelée violette liserée de néon, ou gouttes de lumière (vert, citron, orange,
     * rouge) avec leur lueur ; étirées en larme dans le sens de leur vitesse. Encore plongées dans
     * la masse, elles n'y sont que des lueurs voilées (la gelée violette y est invisible).
     */
    private fun drawDroplets(canvas: Canvas, s: FluidSwarm, rim: Int, big: Float) {
        for (d in s.droplets) {
            val a = d.alpha
            if (a < 0.03) continue
            val r = (big * 0.05 * d.size).toFloat()
            if (s.field(d.x, d.y) >= INSIDE_ISO) {
                if (d.tone == LiquidTone.VIOLET) continue
                fillPaint.color = Palette.withAlpha(toneColor(d.tone, rim), 0.35 * a)
                canvas.drawCircle(d.x.toFloat(), d.y.toFloat(), r * 0.8f, fillPaint)
                continue
            }
            val speed = hypot(d.vx, d.vy)
            val stretch = min(2.4, 1 + speed / (big * 5)).toFloat()
            canvas.save()
            canvas.translate(d.x.toFloat(), d.y.toFloat())
            if (stretch > 1.06f) canvas.rotate((atan2(d.vy, d.vx) * 180 / PI).toFloat())
            // Larme : tête à l'avant, queue effilée derrière (volume à peu près conservé).
            val back = r * (2 * stretch - 1)
            val thin = r / sqrt(stretch)
            when (d.tone) {
                LiquidTone.VIOLET -> {
                    oval.set(-back, -thin, r, thin)
                    fillPaint.color = Palette.withAlpha(Palette.VIOLET_DEEP, a)
                    canvas.drawOval(oval, fillPaint)
                    strokePaint.color = Palette.withAlpha(Palette.NEON_GREEN, 0.55 * a)
                    strokePaint.strokeWidth = max(0.8f, big * 0.012f)
                    canvas.drawOval(oval, strokePaint)
                }
                LiquidTone.HALO -> {
                    oval.set(-back * 1.5f, -thin * 1.5f, r * 1.5f, thin * 1.5f)
                    fillPaint.color = Palette.withAlpha(rim, 0.3 * a)
                    canvas.drawOval(oval, fillPaint)
                }
                else -> {
                    val color = toneColor(d.tone, rim)
                    val g = r * 1.2f
                    oval.set(-back - g, -thin - g, r + g, thin + g)
                    fillPaint.color = Palette.withAlpha(color, 0.16 * a)
                    canvas.drawOval(oval, fillPaint)
                    oval.set(-back, -thin, r, thin)
                    fillPaint.color = Palette.withAlpha(color, 0.95 * a)
                    canvas.drawOval(oval, fillPaint)
                }
            }
            if (d.tone != LiquidTone.HALO && r > 2.5f) {
                fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.55 * a)
                canvas.drawCircle(r * 0.15f, -thin * 0.35f, r * 0.3f, fillPaint)
            }
            canvas.restore()
        }
    }

    // ------------------------------------------------------------- Yeux

    /**
     * Yeux liquides : deux flaques de lumière dans la gelée, sans contour dessiné. Chacune luit
     * de la couleur de l'humeur (cœur vif, bord plus sombre, lueur qui déborde dans la gelée),
     * porte une pupille sombre comme une bulle, un reflet mouillé sur sa surface et un ménisque
     * clair ; son bord frémit. La gelée de la masse coule par-dessus comme des paupières
     * (bourrelet violet au liseré citron ou néon). ^^ et > < sont des traits de liquide lumineux,
     * l'œil fermé une couture de gelée qui luit à peine.
     */
    private fun drawEyes(canvas: Canvas, s: FluidSwarm) {
        val u = (s.radius * EyeLook.UNIT).toFloat()
        // « Je te regarde » : la lumière des yeux pulse doucement.
        val lock = s.lock * (0.35 + 0.2 * sin(s.time * 5.0))
        val base = Palette.mix(Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, s.warmth), Palette.ALERT, s.danger)
        for (side in intArrayOf(-1, 1)) {
            val e = EyeLook.shape(s, side)
            val color = irisColor(e.style, base)
            canvas.save()
            canvas.translate((s.eyeCenterX + side * EyeLook.SPACING * u).toFloat(), (s.eyeCenterY + e.dy * u).toFloat())
            when {
                e.style == EyeStyle.ERROR -> drawErrorEye(canvas, side, u)
                e.closed -> drawSeam(canvas, color, u)
                e.style == EyeStyle.HAPPY -> drawCrescent(canvas, color, u)
                else -> drawOpenEye(canvas, e, side, color, lock, s.time, u)
            }
            if (e.sparkle) drawBubbles(canvas, side, color, s.time, u)
            canvas.restore()
        }
        // Joues : lueur orangée diffuse dans la gelée (joie, taquinerie), éteinte en alerte.
        val blush = EyeLook.blush(s)
        if (blush > 0.01) {
            for (side in intArrayOf(-1, 1)) {
                val x = (s.eyeCenterX + side * 1.4 * u).toFloat()
                val y = (s.eyeCenterY + 1.8 * u).toFloat()
                softSpot(canvas, x, y, 0.75f * u, 0.4f * u, 0f, Palette.ORANGE, (blush * 1.1).coerceAtMost(1.0))
            }
        }
    }

    /** Lumière de l'œil : celle de l'humeur (vert, orange, rouge), nuancée par l'expression. */
    private fun irisColor(style: EyeStyle, base: Int) = when (style) {
        EyeStyle.SAD -> Palette.mix(Palette.mix(base, Palette.LIME, 0.5), Palette.VIOLET_DEEP, 0.35)
        EyeStyle.INTENT -> Palette.mix(base, Palette.NEON_GREEN, 0.6)
        EyeStyle.FOCUS -> Palette.mix(base, Palette.ORANGE, 0.45)
        EyeStyle.CURIOUS, EyeStyle.SIDE, EyeStyle.SMIRK -> Palette.mix(base, Palette.LIME, 0.5)
        else -> base
    }

    /** Œil ouvert : flaque de liquide lumineux (coordonnées de [EyeShape] × unité [u], en px). */
    private fun drawOpenEye(canvas: Canvas, e: EyeShape, side: Int, color: Int, lock: Double, time: Double, u: Float) {
        geom.white(e, wobble = 0.02, phase = time * 2.2 + side * 1.3)
        if (geom.count == 0) {
            drawSeam(canvas, color, u)
            return
        }
        polygon(eyePath, u)
        val light = (e.glow + lock * 0.5).coerceAtMost(1.0)
        val rx = (e.rx * u).toFloat()
        val ry = (e.ry * u).toFloat()
        // Creux dans la gelée, puis lueur qui déborde de l'œil.
        softSpot(canvas, 0f, 0.1f * u, rx + 0.5f * u, ry + 0.45f * u, 0f, Palette.METAL_DARK, 0.55)
        softSpot(canvas, 0f, 0f, rx + 0.85f * u, ry + 0.85f * u, 0f, color, 0.25 + 0.3 * light)
        // Le liquide : fond sombre teinté, cœur lumineux autour de la pupille, lumière en bas.
        fillPaint.color = Palette.mix(color, Palette.VIOLET_DARK, 0.62)
        canvas.drawPath(eyePath, fillPaint)
        canvas.save()
        canvas.clipPath(eyePath)
        val px = (e.pupilX * u).toFloat()
        val py = (e.pupilY * u).toFloat()
        val r = (e.pupilR * u).toFloat()
        softSpot(canvas, px, py, rx * 1.05f, ry, 0f, color, 0.55 + 0.45 * light)
        softSpot(canvas, px, py + 0.45f * ry, rx * 0.8f, 0.5f * u, 0f, Palette.mix(color, Palette.LIME, 0.6), 0.5 + 0.4 * light)
        if (e.swirl) drawSwirl(canvas, px, py, r, color, time)
        // Pupille : bulle sombre aux bords fondus.
        val pr = r * e.pupilSize.toFloat()
        softSpot(canvas, px, py, pr * 1.6f, pr * 1.6f, 0f, Palette.METAL_DARK, 0.6)
        fillPaint.color = Palette.METAL_DARK
        canvas.drawCircle(px, py, pr, fillPaint)
        // Ombre de la gelée qui recouvre le haut de l'œil.
        softSpot(canvas, 0f, (e.upperY * u).toFloat(), rx * 1.4f, 0.6f * u, 0f, Palette.VIOLET_DARK, 0.65)
        // Surface mouillée : reflet courbe en haut, point brillant sur la pupille.
        workPath.rewind()
        workPath.moveTo(-0.55f * rx, -0.5f * ry)
        workPath.quadTo(-0.05f * rx, -0.86f * ry, 0.45f * rx, -0.58f * ry)
        strokePaint.color = Palette.withAlpha(Palette.TEXT, 0.5)
        strokePaint.strokeWidth = 0.13f * u
        canvas.drawPath(workPath, strokePaint)
        fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.95)
        canvas.drawCircle(px - 0.42f * r, py - 0.42f * r, 0.2f * r, fillPaint)
        fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.6)
        canvas.drawCircle(px + 0.38f * r, py + 0.36f * r, 0.09f * r, fillPaint)
        canvas.restore()
        // Ménisque : bord clair du liquide, plus vif quand elle te fixe.
        strokePaint.color = Palette.withAlpha(Palette.mix(color, Palette.TEXT, 0.35), 0.18 + 0.25 * light)
        strokePaint.strokeWidth = 0.07f * u
        canvas.drawPath(eyePath, strokePaint)
        // Gelée qui coule sur l'œil (paupières).
        gooLid(canvas, e, e.upperY, e.upperSlope, e.neonLid, e.upperY > -e.ry + 0.03, -1f, u)
        gooLid(canvas, e, e.lowerY, e.lowerSlope, e.neonLid, e.lowerY < e.ry - 0.03, 1f, u)
        if (e.tear) drawTear(canvas, e, side, color, time, u)
    }

    /**
     * Bord de la gelée qui recouvre l'œil : bourrelet violet arrondi, liseré citron (néon quand
     * l'œil est plissé) sur sa crête. [toward] : -1 pour la paupière haute, 1 pour la basse.
     */
    private fun gooLid(canvas: Canvas, e: EyeShape, y0: Double, slope: Double, neon: Boolean, visible: Boolean, toward: Float, u: Float) {
        if (!visible) return
        // (x/rx)² + ((y0 + slope·x)/ry)² = 1
        val a = 1 / (e.rx * e.rx) + slope * slope / (e.ry * e.ry)
        val b = 2 * y0 * slope / (e.ry * e.ry)
        val c = y0 * y0 / (e.ry * e.ry) - 1
        val disc = b * b - 4 * a * c
        if (disc <= 0) return
        val x1 = (-b - sqrt(disc)) / (2 * a)
        val x2 = (-b + sqrt(disc)) / (2 * a)
        val ax = (x1 * u).toFloat()
        val ay = ((y0 + slope * x1) * u).toFloat()
        val bx = (x2 * u).toFloat()
        val by = ((y0 + slope * x2) * u).toFloat()
        // Bord légèrement bombé, comme une goutte qui s'étale.
        val mx = (ax + bx) / 2
        val my = (ay + by) / 2 + toward * 0.12f * u
        workPath.rewind()
        workPath.moveTo(ax, ay)
        workPath.quadTo(mx, my, bx, by)
        strokePaint.color = Palette.VIOLET_DEEP
        strokePaint.strokeWidth = 0.42f * u
        canvas.drawPath(workPath, strokePaint)
        canvas.save()
        canvas.translate(0f, toward * -0.1f * u)
        strokePaint.color = if (neon) Palette.NEON_GREEN else Palette.withAlpha(Palette.LIME, 0.7)
        strokePaint.strokeWidth = (if (neon) 0.13f else 0.09f) * u
        canvas.drawPath(workPath, strokePaint)
        canvas.restore()
    }

    /** Tourbillon de lumière qui tourne dans l'œil pendant la réflexion. */
    private fun drawSwirl(canvas: Canvas, px: Float, py: Float, r: Float, color: Int, time: Double) {
        strokePaint.strokeWidth = r * 0.12f
        for (k in 0 until 2) {
            workPath.rewind()
            for (i in 0..8) {
                val t = i / 8.0
                val a = time * 3.2 + k * PI + t * 2.6
                val d = r * (0.35 + 0.55 * t)
                val x = (px + cos(a) * d).toFloat()
                val y = (py + sin(a) * d).toFloat()
                if (i == 0) workPath.moveTo(x, y) else workPath.lineTo(x, y)
            }
            strokePaint.color = Palette.withAlpha(Palette.mix(color, Palette.TEXT, 0.4), 0.55)
            canvas.drawPath(workPath, strokePaint)
        }
    }

    /** Larme liquide qui perle au coin extérieur, glisse un peu puis s'efface (cycle de 3,2 s). */
    private fun drawTear(canvas: Canvas, e: EyeShape, side: Int, color: Int, time: Double, u: Float) {
        val p = (time % 3.2) / 3.2
        val grow = (p / 0.5).coerceIn(0.0, 1.0)
        val slide = ((p - 0.5) / 0.5).coerceIn(0.0, 1.0)
        val alpha = 0.9 * (1 - slide)
        if (alpha < 0.02) return
        val x = (side * e.rx * 0.72 * u).toFloat()
        val y = ((e.lowerY + 0.15 + slide * 1.1) * u).toFloat()
        val r = (0.2 * grow + 0.02).toFloat() * u
        workPath.rewind()
        workPath.moveTo(x, y - r * 2.2f)
        workPath.quadTo(x + r * 1.1f, y - r * 0.4f, x, y + r)
        workPath.quadTo(x - r * 1.1f, y - r * 0.4f, x, y - r * 2.2f)
        workPath.close()
        softSpot(canvas, x, y, r * 2.2f, r * 2.2f, 0f, color, alpha * 0.4)
        fillPaint.color = Palette.withAlpha(Palette.mix(color, Palette.TEXT, 0.5), alpha * 0.9)
        canvas.drawPath(workPath, fillPaint)
        fillPaint.color = Palette.withAlpha(Palette.TEXT, alpha)
        canvas.drawCircle(x - r * 0.3f, y - r * 0.2f, r * 0.28f, fillPaint)
    }

    /** Trait de liquide lumineux : halo, corps coloré, reflet clair décalé vers le haut. */
    private fun liquidStroke(canvas: Canvas, path: Path, color: Int, u: Float, width: Float) {
        strokePaint.color = Palette.withAlpha(color, 0.22)
        strokePaint.strokeWidth = width * 2.4f * u
        canvas.drawPath(path, strokePaint)
        strokePaint.color = Palette.mix(color, Palette.VIOLET_DARK, 0.25)
        strokePaint.strokeWidth = width * u
        canvas.drawPath(path, strokePaint)
        canvas.save()
        canvas.translate(0f, -width * 0.18f * u)
        strokePaint.color = Palette.withAlpha(Palette.mix(color, Palette.TEXT, 0.55), 0.9)
        strokePaint.strokeWidth = width * 0.32f * u
        canvas.drawPath(path, strokePaint)
        canvas.restore()
    }

    /** Œil rieur : croissant ^ de liquide lumineux. */
    private fun drawCrescent(canvas: Canvas, color: Int, u: Float) {
        workPath.rewind()
        workPath.moveTo(-0.95f * u, 0.45f * u)
        workPath.quadTo(0f, -1.3f * u, 0.95f * u, 0.45f * u)
        liquidStroke(canvas, workPath, color, u, 0.42f)
    }

    /** Œil fermé : couture de gelée qui luit à peine. */
    private fun drawSeam(canvas: Canvas, color: Int, u: Float) {
        workPath.rewind()
        workPath.moveTo(-0.95f * u, 0.12f * u)
        workPath.quadTo(0f, 0.62f * u, 0.95f * u, 0.12f * u)
        strokePaint.color = Palette.VIOLET_DEEP
        strokePaint.strokeWidth = 0.4f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.withAlpha(color, 0.75)
        strokePaint.strokeWidth = 0.12f * u
        canvas.drawPath(workPath, strokePaint)
    }

    /** Yeux > < d'erreur : chevrons de liquide rouge lumineux. */
    private fun drawErrorEye(canvas: Canvas, side: Int, u: Float) {
        val k = -side * u
        workPath.rewind()
        workPath.moveTo(-0.75f * k, -0.8f * u)
        workPath.lineTo(0.75f * k, 0f)
        workPath.lineTo(-0.75f * k, 0.8f * u)
        liquidStroke(canvas, workPath, Palette.ALERT, u, 0.4f)
    }

    /** Joie : petites bulles lumineuses qui montent au-dessus des yeux et éclatent. */
    private fun drawBubbles(canvas: Canvas, side: Int, color: Int, time: Double, u: Float) {
        for (k in 0..2) {
            val p = ((time * 0.7 + k / 3.0 + (side + 1) * 0.17) % 1.0)
            val x = ((side * (1.0 + 0.35 * k) + 0.15 * sin(time * 3 + k)) * u).toFloat()
            val y = ((-0.6 - 1.4 * p) * u).toFloat()
            val r = ((0.1 + 0.1 * (k % 2)) * (1 - p * 0.4) * u).toFloat()
            val a = sin(p * PI)
            softSpot(canvas, x, y, r * 2.2f, r * 2.2f, 0f, color, 0.4 * a)
            strokePaint.color = Palette.withAlpha(Palette.mix(color, Palette.TEXT, 0.5), 0.85 * a)
            strokePaint.strokeWidth = 0.06f * u
            canvas.drawCircle(x, y, r, strokePaint)
            fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.8 * a)
            canvas.drawCircle(x - r * 0.35f, y - r * 0.35f, r * 0.25f, fillPaint)
        }
    }

    private fun polygon(path: Path, u: Float) {
        path.rewind()
        for (i in 0 until geom.count) {
            val x = geom.xs[i].toFloat() * u
            val y = geom.ys[i].toFloat() * u
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    // ------------------------------------------------- Repli sur un bord

    /**
     * Goutte aplatie contre un bord latéral (#21) : profil lisse épais au milieu, effilé aux bouts,
     * parcouru de vagues, avec liseré lumineux, éclats de voix orange, notification qui descend
     * le bord, bouderie terne, frisson, sommeil (voir [DockSliver]).
     */
    fun drawDock(canvas: Canvas, width: Float, height: Float, left: Boolean, time: Double, alert: Boolean, edge: EdgeLife?) {
        if (width <= 0f || height <= 0f) return
        for (k in 0..DOCK_SAMPLES) {
            val u = k.toDouble() / DOCK_SAMPLES * 2 - 1
            val t = (DockSliver.thickness(u, time, edge) * width).toFloat()
            dockX[k] = if (left) t else width - t
            dockY[k] = ((u + 1) / 2 * height).toFloat()
        }
        val edgeX = if (left) 0f else width
        // Corps : de la tranche de l'écran au bord libre, lissé.
        bodyPath.rewind()
        bodyPath.moveTo(edgeX, 0f)
        bodyPath.lineTo(dockX[0], dockY[0])
        dockCurve(bodyPath)
        bodyPath.lineTo(edgeX, height)
        bodyPath.close()
        val key = if (left) width else -width
        if (dockShader == null || dockShaderKey != key) {
            dockShaderKey = key
            dockShader = LinearGradient(
                edgeX, 0f, if (left) width * 0.6f else width * 0.4f, 0f,
                intArrayOf(Palette.VIOLET_DARK, Palette.VIOLET_DEEP),
                null, Shader.TileMode.CLAMP,
            )
        }
        dockPaint.shader = dockShader
        canvas.drawPath(bodyPath, dockPaint)
        val pulse = DockSliver.pulse(time, edge)
        val color = when (DockSliver.tone(alert, edge)) {
            LiquidTone.ALERT -> Palette.ALERT
            LiquidTone.VIOLET -> Palette.VIOLET_DEEP
            else -> Palette.NEON_GREEN
        }
        // Lueur intérieure : la gelée s'illumine de la couleur de son humeur, au rythme du halo.
        fillPaint.color = Palette.withAlpha(color, 0.18 * pulse)
        canvas.drawPath(bodyPath, fillPaint)

        // Bord libre : liseré qui respire, teinté selon l'humeur.
        workPath.rewind()
        workPath.moveTo(dockX[0], dockY[0])
        dockCurve(workPath)
        strokePaint.color = Palette.withAlpha(color, 0.12 * pulse)
        strokePaint.strokeWidth = width * 0.34f
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.withAlpha(color, 0.25 * pulse)
        strokePaint.strokeWidth = width * 0.15f
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.withAlpha(color, 0.35 + 0.6 * pulse)
        strokePaint.strokeWidth = max(1.2f, width * 0.06f)
        canvas.drawPath(workPath, strokePaint)
        // Bouderie : reflet citron terne à l'intérieur.
        if ((edge?.sulk ?: 0.0) > 0) {
            canvas.save()
            canvas.translate(if (left) -width * 0.12f else width * 0.12f, 0f)
            strokePaint.color = Palette.withAlpha(Palette.LIME, 0.25)
            strokePaint.strokeWidth = max(1f, width * 0.04f)
            canvas.drawPath(workPath, strokePaint)
            canvas.restore()
        }

        // Voix perçue : éclats orange qui courent sur le bord libre.
        val voice = edge?.voice ?: 0.0
        if (voice > 0.15) {
            for (g in 0 until 3) {
                val p = (time * 0.6 + g / 3.0) % 1.0
                dockDrop(canvas, p, width, height, left, time, edge, Palette.ORANGE, 0.5 + 0.5 * voice, 0.07f)
            }
        }
        // Notification : goutte orange lumineuse qui descend le long du bord.
        DockSliver.notifyAt(edge)?.let { n ->
            val p = (n + 1) / 2
            dockDrop(canvas, p, width, height, left, time, edge, Palette.ORANGE, 0.25, 0.3f)
            dockDrop(canvas, p, width, height, left, time, edge, Palette.ORANGE, 0.95, 0.11f)
        }
        // Gouttelettes qui perlent un instant au bord puis y retombent.
        for (k in 0 until 3) {
            val p = 0.5 + 0.42 * sin(time * 0.3 + k * 2.1)
            val lift = (0.5 + 0.5 * sin(time * 1.7 + k * 1.3)).toFloat()
            val u = p * 2 - 1
            val t = (DockSliver.thickness(u, time, edge) * width).toFloat() + width * (0.08f + 0.14f * lift)
            fillPaint.color = Palette.withAlpha(color, 0.3 * pulse * (1 - lift))
            canvas.drawCircle(if (left) t else width - t, (p * height).toFloat(), width * 0.05f, fillPaint)
        }
    }

    private fun dockCurve(path: Path) {
        for (k in 1 until DOCK_SAMPLES) {
            path.quadTo(dockX[k], dockY[k], (dockX[k] + dockX[k + 1]) / 2, (dockY[k] + dockY[k + 1]) / 2)
        }
        path.lineTo(dockX[DOCK_SAMPLES], dockY[DOCK_SAMPLES])
    }

    /** Goutte de lumière posée sur le bord libre, à la position [p] (0 en haut … 1 en bas). */
    private fun dockDrop(
        canvas: Canvas, p: Double, width: Float, height: Float, left: Boolean, time: Double, edge: EdgeLife?,
        color: Int, alpha: Double, size: Float,
    ) {
        val t = (DockSliver.thickness(p * 2 - 1, time, edge) * width).toFloat()
        fillPaint.color = Palette.withAlpha(color, alpha)
        canvas.drawCircle(if (left) t else width - t, (p * height).toFloat(), width * size, fillPaint)
    }

    // --------------------------------------------------------- Outils

    /** Tache douce (dégradé radial teinté), placée par la transformation du canevas. */
    private fun softSpot(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, angle: Float, color: Int, alpha: Double) {
        if (rx <= 0f || ry <= 0f) return
        softTint.set(color)
        softPaint.alpha = (alpha.coerceIn(0.0, 1.0) * 255).toInt()
        canvas.save()
        canvas.translate(x, y)
        if (angle != 0f) canvas.rotate(angle)
        canvas.scale(rx / SPOT, ry / SPOT)
        canvas.drawCircle(0f, 0f, SPOT, softPaint)
        canvas.restore()
    }

    private fun rimColor(s: FluidSwarm) = Palette.mix(Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, s.warmth), Palette.ALERT, s.danger)

    private fun toneColor(t: LiquidTone, rim: Int) = when (t) {
        LiquidTone.ENERGY -> Palette.NEON_GREEN
        LiquidTone.ACCENT -> Palette.LIME
        LiquidTone.HALO -> rim
        LiquidTone.VIOLET -> Palette.VIOLET_DEEP
        LiquidTone.ORANGE -> Palette.ORANGE
        LiquidTone.ALERT -> Palette.ALERT
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun smoothstep(a: Double, b: Double, x: Double): Double {
        val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    /**
     * Teinte d'un masque d'opacité blanc. Les filtres (immuables) sont gardés par couleur : pas
     * d'allocation en régime établi, seulement pendant les transitions de teinte.
     */
    private class Tint(private val paint: Paint) {
        private var color = 0

        fun set(c: Int) {
            val opaque = c or 0xFF000000.toInt()
            if (opaque == color && paint.colorFilter != null) return
            color = opaque
            var filter = FILTERS[opaque]
            if (filter == null) {
                if (FILTERS.size >= MAX_FILTERS) FILTERS.clear()
                filter = PorterDuffColorFilter(opaque, PorterDuff.Mode.SRC_IN)
                FILTERS[opaque] = filter
            }
            paint.colorFilter = filter
        }
    }

    private companion object {
        /** Seuils du halo (plus large que le corps) et du noyau dense. */
        const val AURA_ISO = 0.55
        const val AURA2_ISO = 0.78
        const val CORE_ISO = 2.3

        /** Au-delà de ce seuil, une gouttelette est encore dans la masse. */
        const val INSIDE_ISO = 1.15
        const val DOCK_SAMPLES = 32

        /** Rayon de référence des taches douces (assez grand pour un tracé fin une fois réduit). */
        const val SPOT = 64f

        /** Masque d'opacité (teinté ensuite par un filtre de couleur de la palette). */
        val MASK = 0xFFFFFFFF.toInt()
        const val CLEAR = 0x00FFFFFF

        /** Filtres de teinte partagés (dessin sur le fil principal uniquement). */
        val FILTERS = HashMap<Int, PorterDuffColorFilter>()
        const val MAX_FILTERS = 32
    }
}
