package ai.appforge.mobile.core

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * Layer 2 — the app's own memory ("याद"): good answers the owner saves with "📌 याद रखो".
 * A new question is first looked up here; a close match is answered without the internet or AI.
 */
class Notebook(private val prefs: SharedPreferences) {
    data class Entry(val q: String, val a: String, val t: Long)

    private val keep = 300

    fun all(): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val arr = JSONArray(prefs.getString("notebook", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Entry(o.getString("q"), o.getString("a"), o.optLong("t")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun save(items: List<Entry>) {
        val arr = JSONArray()
        items.takeLast(keep).forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("t", it.t)) }
        prefs.edit().putString("notebook", arr.toString()).apply()
    }

    fun add(q: String, a: String) {
        val items = all().filter { it.q.trim() != q.trim() }.toMutableList()
        items.add(Entry(q.trim(), a.trim(), System.currentTimeMillis()))
        save(items)
    }

    fun remove(q: String) = save(all().filter { it.q != q })

    companion object {
        private val stop = setOf("है", "हैं", "का", "की", "के", "को", "में", "से", "पर", "और", "क्या", "कैसे", "यह", "वह", "एक", "भी",
            "तो", "ही", "कि", "the", "a", "is", "to", "of", "in", "and", "what", "how")

        fun words(text: String): Set<String> =
            text.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length >= 2 && it !in stop }.toSet()
    }

    /** Best saved answer for a question, or null when nothing is close enough. */
    fun find(question: String): Entry? {
        val qw = words(question)
        if (qw.isEmpty()) return null
        var best: Entry? = null
        var bestScore = 0.0
        for (e in all()) {
            val ew = words(e.q)
            if (ew.isEmpty()) continue
            val common = qw.intersect(ew).size
            if (common < 2 && !(common == 1 && qw.size == 1 && ew.size == 1)) continue
            val score = common / sqrt(qw.size.toDouble() * ew.size)
            if (score > bestScore) {
                bestScore = score; best = e
            }
        }
        return if (bestScore >= 0.6) best else null
    }
}
