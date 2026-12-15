package fr.doubledammit.bulle.system

import fr.doubledammit.bulle.ai.AiException
import fr.doubledammit.bulle.command.Spoken
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Météo gratuite et sans clé : Open-Meteo (géocodage de la ville puis prévisions sur 7 jours).
 * Appels bloquants : hors du thread principal.
 */
object Weather {
    data class Place(val name: String, val country: String, val latitude: Double, val longitude: Double)

    /** Phrase à dire pour cette ville et ce jour (0 aujourd'hui, 1 demain…), et le nom de la ville trouvée. */
    fun report(city: String, dayOffset: Int, rainFocus: Boolean, today: LocalDate = LocalDate.now()): Pair<String, Place> {
        val place = geocode(city) ?: throw AiException("Je ne trouve pas la ville « $city ».", 404)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum" +
            "&timezone=auto&forecast_days=7"
        return sentence(place, get(url), dayOffset, rainFocus, today) to place
    }

    fun geocode(city: String): Place? {
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=fr&format=json&name=" +
            URLEncoder.encode(city.trim(), "UTF-8")
        return parsePlace(get(url))
    }

    fun parsePlace(json: JSONObject): Place? {
        val r = json.optJSONArray("results")?.optJSONObject(0) ?: return null
        return Place(r.optString("name"), r.optString("country"), r.optDouble("latitude"), r.optDouble("longitude"))
    }

    private fun get(url: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
        }
        try {
            val status = conn.responseCode
            if (status !in 200..299) throw AiException("Service météo indisponible (erreur $status).", status)
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: IOException) {
            throw AiException("Météo : réseau indisponible.")
        } finally {
            conn.disconnect()
        }
    }

    /** Ciel selon le code WMO d'Open-Meteo. */
    fun describe(code: Int): String = when (code) {
        0 -> "ciel dégagé"
        1 -> "plutôt ensoleillé"
        2 -> "partiellement nuageux"
        3 -> "temps couvert"
        45, 48 -> "brouillard"
        51, 53, 55 -> "bruine"
        56, 57 -> "bruine verglaçante"
        61 -> "petite pluie"
        63 -> "pluie"
        65 -> "forte pluie"
        66, 67 -> "pluie verglaçante"
        71 -> "un peu de neige"
        73 -> "neige"
        75 -> "fortes chutes de neige"
        77 -> "grains de neige"
        80 -> "quelques averses"
        81 -> "averses"
        82 -> "violentes averses"
        85, 86 -> "averses de neige"
        95 -> "orages"
        96, 99 -> "orages avec grêle"
        else -> "temps variable"
    }

    /** Phrase de prévision (calcul pur, testable). */
    fun sentence(place: Place, json: JSONObject, dayOffset: Int, rainFocus: Boolean, today: LocalDate): String {
        val where = place.name + if (place.country.isNotBlank() && place.country != "France") " (${place.country})" else ""
        val daily = json.optJSONObject("daily") ?: throw AiException("Prévisions illisibles.")
        val i = dayOffset.coerceIn(0, (daily.optJSONArray("time")?.length() ?: 1) - 1)
        fun d(name: String) = daily.optJSONArray(name)?.optDouble(i) ?: Double.NaN
        val min = d("temperature_2m_min")
        val max = d("temperature_2m_max")
        val rain = d("precipitation_probability_max")
        val sky = describe(daily.optJSONArray("weather_code")?.optInt(i) ?: -1)
        val day = Spoken.relativeDay(today.plusDays(i.toLong()), today)
        val rainText = if (rain.isNaN()) "" else "${rain.roundToInt()} % de risque de pluie"
        val range = if (min.isNaN() || max.isNaN()) "" else "entre ${min.roundToInt()} et ${max.roundToInt()} degrés"
        if (rainFocus) {
            val dayCap = day.replaceFirstChar { it.uppercase() }
            if (rain.isNaN()) return "$dayCap à $where : $sky."
            val advice = when {
                rain >= 60 -> "prends un parapluie"
                rain >= 30 -> "un parapluie peut servir"
                else -> "pas besoin de parapluie"
            }
            return "$dayCap à $where, ${rain.roundToInt()} % de risque de pluie ($sky) : $advice."
        }
        val current = json.optJSONObject("current")
        if (i == 0 && current != null) {
            val now = current.optDouble("temperature_2m")
            val feel = current.optDouble("apparent_temperature")
            val nowSky = describe(current.optInt("weather_code", -1))
            val feelText = if (!feel.isNaN() && (feel - now).roundToInt() != 0) " (ressenti ${feel.roundToInt()})" else ""
            val rest = listOf(range, rainText).filter { it.isNotEmpty() }.joinToString(", ")
            return "À $where, il fait ${now.roundToInt()} degrés$feelText, $nowSky. Aujourd'hui $rest."
        }
        val details = listOf(sky, range, rainText).filter { it.isNotEmpty() }.joinToString(", ")
        return "${day.replaceFirstChar { it.uppercase() }} à $where : $details."
    }
}
