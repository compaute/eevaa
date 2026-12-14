package fr.doubledammit.bulle.system

import android.content.Context
import android.content.Intent
import fr.doubledammit.bulle.command.CommandParser
import kotlin.math.min

/** Appli installée lançable. */
data class InstalledApp(val label: String, val packageName: String)

/** Choix de l'appli la plus proche d'un nom dicté (calcul pur, testable). */
object AppMatcher {
    fun best(query: String, apps: List<InstalledApp>): InstalledApp? {
        val q = CommandParser.normalize(query).replace(" ", "")
        if (q.isEmpty()) return null
        return apps.map { it to score(q, CommandParser.normalize(it.label).replace(" ", "")) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun score(q: String, label: String): Int = when {
        label == q -> 100
        label.startsWith(q) || (label.length >= 3 && q.startsWith(label)) -> 80
        label.contains(q) -> 60
        // Fautes de dictée : « youtub », « watsapp ».
        distance(q, label) <= maxOf(1, min(q.length, label.length) / 4) -> 40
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

/** Lance une appli installée à partir de son nom. */
class AppLauncher(private val context: Context) {
    fun installedApps(): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
    }

    /** Renvoie le nom de l'appli lancée, ou null si aucune ne correspond. */
    fun launch(name: String): String? {
        val app = AppMatcher.best(name, installedApps()) ?: return null
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: return null
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return app.label
    }
}
