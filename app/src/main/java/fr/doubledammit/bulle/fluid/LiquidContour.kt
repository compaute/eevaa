package fr.doubledammit.bulle.fluid

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Champ scalaire 2D, évalué sans allocation (pas de Double « emballés » comme avec un lambda). */
interface ScalarField {
    fun value(x: Double, y: Double): Double
}

/**
 * Silhouette continue d'un champ scalaire (calcul pur, testable).
 *
 * Le champ est échantillonné sur une grille fine et invisible, calée sur les multiples du pas
 * (la grille ne « glisse » pas quand la zone bouge : pas de scintillement). Les courbes où il
 * vaut un seuil sont extraites par « marching squares » avec interpolation linéaire le long des
 * arêtes ; les cas ambigus (selles) sont tranchés par la valeur au centre de la case. Une rangée
 * de marge forcée à zéro entoure la grille : toutes les courbes sont fermées, même quand le
 * fluide déborde de la zone échantillonnée. Les points trop proches sont fusionnés ; le rendu
 * lisse ensuite chaque boucle en courbes de Bézier.
 *
 * Un même échantillonnage sert pour plusieurs seuils (halo, corps, noyau). Les tableaux sont
 * réutilisés d'une image à l'autre : aucune allocation en régime établi.
 */
class LiquidContour {
    private var nx = 0
    private var ny = 0
    private var x0 = 0.0
    private var y0 = 0.0
    private var values = DoubleArray(0)

    /** Pas de la grille d'échantillonnage (px). */
    var step = 1.0
        private set

    // Point de passage par arête (index : arête horizontale j·nx+i, verticale nx·ny + j·nx+i).
    private var ex = DoubleArray(0)
    private var ey = DoubleArray(0)
    private var link1 = IntArray(0)
    private var link2 = IntArray(0)
    private var seen = BooleanArray(0)
    private var crossing = IntArray(0)
    private var crossingCount = 0

    // Sortie : boucles fermées, à la suite dans xs / ys.
    private var xs = FloatArray(512)
    private var ys = FloatArray(512)
    private var starts = IntArray(17)

    /** Nombre de boucles fermées extraites au dernier [extract]. */
    var loopCount = 0
        private set

    /** Seuil de la dernière extraction. */
    var iso = 1.0
        private set

    /** Vide la silhouette (rien à dessiner). */
    fun clear() {
        nx = 0
        ny = 0
        loopCount = 0
        starts[0] = 0
    }

    /**
     * Échantillonne [field] sur le rectangle [minX, maxX] × [minY, maxY] avec le pas [step].
     * La grille déborde d'une case de chaque côté (marge forcée à zéro, donc « dehors »).
     */
    fun sample(field: ScalarField, minX: Double, minY: Double, maxX: Double, maxY: Double, step: Double) {
        this.step = step
        val i0 = floor(minX / step).toInt() - 1
        val j0 = floor(minY / step).toInt() - 1
        val i1 = ceil(maxX / step).toInt() + 1
        val j1 = ceil(maxY / step).toInt() + 1
        nx = i1 - i0 + 1
        ny = j1 - j0 + 1
        x0 = i0 * step
        y0 = j0 * step
        val n = nx * ny
        if (values.size < n) values = DoubleArray(n + n / 4)
        for (j in 0 until ny) {
            val y = y0 + j * step
            val edgeRow = j == 0 || j == ny - 1
            val row = j * nx
            for (i in 0 until nx) {
                values[row + i] = if (edgeRow || i == 0 || i == nx - 1) 0.0 else field.value(x0 + i * step, y)
            }
        }
        loopCount = 0
        starts[0] = 0
    }

    /** Extrait les courbes fermées où le champ échantillonné vaut [iso]. */
    fun extract(iso: Double) {
        this.iso = iso
        loopCount = 0
        starts[0] = 0
        if (nx < 2 || ny < 2) return
        val h = nx * ny
        val total = 2 * h
        if (link1.size < total) {
            val size = total + total / 4
            ex = DoubleArray(size)
            ey = DoubleArray(size)
            link1 = IntArray(size) { -1 }
            link2 = IntArray(size) { -1 }
            seen = BooleanArray(size)
            crossing = IntArray(size)
        } else {
            // Remise à zéro des seules arêtes utilisées la fois précédente.
            for (k in 0 until crossingCount) {
                val e = crossing[k]
                link1[e] = -1
                link2[e] = -1
                seen[e] = false
            }
        }
        crossingCount = 0
        for (j in 0 until ny - 1) {
            val row = j * nx
            for (i in 0 until nx - 1) {
                val v00 = values[row + i]
                val v10 = values[row + i + 1]
                val v11 = values[row + nx + i + 1]
                val v01 = values[row + nx + i]
                var c = 0
                if (v00 >= iso) c = c or 1
                if (v10 >= iso) c = c or 2
                if (v11 >= iso) c = c or 4
                if (v01 >= iso) c = c or 8
                if (c == 0 || c == 15) continue
                val top = row + i
                val right = h + row + i + 1
                val bottom = row + nx + i
                val left = h + row + i
                when (c) {
                    1, 14 -> segment(left, top)
                    2, 13 -> segment(top, right)
                    3, 12 -> segment(left, right)
                    4, 11 -> segment(right, bottom)
                    6, 9 -> segment(top, bottom)
                    7, 8 -> segment(bottom, left)
                    5 -> if ((v00 + v10 + v11 + v01) / 4 >= iso) {
                        // Les deux coins pleins se rejoignent par le centre : les coins vides sont isolés.
                        segment(top, right)
                        segment(bottom, left)
                    } else {
                        segment(left, top)
                        segment(right, bottom)
                    }
                    10 -> if ((v00 + v10 + v11 + v01) / 4 >= iso) {
                        segment(left, top)
                        segment(right, bottom)
                    } else {
                        segment(top, right)
                        segment(bottom, left)
                    }
                }
            }
        }
        traceLoops()
    }

    private fun segment(a: Int, b: Int) {
        attach(a, b)
        attach(b, a)
    }

    private fun attach(e: Int, other: Int) {
        if (link1[e] == -1) {
            link1[e] = other
            locate(e)
            crossing[crossingCount++] = e
        } else {
            link2[e] = other
        }
    }

    /** Point où le champ croise le seuil sur l'arête [e] (interpolation linéaire). */
    private fun locate(e: Int) {
        val h = nx * ny
        if (e < h) {
            val j = e / nx
            val i = e - j * nx
            val va = values[e]
            val vb = values[e + 1]
            val t = (iso - va) / (vb - va)
            ex[e] = x0 + (i + t) * step
            ey[e] = y0 + j * step
        } else {
            val k = e - h
            val j = k / nx
            val i = k - j * nx
            val va = values[k]
            val vb = values[k + nx]
            val t = (iso - va) / (vb - va)
            ex[e] = x0 + i * step
            ey[e] = y0 + (j + t) * step
        }
    }

    private fun traceLoops() {
        var count = 0
        val minGap = step * 0.2
        for (k in 0 until crossingCount) {
            val start = crossing[k]
            if (seen[start]) continue
            val loopStart = count
            var prev = -1
            var cur = start
            while (cur != -1 && !seen[cur]) {
                seen[cur] = true
                val px = ex[cur]
                val py = ey[cur]
                // Fusion des points quasi confondus (passage près d'un coin de case).
                if (count == loopStart || abs(px - xs[count - 1]) + abs(py - ys[count - 1]) > minGap) {
                    if (count >= xs.size) grow()
                    xs[count] = px.toFloat()
                    ys[count] = py.toFloat()
                    count++
                }
                val next = if (link1[cur] != prev) link1[cur] else link2[cur]
                prev = cur
                cur = next
            }
            // Dernier point collé au premier : retiré.
            if (count - loopStart > 1 && abs(xs[count - 1] - xs[loopStart]) + abs(ys[count - 1] - ys[loopStart]) <= minGap) count--
            if (count - loopStart < 3) {
                count = loopStart
                continue
            }
            if (loopCount + 1 >= starts.size) starts = starts.copyOf(starts.size * 2)
            loopCount++
            starts[loopCount] = count
        }
    }

    private fun grow() {
        xs = xs.copyOf(xs.size * 2)
        ys = ys.copyOf(ys.size * 2)
    }

    // ------------------------------------------------------------- Lecture

    /** Indice du premier point de la boucle [k] et nombre de points. */
    fun loopStart(k: Int) = starts[k]
    fun loopSize(k: Int) = starts[k + 1] - starts[k]

    /** Coordonnées du point d'indice global [i]. */
    fun x(i: Int) = xs[i]
    fun y(i: Int) = ys[i]

    /** Nombre total de points. */
    val pointCount get() = starts[loopCount]

    /** Aire signée de la boucle [k] (formule du lacet). */
    fun signedArea(k: Int): Double {
        val s = starts[k]
        val n = loopSize(k)
        var a = 0.0
        for (i in 0 until n) {
            val j = s + (i + 1) % n
            a += xs[s + i].toDouble() * ys[j] - xs[j].toDouble() * ys[s + i]
        }
        return a / 2
    }

    /** Surface couverte par le fluide (trous éventuels déduits : boucles imbriquées de sens opposé). */
    fun area(): Double {
        var total = 0.0
        var main = 0.0
        for (k in 0 until loopCount) {
            val a = signedArea(k)
            total += a
            if (abs(a) > abs(main)) main = a
        }
        // Les boucles extérieures partagent le sens de la plus grande ; les trous ont le sens opposé.
        return if (main >= 0) total else -total
    }

    /** Abscisse du centre de masse de la surface. */
    fun centroidX(): Double {
        var cx = 0.0
        var area = 0.0
        for (k in 0 until loopCount) {
            val s = starts[k]
            val n = loopSize(k)
            for (i in 0 until n) {
                val j = s + (i + 1) % n
                val xi = xs[s + i].toDouble()
                val yi = ys[s + i].toDouble()
                val xj = xs[j].toDouble()
                val yj = ys[j].toDouble()
                val cross = xi * yj - xj * yi
                cx += (xi + xj) * cross
                area += cross
            }
        }
        return if (abs(area) < 1e-9) 0.0 else cx / (3 * area)
    }

    /** Rectangle englobant de la silhouette (0 si elle est vide). */
    fun minX(): Double = extremeMin(true)
    fun maxX(): Double = extremeMax(true)
    fun minY(): Double = extremeMin(false)
    fun maxY(): Double = extremeMax(false)

    private fun extremeMin(onX: Boolean): Double {
        if (pointCount == 0) return 0.0
        var m = Double.POSITIVE_INFINITY
        for (i in 0 until pointCount) m = min(m, (if (onX) xs[i] else ys[i]).toDouble())
        return m
    }

    private fun extremeMax(onX: Boolean): Double {
        if (pointCount == 0) return 0.0
        var m = Double.NEGATIVE_INFINITY
        for (i in 0 until pointCount) m = max(m, (if (onX) xs[i] else ys[i]).toDouble())
        return m
    }
}
