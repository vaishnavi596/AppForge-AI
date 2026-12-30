package ai.appforge.mobile.core

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * Layer 2 — the app's own memory ("याद"): good answers the owner saves with "📌 याद रखो".
 * A new question is first looked up here; a close match is answered without the internet or AI.
 */
class Notebook(private val prefs: SharedPreferences, @Volatile var archiveFile: java.io.File? = null) {
    @Volatile var onChange: (() -> Unit)? = null
    data class Entry(val q: String, val a: String, val t: Long, val s: Int = 0)
    /** 2.76.0: an entry that left the active list. w = why: old (pushed out by newer ones), folded (into a weekly digest), replaced (same question, new answer),
     *  removed (the owner pressed हटाएँ), bad (a model's "I can't access" line). Nothing is ever deleted from the archive. */
    data class Archived(val e: Entry, val w: String, val at: Long)

    private val keep = KEEP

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

    /** 2.76.0: whatever leaves the active list (older than the newest KEEP, an old answer replaced, a removed or folded entry) goes to the archive first. */
    private fun save(items: List<Entry>, why: String = "old") {
        val prev = all()
        val kept = items.takeLast(keep)
        val keptA = kept.associate { it.q to it.a }
        val leaving = ArrayList<Archived>()
        val now = System.currentTimeMillis()
        prev.forEach { p -> val na = keptA[p.q]; if (na == null) leaving.add(Archived(p, if (items.any { it.q == p.q }) "old" else why, now)) else if (na != p.a) leaving.add(Archived(p, "replaced", now)) }
        val prevQ = prev.map { it.q }.toHashSet()
        items.dropLast(keep).filter { it.q !in prevQ }.forEach { leaving.add(Archived(it, "old", now)) }   // merged in from a backup but already too old for the active list
        if (leaving.isNotEmpty()) toArchive(leaving)
        val arr = JSONArray()
        kept.forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("t", it.t).put("s", it.s)) }
        prefs.edit().putString("notebook", arr.toString()).apply()
        try { onChange?.invoke() } catch (e: Exception) { }
    }

    // ---------------- 2.76.0: the archive (a file on the phone, one JSON line each; backed up to the private repo) ----------------
    private var arcCache: List<Archived>? = null
    private var arcLen = -1L

    @Synchronized fun archive(): List<Archived> {
        val f = archiveFile ?: return emptyList()
        val len = if (f.exists()) f.length() else 0L
        arcCache?.let { if (len == arcLen) return it }
        val out = ArrayList<Archived>()
        if (len > 0) try { f.forEachLine(Charsets.UTF_8) { l -> archLine(l)?.let { out.add(it) } } } catch (e: Exception) { }
        arcCache = out; arcLen = len
        return out
    }

    /** Adds to the archive; an entry already there (same question and answer) is not written twice. Returns how many were new. */
    @Synchronized fun toArchive(list: List<Archived>): Int {
        val f = archiveFile ?: return 0
        val have = archive().map { it.e.q + "\u0000" + it.e.a }.toHashSet()
        val sb = StringBuilder()
        var n = 0
        for (x in list) { val k = x.e.q + "\u0000" + x.e.a; if (k in have) continue; have.add(k); sb.append(archJson(x)).append('\n'); n++ }
        if (n == 0) return 0
        try { f.parentFile?.mkdirs(); f.appendText(sb.toString(), Charsets.UTF_8) } catch (e: Exception) { return 0 }
        arcCache = null
        return n
    }

    /** 2.76.0: entries the owner can bring back: removed, filtered or bad ones that are not active again. Newest first. */
    fun taken(): List<Archived> { val act = all().map { it.q + "\u0000" + it.a }.toHashSet()
        return archive().filter { it.w != "old" && it.w != "folded" && it.w != "replaced" && (it.e.q + "\u0000" + it.e.a) !in act }.distinctBy { it.e.q + "\u0000" + it.e.a }.sortedByDescending { it.at } }

    /** One press: an archived entry goes back into the active list as it was (its time kept). */
    fun bringBack(x: Archived) { val items = all().filter { it.q != x.e.q }.toMutableList(); items.add(x.e.copy(s = maxOf(0, x.e.s))); save(items.sortedBy { it.t }, "replaced") }

    /** 2.76.0: the filter moves entries out of the active list with a reason (they stay in the archive, one press brings them back). */
    fun moveOut(qs: Map<String, String>): Int {
        if (qs.isEmpty()) return 0
        val cur = all(); val now = System.currentTimeMillis()
        val leaving = cur.filter { it.q in qs }.map { Archived(it, "filtered:" + (qs[it.q] ?: ""), now) }
        if (leaving.isEmpty()) return 0
        toArchive(leaving)
        val rest = cur.filter { it.q !in qs }
        val arr = JSONArray(); rest.forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("t", it.t).put("s", it.s)) }
        prefs.edit().putString("notebook", arr.toString()).apply()
        try { onChange?.invoke() } catch (e: Exception) { }
        return leaving.size
    }

    /** Active + archive, each question and answer counted once. */
    fun total(): Int { val k = all().map { it.q + "\u0000" + it.a }.toHashSet(); archive().forEach { k.add(it.e.q + "\u0000" + it.e.a) }; return k.size }

    /** Archive entries that may still answer questions (never removed, wrong or bad ones). */
    private fun searchable(): List<Entry> = searchWords().map { it.first }

    /** Archive entries with their word sets, built once per change of the archive or the active list (a search then only counts shared words). */
    private var swKey: Pair<Any?, Long>? = null
    private var swList: List<Pair<Entry, Set<String>>> = emptyList()
    @Synchronized private fun searchWords(): List<Pair<Entry, Set<String>>> {
        val arc = archive(); val key = Pair(cacheRaw, arcLen)
        if (key == swKey) return swList
        val act = all().map { it.q }.toHashSet()
        swList = arc.filter { (it.w == "old" || it.w == "folded") && it.e.s >= 0 && it.e.q !in act }.distinctBy { it.e.q }.map { it.e to words(it.e.q + " " + it.e.a) }
        swKey = Pair(cacheRaw, arcLen)
        return swList
    }

    private val wordCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Set<String>>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Set<String>>?) = size > 20000
    })
    private fun wordsOf(s: String): Set<String> = wordCache[s] ?: words(s).also { wordCache[s] = it }

    fun add(q: String, a: String) {
        val old = all().firstOrNull { it.q.trim() == q.trim() }
        val items = all().filter { it.q.trim() != q.trim() }.toMutableList()
        items.add(Entry(q.trim(), a.trim(), System.currentTimeMillis(), if (old != null && old.a == a.trim()) old.s else 0))
        save(items)
    }

    /** Merge a backup: new questions are added, for a known question the newer entry wins. Returns how many were new. */
    fun mergeFrom(other: List<Entry>): Int {
        val cur = all().associateBy { it.q }.toMutableMap()
        val gone = archive().filter { it.w != "old" && it.w != "folded" }.map { it.e.q + "\u0000" + it.e.a }.toHashSet()   // 2.76.0: what the owner or the filter took out does not come back from an older backup
        var added = 0
        for (e in other) { if ((e.q + "\u0000" + e.a) in gone) continue; val c = cur[e.q]; if (c == null) { added++; cur[e.q] = e } else if (e.t > c.t) cur[e.q] = e }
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
        save(rest.filter { e -> digests.none { it.q == e.q } }, "folded")
        return old.size
    }

    /** 2.10.1: "I have no GitHub / memory access, paste it here" is the model's habit, not a fact. Such lines must never live in the notebook (the app kept feeding them back to the AI). */
    fun purgeBad(): Int {
        val bad = all().filter { isDenial(it.q + " " + it.a) }
        if (bad.isEmpty()) return 0
        save(all().filter { e -> bad.none { it.q == e.q } }, "bad")
        return bad.size
    }

    /** why = removed (the owner's own हटाएँ) or old (an app rule that keeps the active list short). Either way the entry stays in the archive. */
    fun remove(q: String, why: String = "removed") = save(all().filter { it.q != q }, why)

    /** A fact the app learned from a conversation (the newest 60 stay active; older ones move to the archive and can still be found). */
    fun addLearned(fact: String, topic: String = "") {
        val f = fact.trim().trimStart('-', '•', '*', ' ').take(260)
        if (f.length < 12) return
        if (isDenial(f)) return   // never learn the model's own "I cannot access X" as a fact
        if (Regex("nvapi|AIza|github_pat|ghp_|[A-Za-z0-9_\\-]{32,}|\\d{10,}").containsMatchIn(f)) return   // never keep anything that looks like a key or a number
        val q = "सीखा: " + f.take(60)
        if (all().any { it.q == q && it.s < 0 }) return
        add(q, if (topic.isNotEmpty()) "[$topic • " + java.text.SimpleDateFormat("d MMM", java.util.Locale("hi", "IN")).format(java.util.Date()) + "] " + f else f)
        all().filter { it.q.startsWith("सीखा: ") }.sortedBy { it.t }.dropLast(60).forEach { remove(it.q, "old") }
    }

    /** Saved notes that share at least two words with the question (learned facts and daily digests first). */
    fun relevant(question: String, n: Int): List<Entry> {
        val qw = words(question)
        if (qw.size < 2) return emptyList()
        val act = all().filter { it.s >= 0 }
        val score = { e: Entry -> wordsOf(e.q + " " + e.a).count { it in qw } }
        val a = act.map { it to score(it) }.filter { it.second >= 2 }
        val b = searchWords().mapNotNull { (e, w) -> val c = w.count { it in qw }; if (c >= 2) e to c else null }
        return (a.map { Triple(it.first, it.second, 1) } + b.map { Triple(it.first, it.second, 0) })
            .sortedWith(compareByDescending<Triple<Entry, Int, Int>> { it.second }.thenByDescending { it.third }.thenByDescending { it.first.t }).take(n).map { it.first }
    }

    companion object {
        private val DENIAL = Regex("(नहीं|न)\\s*(देख|कर|पढ़|खोल|चला)\\s*(सकता|सकती|पाता)|एक्सेस\\s*(नहीं|नही)|कोई\\s*एक्सेस|यहाँ\\s*पेस्ट|पेस्ट\\s*कर|no access|cannot access|can't access|स्थायी\\s*मेमोरी\\s*नहीं|मेमोरी\\s*बैंक\\s*नहीं", RegexOption.IGNORE_CASE)
        fun isDenial(t: String) = DENIAL.containsMatchIn(t)
        /** The active list (in the app's settings store); the rest lives in the archive. 2.76.0: 500; 2.78.0: 2,000 (the owner's wish). Only the few that fit a question go to an AI. */
        const val KEEP = 2000

        fun archJson(x: Archived): String = JSONObject().put("q", x.e.q).put("a", x.e.a).put("t", x.e.t).put("s", x.e.s).put("w", x.w).put("at", x.at).toString()
        fun archLine(l: String): Archived? = try { if (l.isBlank()) null else JSONObject(l).let { o -> Archived(Entry(o.getString("q"), o.getString("a"), o.optLong("t"), o.optInt("s")), o.optString("w", "old"), o.optLong("at")) } } catch (e: Exception) { null }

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
        for (e in all().filter { it.s >= 0 }) {   // a direct answer comes only from the active list; archived ones only help as context (relevant)
            val ew = wordsOf(e.q)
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
