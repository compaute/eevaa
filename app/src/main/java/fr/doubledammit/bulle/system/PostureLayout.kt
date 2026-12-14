package fr.doubledammit.bulle.system

import fr.doubledammit.bulle.core.Corner
import kotlin.math.abs
import kotlin.math.hypot

/** Rectangle de la fenêtre / vue du compagnon, en pixels écran. */
data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
    val centerX get() = x + w / 2
    val centerY get() = y + h / 2
}

/** Où le compagnon se place selon sa posture (calculs purs, testables). */
class PostureLayout(
    val screenW: Int,
    val screenH: Int,
    /** Côté de la zone du tas de pixels. */
    val size: Int,
    val margin: Int,
    val topInset: Int,
    val bottomInset: Int,
    val dockW: Int,
    val dockH: Int,
    val bandH: Int,
) {
    private val minY get() = topInset + margin
    private val maxY get() = screenH - bottomInset - margin - size

    fun pinned(c: Corner) = Box(
        x = if (c == Corner.TOP_LEFT || c == Corner.BOTTOM_LEFT) margin else screenW - margin - size,
        y = if (c == Corner.TOP_LEFT || c == Corner.TOP_RIGHT) minY else maxY,
        w = size, h = size,
    )

    fun center() = Box((screenW - size) / 2, (screenH - size) / 2, size, size)

    fun squashedTop() = Box(0, 0, screenW, bandH)

    fun docked(left: Boolean, centerY: Int) = Box(
        x = if (left) 0 else screenW - dockW,
        y = (centerY - dockH / 2).coerceIn(topInset, screenH - bottomInset - dockH),
        w = dockW, h = dockH,
    )

    /** Position de départ : bord droit, 40 % de la hauteur. */
    fun start() = Box(screenW - margin - size, (screenH * 0.4).toInt(), size, size)

    fun free(x: Int, y: Int) = Box(x.coerceIn(0, screenW - size), y.coerceIn(minY, maxY), size, size)

    /** Repoussé contre un bord latéral pendant le glisser : null si non, sinon le côté (true = gauche). */
    fun pushedSide(x: Int): Boolean? = when {
        x < -size / 4 -> true
        x > screenW - size * 3 / 4 -> false
        else -> null
    }

    /** Aimantation au relâcher : coin proche s'il est à portée, sinon bord le plus proche. */
    fun snap(x: Int, y: Int): Box {
        val left = x + size / 2 < screenW / 2
        val cornerZone = size
        val ny = y.coerceIn(minY, maxY)
        val sx = if (left) margin else screenW - margin - size
        val sy = when {
            abs(ny - minY) < cornerZone -> minY
            abs(ny - maxY) < cornerZone -> maxY
            else -> ny
        }
        return Box(sx, sy, size, size)
    }

    /** Zone de fermeture en bas au centre. */
    fun closeCenter() = Pair(screenW / 2, screenH - bottomInset - margin * 6)

    fun inCloseZone(box: Box): Boolean {
        val (cx, cy) = closeCenter()
        return hypot((box.centerX - cx).toDouble(), (box.centerY - cy).toDouble()) < size * 0.7
    }

    /** Cible de promenade au hasard (fractions 0..1). */
    fun wanderTarget(fx: Double, fy: Double) = Box(
        (fx * (screenW - size)).toInt(),
        (minY + fy * (maxY - minY)).toInt(),
        size, size,
    )
}
