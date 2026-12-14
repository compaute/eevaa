package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression

/**
 * Sprites des yeux (œil gauche ; le droit est son miroir), sur une grille
 * d'un demi-pixel de fluide. '#' blanc, 'o' pupille, '+' reflet (dans la
 * pupille), 'g' paupière vert néon. Style rond et doux, avec reflet.
 */
object EyeSprites {
    /** Grands yeux ronds avec reflet (repos, promenade). */
    val SOFT = listOf(
        "..###..",
        ".#####.",
        "##ooo##",
        "#o+ooo#",
        "#ooooo#",
        "#ooooo#",
        "##ooo##",
        ".#####.",
        "..###..",
    )

    /** Encore plus grands (écoute). */
    val WIDE = listOf(
        "..####..",
        ".######.",
        "##oooo##",
        "#o+oooo#",
        "#oooooo#",
        "#oooooo#",
        "#oooooo#",
        "##oooo##",
        ".######.",
        "..####..",
    )

    /** Pupilles levées (réflexion). */
    val THINK = listOf(
        "..###..",
        ".#####.",
        "##+oo##",
        "#ooooo#",
        "#ooooo#",
        "##ooo##",
        ".#####.",
        "..###..",
        ".......",
    )

    /** Yeux rieurs ^^ (réponse). */
    val HAPPY = listOf(
        ".........",
        "..#####..",
        ".#######.",
        "##.....##",
        "#.......#",
    )

    /** Paupière vert néon à mi-hauteur, regard droit (concentré, code). */
    val FOCUS = listOf(
        ".......",
        ".......",
        "ggggggg",
        "#ooooo#",
        "#oo+oo#",
        "##ooo##",
        ".#####.",
        "..###..",
        ".......",
    )

    /** Sourcils tombants, petites pupilles basses (perplexe, « je ne sais pas »). */
    val SAD = listOf(
        ".....gg",
        "...gg..",
        "..###..",
        ".#####.",
        "##+####",
        "#ooo###",
        "#ooo###",
        ".#####.",
        "..###..",
    )

    /** Regard en biais (pupilles vers la gauche ; miroir pour la droite), paupière un peu baissée. */
    val SIDE = listOf(
        ".......",
        ".ggggg.",
        "#######",
        "ooo####",
        "o+o####",
        "ooo####",
        "#oo####",
        ".#####.",
        "..###..",
    )

    /** Œil taquin plissé : paupière vert néon bien baissée, pupille dans le coin. */
    val SMIRK = listOf(
        ".......",
        ".......",
        ".......",
        "ggggggg",
        "o+o####",
        "ooo####",
        "#oo####",
        ".#####.",
        "..###..",
    )

    /** Yeux >< (erreur). */
    val ERROR = listOf(
        "##.....",
        ".###...",
        "...###.",
        ".###...",
        "##.....",
    )

    /** Paupières fermées (clignement). */
    val CLOSED = listOf(
        ".......",
        ".......",
        ".......",
        ".......",
        "#######",
        ".#####.",
        ".......",
        ".......",
        ".......",
    )

    fun forState(mode: BubbleMode, expression: Expression, eyeOpen: Double, alert: Boolean): List<String> = when {
        eyeOpen < 0.35 -> CLOSED
        alert -> ERROR
        mode == BubbleMode.LISTENING -> WIDE
        mode == BubbleMode.THINKING -> THINK
        expression == Expression.UNSURE -> SAD
        // Je te regarde : grands yeux ouverts, pas de « ^^ » même en parlant.
        expression == Expression.INTENT -> WIDE
        // Taquine : base ronde, le rendu ajoute œil plissé et regard en biais.
        expression == Expression.TEASING -> SOFT
        expression == Expression.FOCUSED -> FOCUS
        expression == Expression.CURIOUS -> WIDE
        expression == Expression.HAPPY -> HAPPY
        mode == BubbleMode.SPEAKING -> HAPPY
        else -> SOFT
    }

    /** Déplace la pupille et son reflet dans le blanc de l'œil, sans en sortir. */
    fun shiftPupils(grid: Array<CharArray>, dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        val cells = ArrayList<Triple<Int, Int, Char>>()
        for (r in grid.indices) for (k in grid[r].indices) if (grid[r][k] == 'o' || grid[r][k] == '+') cells += Triple(r, k, grid[r][k])
        if (cells.isEmpty()) return
        val fits = cells.all { (r, k, _) ->
            val nr = r + dy
            val nk = k + dx
            nr in grid.indices && nk in grid[nr].indices && grid[nr][nk] != '.' && grid[nr][nk] != 'g'
        }
        if (!fits) return
        for ((r, k, _) in cells) grid[r][k] = '#'
        for ((r, k, ch) in cells) grid[r + dy][k + dx] = ch
    }
}
