package fr.doubledammit.bulle.command

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Phrases dites par Bulle après une action : durées, heures, dates, listes. Calcul pur, testable. */
object Spoken {
    private val DAYS = mapOf(
        DayOfWeek.MONDAY to "lundi", DayOfWeek.TUESDAY to "mardi", DayOfWeek.WEDNESDAY to "mercredi",
        DayOfWeek.THURSDAY to "jeudi", DayOfWeek.FRIDAY to "vendredi", DayOfWeek.SATURDAY to "samedi", DayOfWeek.SUNDAY to "dimanche",
    )
    private val MONTHS = listOf(
        "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre",
    )

    /** « 1 heure 30 », « 10 minutes », « 1 minute 30 », « 45 secondes ». */
    fun duration(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        val parts = ArrayList<String>()
        if (h > 0) parts += if (h == 1) "1 heure" else "$h heures"
        if (m > 0) parts += if (h > 0) "$m" else if (m == 1) "1 minute" else "$m minutes"
        if (s > 0) parts += if (h > 0 || m > 0) "$s" else if (s == 1) "1 seconde" else "$s secondes"
        if (h == 0 && m > 0 && s > 0) parts[0] = if (m == 1) "1 minute" else "$m minutes"
        return parts.joinToString(" ").ifEmpty { "0 seconde" }
    }

    /** « 7 h 30 », « 7 h », « midi », « minuit ». */
    fun clock(hour: Int, minute: Int): String = when {
        hour == 12 && minute == 0 -> "midi"
        hour == 0 && minute == 0 -> "minuit"
        minute == 0 -> "$hour h"
        else -> "$hour h " + minute.toString().padStart(2, '0')
    }

    fun dayName(date: LocalDate) = DAYS.getValue(date.dayOfWeek)

    /** « le lundi 14 décembre 2026 ». */
    fun date(date: LocalDate): String {
        val d = if (date.dayOfMonth == 1) "1er" else date.dayOfMonth.toString()
        return "le ${dayName(date)} $d ${MONTHS[date.monthValue - 1]} ${date.year}"
    }

    /** « aujourd'hui », « demain », « mercredi 16 décembre ». */
    fun relativeDay(date: LocalDate, today: LocalDate): String = when (date.toEpochDay() - today.toEpochDay()) {
        0L -> "aujourd'hui"
        1L -> "demain"
        2L -> "après-demain"
        else -> "${dayName(date)} ${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"
    }

    /** « demain à 14 h ». */
    fun moment(start: LocalDateTime, today: LocalDate): String =
        relativeDay(start.toLocalDate(), today) + " à " + clock(start.hour, start.minute)

    /** « a », « a et b », « a, b et c ». */
    fun list(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " et " + items.last()
    }

    /** Jours de répétition d'une alarme (format Calendar : dimanche = 1). */
    fun repeat(days: List<Int>): String = when {
        days.isEmpty() -> ""
        days.size == 7 -> "tous les jours"
        days.sorted() == listOf(2, 3, 4, 5, 6) -> "en semaine"
        days.sorted() == listOf(1, 7) -> "le week-end"
        else -> "le " + list(days.sorted().map { listOf("", "dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")[it] })
    }

    /** Numéro au format international pour WhatsApp (France par défaut : 06… → 336…). */
    fun international(number: String): String {
        val d = number.filter { it.isDigit() || it == '+' }
        return when {
            d.startsWith("+") -> d.drop(1)
            d.startsWith("00") -> d.drop(2)
            d.startsWith("0") && d.length == 10 -> "33" + d.drop(1)
            else -> d
        }
    }

    /** Texte simplifié : minuscules, sans accents ni ligatures (« Œufs » → « oeufs »), lettres et chiffres seulement. */
    fun plain(s: String): String =
        Normalizer.normalize(s.lowercase().replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Clé de comparaison d'un texte : simplifié et sans articles (« du lait » ~ « lait »). */
    fun key(s: String): String {
        val n = plain(s)
        return n.replace(Regex("^(?:(?:du|de la|de l|des|de|d|le|la|l|les|un|une|mon|ma|mes|ton|ta|tes) )+"), "").trim()
    }
}

/** Choix du contact le plus proche d'un nom dicté (calcul pur, testable). */
object ContactMatcher {
    data class Contact(val name: String, val number: String)

    fun best(query: String, contacts: List<Contact>): Contact? {
        val full = Spoken.key(query)
        val plain = Spoken.plain(query)
        if (full.isEmpty() && plain.isEmpty()) return null
        return contacts.map { c ->
            c to maxOf(score(plain, Spoken.plain(c.name)), score(full, Spoken.key(c.name)))
        }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    private fun score(q: String, name: String): Int = when {
        q.isEmpty() || name.isEmpty() -> 0
        name == q -> 100
        name.split(' ').contains(q) -> 85
        name.startsWith(q) -> 80
        q.split(' ').all { w -> name.split(' ').any { it == w } } -> 70
        name.contains(q) && q.length >= 3 -> 60
        distance(q, name) <= maxOf(1, minOf(q.length, name.length) / 4) -> 40
        else -> 0
    }

    private fun distance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            cur.copyInto(prev)
        }
        return prev[b.length]
    }
}
