package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode

/**
 * Sprites des yeux (œil gauche ; le droit est son miroir), sur une grille
 * d'un demi-pixel de fluide. '#' blanc lumineux, 'g' vert néon (paupière),
 * 'o' pupille.
 */
object EyeSprites {
    /** Regard en amande, incliné et malicieux (repos, promenade). */
    val MISCHIEVOUS = listOf(
        "g.........",
        "ggg.......",
        ".#######..",
        ".###oo####",
        "..##oo###.",
        "...#####..",
    )

    /** Plus plissé, pupilles qui cherchent (réflexion). */
    val SLY = listOf(
        "gg........",
        ".ggg......",
        "..######..",
        "..##oo####",
        "...#oo###.",
        ".....###..",
    )

    /** Grands yeux ronds (écoute). */
    val WIDE = listOf(
        "..####....",
        ".######...",
        "##oo####..",
        "##oo####..",
        ".######...",
        "..####....",
    )

    /** Yeux rieurs ^^ (réponse). */
    val HAPPY = listOf(
        "..........",
        "..######..",
        ".########.",
        "###....###",
        "##......##",
        "..........",
    )

    /** Yeux en croix (erreur). */
    val ERROR = listOf(
        ".##....##.",
        "..##..##..",
        "...####...",
        "...####...",
        "..##..##..",
        ".##....##.",
    )

    /** Paupières fermées (clignement). */
    val CLOSED = listOf(
        "..........",
        "..........",
        "gggggggg..",
        ".######...",
        "..........",
        "..........",
    )

    fun forState(mode: BubbleMode, eyeOpen: Double, alert: Boolean): List<String> = when {
        eyeOpen < 0.35 -> CLOSED
        alert -> ERROR
        mode == BubbleMode.LISTENING -> WIDE
        mode == BubbleMode.THINKING -> SLY
        mode == BubbleMode.SPEAKING -> HAPPY
        else -> MISCHIEVOUS
    }

    /** Déplace les pupilles ('o') dans le blanc de l'œil, sans en sortir. */
    fun shiftPupils(grid: Array<CharArray>, dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        val pupils = ArrayList<Pair<Int, Int>>()
        for (r in grid.indices) for (k in grid[r].indices) if (grid[r][k] == 'o') pupils += r to k
        if (pupils.isEmpty()) return
        val fits = pupils.all { (r, k) ->
            val nr = r + dy
            val nk = k + dx
            nr in grid.indices && nk in grid[nr].indices && grid[nr][nk] != '.' && grid[nr][nk] != 'g'
        }
        if (!fits) return
        for ((r, k) in pupils) grid[r][k] = '#'
        for ((r, k) in pupils) grid[r + dy][k + dx] = 'o'
    }
}
