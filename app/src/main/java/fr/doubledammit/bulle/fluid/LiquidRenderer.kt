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

    // ------------------------------------------------------------- Visage

    /**
     * Visage vectoriel au milieu de la masse : yeux en amande lumineux (orbite sombre, blanc
     * ombré sous la paupière, iris coloré selon l'humeur avec pupille et deux reflets, trait de
     * cils), sourcils qui changent de forme avec chaque expression, joues qui rosissent, petite
     * bouche qui change d'expression et bouge quand elle parle ; ^^ rieurs avec étincelles,
     * > < d'erreur, larme qui perle quand elle est triste.
     */
    private fun drawEyes(canvas: Canvas, s: FluidSwarm) {
        val u = (s.radius * EyeLook.UNIT).toFloat()
        val alert = EyeLook.alert(s)
        // « Je te regarde » : le contour des yeux s'allume en vert néon et pulse doucement.
        val glow = s.lock * (0.35 + 0.2 * sin(s.time * 5.0))
        val base = Palette.mix(Palette.mix(Palette.NEON_GREEN, Palette.ORANGE, s.warmth), Palette.ALERT, s.danger)
        val pupilColor = if (s.mood == BubbleMode.THINKING) Palette.VIOLET_DARK else Palette.METAL_DARK
        for (side in intArrayOf(-1, 1)) {
            val e = EyeLook.shape(s, side)
            canvas.save()
            canvas.translate((s.eyeCenterX + side * EyeLook.SPACING * u).toFloat(), (s.eyeCenterY + e.dy * u).toFloat())
            when {
                e.style == EyeStyle.ERROR -> drawErrorEye(canvas, side, u)
                e.closed -> drawArcEye(canvas, side, 0.12f, 0.62f, u)
                e.style == EyeStyle.HAPPY -> drawArcEye(canvas, side, 0.45f, -1.3f, u)
                else -> drawOpenEye(canvas, e, side, irisColor(e.style, base), pupilColor, glow, s.time, u)
            }
            if (e.brow) drawBrow(canvas, e, side, if (alert) Palette.ALERT else Palette.LIME, u)
            if (e.sparkle) drawSparkle(canvas, side, s.time, u)
            canvas.restore()
        }
        // Joues : rosissent de joie, s'éteignent en alerte.
        val blush = EyeLook.blush(s)
        if (blush > 0.01) {
            for (side in intArrayOf(-1, 1)) {
                val x = (s.eyeCenterX + side * 1.4 * u).toFloat()
                val y = (s.eyeCenterY + 1.8 * u).toFloat()
                softSpot(canvas, x, y, 0.75f * u, 0.4f * u, 0f, Palette.ORANGE, (blush * 1.3).coerceAtMost(1.0))
            }
        }
        drawMouth(canvas, s, EyeLook.mouth(s), u)
    }

    /** Teinte de l'iris : celle de l'humeur (vert, orange, rouge), nuancée par l'expression. */
    private fun irisColor(style: EyeStyle, base: Int) = when (style) {
        EyeStyle.SAD -> Palette.mix(Palette.mix(base, Palette.LIME, 0.5), Palette.VIOLET_DEEP, 0.3)
        EyeStyle.INTENT -> Palette.mix(base, Palette.NEON_GREEN, 0.6)
        EyeStyle.FOCUS -> Palette.mix(base, Palette.ORANGE, 0.4)
        EyeStyle.CURIOUS -> Palette.mix(base, Palette.LIME, 0.6)
        EyeStyle.SIDE, EyeStyle.SMIRK -> Palette.mix(base, Palette.LIME, 0.35)
        else -> base
    }

    /** Œil ouvert (coordonnées de [EyeShape] multipliées par l'unité [u], en px). */
    private fun drawOpenEye(canvas: Canvas, e: EyeShape, side: Int, iris: Int, pupilColor: Int, glow: Double, time: Double, u: Float) {
        geom.white(e)
        if (geom.count == 0) {
            drawArcEye(canvas, side, 0.12f, 0.62f, u)
            return
        }
        polygon(eyePath, u)
        // Orbite : creux sombre dans la gelée, qui donne du relief à l'œil.
        softSpot(canvas, 0f, 0.1f * u, (e.rx + 0.45).toFloat() * u, (e.ry + 0.4).toFloat() * u, 0f, Palette.METAL_DARK, 0.6)
        if (glow > 0.05) {
            strokePaint.color = Palette.withAlpha(Palette.NEON_GREEN, glow * 0.5)
            strokePaint.strokeWidth = 0.8f * u
            canvas.drawPath(eyePath, strokePaint)
        }
        strokePaint.color = Palette.BACKGROUND
        strokePaint.strokeWidth = 0.22f * u
        canvas.drawPath(eyePath, strokePaint)
        fillPaint.color = Palette.TEXT
        canvas.drawPath(eyePath, fillPaint)

        // Intérieur de l'œil, découpé par les paupières.
        canvas.save()
        canvas.clipPath(eyePath)
        val px = (e.pupilX * u).toFloat()
        val py = (e.pupilY * u).toFloat()
        val r = (e.pupilR * u).toFloat()
        // Iris : bord foncé, cœur coloré, lueur citron en bas (lumière qui traverse la gelée).
        fillPaint.color = Palette.mix(iris, Palette.METAL_DARK, 0.5)
        canvas.drawCircle(px, py, r, fillPaint)
        softSpot(canvas, px, py + 0.12f * r, r * 0.9f, r * 0.9f, 0f, iris, 1.0)
        softSpot(canvas, px, py + 0.5f * r, r * 0.62f, r * 0.4f, 0f, Palette.mix(iris, Palette.LIME, 0.6), 0.85)
        fillPaint.color = pupilColor
        canvas.drawCircle(px, py + 0.04f * r, r * e.pupilSize.toFloat(), fillPaint)
        // Reflets : un grand en haut à gauche, un petit en bas à droite.
        fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.95)
        canvas.drawCircle(px - 0.36f * r, py - 0.36f * r, 0.25f * r, fillPaint)
        fillPaint.color = Palette.withAlpha(Palette.TEXT, 0.75)
        canvas.drawCircle(px + 0.34f * r, py + 0.32f * r, 0.11f * r, fillPaint)
        // Ombre de la paupière haute sur le blanc.
        val lidY = (e.upperY + 0.25).toFloat() * u
        softSpot(canvas, 0f, lidY, (e.rx * 1.3).toFloat() * u, 0.55f * u, 0f, Palette.VIOLET_DARK, 0.5)
        // Œil mouillé : reflet d'eau sur la paupière basse.
        if (e.tear) softSpot(canvas, 0f, (e.lowerY - 0.18).toFloat() * u, (e.rx * 0.9).toFloat() * u, 0.2f * u, 0f, Palette.TEXT, 0.45)
        canvas.restore()

        drawLash(canvas, e, side, u)
        lidLine(canvas, e, e.lowerY, e.lowerSlope, e.neonLid, e.lowerY < e.ry - 0.03, u)
        if (e.tear) drawTear(canvas, e, side, time, u)
    }

    /**
     * Trait de cils : le haut du contour visible (paupière ou arc de l'œil), épais et sombre, avec
     * une petite pointe vers l'extérieur ; liseré vert néon par-dessus quand la paupière est plissée.
     */
    private fun drawLash(canvas: Canvas, e: EyeShape, side: Int, u: Float) {
        val n = geom.count
        if (n < 3) return
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for (i in 0 until n) {
            minY = min(minY, geom.ys[i])
            maxY = max(maxY, geom.ys[i])
        }
        val mid = (minY + maxY) / 2
        // Début de la partie haute (point haut dont le précédent est bas), puis on la suit.
        var start = -1
        for (i in 0 until n) {
            val prev = if (i == 0) n - 1 else i - 1
            if (geom.ys[i] < mid && geom.ys[prev] >= mid) {
                start = i
                break
            }
        }
        if (start < 0) return
        workPath.rewind()
        var k = start
        var count = 0
        var endX = 0.0
        var endY = 0.0
        var firstX = 0.0
        var firstY = 0.0
        while (count < n && geom.ys[k] < mid) {
            val x = geom.xs[k] * u
            val y = geom.ys[k] * u
            if (count == 0) {
                workPath.moveTo(x.toFloat(), y.toFloat())
                firstX = geom.xs[k]
                firstY = geom.ys[k]
            } else {
                workPath.lineTo(x.toFloat(), y.toFloat())
            }
            endX = geom.xs[k]
            endY = geom.ys[k]
            k = (k + 1) % n
            count++
        }
        // Pointe de cils côté extérieur de l'œil.
        val outerIsEnd = (endX - firstX) * side > 0
        val ox = if (outerIsEnd) endX else firstX
        val oy = if (outerIsEnd) endY else firstY
        strokePaint.color = Palette.BACKGROUND
        strokePaint.strokeWidth = 0.34f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.strokeWidth = 0.22f * u
        canvas.drawLine((ox * u).toFloat(), (oy * u).toFloat(), ((ox + side * 0.32) * u).toFloat(), ((oy - 0.28) * u).toFloat(), strokePaint)
        if (e.neonLid) {
            strokePaint.color = Palette.NEON_GREEN
            strokePaint.strokeWidth = 0.14f * u
            canvas.drawPath(workPath, strokePaint)
        }
    }

    /** Trait de paupière basse entre ses deux points de rencontre avec le contour de l'œil. */
    private fun lidLine(canvas: Canvas, e: EyeShape, y0: Double, slope: Double, neon: Boolean, visible: Boolean, u: Float) {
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
        strokePaint.color = Palette.BACKGROUND
        strokePaint.strokeWidth = 0.24f * u
        canvas.drawLine(ax, ay, bx, by, strokePaint)
        if (neon) {
            strokePaint.color = Palette.NEON_GREEN
            strokePaint.strokeWidth = 0.13f * u
            canvas.drawLine(ax, ay, bx, by, strokePaint)
        }
    }

    /** Larme qui perle au coin extérieur, glisse un peu puis s'efface (cycle de 3,2 s). */
    private fun drawTear(canvas: Canvas, e: EyeShape, side: Int, time: Double, u: Float) {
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
        fillPaint.color = Palette.withAlpha(Palette.TEXT, alpha * 0.85)
        canvas.drawPath(workPath, fillPaint)
        strokePaint.color = Palette.withAlpha(Palette.LIME, alpha * 0.6)
        strokePaint.strokeWidth = 0.07f * u
        canvas.drawPath(workPath, strokePaint)
    }

    /** Œil en arc : fermé (léger creux vers le bas, pointe de cils) ou rieur ^ (bosse vers le haut). */
    private fun drawArcEye(canvas: Canvas, side: Int, endY: Float, controlY: Float, u: Float) {
        workPath.rewind()
        workPath.moveTo(-0.95f * u, endY * u)
        workPath.quadTo(0f, controlY * u, 0.95f * u, endY * u)
        strokePaint.color = Palette.BACKGROUND
        strokePaint.strokeWidth = 0.6f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.TEXT
        strokePaint.strokeWidth = 0.32f * u
        canvas.drawPath(workPath, strokePaint)
        if (controlY > 0) {
            // Yeux fermés : petite pointe de cils côté extérieur.
            strokePaint.color = Palette.BACKGROUND
            strokePaint.strokeWidth = 0.2f * u
            canvas.drawLine(side * 0.95f * u, endY * u, side * 1.25f * u, (endY - 0.22f) * u, strokePaint)
        }
    }

    /** Yeux > < d'erreur, en rouge d'alerte, avec une lueur. */
    private fun drawErrorEye(canvas: Canvas, side: Int, u: Float) {
        val k = -side * u
        workPath.rewind()
        workPath.moveTo(-0.75f * k, -0.8f * u)
        workPath.lineTo(0.75f * k, 0f)
        workPath.lineTo(-0.75f * k, 0.8f * u)
        strokePaint.color = Palette.withAlpha(Palette.ALERT, 0.25)
        strokePaint.strokeWidth = 0.9f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.BACKGROUND
        strokePaint.strokeWidth = 0.58f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.ALERT
        strokePaint.strokeWidth = 0.34f * u
        canvas.drawPath(workPath, strokePaint)
    }

    /** Sourcil : arc du bout intérieur (côté nez) au bout extérieur, forme propre à chaque expression. */
    private fun drawBrow(canvas: Canvas, e: EyeShape, side: Int, color: Int, u: Float) {
        val top = -e.ry
        val xi = (-side * 0.7 * e.rx * u).toFloat()
        val yi = ((top - e.browInner) * u).toFloat()
        val xo = (side * 0.9 * e.rx * u).toFloat()
        val yo = ((top - e.browOuter) * u).toFloat()
        val cx = (xi + xo) / 2
        val cy = (yi + yo) / 2 - (e.browArch * u).toFloat()
        workPath.rewind()
        workPath.moveTo(xi, yi)
        workPath.quadTo(cx, cy, xo, yo)
        strokePaint.color = Palette.withAlpha(Palette.BACKGROUND, 0.8 * e.browAlpha)
        strokePaint.strokeWidth = 0.42f * u
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = Palette.withAlpha(color, e.browAlpha)
        strokePaint.strokeWidth = 0.24f * u
        canvas.drawPath(workPath, strokePaint)
    }

    /** Étincelles de joie : petites étoiles à quatre branches qui scintillent au-dessus des yeux. */
    private fun drawSparkle(canvas: Canvas, side: Int, time: Double, u: Float) {
        for (k in 0..1) {
            val tw = (0.5 + 0.5 * sin(time * 6 + side * 1.7 + k * 2.4)).toFloat()
            if (tw < 0.15f) continue
            val x = (side * (1.25 + 0.45 * k)) .toFloat() * u
            val y = (-1.35 + 0.65 * k).toFloat() * u
            val r = (0.32f - 0.12f * k) * u * tw
            workPath.rewind()
            workPath.moveTo(x, y - r)
            workPath.quadTo(x, y, x + r, y)
            workPath.quadTo(x, y, x, y + r)
            workPath.quadTo(x, y, x - r, y)
            workPath.quadTo(x, y, x, y - r)
            workPath.close()
            fillPaint.color = Palette.withAlpha(if (k == 0) Palette.LIME else Palette.TEXT, 0.9 * tw)
            canvas.drawPath(workPath, fillPaint)
        }
    }

    /**
     * Bouche : sourire, grand sourire ouvert (langue orange), « o », trait, moue triste, moue en
     * coin, vague, zigzag ; ouverte, elle est sombre avec un contour.
     */
    private fun drawMouth(canvas: Canvas, s: FluidSwarm, m: MouthShape, u: Float) {
        val cx = (s.eyeCenterX + m.offsetX * u).toFloat()
        val cy = (s.eyeCenterY + EyeLook.MOUTH_Y * u).toFloat()
        val w = (m.width * u).toFloat()
        val h = w / 2
        val open = m.open.toFloat()
        canvas.save()
        canvas.translate(cx, cy)
        workPath.rewind()
        var filled = false
        when (m.kind) {
            MouthKind.SMILE, MouthKind.GRIN -> if (open < 0.08f) {
                workPath.moveTo(-h, 0f)
                workPath.quadTo(0f, 0.45f * w, h, 0f)
            } else {
                workPath.moveTo(-h, 0f)
                workPath.quadTo(0f, 0.12f * w, h, 0f)
                workPath.quadTo(0f, (0.45f + 0.7f * open) * w, -h, 0f)
                workPath.close()
                filled = true
            }
            MouthKind.OPEN_O -> {
                oval.set(-h, -h * (0.55f + 0.6f * open) * 0.5f, h, h * (0.55f + 0.6f * open) * 0.5f)
                workPath.addOval(oval, Path.Direction.CW)
                filled = true
            }
            MouthKind.FLAT -> if (open < 0.08f) {
                workPath.moveTo(-h, 0f)
                workPath.quadTo(0f, 0.06f * w, h, 0f)
            } else {
                oval.set(-h * 0.8f, -open * 0.18f * w, h * 0.8f, open * 0.18f * w)
                workPath.addOval(oval, Path.Direction.CW)
                filled = true
            }
            MouthKind.FROWN -> {
                val wob = (sin(s.time * 7) * 0.03 * w).toFloat()
                if (open < 0.08f) {
                    workPath.moveTo(-h, 0.16f * w)
                    workPath.quadTo(0f, -0.3f * w + wob, h, 0.16f * w + wob)
                } else {
                    workPath.moveTo(-h, 0.16f * w)
                    workPath.quadTo(0f, -0.3f * w + wob, h, 0.16f * w + wob)
                    workPath.quadTo(0f, (-0.3f + 0.6f * open) * w, -h, 0.16f * w)
                    workPath.close()
                    filled = true
                }
            }
            MouthKind.SMIRK -> {
                val lift = m.lift.toFloat()
                // Coin relevé du côté du regard en biais, l'autre presque à plat.
                val yl = if (lift < 0) -0.2f * w else 0.04f * w
                val yr = if (lift > 0) -0.2f * w else 0.04f * w
                workPath.moveTo(-h, yl)
                workPath.quadTo(0f, 0.2f * w, h, yr)
                if (open >= 0.08f) {
                    workPath.quadTo(0f, (0.2f + 0.5f * open) * w, -h, yl)
                    workPath.close()
                    filled = true
                }
            }
            MouthKind.WAVY -> for (i in 0..12) {
                val x = -h + w * i / 12f
                val y = (sin(i / 12.0 * 4 * PI + s.time * 3) * 0.07 * w).toFloat()
                if (i == 0) workPath.moveTo(x, y) else workPath.lineTo(x, y)
            }
            MouthKind.ZIGZAG -> for (i in 0..6) {
                val x = -h + w * i / 6f
                val y = if (i % 2 == 0) 0.08f * w else -0.08f * w
                if (i == 0) workPath.moveTo(x, y) else workPath.lineTo(x, y)
            }
        }
        if (filled) {
            fillPaint.color = Palette.METAL_DARK
            canvas.drawPath(workPath, fillPaint)
            if (open > 0.35f) {
                // Langue orange au fond de la bouche ouverte (sans déborder de la bouche).
                val ty = when (m.kind) {
                    MouthKind.OPEN_O -> h * (0.55f + 0.6f * open) * 0.28f
                    MouthKind.FROWN -> (-0.3f + 0.6f * open) * w * 0.3f
                    else -> (0.2f + 0.28f * open) * w
                }
                canvas.save()
                canvas.clipPath(workPath)
                softSpot(canvas, 0f, ty, w * 0.24f, w * 0.12f, 0f, Palette.ORANGE, 0.85)
                canvas.restore()
            }
            strokePaint.color = Palette.BACKGROUND
            strokePaint.strokeWidth = 0.18f * u
            canvas.drawPath(workPath, strokePaint)
        } else {
            strokePaint.color = if (m.kind == MouthKind.ZIGZAG) Palette.ALERT else Palette.BACKGROUND
            strokePaint.strokeWidth = 0.28f * u
            canvas.drawPath(workPath, strokePaint)
        }
        canvas.restore()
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
