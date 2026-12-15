package fr.doubledammit.bulle.command

/**
 * Nombres dits en français (« vingt et un », « quatre vingt dix », « deux cents ») → valeurs, sur
 * un texte déjà normalisé (minuscules, sans accents ni tirets, voir [CommandParser.normalize]).
 * La reconnaissance hors ligne écrit les nombres en lettres : les ordres doivent les comprendre.
 * Calcul pur, testable.
 */
object FrenchNumbers {
    private val WORDS = mapOf(
        "zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6,
        "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12, "treize" to 13,
        "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20, "vingts" to 20, "trente" to 30,
        "quarante" to 40, "cinquante" to 50, "soixante" to 60, "cent" to 100, "cents" to 100, "mille" to 1000,
    )
    private val TENS_WITH_UNITS = setOf(20, 30, 40, 50)

    private fun isDigits(w: String) = w.isNotEmpty() && w.all { it.isDigit() }

    fun isNumberWord(w: String) = w in WORDS || isDigits(w)

    /**
     * Nombre qui commence au mot `i` : (valeur, nombre de mots lus), ou null. S'arrête dès que la suite
     * ne peut plus faire partie du même nombre (« deux trois », « douze trente » sont deux nombres).
     * « et » n'est lu que dans « vingt et un », « soixante et onze »…
     */
    fun parseAt(words: List<String>, i: Int): Pair<Int, Int>? {
        val first = words.getOrNull(i) ?: return null
        if (isDigits(first)) return if (first.length <= 9) first.toInt() to 1 else null
        if (first !in WORDS) return null
        var total = 0
        var hundreds = 0
        var below = 0
        var j = i
        loop@ while (j < words.size) {
            val w = words[j]
            if (w == "et") {
                val next = words.getOrNull(j + 1)
                if (below in 20..60 && below % 10 == 0 && j > i && (next == "un" || next == "une" || next == "onze")) {
                    j++
                    continue
                }
                break
            }
            val v = WORDS[w] ?: break
            when {
                v == 1000 -> {
                    val group = hundreds + below
                    total += (if (group == 0) 1 else group) * 1000
                    hundreds = 0
                    below = 0
                }
                v == 100 -> {
                    if (hundreds != 0 || below > 9) break@loop
                    hundreds = (if (below == 0) 1 else below) * 100
                    below = 0
                }
                v == 20 && below == 4 -> below = 80
                below == 0 -> below = v
                composes(below, v) -> below += v
                else -> break@loop
            }
            j++
        }
        return if (j == i) null else (total + hundreds + below) to (j - i)
    }

    /**
     * `below` (partie < 100 déjà lue) peut-il s'enrichir de `v` : « vingt » + « deux », « soixante » + « douze »,
     * « dix » / « soixante-dix » / « quatre-vingt-dix » + « sept », « huit », « neuf ».
     */
    private fun composes(below: Int, v: Int): Boolean {
        if (below in TENS_WITH_UNITS) return v in 1..9
        if (below == 60 || below == 80) return v in 1..19
        if (below == 10 || below == 70 || below == 90) return v in 7..9
        return false
    }

    /** Remplace les nombres en lettres par des chiffres (« dans dix minutes » → « dans 10 minutes »). */
    fun digitize(normalized: String): String {
        val words = normalized.split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val hit = if (w in WORDS) parseAt(words, i) else null
            if (hit != null) {
                out += hit.first.toString()
                i += hit.second
            } else {
                out += w
                i++
            }
        }
        return out.joinToString(" ")
    }

    /**
     * Numéro de téléphone dicté (« zéro six douze trente quatre… » ou « 06 12 34… ») → chiffres, ou
     * null s'il y a moins de 2 chiffres. Chaque nombre dit est écrit tel quel, à la suite.
     */
    fun phoneDigits(normalized: String): String? {
        val words = normalized.split(' ').filter { it.isNotEmpty() }
        val sb = StringBuilder()
        var i = 0
        while (i < words.size) {
            val w = words[i]
            when {
                isDigits(w) -> {
                    sb.append(w)
                    i++
                }
                w == "zero" -> {
                    sb.append('0')
                    i++
                }
                w == "plus" && sb.isEmpty() -> {
                    sb.append('+')
                    i++
                }
                w in WORDS -> {
                    val hit = parseAt(words, i) ?: (0 to 1)
                    sb.append(hit.first)
                    i += hit.second
                }
                else -> i++
            }
        }
        val digits = sb.toString()
        return if (digits.count { it.isDigit() } >= 2) digits else null
    }
}
