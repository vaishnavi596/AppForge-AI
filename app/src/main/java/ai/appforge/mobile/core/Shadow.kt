package ai.appforge.mobile.core

/**
 * 2.71.0: the app does the shadow-block maths itself (SH, L and TR lines of the BOT KING report),
 * so the AI no longer calls a block that stops nearly every trade "the most effective".
 * SH|नेट -2847|C6 रोकता n13 -2847→नेट +0|...   (trades the block would stop, their sum, day net after)
 * L|हार n8 -5906|C6 अनुपात n8 -5906|...        (losers of the day, and how many of them each block catches)
 * TR|गिरता:1/7 ₹-3118 चढ़ता:0/1 ₹-874 ...       (wins/trades per market type; the trades add up to the day's total)
 */
object Shadow {
    data class Blk(val c: Int, val name: String, val n: Int, val sum: Int, val after: Int, val losers: Int?, val loserSum: Int?)
    data class Day(val net: Int, val trades: Int?, val losers: Int?, val blocks: List<Blk>)

    private fun num(s: String): Int = s.replace('−', '-').replace("+", "").toIntOrNull() ?: 0
    private val SH_C = Regex("C([1-9])\\s+रोकता\\s+n(\\d+)\\s+([+\\-−]?\\d+)\\s*→\\s*नेट\\s+([+\\-−]?\\d+)")
    private val SH_NET = Regex("^SH\\|नेट\\s+([+\\-−]?\\d+)")
    private val L_C = Regex("C([1-9])\\s+(\\S+)\\s+n(\\d+)\\s+([+\\-−]?\\d+)")
    private val L_LOSE = Regex("^L\\|हार\\s+n(\\d+)\\s+([+\\-−]?\\d+)")
    private val TR_PART = Regex(":(\\d+)/(\\d+)\\s*₹")

    fun parse(text: String): Day? {
        val lines = text.lines().map { it.trim().trimStart('•', '-', ' ') }
        val sh = lines.lastOrNull { SH_NET.containsMatchIn(it) } ?: return null
        val net = num(SH_NET.find(sh)!!.groupValues[1])
        val l = lines.lastOrNull { L_LOSE.containsMatchIn(it) }
        val names = HashMap<Int, Pair<String, Pair<Int, Int>>>()
        var losers: Int? = null
        if (l != null) {
            losers = L_LOSE.find(l)!!.groupValues[1].toInt()
            l.split('|').drop(2).forEach { part -> L_C.find(part.trim())?.let { m -> names[m.groupValues[1].toInt()] = m.groupValues[2] to (m.groupValues[3].toInt() to num(m.groupValues[4])) } }
        }
        val tr = lines.lastOrNull { it.startsWith("TR|") && TR_PART.containsMatchIn(it) }
        val trades = tr?.let { t -> TR_PART.findAll(t).sumOf { it.groupValues[2].toInt() } }?.takeIf { it > 0 }
        val blocks = SH_C.findAll(sh).map { m ->
            val c = m.groupValues[1].toInt()
            val nm = names[c]
            // a block that is not in the L line catches no losers
            Blk(c, nm?.first ?: "", m.groupValues[2].toInt(), num(m.groupValues[3]), num(m.groupValues[4]),
                if (l == null) null else (nm?.second?.first ?: 0), if (l == null) null else (nm?.second?.second ?: 0))
        }.toList()
        if (blocks.isEmpty()) return null
        return Day(net, trades, losers, blocks)
    }

    /** A block that stops 80% or more of the day's trades (or the whole day's result) is "not trading", not a good block. */
    fun nearlyAll(b: Blk, d: Day): Boolean {
        val t = d.trades
        if (t != null && t > 0) return b.n * 10 >= t * 8 && b.n >= 3
        return b.n >= 3 && b.sum == d.net && b.after == 0
    }

    fun math(text: String): String {
        val d = parse(text) ?: return ""
        val sb = StringBuilder("ऐप का अपना शैडो-रोक हिसाब (पक्का, रिपोर्ट की SH/L/TR लाइनों से): आज ")
        if (d.trades != null) sb.append(d.trades).append(" सौदे, ")
        if (d.losers != null) sb.append("हारे ").append(d.losers).append(", ")
        sb.append("नेट ").append(d.net).append("\n")
        d.blocks.forEach { b ->
            sb.append("• C").append(b.c).append(if (b.name.isNotEmpty()) " (" + b.name + ")" else "").append(": ")
            sb.append(b.n).append(if (d.trades != null) " / ${d.trades}" else "").append(" सौदे रोकती")
            if (b.losers != null && b.loserSum != null) {
                val wins = b.n - b.losers
                sb.append("; हारे रोके ").append(b.losers).append(" (बचत ").append(-b.loserSum).append(")")
                sb.append(", जीते भी रोके ").append(wins).append(" (छूटा ").append(b.sum - b.loserSum).append(")")
            }
            sb.append("; रोक के बाद नेट ").append(if (b.after > 0) "+" else "").append(b.after)
            if (nearlyAll(b, d)) sb.append(" ⚠ लगभग सारे सौदे रोकती है: यह सौदा न करने जैसा है, असरदार रोक नहीं")
            sb.append("\n")
        }
        val good = d.blocks.filter { !nearlyAll(it, d) && it.n > 0 && it.after > d.net }.maxByOrNull { it.after - d.net }
        if (good != null) sb.append("जो रोक लगभग सब नहीं रोकती, उनमें सबसे ज़्यादा फ़र्क़: C").append(good.c).append(" (नेट ").append(d.net).append(" से ").append(good.after).append(")\n")
        sb.append("जवाब में किसी रोक को अच्छा या असरदार इसी हिसाब से कहें: कितने हारे रोके बनाम कितने जीते भी रोके। एक दिन के आँकड़े से रोक लाइव करने की सलाह न दें।")
        return sb.toString()
    }

    private val PRAISE = Regex("सबसे\\s*(असरदार|अच्छी|अच्छा|बढ़िया|बेहतर|कारगर|फ़ायदेमंद|फायदेमंद)|best|most effective", RegexOption.IGNORE_CASE)

    /** The answer praises a block that stops nearly every trade. */
    fun slips(answer: String, report: String): List<String> {
        val d = parse(report) ?: return emptyList()
        val bad = d.blocks.filter { nearlyAll(it, d) }
        if (bad.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        answer.lines().forEach { line ->
            if (!PRAISE.containsMatchIn(line)) return@forEach
            bad.filter { Regex("C${it.c}(?![0-9])").containsMatchIn(line) }.forEach { b ->
                val m = "जवाब ने C${b.c} को सबसे असरदार/अच्छी कहा, पर यह ${b.n}" + (if (d.trades != null) " / ${d.trades}" else "") + " सौदे रोकती है (लगभग सब): नेट इसलिए सुधरा कि सौदे ही नहीं हुए"
                if (m !in out) out.add(m)
            }
        }
        return out
    }
}

/** 2.71.0: 429 is counted from every report line that shows it (BK1 e=429 and Q4 "429 मिनट N"), and an answer that says "no 429" is flagged. */
object Err429 {
    private val Q4 = Regex("Q4\\|429\\s*मिनट\\s*(\\d+)")
    private val NONE = listOf(
        Regex("429[^।\\n.]{0,30}(नहीं\\s*(आया|आई|आए|हुआ|हुई|मिला|मिली|दिखा|दिखी)|कोई\\s*नहीं|शून्य|\\bnone\\b|\\bzero\\b)", RegexOption.IGNORE_CASE),
        Regex("(कोई|एक\\s*भी|no)\\s*429", RegexOption.IGNORE_CASE),
        Regex("429\\s*[:=]?\\s*0(?![0-9])"))

    fun q4Minutes(text: String): Int = Q4.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0
    fun bk1Count(text: String): Int = Bk1.parse(text).count { it.market && it.err == "429" }

    /** A line for the AI when the report shows 429 anywhere. */
    fun note(text: String): String {
        val q = q4Minutes(text); val b = bk1Count(text)
        if (q == 0 && b == 0) return ""
        return "ऐप की पक्की गिनती: आज 429 (बहुत ज़्यादा माँग) आया" + (if (q > 0) ", Q4 लाइन में $q मिनट" else "") + (if (b > 0) ", BK1 की $b लाइनों में" else "") + "। जवाब में '429 नहीं आया' न लिखें।"
    }

    fun check(answer: String, report: String): List<String> {
        val q = q4Minutes(report); val b = bk1Count(report)
        if (q == 0 && b == 0) return emptyList()
        val out = ArrayList<String>()
        val claimsNone = answer.lines().any { l -> NONE.any { it.containsMatchIn(l) } }
        if (claimsNone) out.add("जवाब ने कहा कि 429 नहीं आया, पर रिपोर्ट में 429 है" + (if (q > 0) " (Q4: $q मिनट)" else "") + (if (b > 0) " (BK1: $b लाइनें)" else ""))
        else if (q > 0 && b == 0 && !answer.contains("429")) out.add("रिपोर्ट की Q4 लाइन में 429 ($q मिनट) है, जवाब में उसका ज़िक्र नहीं")
        return out
    }
}
