package ai.appforge.mobile.core

/**
 * 2.76.0: the owner's wish (30 Dec): doubles, wrong and unneeded entries leave the working memory, only what is useful stays.
 * Fixed rules only (no AI, nothing leaves the phone). Nothing is deleted: Notebook.moveOut puts each one in the archive with
 * its reason, and one press brings it back. Rules, decisions, the owner's own notes and 👍 entries are never touched.
 * Doubtful ones are not moved: the owner decides them on the याद screen.
 */
object MemFilter {
    enum class Kind(val hi: String) { KEEP_RULE("कभी न हटने वाली"), DOUBLE("दोहरी"), WRONG("ग़लत"), LOW("कम ज़रूरी"), DOUBT("शक वाली"), KEEP("रहेगी") }
    data class Verdict(val e: Notebook.Entry, val kind: Kind, val why: String)

    private val DEV = "\\u0900-\\u097F"
    private val RULE = Regex("नियम|नीति|फ़ैसला|फैसला|निर्णय|हमेशा|कभी नहीं|मालिक ने|मालिक की|मालिक चाहते|मालिक हिंदी|अनिवार्य|सिखाया|नहीं छू|मत छू|न छुएँ")
    private val DAILY = Regex("(?<![$DEV])आज(?![$DEV])|नेट (नुकसान|लाभ|मुनाफ़ा)|लाभ-हानि|\\d+ ट्रेड|जीते \\d+|हारे \\d+|अभी चल रहा|अभी (बंद|खुला)")
    private val PENDING = Regex("अभी पूरा|अभी नहीं पढ़|पढ़नी हैं|लानी होंगी|जोड़ना होगा|नहीं है|नहीं हैं|अभी नहीं|बाकी है|बाक़ी|ठीक करना है|करना होगा|टूटा|फेल हो रहा|काम नहीं कर")
    private val CHAT = Regex("आपकी अनुमति के साथ|मैंने .*शुरू कर दी|मैं अभी|कृपया|धन्यवाद")
    private val DOCS = Regex("^(docs|CI|ci|test|tests)[:(]")
    private val SHA = Regex(", ([0-9a-f]{7,})\\)\\s*$")
    private val APP_PREFIX = listOf("सीखा: ", "BOT KING सुधार", "BOT KING आज का हाल", "BOT KING के ताज़ा", "साप्ताहिक सार")

    fun body(e: Notebook.Entry) = e.a.replace(Regex("^\\[[^\\]]*]\\s*"), "").trim()
    private fun group(q: String) = when { q.startsWith("सीखा: ") -> "s"; q.startsWith("BOT KING सुधार") -> "b"; else -> "o" }

    fun judge(list: List<Notebook.Entry>, now: Long = System.currentTimeMillis()): List<Verdict> {
        val keeperOf = doubles(list)
        return verdicts(list, keeperOf, now)
    }

    /** 2.78.0: the memory page asks again after each press; the same list is not checked twice. */
    @Volatile private var lastIn: List<Notebook.Entry>? = null
    @Volatile private var lastOut: List<Verdict> = emptyList()
    @Volatile private var lastDay = 0L
    fun judgeCached(list: List<Notebook.Entry>, now: Long = System.currentTimeMillis()): List<Verdict> {
        val day = now / 3_600_000L
        val li = lastIn
        if (li != null && day == lastDay && li == list) return lastOut
        val out = judge(list, now); lastIn = list.toList(); lastOut = out; lastDay = day
        return out
    }

    /** For each double, the entry that stays (the newer one). */
    fun doubles(list: List<Notebook.Entry>): Map<String, Notebook.Entry> {
        val keeperOf = HashMap<String, Notebook.Entry>()
        // 2.78.0: so 2,000+ entries are checked quickly, a pair is only compared when it can be a double at all: two notes that are doubles share at least
        // three quarters of the smaller one's words, so they must share one of their rarer words (a "prefix" index). Same result as the old pair-by-pair way.
        val seen = ArrayList<Pair<Set<String>, Notebook.Entry>>()
        val bySha = HashMap<String, Notebook.Entry>()
        val prep = list.sortedByDescending { it.t }.map { e -> val b = body(e); Triple(e, b, Notebook.words(b)) }
        val df = HashMap<String, Int>(); prep.forEach { (_, _, w) -> w.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val order = compareBy<String>({ df[it] ?: 0 }, { it })
        val prefIdx = HashMap<String, HashMap<String, MutableList<Int>>>()   // group -> rare word -> seen indexes
        val fullIdx = HashMap<String, HashMap<String, MutableList<Int>>>()   // group -> any word -> seen indexes
        fun need(n: Int) = kotlin.math.ceil(0.75 * n - 1e-9).toInt()
        for ((e, b, w) in prep) {   // newest first: the newer (or the one seen first) is the one that stays
            if (CHAT.containsMatchIn(b) || Notebook.isDenial(e.q + " " + e.a)) continue
            val g = group(e.q)
            var k: Notebook.Entry? = null
            val sorted = if (g != "b" && w.size >= 4) w.sortedWith(order) else emptyList()
            if (g == "b") {
                val s1 = SHA.find(e.a)?.groupValues?.get(1)
                if (s1 != null) { k = bySha[s1]; if (k == null) bySha[s1] = e }
            } else if (w.size >= 4) {
                val cand = HashSet<Int>()
                prefIdx[g]?.let { ix -> for (x in w) ix[x]?.let { cand.addAll(it) } }   // notes no bigger than this one
                fullIdx[g]?.let { ix -> for (x in sorted.take(w.size - need(w.size) + 1)) ix[x]?.let { l -> l.forEach { i -> if (seen[i].first.size > w.size) cand.add(i) } } }   // bigger notes
                var best = Int.MAX_VALUE
                for (i in cand) {
                    if (i >= best) continue
                    val w2 = seen[i].first
                    if (w2.size < 4) continue
                    val c = w.count { it in w2 }
                    if (c.toDouble() / (w.size + w2.size - c) >= 0.6 || c.toDouble() / minOf(w.size, w2.size) >= 0.8) best = i
                }
                if (best != Int.MAX_VALUE) k = seen[best].second
            }
            if (k == null) {
                seen.add(w to e)
                if (g != "b" && w.size >= 4) {
                    val i = seen.size - 1
                    val pi = prefIdx.getOrPut(g) { HashMap() }; sorted.take(w.size - need(w.size) + 1).forEach { x -> pi.getOrPut(x) { ArrayList() }.add(i) }
                    val fi = fullIdx.getOrPut(g) { HashMap() }; w.forEach { x -> fi.getOrPut(x) { ArrayList() }.add(i) }
                }
            } else keeperOf[e.q] = k
        }
        return keeperOf
    }

    private fun verdicts(list: List<Notebook.Entry>, keeperOf: Map<String, Notebook.Entry>, now: Long): List<Verdict> {
        return list.map { e ->
            val b = body(e); val age = (now - e.t) / 86_400_000.0
            val own = APP_PREFIX.none { e.q.startsWith(it) }
            when {
                (e.q.startsWith("BOT KING आज का हाल") || e.q.startsWith("BOT KING के ताज़ा")) && age > 7 -> Verdict(e, Kind.LOW, "7 दिन से पुराना दिन का हाल")
                e.s > 0 || (own && !CHAT.containsMatchIn(b)) || RULE.containsMatchIn(b) -> Verdict(e, Kind.KEEP_RULE, if (e.s > 0) "आपका 👍" else if (own) "आपकी या ऐप की तय बात" else "नियम या फ़ैसला")
                keeperOf[e.q] != null -> Verdict(e, Kind.DOUBLE, "यही बात: " + body(keeperOf[e.q]!!).take(80))
                e.s < 0 || Notebook.isDenial(e.q + " " + e.a) -> Verdict(e, Kind.WRONG, if (e.s < 0) "आपका 👎" else "AI की 'मैं नहीं कर सकता' वाली बात")
                CHAT.containsMatchIn(b) -> Verdict(e, Kind.LOW, "बीच की बातचीत")
                e.q.startsWith("सीखा: ") && DAILY.containsMatchIn(b) -> Verdict(e, Kind.LOW, "एक दिन का हाल")
                e.q.startsWith("BOT KING सुधार") && DOCS.containsMatchIn(b) -> Verdict(e, Kind.LOW, "सिर्फ़ docs/CI वाली पंक्ति (पूरा इतिहास GitHub पर)")
                e.q.startsWith("सीखा: ") && PENDING.containsMatchIn(b) && age > 3 -> Verdict(e, Kind.DOUBT, "शायद अब पुरानी ('बाक़ी है' जैसी)")
                else -> Verdict(e, Kind.KEEP, "")
            }
        }
    }

    /** Counts per kind, in a fixed order, for the screen and the report. */
    fun counts(v: List<Verdict>): List<Pair<Kind, Int>> = Kind.values().map { k -> k to v.count { it.kind == k } }

    /** Moves doubles, wrong and unneeded ones out (to the archive, with the reason). Doubtful ones stay. Returns how many moved. */
    fun apply(nb: Notebook, now: Long = System.currentTimeMillis()): Int {
        val v = judge(nb.all(), now)
        return nb.moveOut(v.filter { it.kind == Kind.DOUBLE || it.kind == Kind.WRONG || it.kind == Kind.LOW }.associate { it.e.q to it.kind.hi + ": " + it.why })
    }
}
