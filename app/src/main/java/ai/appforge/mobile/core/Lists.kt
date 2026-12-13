package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject

/** 2.45.0: numbered lists the app or the AI gave (fixes, steps, options) are kept whole, so "5 नंबर लगाओ" later, even after the
 *  app was closed, still means the 5th item of the last list. Pure Kotlin: the bench tests it. */
object Lists {
    class Saved(val title: String, val items: List<String>, val at: Long)

    private val ITEM = Regex("^\\s*(?:[-*•]\\s*)?(?:\\*\\*)?([0-9०-९]{1,2})(?:\\*\\*)?\\s*[.)।:]\\s*(?:\\*\\*)?(.+)$")
    private const val DEV = "०१२३४५६७८९"
    private fun num(s: String): Int? = s.map { c -> val i = DEV.indexOf(c); if (i >= 0) ('0' + i) else c }.joinToString("").toIntOrNull()
    private fun clean(s: String) = s.replace("**", "").replace(Regex("\\s+"), " ").trim()

    /** The longest numbered run (1, 2, 3 …) in a text; null when fewer than 2 items. */
    fun extract(text: String, at: Long = 0L): Saved? {
        val lines = text.lines()
        var best: Pair<Int, List<String>>? = null
        var i = 0
        while (i < lines.size) {
            val m = ITEM.find(lines[i])
            if (m != null && num(m.groupValues[1]) == 1) {
                val items = arrayListOf(clean(m.groupValues[2]))
                var j = i + 1; var want = 2; var gap = 0
                while (j < lines.size && gap <= 6) {   // sub-lines and blank lines may sit between items
                    val k = ITEM.find(lines[j])?.let { num(it.groupValues[1]) }
                    if (k == want) { items.add(clean(ITEM.find(lines[j])!!.groupValues[2])); want++; gap = 0 }
                    else if (k == 1) break
                    else if (lines[j].isNotBlank()) gap++
                    j++
                }
                if (items.size >= 2 && (best == null || items.size > best.second.size)) best = i to items
                i = j
            } else i++
        }
        val b = best ?: return null
        val title = lines.take(b.first).lastOrNull { it.isNotBlank() }?.let { clean(it).trimEnd(':', '：') }?.take(120) ?: ""
        return Saved(title.ifBlank { clean(text.lines().firstOrNull().orEmpty()).take(120) }, b.second.map { it.take(400) }, at)
    }

    private val WORDS = listOf(
        listOf("एक", "पहला", "पहले", "पहली", "ek", "pehla", "pahla", "first"),
        listOf("दो", "दूसरा", "दूसरे", "दूसरी", "do", "doosra", "dusra", "second"),
        listOf("तीन", "तीसरा", "तीसरे", "तीसरी", "teen", "tisra", "teesra", "third"),
        listOf("चार", "चौथा", "चौथे", "चौथी", "char", "chaar", "chautha", "fourth"),
        listOf("पाँच", "पांच", "पाच", "पाँचवाँ", "पांचवां", "पाँचवा", "पांचवा", "पाँचवें", "पांचवें", "paanch", "panch", "pach", "panchva", "fifth"),
        listOf("छह", "छः", "छे", "छठा", "छठे", "chhe", "chhah", "chhatha", "sixth"),
        listOf("सात", "सातवाँ", "सातवां", "सातवा", "saat", "sat", "satva", "seventh"),
        listOf("आठ", "आठवाँ", "आठवां", "आठवा", "aath", "ath", "athva", "eighth"),
        listOf("नौ", "नौवाँ", "नौवां", "नौवा", "nau", "nauva", "ninth"),
        listOf("दस", "दसवाँ", "दसवां", "दसवा", "das", "dasva", "tenth"))

    /** "5 नंबर", "नंबर 5", "पाँच नंबर", "पाँचवाँ सुधार", "point 5", "#5", "5th" → 5; null when the text names no item. */
    fun ref(text: String): Int? {
        val t = text.lowercase()
        val n = "([0-9०-९]{1,2})"
        val tag = "(?:नंबर|नम्बर|नं\\.?|number|no\\.?|num|nambar|nanbar|पॉइंट|पॉइन्ट|point|बिंदु|क्रमांक)"
        Regex("$n\\s*$tag").find(t)?.let { return num(it.groupValues[1]) }
        Regex("$tag\\s*$n(?![0-9])").find(t)?.let { return num(it.groupValues[1]) }
        Regex("#\\s*$n").find(t)?.let { return num(it.groupValues[1]) }
        Regex("(?<![0-9])$n\\s*(?:st|nd|rd|th|वाँ|वां|वा|वें|वीं)(?![a-z])").find(t)?.let { return num(it.groupValues[1]) }
        val toks = t.split(Regex("[^\\p{L}\\p{M}]+"))
        for ((k, words) in WORDS.withIndex()) {
            for (w in words) {
                val i = toks.indexOf(w)
                if (i < 0) continue
                val ordinal = Regex("(?:वाँ|वां|वा|ला|रा|था|ठा|वें)$").containsMatchIn(w) && w.length > 2
                val next = toks.getOrNull(i + 1).orEmpty()
                if (ordinal && w !in setOf("पहले", "दो", "do")) return k + 1
                if (Regex("^(?:नंबर|नम्बर|number|nambar|point|पॉइंट|सुधार|sudhar|बिंदु)$").matches(next)) return k + 1
            }
        }
        return null
    }

    fun toJson(lists: List<Saved>): String = JSONArray().also { a ->
        lists.takeLast(10).forEach { s -> a.put(JSONObject().put("t", s.title).put("i", JSONArray(s.items)).put("at", s.at)) }
    }.toString()

    fun fromJson(js: String?): List<Saved> = try {
        val a = JSONArray(js ?: "[]")
        (0 until a.length()).map { k -> val o = a.getJSONObject(k); val i = o.getJSONArray("i"); Saved(o.optString("t"), (0 until i.length()).map { i.getString(it) }, o.optLong("at")) }
    } catch (e: Exception) { emptyList() }

    /** A new list is added at the end; the same list again replaces the older copy. */
    fun remember(lists: List<Saved>, s: Saved): List<Saved> = (lists.filter { it.items != s.items } + s).takeLast(10)

    /** What "N नंबर" in the owner's words points to, from the newest list that has an item N. */
    fun resolve(text: String, lists: List<Saved>): Pair<Saved, Int>? {
        val n = ref(text) ?: return null
        val s = lists.lastOrNull { it.items.size >= n && n >= 1 } ?: return null
        return s to n
    }

    fun resolveText(text: String, lists: List<Saved>): String? {
        val (s, n) = resolve(text, lists) ?: return null
        return "मालिक के \"" + n + " नंबर\" का मतलब (ऐप की सहेजी सूची" + (if (s.title.isNotBlank()) ": " + s.title else "") + "):\n" +
            n + ". " + s.items[n - 1] + "\n\nपूरी सूची:\n" + s.items.mapIndexed { i, it -> (i + 1).toString() + ". " + it.take(160) }.joinToString("\n")
    }

    fun summary(lists: List<Saved>): String = if (lists.isEmpty()) "अभी कोई सूची सहेजी नहीं।" else
        lists.takeLast(3).reversed().joinToString("\n\n") { s -> "सूची: " + s.title + "\n" + s.items.mapIndexed { i, it -> (i + 1).toString() + ". " + it.take(160) }.joinToString("\n") }
}
