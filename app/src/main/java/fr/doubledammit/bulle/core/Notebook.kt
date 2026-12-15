package fr.doubledammit.bulle.core

import android.content.Context
import fr.doubledammit.bulle.command.Spoken
import org.json.JSONArray
import org.json.JSONObject

/** Opérations de la liste de courses (calcul pur, testable). */
object ShoppingList {
    /** Ajoute sans doublon (« lait » et « du lait » sont le même article) : (nouvelle liste, articles ajoutés). */
    fun add(list: List<String>, items: List<String>): Pair<List<String>, List<String>> {
        val out = list.toMutableList()
        val added = ArrayList<String>()
        for (item in items.map { it.trim() }.filter { it.isNotEmpty() }) {
            if (out.none { Spoken.key(it) == Spoken.key(item) }) {
                out += item
                added += item
            }
        }
        return out to added
    }

    /** Retire l'article le plus proche : (nouvelle liste, article retiré ou null). */
    fun remove(list: List<String>, item: String): Pair<List<String>, String?> {
        val k = Spoken.key(item)
        val found = list.firstOrNull { Spoken.key(it) == k }
            ?: list.firstOrNull { Spoken.key(it).contains(k) || k.contains(Spoken.key(it)) }
            ?: return list to null
        return list.filterNot { it === found } to found
    }
}

/** Notes et liste de courses gardées sur le téléphone (préférences privées de l'appli). */
class Notebook(context: Context) {
    data class Note(val text: String, val at: Long)

    private val prefs = context.applicationContext.getSharedPreferences("bulle_carnet", Context.MODE_PRIVATE)

    fun notes(): List<Note> {
        val arr = runCatching { JSONArray(prefs.getString(NOTES, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { Note(it.optString("t"), it.optLong("at")) }
        }.filter { it.text.isNotBlank() }
    }

    fun addNote(text: String) {
        val all = (notes() + Note(text.trim(), System.currentTimeMillis())).takeLast(MAX_NOTES)
        val arr = JSONArray()
        all.forEach { arr.put(JSONObject().put("t", it.text).put("at", it.at)) }
        prefs.edit().putString(NOTES, arr.toString()).apply()
    }

    fun clearNotes() = prefs.edit().remove(NOTES).apply()

    fun list(): List<String> {
        val arr = runCatching { JSONArray(prefs.getString(LIST, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    }

    private fun saveList(items: List<String>) {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        prefs.edit().putString(LIST, arr.toString()).apply()
    }

    /** Articles réellement ajoutés (les doublons sont ignorés). */
    fun addToList(items: List<String>): List<String> {
        val (next, added) = ShoppingList.add(list(), items)
        saveList(next)
        return added
    }

    fun removeFromList(item: String): String? {
        val (next, removed) = ShoppingList.remove(list(), item)
        if (removed != null) saveList(next)
        return removed
    }

    fun clearList() = prefs.edit().remove(LIST).apply()

    private companion object {
        const val NOTES = "notes"
        const val LIST = "courses"
        const val MAX_NOTES = 100
    }
}
