package fr.doubledammit.bulle.command

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Durées (« dix minutes », « une heure et demie »), heures (« sept heures et quart », « midi »,
 * « 8 h du soir ») et jours (« demain », « lundi », « le 20 décembre ») dits en français, sur un
 * texte normalisé. Calcul pur, testable.
 */
object TimeParser {
    data class Clock(val hour: Int, val minute: Int)

    private val MONTHS = listOf(
        "janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre",
    )
    private val WEEKDAYS = listOf(
        "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
        "jeudi" to DayOfWeek.THURSDAY, "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY,
        "dimanche" to DayOfWeek.SUNDAY,
    )

    /**
     * Chiffres à la place des nombres en lettres, et corrections de la dictée hors ligne :
     * « sept heures » est souvent entendu « cette heure ».
     */
    fun prepare(normalized: String): String {
        val t = " $normalized ".replace(Regex(" (?:cette|set|c est) heures? "), " sept heures ")
            .replace(" premier ", " 1 ").replace(" 1er ", " 1 ").replace(" 1re ", " 1 ")
            .replace(" et demi ", " et demie ")
        return FrenchNumbers.digitize(t.trim())
    }

    /** Durée en secondes, ou null si aucune n'est dite. */
    fun duration(normalized: String): Int? {
        var t = " " + prepare(normalized) + " "
        var total = 0
        var found = false
        fun take(regex: Regex, value: (MatchResult) -> Int) {
            while (true) {
                val m = regex.find(t) ?: return
                total += value(m)
                found = true
                t = t.replaceRange(m.range, " ")
            }
        }
        take(Regex(" (\\d+) ?h(\\d{1,2})? ")) { m -> m.groupValues[1].toInt() * 3600 + (m.groupValues[2].toIntOrNull() ?: 0) * 60 }
        take(Regex(" 1 demie? heure | demie? heure ")) { 1800 }
        take(Regex(" (?:(\\d+) )?quarts? d heure ")) { m -> (m.groupValues[1].toIntOrNull() ?: 1) * 900 }
        take(Regex(" (\\d+) heures? et demie ")) { m -> m.groupValues[1].toInt() * 3600 + 1800 }
        take(Regex(" (\\d+) heures? et quart ")) { m -> m.groupValues[1].toInt() * 3600 + 900 }
        take(Regex(" (\\d+) heures?(?: (?:et )?(\\d+)(?: minutes?| min| mn)?)? ")) { m ->
            m.groupValues[1].toInt() * 3600 + (m.groupValues[2].toIntOrNull() ?: 0) * 60
        }
        take(Regex(" (\\d+) ?(?:minutes?|min|mn) et demie ")) { m -> m.groupValues[1].toInt() * 60 + 30 }
        take(Regex(" (\\d+) ?(?:minutes?|min|mn)(?: (?:et )?(\\d+)(?: secondes?| sec| s)?)? ")) { m ->
            m.groupValues[1].toInt() * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        }
        take(Regex(" (\\d+) ?(?:secondes?|sec|s) ")) { m -> m.groupValues[1].toInt() }
        return if (found && total > 0) total else null
    }

    /** Heure d'horloge, ou null si aucune n'est dite. */
    fun clock(normalized: String): Clock? {
        val t = " " + prepare(normalized) + " "
        var hour: Int
        var minute: Int
        val noon = Regex(" (midi|minuit)(?: (et demie|et quart|moins le quart|moins quart|(\\d{1,2})(?: minutes?)?))? ").find(t)
        val hm = Regex(
            " (\\d{1,2}) ?(?:h|heures?) ?(?:(\\d{1,2})(?: minutes?)?|(et demie|et quart|moins le quart|moins quart|moins (\\d{1,2})))? ",
        ).find(t)
        val bare = Regex(" (?:a|vers|pour) (\\d{1,2})(?: (\\d{2}))? ").find(t)
        val tail: String
        when {
            hm != null -> {
                hour = hm.groupValues[1].toInt()
                minute = hm.groupValues[2].toIntOrNull() ?: 0
                tail = hm.groupValues[3]
                if (tail.startsWith("moins ") && hm.groupValues[4].isNotEmpty()) {
                    hour -= 1
                    minute = 60 - hm.groupValues[4].toInt()
                }
            }
            noon != null -> {
                hour = if (noon.groupValues[1] == "midi") 12 else 0
                minute = noon.groupValues[3].toIntOrNull() ?: 0
                tail = noon.groupValues[2]
            }
            bare != null -> {
                hour = bare.groupValues[1].toInt()
                minute = bare.groupValues[2].toIntOrNull() ?: 0
                tail = ""
            }
            else -> return null
        }
        when (tail) {
            "et demie" -> minute = 30
            "et quart" -> minute = 15
            "moins le quart", "moins quart" -> {
                hour -= 1
                minute = 45
            }
        }
        if (hour < 0) hour += 24
        val evening = Regex(" (?:du soir|de l apres midi|de l aprem|ce soir|cet apres midi|l apres midi|cette apres midi) ").containsMatchIn(t)
        if (evening && hour in 1..11) hour += 12
        if (hour !in 0..24 || minute !in 0..59) return null
        return Clock(hour % 24, minute)
    }

    /** Jour dit (« demain », « lundi », « le 20 décembre », « dans 3 jours »), ou null si aucun. */
    fun day(normalized: String, today: LocalDate): LocalDate? {
        val t = " " + prepare(normalized) + " "
        if (" apres demain " in t) return today.plusDays(2)
        if (" demain " in t) return today.plusDays(1)
        if (Regex(" (?:aujourd hui|ce soir|ce matin|cet apres midi|cette nuit|tout a l heure|tantot) ").containsMatchIn(t)) return today
        Regex(" dans (\\d+) jours? ").find(t)?.let { return today.plusDays(it.groupValues[1].toLong()) }
        if (Regex(" (?:dans 1 semaine|la semaine prochaine) ").containsMatchIn(t)) return today.plusDays(7)
        Regex(" (?:le )?(\\d{1,2})(?: (${MONTHS.joinToString("|")}))(?: (\\d{4}))? ").find(t)?.let { m ->
            val month = MONTHS.indexOf(m.groupValues[2]) + 1
            return dateOf(today, m.groupValues[1].toInt(), month, m.groupValues[3].toIntOrNull())
        }
        Regex(" le (\\d{1,2}) ").find(t)?.let { m ->
            val d = m.groupValues[1].toInt()
            if (d in 1..31) {
                val thisMonth = runCatching { today.withDayOfMonth(d) }.getOrNull()
                return if (thisMonth != null && !thisMonth.isBefore(today)) thisMonth else runCatching {
                    today.plusMonths(1).withDayOfMonth(d)
                }.getOrNull()
            }
        }
        for ((name, dow) in WEEKDAYS) {
            if (" $name " in t) return today.with(TemporalAdjusters.next(dow))
        }
        if (Regex(" ce (?:week end|weekend) ").containsMatchIn(t)) {
            return if (today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY) today
            else today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
        }
        return null
    }

    private fun dateOf(today: LocalDate, d: Int, month: Int, year: Int?): LocalDate? {
        val y = year ?: today.year
        val date = runCatching { LocalDate.of(y, month, d) }.getOrNull() ?: return null
        return if (year == null && date.isBefore(today)) date.plusYears(1) else date
    }

    // ------------------------------------------------ Mots d'une expression de temps

    private val TIME_WORDS = setOf(
        "h", "heure", "heures", "minute", "minutes", "min", "mn", "seconde", "secondes", "et", "demie", "demi", "quart",
        "quarts", "moins", "le", "midi", "minuit", "demain", "apres", "soir", "matin", "ce", "cet", "cette", "du", "de",
        "la", "l", "nuit", "aujourd", "hui", "prochain", "prochaine", "semaine", "jour", "jours", "aprem", "d", "tout",
        "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche", "week", "end", "weekend",
        "premier", "1er",
    ) + MONTHS
    private val STRONG = setOf(
        "heure", "heures", "minute", "minutes", "min", "mn", "seconde", "secondes", "midi", "minuit", "demain", "soir",
        "matin", "nuit", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche", "weekend",
    ) + MONTHS
    private val PREPS = setOf("a", "vers", "pour", "dans", "avant", "des", "jusqu")

    /** Mot qui peut faire partie d'une expression de temps. */
    fun isTimeWord(w: String) = w in TIME_WORDS || FrenchNumbers.isNumberWord(w) || Regex("\\d+h\\d*|\\d+min|\\d+er").matches(w)

    /** Mot qui, à lui seul, indique un moment ou une durée (pas « le », « de »…). */
    fun isStrongTimeWord(w: String) = w in STRONG || FrenchNumbers.isNumberWord(w) || Regex("\\d+h\\d*|\\d+min").matches(w)

    /** Nombre de mots de temps en fin de liste (avec leur préposition), 0 s'il n'y en a pas. */
    fun tailLength(words: List<String>): Int {
        var j = words.size - 1
        var strong = false
        while (j >= 0) {
            val w = words[j]
            when {
                isTimeWord(w) -> if (isStrongTimeWord(w)) strong = true
                w in PREPS && strong -> Unit
                else -> break
            }
            j--
        }
        return if (strong) words.size - 1 - j else 0
    }

    /** Nombre de mots de temps en tête de liste (avec prépositions), 0 s'il n'y en a pas. */
    fun headLength(words: List<String>): Int {
        var j = 0
        var strong = false
        var lastStrong = -1
        while (j < words.size) {
            val w = words[j]
            if (isTimeWord(w) || w in PREPS) {
                if (isStrongTimeWord(w)) {
                    strong = true
                    lastStrong = j
                }
                j++
            } else {
                break
            }
        }
        return if (strong) lastStrong + 1 else 0
    }
}
