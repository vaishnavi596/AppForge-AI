package ai.appforge.mobile.core

/**
 * 2.72.0: the app adds up the trades of a pasted BOT KING report itself (T| lines), because no AI model,
 * online or on the phone, added 18 trades correctly in the 24 Dec trial.
 * T|BSE|PE 4250.0|1422-1429|pk+0.6 lo-6.1|STOP_LOSS|-924|L1|...
 */
object Trades {
    data class T(val name: String, val reason: String, val pnl: Int)
    data class Sum(val n: Int, val wins: Int, val losses: Int, val net: Int, val byName: Map<String, Pair<Int, Int>>, val byReason: Map<String, Int>, val fromTotal: Boolean = false)

    private val REASON = Regex("^[A-Z][A-Z_]{2,}$")
    private val NUM = Regex("^[+\\-−]?\\d{1,7}$")
    private fun num(s: String) = s.replace('−', '-').replace("+", "").toIntOrNull()

    fun parse(text: String): List<T> = text.lines().map { it.trim().trimStart('•', '-', ' ') }.filter { it.startsWith("T|") }.distinct().mapNotNull { l ->
        val f = l.split('|').map { it.trim() }
        if (f.size < 5) return@mapNotNull null
        val ri = (4 until f.size).firstOrNull { REASON.matches(f[it]) } ?: -1
        val pi = if (ri >= 0 && ri + 1 < f.size && NUM.matches(f[ri + 1])) ri + 1 else (4 until f.size).firstOrNull { NUM.matches(f[it]) } ?: return@mapNotNull null
        val p = num(f[pi]) ?: return@mapNotNull null
        T(f[1], if (ri >= 0) f[ri] else "", p)
    }

    /** 2.72.4: the report's own total line "T=|n40|w26|+647". Each T line is cut to whole rupees (24 Dec: they add to +640, the day is +647.25). */
    private val TOTAL = Regex("^T=\\|n(\\d{1,5})\\|w(\\d{1,5})\\|([+\\-−]?\\d{1,8})")
    fun reportTotal(text: String): Triple<Int, Int, Int>? = text.lines().asSequence().map { it.trim().trimStart('•', '-', ' ') }
        .mapNotNull { TOTAL.find(it) }.lastOrNull()?.let { m -> Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), num(m.groupValues[3]) ?: 0) }

    fun sum(text: String): Sum? {
        val t = parse(text)
        if (t.isEmpty()) return null
        val by = t.groupBy { it.name }.mapValues { (_, l) -> l.size to l.sumOf { it.pnl } }
        val br = t.filter { it.reason.isNotEmpty() }.groupBy { it.reason }.mapValues { it.value.size }
        val tot = reportTotal(text)
        if (tot != null && tot.first == t.size) return Sum(tot.first, tot.second, t.count { it.pnl < 0 }, tot.third, by, br, true)
        return Sum(t.size, t.count { it.pnl > 0 }, t.count { it.pnl < 0 }, t.sumOf { it.pnl }, by, br)
    }

    private fun sg(v: Int) = (if (v > 0) "+" else "") + v

    /** A line for the AI: the sure totals. */
    fun note(text: String): String {
        val s = sum(text) ?: return ""
        val names = s.byName.entries.sortedBy { it.value.second }.joinToString(", ") { it.key + " " + it.value.first + " सौदे " + sg(it.value.second) }
        val reasons = if (s.byReason.isEmpty()) "" else "; बंद होने की वजह: " + s.byReason.entries.joinToString(", ") { it.key + " " + it.value }
        return "ऐप का पक्का जोड़ (" + (if (s.fromTotal) "रिपोर्ट की अपनी T= लाइन से; नाम वाले जोड़ पूरे रुपये में कटे हैं, 2-5 रुपये ऊपर-नीचे हो सकते हैं" else "रिपोर्ट की T लाइनों से") + ", AI इसे दोबारा न जोड़े): कुल ${s.n} सौदे, जीते ${s.wins}, हारे ${s.losses}, कुल नेट ${sg(s.net)}$reasons। नाम से: $names। " +
            "जवाब में सौदों की गिनती और नेट यही लिखें।"
    }

    private val NET_CLAIM = Regex("(?:कुल\\s*)?(?:नेट|net|P&L|पी\\s*एंड\\s*एल)[^\\d\\n।+\\-−]{0,20}([+\\-−]?\\s*₹?\\s*[\\d,]{2,9})", RegexOption.IGNORE_CASE)
    private val COUNT_CLAIM = Regex("कुल\\s*(\\d{1,4})\\s*(?:सौदे|ट्रेड|trades)|(\\d{1,4})\\s*(?:सौदे|ट्रेड|trades)\\s*(?:हुए|थे|हैं)", RegexOption.IGNORE_CASE)

    /** Where the answer's totals differ from the app's own. */
    fun check(answer: String, report: String): List<String> {
        val s = sum(report) ?: return emptyList()
        val out = ArrayList<String>()
        COUNT_CLAIM.findAll(answer).mapNotNull { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() }.firstOrNull { it != s.n && it > 0 }?.let {
            out.add("जवाब में $it सौदे लिखे, पर रिपोर्ट की T लाइनों में ${s.n} सौदे हैं")
        }
        val dayNet = NET_CLAIM.findAll(answer).filter { m -> val around = answer.substring(maxOf(0, m.range.first - 25), m.range.first); around.contains("कुल") || m.value.contains("कुल") }
            .mapNotNull { m -> m.groupValues[1].replace(" ", "").replace("₹", "").replace(",", "").replace('−', '-').toIntOrNull() }.firstOrNull()
        if (dayNet != null && kotlin.math.abs(dayNet - s.net) > 1 && kotlin.math.abs(-dayNet - s.net) > 1) out.add("जवाब में कुल नेट $dayNet लिखा, पर T लाइनों का जोड़ ${sg(s.net)} है")
        else if (dayNet != null && dayNet == -s.net && s.net != 0) out.add("जवाब में कुल नेट का चिह्न उल्टा है: सही ${sg(s.net)}")
        return out
    }
}
