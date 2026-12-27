package ai.appforge.mobile.core

/**
 * 2.47.0: the BK1 health lines of a BOT KING report, read by the app itself (no AI).
 * Line form: "BK1 d=1214-1458 tr=23/5 pnl=-575 ws=1:0.0 F=294/594 O=881/5466 C=16/21 ... qt=0 ... e=429 ..."
 * F/O/C = median/90% data age in seconds, qt=1 = market closed, e = last error (429/502).
 */
object Bk1 {
    class Row(val fields: Map<String, String>) {
        val d: String get() = fields["d"] ?: ""
        /** HHMM as a number (1458), or -1. */
        val hhmm: Int get() = d.substringAfter('-', "").toIntOrNull() ?: -1
        /** 2.47.5: 09:00–09:14 on a weekday is the pre-open session, not "market closed" and not live market. */
        val preOpen: Boolean get() = hhmm in 900..914 && weekday
        private val weekday: Boolean get() = try {
            val md = d.substringBefore('-')
            val dow = java.time.LocalDate.of(java.time.LocalDate.now().year, md.substring(0, 2).toInt(), md.substring(2, 4).toInt()).dayOfWeek
            dow != java.time.DayOfWeek.SATURDAY && dow != java.time.DayOfWeek.SUNDAY
        } catch (e: Exception) { true }
        val market: Boolean get() = if (preOpen) false else when (fields["qt"]) { "1" -> false; else -> hhmm in 915..1530 }   // 2.48.5: qt=0 can linger after 15:30 (a 15:39 row had qt=0 and a 41-min-old feed), so the clock decides too
        fun pair(k: String): Pair<Int, Int>? {
            val v = fields[k] ?: return null
            val a = v.substringBefore('/').toDoubleOrNull() ?: return null
            val b = v.substringAfter('/', "").toDoubleOrNull() ?: a
            return Pair(a.toInt(), b.toInt())
        }
        val err: String get() = (fields["e"] ?: "").trim()
        val time: String get() = if (hhmm >= 0) "%02d:%02d".format(hhmm / 100, hhmm % 100) else ""
        val day: String get() = d.substringBefore('-').let { if (it.length == 4) it.substring(2) + "/" + it.substring(0, 2) else it }
    }

    fun parse(text: String): List<Row> = text.lines().mapNotNull { raw ->
        val l = raw.trim()
        val i = l.indexOf("BK1 ")
        if (i < 0) return@mapNotNull null
        val m = LinkedHashMap<String, String>()
        for (tok in l.substring(i + 4).trim().split(Regex("\\s+"))) {
            val k = tok.substringBefore('=', "")
            if (k.isNotEmpty() && k.matches(Regex("[a-zA-Z]{1,4}"))) m[k] = tok.substringAfter('=')
        }
        if (m.containsKey("d")) Row(m) else null
    }

    /** 2.47.5: a short follow-up about a report ("रिपोर्ट की जाँच") may rest on the report pasted just before it. */
    val FOLLOW = Regex("रिपोर्ट|report|BK1|बॉट|बोट|\\bbot|किंग|king|लाइन|डेटा|जाँच|जांच|पर्ची", RegexOption.IGNORE_CASE)

    /** 2.47.5: the BK1 lines and the opening of a long report, so a follow-up question still sees them. */
    fun keyLines(text: String, maxChars: Int = 9000): String {
        val ls = text.lines()
        val bk = ls.filter { it.contains("BK1 ") }
        val head = ls.take(40).filter { !it.contains("BK1 ") }
        return (head + listOf("…") + bk).joinToString("\n").take(maxChars)
    }

    /** 2.66.0: the report's C lines (SH / शैडो जाँच) are shadow block rules, not strategies; DH "c" counts API calls. Read wrongly twice (21-22 Dec). */
    const val C_LEGEND = "रिपोर्ट-कोड का पक्का मतलब (ऐप का नियम, अंदाज़ा नहीं): C1, C2 … C9 वाली लाइनें (SH / शैडो जाँच) 'शैडो रोकें' हैं, रणनीति (स्ट्रैटजी) या कोई मोड नहीं। " +
        "हर लाइन बताती है कि अगर वह रोक असली होती तो कितने सौदे रुकते और कुल नतीजा कितना बदलता; जैसे 'C6 17 सौदे −2858' = C6 असली होती तो ये 17 सौदे रुकते और उनका −2858 का घाटा न होता। " +
        "सिस्टम ने इनसे कुछ नहीं बदला, कोई सीमा नहीं घटाई, कोई सौदा नहीं रोका। जाने-पहचाने: C4 = बीच-ज़ोन रोक, C7 = डेल्टा-उल्टा, C8 = स्टॉप के बाद 20 मिनट का ठहराव। DH लाइन में 'c' = API कॉल की गिनती, कैंडल नहीं। " +
        "KC लाइन (जैसे 'KC|शैडो|नाम 4|मिनट 67/67') C1–C9 नहीं है: वह अलग शैडो गिनती है; C1–C9 का असर सिर्फ़ SH / शैडो जाँच वाली C लाइनों से बताएँ, KC से 'कोई रोक असरदार नहीं' जैसा नतीजा न निकालें। " +
        "C4, C7, C8 के सिवा किसी C का नाम अंदाज़े से न लिखें, उसे बस 'C5' जैसा लिखें। कौन-सी रोक सबसे असरदार है, यह कहने से पहले नीचे दी सभी C लाइनें आपस में मिलाएँ, किसी को न छोड़ें।"
    private val C_LINE = Regex("(^|\\s|\\|)C[1-9](\\s|[:=|]|$)", RegexOption.MULTILINE)
    fun cLegend(text: String): String {
        if (!(C_LINE.containsMatchIn(text) || text.contains("SH|") || text.contains("शैडो"))) return ""
        val lines = text.lines().map { it.trim() }.filter { C_LINE.containsMatchIn(it) && !it.startsWith("KC") }.distinct().take(20)   // 2.69.0: every C line, so none is skipped
        return C_LEGEND + (if (lines.isEmpty()) "" else "\nरिपोर्ट की सभी C लाइनें (ऐप ने ख़ुद निकालीं, तुलना इन्हीं से करें):\n" + lines.joinToString("\n"))
    }

    /** 2.69.0: crypto (Delta, paper) lines are in dollars on a $6,500 paper base, not percent. */
    val CRYPTO = Regex("CT\\||क्रिप्टो|crypto|delta|डेल्टा एक्स|BTC|ETH|anmol|गार्ड", RegexOption.IGNORE_CASE)
    const val CRYPTO_LEGEND = "क्रिप्टो (Delta, पेपर) का पक्का मतलब: CT लाइनों में maxDD, net, eq जैसे आँकड़े डॉलर (\$) में हैं, प्रतिशत नहीं; पेपर पूँजी लगभग \$6,500 है, " +
        "इसलिए maxDD -45.11 = \$45.11 की गिरावट, यानी पूँजी का लगभग 0.7%। maxDD दिन की सबसे बड़ी गिरावट है, अभी का घाटा नहीं; अभी का नतीजा net बताता है। प्रतिशत तभी लिखें जब रिपोर्ट में % लिखा हो। " +
        "एक दिन के छोटे \$ घाटे पर किसी क्रिप्टो बोट या गार्ड को बंद करने की सलाह न दें; क्रिप्टो सेटिंग और लाइव के फ़ैसले 22-23 दिसंबर की समीक्षा में होंगे।"
    fun cryptoLegend(text: String): String = if (CRYPTO.containsMatchIn(text)) CRYPTO_LEGEND else ""

    /** 2.69.0: a dollar figure turned into a percent, or a C line given another C's name. */
    fun unitAndNameSlips(answer: String, report: String): List<String> {
        val out = ArrayList<String>()
        for (m in Regex("maxDD[^\\n%]{0,20}?(-?\\d+(?:\\.\\d+)?)\\s*%", RegexOption.IGNORE_CASE).findAll(answer)) {
            val n = m.groupValues[1].trimStart('-')
            if ((report.isBlank() || report.contains(n)) && !Regex(Regex.escape(n) + "\\s*%").containsMatchIn(report)) out.add("maxDD $n डॉलर (\$) में है, प्रतिशत नहीं")   // 2.70.0: also with no pasted report
        }
        if (Regex("C[1-35-9][^\\n]{0,25}(बीच-?ज़ोन|बीच-?जोन|mid-?zone)|(बीच-?ज़ोन|बीच-?जोन|mid-?zone)[^\\n]{0,12}C[1-35-9]", RegexOption.IGNORE_CASE).containsMatchIn(answer))
            out.add("बीच-ज़ोन रोक C4 है, किसी और C का नाम बीच-ज़ोन नहीं")
        return out
    }

    /** 2.66.0: an answer that calls a C rule a strategy is caught by the app itself. */
    fun cMisread(answer: String): List<String> =
        if (Regex("C[1-9][^\\n]{0,60}(स्ट्रैटजी|स्ट्रेटजी|स्ट्रेटेजी|strategy|रणनीति|मोड)|(स्ट्रैटजी|स्ट्रेटजी|स्ट्रेटेजी|strategy|रणनीति)[^\\n]{0,30}C[1-9]", RegexOption.IGNORE_CASE).containsMatchIn(answer))
            listOf("C1–C9 शैडो रोकें हैं, रणनीति नहीं: वे बताती हैं कि असली होतीं तो कितने सौदे रुकते; सिस्टम ने इनसे कुछ नहीं बदला") else emptyList()

    /** 2.67.0: the owner's own BOT KING decisions that the old pending list / work log may still show as open. Dated; the pasted report and these win over older notes. */
    const val DECISIONS = "BOT KING के पक्के फ़ैसले (मालिक के, तारीख़ के साथ; पुरानी सूची या लॉग इनके उलट हो तो ये सही हैं, इन्हें दोबारा सुझाव न बनाएँ):\n" +
        "• 22 दिसंबर: 11:00–12:00 / 11:15–12:15 वाली नई-एंट्री रोक (noon11) हटा दी गई, क्योंकि उसके रोके 87% संकेत सही थे; इसे फिर चालू करने की सलाह न दें।\n" +
        "• 21 दिसंबर: ऑप्शन-चेन पर 429 का सुधार (जवाब के बाद 3 सेकंड रुककर अगली माँग) लग चुका है; इसे बाक़ी काम न बताएँ।\n" +
        "• 22 दिसंबर: असली बॉट स्टॉप 7% / टारगेट 5%, बीच में निकलने वाले नियम हटाए गए; C4 बीच-ज़ोन और C8 ठहराव शनिवार की हफ़्ते की समीक्षा में तय होंगे।\n" +
        "आपकी अपनी याद (मेमोरी) या पुराने लॉग में इनके उलट कुछ हो तो वह पुराना है, ये फ़ैसले सही हैं। कोई सुधार सुझाने से पहले देखें कि वह इनमें या चिपकाई रिपोर्ट में लग/हट तो नहीं चुका; हो चुका हो तो 'लग चुका' लिखें।"

    /** 2.67.0 / 2.69.0: claims that resurface a decided item, with the app's own correction; matched by meaning, not one wording. */
    private val DONE_WORDS = Regex("लग चुका|लगा हुआ|लग गया|हो चुका|already|पहले से लगा", RegexOption.IGNORE_CASE)
    private val BACKOFF = Regex("बैकऑफ|बैक-ऑफ|backoff|back-off|रिट्राई|retry|दोबारा कोशिश|रुककर दोबारा|रुक कर दोबारा", RegexOption.IGNORE_CASE)
    private val TODO = Regex("लंबित|बाक़ी|बाकी|करना है|करना होगा|जोड़|लगाएँ|लगाना|ज़रूरत|जरूरत|चाहिए|करें|pending|add", RegexOption.IGNORE_CASE)
    private val STALE: List<Pair<(String) -> Boolean, String>> = listOf(
        { l: String -> Regex("(11[:.]15|11[:.]00|noon11)[^\\n]{0,80}(रोक|ब्लॉक|block)[^\\n]{0,60}(चालू|लगा|वापस|फिर|on)|(चालू|लगाएँ|वापस)[^\\n]{0,40}(11[:.]15|noon11)", RegexOption.IGNORE_CASE).containsMatchIn(l) } to
            "11:15–12:15 वाली रोक 22 दिसंबर को हटाई गई थी (उसके रोके 87% संकेत सही थे), इसे फिर चालू करने की सलाह पुरानी है",
        { l: String -> !DONE_WORDS.containsMatchIn(l) && ((l.contains("429") && (BACKOFF.containsMatchIn(l) || Regex("लंबित|बाक़ी|बाकी|pending", RegexOption.IGNORE_CASE).containsMatchIn(l))) || (BACKOFF.containsMatchIn(l) && TODO.containsMatchIn(l) && Regex("429|dhan|चेन|chain|ws\\.py|API", RegexOption.IGNORE_CASE).containsMatchIn(l))) } to
            "429 पर रुककर दोबारा माँगने का सुधार 21 दिसंबर को लग चुका है, यह बाक़ी काम नहीं",
        { l: String -> Regex("KC[^\\n]{0,80}(कोई रोक|रोक असरदार नहीं|C[1-9])", RegexOption.IGNORE_CASE).containsMatchIn(l) } to
            "KC लाइन C1–C9 नहीं है; C रोकों का असर SH / शैडो जाँच की C लाइनों में है",
        { l: String -> Regex("anmol|guard|गार्ड|क्रिप्टो|crypto|delta|डेल्टा एक्स", RegexOption.IGNORE_CASE).containsMatchIn(l) && Regex("बंद कर|बंद करें|बंद करना|बंद कीजिए|हटा दें|off कर|turn off|रोक दें", RegexOption.IGNORE_CASE).containsMatchIn(l) } to
            "एक दिन के छोटे \$ घाटे पर क्रिप्टो बोट/गार्ड बंद करने की सलाह नहीं; क्रिप्टो के फ़ैसले 22-23 दिसंबर की समीक्षा में होंगे",
        { l: String -> Regex("C[1-9]|शैडो|shadow", RegexOption.IGNORE_CASE).containsMatchIn(l) && Regex("लाइव कर|लाइव करें|लाइव करना|असली कर|असली बना|असली करें|लागू कर|चालू कर|on कर", RegexOption.IGNORE_CASE).containsMatchIn(l) && !Regex("शनिवार|हफ़्ते|हफ्ते|5 दिन|पाँच दिन", RegexOption.IGNORE_CASE).containsMatchIn(l) } to
            "एक दिन के आँकड़े से शैडो रोक असली नहीं होती; C रोकों का फ़ैसला शनिवार की हफ़्ते की समीक्षा में होगा")

    fun staleAdvice(answer: String): List<String> = STALE.filter { p -> answer.lines().any { p.first(it) } }.map { it.second }

    /** 2.68.0: true when a remembered note says something already decided (it is not sent to the AI). */
    fun staleNote(text: String): Boolean = STALE.any { p -> text.lines().any { p.first(it) } }

    /** 2.68.0: the lines of an answer that resurface a decided item are taken out (a list line with them goes whole); returns the answer and what was taken out. */
    fun dropStale(answer: String, report: String = ""): Pair<String, List<String>> {
        val why = LinkedHashSet<String>()
        val volNoVote = Regex("VOL[^\\n]{0,40}(वोट नहीं|वोट में नहीं|no vote|वोट नहीं करता)", RegexOption.IGNORE_CASE).containsMatchIn(answer)
        val serverUp = report.isNotBlank() && Regex("UP_TO_DATE|: active|चालू", RegexOption.IGNORE_CASE).containsMatchIn(report) && !Regex("inactive|failed|बंद है|FAIL", RegexOption.IGNORE_CASE).containsMatchIn(report)
        val kept = answer.lines().filter { l ->
            var hit = STALE.firstOrNull { it.first(l) }?.second
            if (hit == null && volNoVote && Regex("VOL", RegexOption.IGNORE_CASE).containsMatchIn(l) && Regex("वज़न|वजन|weight", RegexOption.IGNORE_CASE).containsMatchIn(l) && Regex("घटा|कम कर|कम करें|reduce", RegexOption.IGNORE_CASE).containsMatchIn(l))
                hit = "जवाब ख़ुद कहता है कि VOL वोट नहीं करता, इसलिए उसका वज़न घटाने की सलाह बेमतलब है"
            if (hit == null && serverUp && Regex("systemctl\\s+(restart|start|stop|status)", RegexOption.IGNORE_CASE).containsMatchIn(l))
                hit = "रिपोर्ट में सर्वर चालू है, आपको कोई systemctl कमांड चलाने की ज़रूरत नहीं"
            if (hit != null) why.add(hit); hit == null }
        return kept.joinToString("\n") to why.toList()
    }

    /** A pasted BOT KING report or BK1 lines inside the owner's message. */
    fun pasted(text: String): Boolean = parse(text).isNotEmpty() || Playbook.isBotKingReport(text) || Slip.detect(text) || reportLike(text)

    private val REPORTISH = Regex("सर्वर|server|डॉक्टर|doctor|रिपोर्ट|report|टोकन|token|\\bRAM\\b|अपडेट|BOT KING|वॉचलिस्ट|watchlist|फ़ीड|feed", RegexOption.IGNORE_CASE)
    /** 2.63.0: any other pasted report (the Doctor copy, a health list): 3+ "name: value" lines and report words. */
    fun reportLike(text: String): Boolean =
        text.lines().count { l -> val t = l.trim(); t.length in 3..400 && (Regex("^[^:=]{1,40}[:=]\\s*\\S").containsMatchIn(t) || t.startsWith("✅") || t.startsWith("⚠") || t.startsWith("❌")) } >= 3 && REPORTISH.containsMatchIn(text)

    /** The time the pasted report rests on (newest BK1 row, else the report's own header line). */
    fun baseTime(text: String): String {
        val r = parse(text).lastOrNull()
        if (r != null) return r.day + " " + r.time
        val h = text.lines().firstOrNull { it.contains("BOT KING सर्वर रिपोर्ट") || it.trim().startsWith("अपडेट:") || it.contains("पिछला नतीजा") } ?: return "समय नहीं लिखा"
        return h.trim().take(60)
    }

    private fun mins(s: Int): String = if (s < 120) "$s सेकंड" else "%.0f मिनट".format(s / 60.0)

    /** 2.73.6: a report from an earlier message (or one saved in the app) older than this is not used as the base. */
    const val OLD_MIN = 180L
    private val DAY_TIME = Regex("(?<!\\d)(\\d{1,2})\\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*,?\\s+(\\d{1,2}):(\\d{2})")
    private val ISO = Regex("(20\\d{2})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2})")
    private val MON = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** Minutes from the newest time written in the report to now; -1 when the report carries no date. */
    fun reportAge(text: String, now: java.time.LocalDateTime): Long {
        val times = ArrayList<java.time.LocalDateTime>()
        fun add(mon: Int, day: Int, h: Int, mi: Int, year: Int = now.year) {
            try {
                var t = java.time.LocalDateTime.of(year, mon, day, h, mi)
                if (t.isAfter(now.plusDays(1))) t = t.minusYears(1)
                times.add(t)
            } catch (e: Exception) { }
        }
        parse(text).forEach { r -> val d = r.d.substringBefore('-'); if (d.length == 4 && r.hhmm >= 0) add(d.substring(0, 2).toIntOrNull() ?: 0, d.substring(2).toIntOrNull() ?: 0, r.hhmm / 100, r.hhmm % 100) }
        DAY_TIME.findAll(text).forEach { val (d, m, h, mi) = it.destructured; add(MON.indexOf(m) + 1, d.toInt(), h.toInt(), mi.toInt()) }
        ISO.findAll(text).forEach { val (y, m, d, h, mi) = it.destructured; add(m.toInt(), d.toInt(), h.toInt(), mi.toInt(), y.toInt()) }
        val newest = times.maxOrNull() ?: return -1
        return maxOf(0L, java.time.Duration.between(newest, now).toMinutes())
    }

    /** The app's own count, in plain Hindi, sure (no guessing). */
    fun summary(rows: List<Row>): String {
        if (rows.isEmpty()) return ""
        val mk = rows.filter { it.market }
        val pre = rows.filter { it.preOpen }
        val sb = StringBuilder("ऐप ने BK1 लाइनें ख़ुद गिनीं (पक्का, AI का अंदाज़ा नहीं):\n")
        sb.append("• कुल ").append(rows.size).append(" लाइनें: बाज़ार के समय ").append(mk.size)
        if (pre.isNotEmpty()) sb.append(", बाज़ार खुलने से पहले (pre-open 09:00–09:15) ").append(pre.size)
        sb.append(", बाज़ार बंद ").append(rows.size - mk.size - pre.size).append("\n")
        val newest = rows.last()
        if (newest.preOpen) sb.append("• सबसे नई लाइन (").append(newest.time).append(") pre-open की है, बाज़ार बंद की नहीं: बाज़ार 09:15 पर खुलता है, तब तक डेटा पुराना होना सामान्य है। जवाब में 'बाज़ार बंद' न लिखें, 'बाज़ार खुलने से पहले' लिखें; असली जाँच 09:15 के बाद की लाइन/रिपोर्ट से होगी (09:20–09:30 वाली), 09:16 वाली नहीं क्योंकि खुलते ही डेटा भरने में कुछ मिनट लगते हैं\n")
        val last = mk.lastOrNull()
        if (last != null) {
            sb.append("• बाज़ार की आख़िरी लाइन (").append(last.time).append("): ")
            val parts = ArrayList<String>()
            last.pair("F")?.let { parts.add("फ्यूचर्स डेटा ${mins(it.first)} पुराना (90%: ${mins(it.second)})") }
            last.pair("O")?.let { parts.add("ऑप्शन ${mins(it.first)} (90%: ${mins(it.second)})") }
            last.pair("C")?.let { parts.add("कैंडल ${mins(it.first)}") }
            last.fields["ws"]?.let { parts.add("WS " + (if (it.startsWith("1")) "चालू" else "बंद")) }
            sb.append(parts.joinToString(", ")).append("\n")
            val worst = mk.mapNotNull { it.pair("F")?.first }.maxOrNull()
            if (worst != null) sb.append("• बाज़ार में फ्यूचर्स डेटा की सबसे ज़्यादा उम्र: ").append(mins(worst)).append("\n")
        } else sb.append("• इनमें बाज़ार के समय की कोई लाइन नहीं (सब बाज़ार बंद या खुलने से पहले की): डेटा का पुराना होना तब सामान्य है\n")
        val e429 = rows.count { it.err == "429" }
        val e502 = rows.count { it.err == "502" }
        val m429 = mk.count { it.err == "429" }
        if (e429 + e502 > 0) sb.append("• गड़बड़ी: 429 (बहुत ज़्यादा माँग) ").append(e429).append(" लाइनों में (बाज़ार में ").append(m429).append("), 502 (सर्वर) ").append(e502).append(" लाइनों में\n")
        else sb.append("• किसी BK1 लाइन में 429/502 गड़बड़ी नहीं\n")
        sb.append("BK1 कोड-अर्थ: qt=1 बाज़ार बंद (तब F/O/C/ws की उम्र बेमतलब, 15:30 के बाद फ़ीड रुकना सामान्य); e=429 केवल 'आख़िरी गड़बड़ी का कोड' है (Dhan की माँग-सीमा, सर्वर पहले से सँभालता है), भारी माँग का सबूत नहीं; tr=सौदे/जीत; pnl=आज का P&L (₹); rs=गेटवे RAM MB; av=खाली RAM MB।\n")
        sb.append("जवाब में डेटा की उम्र और गड़बड़ी इन्हीं गिनतियों से बताएँ।")
        return sb.toString()
    }

    /** Where the answer disagrees with the app's own count. Empty = no mismatch found. */
    fun check(answer: String, rows: List<Row>): List<String> {
        val mk = rows.filter { it.market }
        val out = ArrayList<String>()
        val newest = rows.lastOrNull()
        if (newest != null && newest.preOpen && Regex("बाज़ार\\s*बंद|बाजार\\s*बंद|market (is )?closed", RegexOption.IGNORE_CASE).containsMatchIn(answer) && !Regex("pre-?open|खुलने से पहले|प्री-?ओपन", RegexOption.IGNORE_CASE).containsMatchIn(answer))
            out.add("जवाब ने 'बाज़ार बंद' कहा, पर सबसे नई लाइन (${newest.time}) बाज़ार खुलने से पहले (pre-open, 09:00–09:15) की है; असली जाँच 09:15 के बाद की लाइन से (09:20–09:30)")
        val last = mk.lastOrNull() ?: return out
        val fMed = last.pair("F")?.first ?: last.pair("O")?.first ?: return out
        val actualMin = fMed / 60.0
        if (fMed >= 180) {
            // minute claims near a freshness word: "1-3 मिनट", "2 मिनट पुराना"
            val claims = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:[–-]\\s*(\\d+(?:\\.\\d+)?))?\\s*(?:मिनट|min)").findAll(answer).mapNotNull { m ->
                val around = answer.substring(maxOf(0, m.range.first - 60), minOf(answer.length, m.range.last + 60))
                if (Regex("ताज़ा|ताजा|पुरान|उम्र|डेटा|देर|fresh|age|lag", RegexOption.IGNORE_CASE).containsMatchIn(around))
                    (m.groupValues[2].ifEmpty { m.groupValues[1] }).toDoubleOrNull() else null
            }.toList()
            val maxClaim = claims.maxOrNull()
            if (maxClaim != null && maxClaim < actualMin * 0.6)
                out.add("जवाब में डेटा ${"%.0f".format(maxClaim)} मिनट तक पुराना बताया, पर ${last.time} की BK1 लाइन में फ्यूचर्स डेटा ${mins(fMed)} पुराना है")
            else if (maxClaim == null && Regex("डेटा[^।\\n]{0,30}(ताज़ा|ताजा)|(ताज़ा|ताजा)[^।\\n]{0,15}डेटा|fresh data|data is fresh", RegexOption.IGNORE_CASE).containsMatchIn(answer))
                out.add("जवाब में डेटा ताज़ा बताया, पर ${last.time} की BK1 लाइन में फ्यूचर्स डेटा ${mins(fMed)} पुराना है")
        }
        if (mk.any { it.err == "429" } && !answer.contains("429")) out.add("बाज़ार के समय 429 गड़बड़ी (बहुत ज़्यादा माँग) आई, जवाब में उसका ज़िक्र नहीं")
        return out
    }

    // ---- 2.47.0: the newest part of the BOT KING work log ----

    const val PENDING = "docs/BOT_KING_PENDING_FIXES.md"
    /** 2.47.2: the current pending list; the old docs/V3_PENDING_FIXES.md (30 Nov) is skipped. */
    fun pendingPath(paths: List<String>): String =
        if (PENDING in paths) PENDING
        else paths.firstOrNull { it.lowercase().contains("pending") && it.endsWith(".md") && !it.contains("V3_PENDING") } ?: ""

    private val B = Regex("\\bB(\\d{3,4})\\b")
    fun maxB(text: String): Int = B.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0

    /** The newest part of a log: the end with the higher B-numbers (top or bottom), cut at a "## " heading when one is near. */
    fun newestPart(text: String, maxChars: Int = 9000): String {
        if (text.length <= maxChars) return text
        val head = text.take(maxChars)
        val tail = text.takeLast(maxChars)
        return if (maxB(head) > maxB(tail)) {
            val j = head.lastIndexOf("\n## ")
            if (j > maxChars / 2) head.substring(0, j) else head
        } else {
            val i = tail.indexOf("\n## ")
            if (i in 0 until maxChars / 2) tail.substring(i + 1) else tail
        }
    }
}

/** 2.47.0: the confidence line and the change commands of a BOT KING answer come from what the app really read, not from the AI's own words. */
object Evidence {
    const val ASK = "(यह सुधार करवाना हो तो आप कहें)"
    private val CMD = Regex("^\\s*[`*>\\-•]*\\s*(बॉट|ऐप|टीवी) बदलो:")
    private val FILE_LINE = Regex("\\b[A-Za-z0-9_./-]+\\.(py|kt|sh|md|yml|yaml|json|toml|js|ts):\\d+")

    /** "बॉट बदलो:" style commands stay only when the answer cites a file:line and rests on a report; otherwise they become a plain offer. */
    fun gateCommands(answer: String, hasReport: Boolean): String {
        if (!answer.lines().any { CMD.containsMatchIn(it) }) return answer
        if (hasReport && FILE_LINE.containsMatchIn(answer)) return answer
        val noBlocks = Regex("```[^\\n]*\\n((?:[ \\t]*(?:बॉट|ऐप|टीवी) बदलो:[^\\n]*\\n)+)```").replace(answer) { ASK }
        val out = ArrayList<String>()
        for (l in noBlocks.lines()) {
            val nl = if (CMD.containsMatchIn(l)) ASK else l
            if (nl == ASK && out.lastOrNull()?.trim() == ASK) continue
            out.add(nl)
        }
        return out.joinToString("\n")
    }

    private val CHANGE = Regex("(\\d+\\s*(?:से|→|->|=>)\\s*\\d+|(?:घटा|बढ़ा)(?:कर|ओ|यें|एँ)\\s*\\d+)", RegexOption.IGNORE_CASE)
    private val KNOB = Regex("टाइमआउट|timeout|सेकंड|सीमा|limit|takeLast|इंतज़ार|इंतजार|retry|दोबारा-कोशिश|बफ़र|buffer", RegexOption.IGNORE_CASE)

    /** 2.57.0: a concrete "change number X to Y" advice with no file:line and no code read is a guess (the invented "server timeout 90 to 45"). */
    fun guessedChange(answer: String, codeRead: Boolean): Boolean {
        if (FILE_LINE.containsMatchIn(answer) && codeRead) return false
        return answer.lines().any { CHANGE.containsMatchIn(it) && KNOB.containsMatchIn(it) }
    }

    private val ABOUT_CHANGE = Regex("B\\d{2,4}|बदलाव|सुधार|कोड|वजह|कारण|क्यों नहीं|कैसे काम|क्या करता|मतलब|प्लगइन|फ़ीचर", RegexOption.IGNORE_CASE)

    /** 2.58.0: HARD LOCK. An answer about what the app/bot's code or a change does is shown ONLY if the code was really read AND the answer cites file:line. Otherwise no guess is shown at all. */
    fun lockedAnswer(question: String, answer: String, codeRead: Boolean): String? {
        if (answer.trimStart().startsWith("❓")) return null
        if (question.length > 300 || question.lines().size > 6 || question.contains("काम का लॉग")) return null   // 2.58.1: a pasted report/log is not a question about the code
        val about = ABOUT_CHANGE.containsMatchIn(question) || Regex("B\\d{2,4}").containsMatchIn(answer) || guessedChange(answer, codeRead)
        if (!about) return null
        if (codeRead && FILE_LINE.containsMatchIn(answer)) return null
        return "🔒 इस सवाल का जवाब मैं नहीं दे रहा, क्योंकि " + (if (!codeRead) "मैंने इसका कोड/लॉग पढ़ा ही नहीं" else "जवाब में कोड की फ़ाइल:लाइन का सबूत नहीं है") +
            "। अंदाज़े से बताना ग़लत होगा।\nकरने को: \"कोड पढ़कर बताओ: " + question.trim().take(80) + "\" लिखकर दोबारा पूछिए।"
    }

    /** Drops the AI's own "भरोसा" lines and check marks, adds any mismatch, and writes the app's own confidence with its reason. */
    fun finish(answer: String, pasted: Boolean, logRead: Boolean, codeRead: Boolean, twice: Boolean, unverified: Boolean, mismatch: List<String>): String {
        val body = answer.lines()
            .filter { !it.trim().trimStart('*', '•', '-', ' ').startsWith("भरोसा") }
            .joinToString("\n").replace("(✔ कोड से दो बार जाँचा)", "").trimEnd()
        val sb = StringBuilder(body)
        if (mismatch.isNotEmpty()) sb.append("\n\n⚠ ऐप की अपनी गिनती से मेल नहीं:\n").append(mismatch.joinToString("\n") { "• $it" })
        val why = ArrayList<String>()
        if (!pasted) why.add("इस सवाल में रिपोर्ट नहीं चिपकाई, सेव/पुरानी रिपोर्ट पर टिका")
        if (!logRead) why.add("काम-लॉग का ताज़ा हिस्सा नहीं पढ़ पाया")
        if (!codeRead) why.add("कोड नहीं पढ़ा")
        if (unverified) why.add("कुछ नाम पढ़े कोड में नहीं मिले")
        if (mismatch.isNotEmpty()) why.add("AI का दावा ऐप की गिनती से अलग")
        val guess = guessedChange(body, codeRead)
        val proof = codeRead && FILE_LINE.containsMatchIn(body)   // 2.73.3: "ऊँचा" only with file:line in the answer
        if (guess) { why.add("संख्या बदलने का सुझाव बिना कोड-सबूत के, अंदाज़ा है"); sb.append("\n\n⚠ यह सुझाव अंदाज़ा है (कोड की फ़ाइल:लाइन नहीं मिली)। इसे सुधार के लिए मत लगाइए, पहले कोड पढ़वाइए।") }
        val level = when {
            why.isEmpty() && proof -> "ऊँचा"
            mismatch.isNotEmpty() || !codeRead || unverified || guess -> "कम"
            else -> "मध्यम"
        }
        sb.append("\n\nभरोसा: ").append(level).append(" — ")
        if (why.isEmpty() && !proof) why.add("जवाब में फ़ाइल:लाइन का सबूत नहीं")
        if (why.isEmpty()) sb.append("चिपकाई रिपोर्ट और ताज़ा काम-लॉग पढ़े, आँकड़े मेल खाए").append(if (twice) " (✔ कोड से दो बार जाँचा)" else "")
        else sb.append(why.joinToString("; "))
        return sb.toString()
    }
}

/** 2.73.3: "which AI / is OpenRouter connected?" is answered by the app from its own keys, never by a chat AI (it once said OpenRouter was not connected). */
object AiList {
    private val NAME = Regex("openrouter|open router|ओपन ?राउटर|\\bgroq\\b|nvidia|gemini|claude", RegexOption.IGNORE_CASE)
    private val ASKS = Regex("कौन|क्या|है|नहीं|जुड़ा|चलता|चालू|मॉडल|टूल")
    private val JOB = Regex("बदलो|लगाओ|जोड़ो|जोड़ दो|सुधार|फिक्स|हटाओ|क्यों|error|गड़बड़|रिपोर्ट|पूछकर|से पूछ|बताओ कि")
    private val ALL = listOf("gemini" to "Gemini", "nvidia" to "NVIDIA", "groq" to "Groq", "openrouter" to "OpenRouter", "claude" to "Claude")

    /** 2.73.4: a chat AI is told these facts whenever the question (also a long pasted one) or the last turns name one of the AIs. */
    fun mentions(texts: List<String>): Boolean = texts.any { NAME.containsMatchIn(it) }

    private val OR = Regex("openrouter|open router|ओपन ?राउटर", RegexOption.IGNORE_CASE)
    private val OR_FALSE = Regex("प्लगइन|plugin|मॉडल[-ल ]{0,2}सूची|मॉडल्स की|सूची नहीं|जुड़ा नहीं|सक्रिय नहीं|सर्विस नहीं")
    private fun nfd(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
    private val FILE_FALSE = Regex(nfd("(फ़ाइल[^।\\n]{0,25}(अटैच|जोड़ें|जुड़ी नहीं))|((अटैच|जोड़ें)[^।\\n]{0,15}फ़ाइल)|(फ़ाइल[^।\\n]{0,8}जोड़(ो| दें| दो))|बिना फ़ाइल"))
    private val CODE = Regex("कोड|बदलाव|बदल|\\.py|\\.kt|सेटिंग|आदेश|सुधार")

    /** 2.73.5: two false claims are cut out of a chat AI's answer and replaced by the app's own fact: "OpenRouter is not connected" and "attach a file to change code". */
    fun clean(answer: String, hasOpenRouter: Boolean, hasGithub: Boolean): String {
        var orCut = false
        var fileCut = false
        val kept = answer.lines().filter { l ->
            val o = hasOpenRouter && OR.containsMatchIn(l) && OR_FALSE.containsMatchIn(l)
            val f = hasGithub && FILE_FALSE.containsMatchIn(nfd(l)) && CODE.containsMatchIn(l)
            if (o) orCut = true
            if (f) fileCut = true
            !o && !f
        }
        if (!orCut && !fileCut) return answer
        val sb = StringBuilder(kept.joinToString("\n").trimEnd())
        if (orCut) sb.append("\n\n✂ OpenRouter की ग़लत बात ऐप ने हटाई। सच: चाबी सेव है और वह जुड़ा है; Gemini, NVIDIA, Groq न चलें तो ख़ुद चलता है।")
        if (fileCut) sb.append("\n\n✂ 'फ़ाइल जोड़ें' वाली ग़लत बात ऐप ने हटाई। कोड बदलवाने को फ़ाइल नहीं चाहिए: 'बॉट बदलो:' या 'ऐप बदलो:' लिखें।")
        return sb.toString().trim()
    }

    fun isAsk(text: String): Boolean {
        val t = text.trim()
        return t.length in 3..200 && t.lines().size <= 3 && !t.contains(":") && NAME.containsMatchIn(t) && ASKS.containsMatchIn(t) && !JOB.containsMatchIn(t)
    }

    fun answer(has: (String) -> Boolean): String {
        val sb = StringBuilder("ऐप में जुड़े AI (ऐप ने ख़ुद अपनी सेटिंग से पढ़ा):\n")
        ALL.forEach { (k, n) -> sb.append("• ").append(n).append(": ").append(if (has(k)) "चाबी सेव है ✅" else "चाबी नहीं").append("\n") }
        sb.append("\nक्रम: पहले Gemini या NVIDIA, दोनों न चलें तो Groq, फिर OpenRouter।\n")
        sb.append("OpenRouter कोई अलग प्लगइन नहीं, ऐप के अंदर बचाव वाला AI है; सिर्फ़ मुफ़्त मॉडल, दिन के ").append(OpenRouter.DAY_LIMIT).append(" सवाल तक। मॉडल ऐप ख़ुद चुनता है।")
        return sb.toString()
    }
}

/** 2.47.1: the server status slip ("स्थिति देखें": services, updater, memory, disk), read by the app itself without AI. */
object Slip {
    private val SVC = Regex("([A-Za-z0-9_.@-]+\\.(?:service|timer)):\\s*([a-z-]+)")
    private val WHEN = Regex("(\\d{1,2})\\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+(\\d{1,2}):(\\d{2})")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun detect(text: String): Boolean {
        val svc = SVC.containsMatchIn(text)
        return (svc && (text.contains("updater:") || text.contains("Mem:") || text.contains("load average"))) ||
            (text.contains("स्थिति देखें") && (svc || text.contains("updater:")))
    }

    private fun slipLine(l: String): Boolean {
        val t = l.trim()
        return t.isEmpty() || SVC.containsMatchIn(t) || t.startsWith("updater:") || t.startsWith("Mem:") || t.startsWith("Swap:") || t.startsWith("/dev/") ||
            t.contains("load average") || t.contains("पिछला नतीजा") || t.contains("स्थिति देखें") || t.startsWith("Filesystem") || t.contains("total") && t.contains("used")
    }

    /** True when the owner wrote something of their own besides the slip (then the AI is asked too). */
    fun hasOwnWords(text: String): Boolean =
        text.lines().filter { !slipLine(it) }.joinToString(" ").count { it.isLetter() } >= 4

    /** Minutes between the slip's own time ("14 Dec 18:17") and now; -1 if not found. */
    fun ageMinutes(text: String, now: java.time.LocalDateTime): Long {
        val m = WHEN.find(text.lines().firstOrNull { it.contains("पिछला नतीजा") } ?: text) ?: return -1
        val (d, mon, h, mi) = m.destructured
        return try {
            var t = java.time.LocalDateTime.of(now.year, MONTHS.indexOf(mon) + 1, d.toInt(), h.toInt(), mi.toInt())
            if (t.isAfter(now.plusDays(1))) t = t.minusYears(1)
            java.time.Duration.between(t, now).toMinutes()
        } catch (e: Exception) { -1 }
    }

    /** 2.49.0: where the AI contradicts the slip's own numbers (e.g. "डिस्क 36% खाली" when the slip says 36% भरी). */
    fun check(answer: String, slip: String): List<String> {
        if (!detect(slip)) return emptyList()
        val out = ArrayList<String>()
        val disk = Regex("(\\d{1,3})%\\s+/\\s*$", RegexOption.MULTILINE).find(slip)?.groupValues?.get(1)
        if (disk != null) {
            val wrong = Regex("डिस्क[^।\\n]{0,30}" + disk + "\\s*%\\s*(खाली|free)", RegexOption.IGNORE_CASE).containsMatchIn(answer) ||
                Regex(disk + "\\s*%\\s*(खाली|free)[^।\\n]{0,15}डिस्क", RegexOption.IGNORE_CASE).containsMatchIn(answer)
            if (wrong) out.add("पर्ची में डिस्क $disk% भरी है, जवाब में $disk% खाली लिखा")
        }
        return out
    }

    class Read(val text: String, val problems: List<String>)

    fun read(text: String, now: java.time.LocalDateTime): Read {
        val probs = ArrayList<String>()
        val attn = ArrayList<String>()   // 2.47.3: not broken, but not finished either (updater waiting)
        val ok = ArrayList<String>()
        val svcs = SVC.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.distinctBy { it.first }.toList()
        val bad = svcs.filter { it.second != "active" }
        if (svcs.isNotEmpty()) {
            if (bad.isEmpty()) ok.add("${svcs.size} सेवाएँ चालू") else bad.forEach { probs.add(it.first + " " + it.second + " है (चालू नहीं)") }
        }
        val up = text.lines().firstOrNull { it.trim().startsWith("updater:") }?.substringAfter("updater:")
        if (up != null) {
            val res = Regex("\"result\"\\s*:\\s*\"([^\"]*)\"").find(up)?.groupValues?.get(1) ?: ""
            val applied = Regex("\"applied_at\"\\s*:\\s*\"[0-9-]+ ([0-9:]+)").find(up)?.groupValues?.get(1) ?: ""
            when {
                res.isEmpty() -> {}
                Regex("FAIL|ERROR|STUCK|ROLLBACK", RegexOption.IGNORE_CASE).containsMatchIn(res) -> probs.add("updater का नतीजा $res")
                Regex("WAIT|PENDING|RUNNING|QUEUED", RegexOption.IGNORE_CASE).containsMatchIn(res) -> attn.add("updater रुका इंतज़ार में: $res" + (if (applied.isNotEmpty()) " (आख़िरी बदलाव $applied पर लगा था)" else ""))
                else -> ok.add("updater $res" + (if (applied.isNotEmpty()) " (आख़िरी बदलाव $applied पर लगा)" else ""))
            }
        }
        val mem = text.lines().firstOrNull { it.trim().startsWith("Mem:") }?.trim()?.split(Regex("\\s+"))?.drop(1)?.mapNotNull { it.toIntOrNull() }
        if (mem != null && mem.size >= 2) {
            val avail = mem.last()
            if (avail < 150) probs.add("RAM सिर्फ़ $avail MB खाली (कुल ${mem[0]})") else ok.add("RAM $avail MB खाली (कुल ${mem[0]})")
        }
        val disk = Regex("(\\d{1,3})%\\s+/\\s*$", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)?.toIntOrNull()
        if (disk != null) { if (disk >= 85) probs.add("डिस्क $disk% भरी") else ok.add("डिस्क $disk% भरी") }
        val load = Regex("load average:\\s*([0-9.]+)").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        if (load != null && load > 2.0) probs.add("सर्वर पर भार ज़्यादा ($load)")
        val sb = StringBuilder()
        sb.append(if (probs.isNotEmpty()) "⚠ सर्वर में ${probs.size} गड़बड़" else if (attn.isNotEmpty()) "⏳ ध्यान दें" else "✅ सर्वर ठीक है").append(" (ऐप ने पर्ची ख़ुद पढ़ी, AI नहीं)\n")
        probs.forEach { sb.append("• ").append(it).append("\n") }
        attn.forEach { sb.append("• ").append(it).append("\n") }
        if (ok.isNotEmpty()) sb.append("• ").append(ok.joinToString(", ")).append("\n")
        val age = ageMinutes(text, now)
        if (age > 30) sb.append("• यह पर्ची ").append(if (age >= 120) "${age / 60} घंटे ${age % 60} मिनट" else "$age मिनट").append(" पुरानी है; अभी की हालत के लिए 'स्थिति देखें' दोबारा चलाएँ\n")
        return Read(sb.toString().trimEnd(), probs + attn)
    }
}

/** 2.73.6: before an answer calls a BOT KING report-line fix pending, the app looks in GitHub for 4G AI's own fix commits. */
object AppliedFix {
    private val CODES = Regex("(?<![A-Za-z0-9_])(WS|W3|NT|CV|GP|DH)(?![A-Za-z0-9_])")
    private val PENDING = Regex("लागू नहीं|लागू करें|लागू करने|लगा नहीं|नहीं लगा|बाक़ी|बाकी|पेंडिंग|pending|ठीक नहीं|सुधार ज़रूरी|सुधारना|बॉट बदलो|आदेश दें", RegexOption.IGNORE_CASE)
    class Commit(val sha: String, val message: String, val date: String)

    fun codes(text: String): Set<String> = CODES.findAll(text).map { it.value }.toCollection(LinkedHashSet())

    /** True when GitHub is worth asking: the answer names a report line and speaks of something pending. */
    fun needs(answer: String): Boolean = codes(answer).isNotEmpty() && PENDING.containsMatchIn(answer)

    fun clean(answer: String, commits: List<Commit>): String {
        if (!needs(answer)) return answer
        val done = LinkedHashMap<String, Commit>()   // newest first: the first hit of a code stays
        commits.filter { it.message.startsWith("self-edit:") }.forEach { c -> codes(c.message).forEach { if (!done.containsKey(it)) done[it] = c } }
        val named = codes(answer).filter { done.containsKey(it) }
        if (named.isEmpty()) return answer
        val kept = answer.lines().filter { l ->
            val here = codes(l)
            !(here.isNotEmpty() && PENDING.containsMatchIn(l) && here.all { done.containsKey(it) })
        }.joinToString("\n").trimEnd()
        val list = named.joinToString(", ") { it + " (" + done.getValue(it).date.take(10) + ", " + done.getValue(it).sha.take(7) + ")" }
        return (kept + "\n\n✂ ऐप ने GitHub देखा: इन लाइनों का सुधार-कमिट पहले से लगा है: " + list + "। इन्हें 'बाक़ी' मानकर दोबारा आदेश न भेजें; नई रिपोर्ट में वही गड़बड़ दिखे तभी।").trim()
    }

    /** The last 100 commits of the BOT KING working branch; empty when GitHub cannot be read. */
    fun commits(token: String): List<Commit> = try {
        val (rc, rt) = SelfEdit.call("GET", "https://api.github.com/repos/" + SelfEdit.BK.repo + "/commits?sha=" + SelfEdit.BK.base + "&per_page=100", token)
        if (rc != 200) emptyList() else org.json.JSONArray(rt).let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val c = o.getJSONObject("commit")
                Commit(o.optString("sha"), c.optString("message"), c.optJSONObject("committer")?.optString("date") ?: "")
            }
        }
    } catch (e: Exception) { emptyList() }
}
