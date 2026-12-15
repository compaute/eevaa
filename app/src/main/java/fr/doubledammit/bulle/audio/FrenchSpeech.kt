package fr.doubledammit.bulle.audio

/**
 * Texte préparé pour la voix hors ligne : nombres, heures, dates, degrés, pourcentages, euros,
 * unités et ordinaux écrits en toutes lettres, émojis et liens retirés. Un moteur neuronal lit
 * mal « 14h30 » ou « 12°C » ; « quatorze heures trente », « douze degrés » passent parfaitement.
 * Calcul pur, testable.
 */
object FrenchSpeech {
    private val UNITS = arrayOf(
        "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix",
        "onze", "douze", "treize", "quatorze", "quinze", "seize",
    )
    private val TENS = arrayOf("", "dix", "vingt", "trente", "quarante", "cinquante", "soixante")
    private val MONTHS = arrayOf(
        "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre",
    )

    /** Noms féminins courants : « un » devient « une » devant eux (« vingt-et-une heures »). */
    private val FEMININE = "heures?|minutes?|secondes?|fois|semaines?|années?|personnes?|pages?|étoiles?|nuits?|" +
        "journées?|places?|voitures?|chansons?|vidéos?|photos?|tasses?|bouteilles?|pièces?|parties?|notes?|alarmes?"

    // ------------------------------------------------------------ Nombres

    /** Nombre entier en toutes lettres (orthographe traditionnelle, traits d'union de 1990). */
    fun number(n: Long): String {
        if (n < 0) return "moins " + number(-n)
        if (n < 1000) return below1000(n.toInt())
        val parts = ArrayList<String>()
        val billions = n / 1_000_000_000
        val millions = (n / 1_000_000 % 1000).toInt()
        val thousands = (n / 1000 % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (billions > 0) parts += if (billions == 1L) "un milliard" else number(billions) + " milliards"
        if (millions > 0) parts += if (millions == 1) "un million" else below1000(millions) + " millions"
        if (thousands > 0) parts += if (thousands == 1) "mille" else invariable(below1000(thousands)) + " mille"
        if (rest > 0) parts += below1000(rest)
        return parts.joinToString(" ")
    }

    /** « quatre-vingts » et « deux cents » perdent leur « s » devant « mille ». */
    private fun invariable(w: String) = if (w.endsWith("vingts") || w.endsWith("cents")) w.dropLast(1) else w

    private fun below1000(n: Int): String {
        if (n < 100) return below100(n)
        val h = n / 100
        val r = n % 100
        val head = if (h == 1) "cent" else UNITS[h] + if (r == 0) " cents" else " cent"
        return if (r == 0) head else "$head ${below100(r)}"
    }

    private fun below100(n: Int): String = when {
        n < 17 -> UNITS[n]
        n < 20 -> "dix-" + UNITS[n - 10]
        n < 70 -> TENS[n / 10] + when (val u = n % 10) {
            0 -> ""
            1 -> "-et-un"
            else -> "-" + UNITS[u]
        }
        n == 71 -> "soixante-et-onze"
        n < 80 -> "soixante-" + below100(n - 60)
        n == 80 -> "quatre-vingts"
        else -> "quatre-vingt-" + below100(n - 80)
    }

    /** Ordinal : deuxième, cinquième, neuvième, vingt-et-unième… */
    fun ordinal(n: Long, feminine: Boolean = false): String {
        if (n == 1L) return if (feminine) "première" else "premier"
        val w = number(n)
        return when {
            w.endsWith("cinq") -> w + "uième"
            w.endsWith("neuf") -> w.dropLast(1) + "vième"
            w.endsWith("vingts") || w.endsWith("cents") -> w.dropLast(1) + "ième"
            w.endsWith("e") -> w.dropLast(1) + "ième"
            else -> w + "ième"
        }
    }

    /** Suite de chiffres lue telle quelle, zéros de tête compris (« 06 » → « zéro six »). */
    private fun digits(s: String): String {
        val zeros = s.takeWhile { it == '0' }
        val rest = s.drop(zeros.length)
        val words = zeros.map { "zéro" } + if (rest.isEmpty()) emptyList() else listOf(readInt(rest))
        return words.joinToString(" ")
    }

    private fun readInt(s: String): String =
        if (s.length > 12) s.map { UNITS[it - '0'] }.joinToString(" ") else number(s.toLong())

    /** Nombre écrit (entier ou décimal, virgule ou point) en toutes lettres. */
    private fun readNumber(raw: String): String {
        val m = Regex("^(\\d+)(?:[.,](\\d+))?$").find(raw) ?: return raw
        val int = m.groupValues[1]
        val head = if (int.length > 1 && int.startsWith("0")) digits(int) else readInt(int)
        val dec = m.groupValues[2]
        return if (dec.isEmpty()) head else "$head virgule ${digits(dec)}"
    }

    private fun hours(h: Int): String = when (h) {
        0 -> "zéro heure"
        1 -> "une heure"
        21 -> "vingt-et-une heures"
        else -> number(h.toLong()) + " heures"
    }

    // ------------------------------------------------------------ Texte

    fun normalize(text: String): String {
        var t = " $text "
        // Liens et émojis.
        t = t.replace(Regex("https?://\\S+|www\\.\\S+"), "le lien")
        t = t.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}\\x{20E3}]"), "")
        // Abréviations courantes.
        t = t.replace(Regex("\\betc\\.(?=\\s*$)"), "et cetera.").replace(Regex("\\betc\\b\\.?"), "et cetera")
            .replace(Regex("\\bM\\.\\s+(?=\\p{Lu})"), "monsieur ")
            .replace(Regex("\\bMmes?\\b\\.?"), "madame")
            .replace(Regex("\\bMlle\\b\\.?"), "mademoiselle")
            .replace(Regex("\\bDr\\b\\.?\\s+(?=\\p{Lu})"), "docteur ")
            .replace(Regex("\\bn°\\s?"), "numéro ")
            .replace(Regex("\\bp\\. ?ex\\."), "par exemple")
            .replace(Regex("\\benv\\.\\s"), "environ ")
        // Versions (1.0.31) avant les décimaux.
        t = t.replace(Regex("\\b\\d+(?:\\.\\d+){2,}\\b")) { m -> m.value.split('.').joinToString(" point ") { digits(it) } }
        // Dates complètes : 15/12/2026.
        t = t.replace(Regex("\\b(\\d{1,2})/(\\d{1,2})/(\\d{4}|\\d{2})\\b")) { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val y = m.groupValues[3].let { if (it.length == 2) "20$it" else it }.toLong()
            if (d in 1..31 && mo in 1..12) {
                (if (d == 1) "premier" else number(d.toLong())) + " " + MONTHS[mo - 1] + " " + number(y)
            } else {
                m.value
            }
        }
        // Heures : 14h30, 14 h 30, 14:30, 7h.
        t = t.replace(Regex("\\b(\\d{1,2})\\s?[hH:]\\s?(\\d{2})\\b")) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h > 24 || min > 59) m.value else hours(h) + if (min == 0) "" else " " + number(min.toLong())
        }
        t = t.replace(Regex("\\b(\\d{1,2})\\s?h\\b")) { m ->
            val h = m.groupValues[1].toInt()
            if (h > 24) m.value else hours(h)
        }
        // Milliers séparés par des espaces : 1 500, 12 000 000.
        t = t.replace(Regex("\\b\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})+\\b")) { m -> m.value.filter { it.isDigit() } }
        // Négatifs devant des degrés ou isolés.
        t = t.replace(Regex("(?<=[\\s(])[-−](\\d)")) { m -> "moins " + m.groupValues[1] }
        // Degrés, pourcentages, monnaies, unités.
        val num = "(\\d+(?:[.,]\\d+)?)"
        t = t.replace(Regex("$num\\s?°\\s?[CF]?\\b|$num\\s?°")) { m ->
            val v = m.groupValues[1].ifEmpty { m.groupValues[2] }
            readNumber(v) + if (v == "0" || v == "1") " degré" else " degrés"
        }
        t = t.replace(Regex("$num\\s?%")) { m -> readNumber(m.groupValues[1]) + " pour cent" }
        t = t.replace(Regex("(\\d+)(?:[.,](\\d{1,2}))?\\s?(€|euros?\\b)")) { m ->
            val euros = m.groupValues[1].toLong()
            val cents = m.groupValues[2].let { if (it.length == 1) it + "0" else it }
            val head = number(euros) + if (euros <= 1) " euro" else " euros"
            if (cents.isEmpty() || cents == "00") head else head + " " + number(cents.toLong())
        }
        t = t.replace(Regex("$num\\s?\\$")) { m -> readNumber(m.groupValues[1]) + " dollars" }
        val units = linkedMapOf(
            "km/h" to "kilomètres heure", "km" to "kilomètres", "kg" to "kilos", "cm" to "centimètres",
            "mm" to "millimètres", "Go" to "gigaoctets", "Mo" to "mégaoctets", "Ko" to "kilooctets",
            "min" to "minutes", "ms" to "millisecondes", "mn" to "minutes",
        )
        for ((short, long) in units) {
            t = t.replace(Regex("$num\\s?${Regex.escape(short)}(?![\\p{L}])")) { m -> readNumber(m.groupValues[1]) + " " + long }
        }
        // Ordinaux : 1er, 1re, 2e, 3ème, XXIe exclu.
        t = t.replace(Regex("\\b1(er|re|ère)\\b")) { m -> if (m.groupValues[1] == "er") "premier" else "première" }
        t = t.replace(Regex("\\b(\\d+)(e|ème|eme|nd|nde)\\b")) { m -> ordinal(m.groupValues[1].toLong()) }
        // Fractions et barres obliques.
        t = t.replace(Regex("\\b1/2\\b"), "un demi").replace(Regex("\\b1/4\\b"), "un quart")
            .replace(Regex("\\b3/4\\b"), "trois quarts").replace(Regex("\\b1/3\\b"), "un tiers")
        t = t.replace(Regex("(\\d)\\s?/\\s?(\\d)")) { m -> m.groupValues[1] + " sur " + m.groupValues[2] }
        // Nombres restants (décimaux compris).
        t = t.replace(Regex("\\b\\d+(?:,\\d+|\\.\\d+)?\\b")) { m -> readNumber(m.value) }
        // « un » → « une » devant un nom féminin.
        t = t.replace(Regex("\\bun (?=(?:$FEMININE)(?![\\p{L}]))")) { "une " }
        // Symboles.
        t = t.replace("&", " et ").replace("=", " égal ").replace("@", " arobase ")
            .replace(Regex("[~≈]"), " environ ").replace(Regex("[→•|*_#/\\\\]+"), " ")
            .replace(Regex("(?<=\\s)\\+(?=\\s)"), " plus ")
        return t.replace(Regex("\\s+([,.!?;:])"), "$1").replace(Regex("\\s+"), " ").trim()
    }
}
