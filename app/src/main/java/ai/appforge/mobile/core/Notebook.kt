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
    @Volatile var onChange: (() -> Unit)? = null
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
        try { onChange?.invoke() } catch (e: Exception) { }
    }

    fun add(q: String, a: String) {
        val items = all().filter { it.q.trim() != q.trim() }.toMutableList()
        items.add(Entry(q.trim(), a.trim(), System.currentTimeMillis()))
        save(items)
    }

    /** Merge a backup: new questions are added, for a known question the newer entry wins. Returns how many were new. */
    fun mergeFrom(other: List<Entry>): Int {
        val cur = all().associateBy { it.q }.toMutableMap()
        var added = 0
        for (e in other) { val c = cur[e.q]; if (c == null) { added++; cur[e.q] = e } else if (e.t > c.t) cur[e.q] = e }
        if (added > 0 || other.isNotEmpty()) { val cb = onChange; onChange = null; save(cur.values.sortedBy { it.t }); onChange = cb }
        return added
    }

    fun remove(q: String) = save(all().filter { it.q != q })

    /** A fact the app learned from a conversation (at most 60 are kept, oldest first to go). */
    fun addLearned(fact: String) {
        val f = fact.trim().trimStart('-', '•', '*', ' ').take(260)
        if (f.length < 12) return
        if (Regex("nvapi|AIza|github_pat|ghp_|[A-Za-z0-9_\\-]{32,}|\\d{10,}").containsMatchIn(f)) return   // never keep anything that looks like a key or a number
        val q = "सीखा: " + f.take(60)
        add(q, f)
        all().filter { it.q.startsWith("सीखा: ") }.sortedBy { it.t }.dropLast(60).forEach { remove(it.q) }
    }

    /** Saved notes that share at least two words with the question (learned facts and daily digests first). */
    fun relevant(question: String, n: Int): List<Entry> {
        val qw = words(question)
        if (qw.size < 2) return emptyList()
        return all().map { e -> e to qw.intersect(words(e.q + " " + e.a)).size }
            .filter { it.second >= 2 }.sortedByDescending { it.second }.take(n).map { it.first }
    }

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
