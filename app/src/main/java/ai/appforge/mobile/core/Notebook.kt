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
    data class Entry(val q: String, val a: String, val t: Long, val s: Int = 0)

    private val keep = 300

    private var cacheRaw: String? = null
    private var cacheList: List<Entry> = emptyList()

    /** 2.12.0: the JSON is parsed only when the stored text changed (all() is called many times per question). */
    fun all(): MutableList<Entry> {
        val raw = prefs.getString("notebook", "[]") ?: "[]"
        if (raw == cacheRaw) return cacheList.toMutableList()
        val parsed = parse(raw)
        cacheRaw = raw; cacheList = parsed
        return parsed.toMutableList()
    }

    private fun parse(raw: String): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Entry(o.getString("q"), o.getString("a"), o.optLong("t"), o.optInt("s")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun save(items: List<Entry>) {
        val arr = JSONArray()
        items.takeLast(keep).forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("t", it.t).put("s", it.s)) }
        prefs.edit().putString("notebook", arr.toString()).apply()
        try { onChange?.invoke() } catch (e: Exception) { }
    }

    fun add(q: String, a: String) {
        val old = all().firstOrNull { it.q.trim() == q.trim() }
        val items = all().filter { it.q.trim() != q.trim() }.toMutableList()
        items.add(Entry(q.trim(), a.trim(), System.currentTimeMillis(), if (old != null && old.a == a.trim()) old.s else 0))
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

    /** 2.8.0: mark an entry right (+1), wrong (-1) or neutral (0). Wrong entries are never used for answers and never taught onward. */
    fun mark(q: String, score: Int) = save(all().map { if (it.q == q) it.copy(s = score) else it })

    /** 2.8.0: once a week the older "सीखा:" facts (7+ days) are folded into ONE short digest so the notebook stays small and sharp. Returns how many were folded. */
    fun compactWeekly(now: Long = System.currentTimeMillis()): Int {
        val old = all().filter { it.q.startsWith("सीखा: ") && it.s >= 0 && now - it.t > 7L * 86400000 }
        if (old.size < 5) return 0
        val day = java.text.SimpleDateFormat("dd MMM", java.util.Locale("hi", "IN")).format(java.util.Date(now))
        val digest = old.sortedByDescending { it.s }.take(15).joinToString("\n") { "• " + it.a.take(110) }
        val rest = all().filter { e -> old.none { it.q == e.q } }.toMutableList()
        rest.add(Entry("साप्ताहिक सार ($day)", digest, now, 0))
        // keep only the 4 newest digests
        val digests = rest.filter { it.q.startsWith("साप्ताहिक सार") }.sortedBy { it.t }.dropLast(4)
        save(rest.filter { e -> digests.none { it.q == e.q } })
        return old.size
    }

    /** 2.10.1: "I have no GitHub / memory access, paste it here" is the model's habit, not a fact. Such lines must never live in the notebook (the app kept feeding them back to the AI). */
    fun purgeBad(): Int {
        val bad = all().filter { isDenial(it.q + " " + it.a) }
        if (bad.isEmpty()) return 0
        save(all().filter { e -> bad.none { it.q == e.q } })
        return bad.size
    }

    fun remove(q: String) = save(all().filter { it.q != q })

    /** A fact the app learned from a conversation (at most 60 are kept, oldest first to go). */
    fun addLearned(fact: String, topic: String = "") {
        val f = fact.trim().trimStart('-', '•', '*', ' ').take(260)
        if (f.length < 12) return
        if (isDenial(f)) return   // never learn the model's own "I cannot access X" as a fact
        if (Regex("nvapi|AIza|github_pat|ghp_|[A-Za-z0-9_\\-]{32,}|\\d{10,}").containsMatchIn(f)) return   // never keep anything that looks like a key or a number
        val q = "सीखा: " + f.take(60)
        if (all().any { it.q == q && it.s < 0 }) return
        add(q, if (topic.isNotEmpty()) "[$topic • " + java.text.SimpleDateFormat("d MMM", java.util.Locale("hi", "IN")).format(java.util.Date()) + "] " + f else f)
        all().filter { it.q.startsWith("सीखा: ") }.sortedBy { it.t }.dropLast(60).forEach { remove(it.q) }
    }

    /** Saved notes that share at least two words with the question (learned facts and daily digests first). */
    fun relevant(question: String, n: Int): List<Entry> {
        val qw = words(question)
        if (qw.size < 2) return emptyList()
        return all().filter { it.s >= 0 }.map { e -> e to qw.intersect(words(e.q + " " + e.a)).size }
            .filter { it.second >= 2 }.sortedByDescending { it.second }.take(n).map { it.first }
    }

    companion object {
        private val DENIAL = Regex("(नहीं|न)\\s*(देख|कर|पढ़|खोल|चला)\\s*(सकता|सकती|पाता)|एक्सेस\\s*(नहीं|नही)|कोई\\s*एक्सेस|यहाँ\\s*पेस्ट|पेस्ट\\s*कर|no access|cannot access|can't access|स्थायी\\s*मेमोरी\\s*नहीं|मेमोरी\\s*बैंक\\s*नहीं", RegexOption.IGNORE_CASE)
        fun isDenial(t: String) = DENIAL.containsMatchIn(t)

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
        for (e in all().filter { it.s >= 0 }) {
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
