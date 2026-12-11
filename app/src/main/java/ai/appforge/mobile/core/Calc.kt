package ai.appforge.mobile.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 2.41.0: the app's own exact arithmetic. No AI: sums, percent, units, building material, dates, number lists and trade figures.
 *  Pure Kotlin (no android calls), so every rule is unit-tested on CI. */
object Calc {
    private val MC = MathContext(34, RoundingMode.HALF_EVEN)

    /** Hindi/Devanagari digits and words turned into plain arithmetic text. */
    private val ROMAN = listOf(
        "ka" to "का", "ki" to "की", "ke" to "के", "se" to "से", "ko" to "को", "me|mein|mai" to "में",
        "kitna|kitana" to "कितना", "kitne|kitane" to "कितने", "kitni|kitani" to "कितनी", "hoga|hogi|honge" to "होगा", "kya" to "क्या", "hai|he" to "है",
        "percent|pratishat|pratisat|parsent|per cent" to "%", "lakh|lac|lakhs" to "लाख", "hazar|hajar|hazaar|thousand" to "हज़ार", "crore|karod|karor" to "करोड़",
        "byaj|byaaj|biyaj|interest" to "ब्याज", "saal|sal|varsh|years?|yrs?" to "साल", "salana|saalana|yearly|annual|per year|p\\.a\\." to "सालाना",
        "chakravriddhi|chakravridhi|compound" to "चक्रवृद्धि", "par|on" to "पर", "kshetrafal|chhetrafal|area" to "क्षेत्रफल",
        "jod|jodo|jodna|total|sum" to "योग", "ausat|average|avg" to "औसत")

    fun normalize(s0: String): String {
        var s = s0
        val dev = "०१२३४५६७८९"
        s = s.map { c -> val i = dev.indexOf(c); if (i >= 0) ('0' + i) else c }.joinToString("")
        s = s.replace(Regex("(\\d),(\\d{2,3})")) { it.groupValues[1] + it.groupValues[2] }   // 1,25,000 -> 125000
        s = s.replace(Regex("(\\d),(\\d{2,3})")) { it.groupValues[1] + it.groupValues[2] }
        val words = listOf(
            "जोड़" to "+", "जोड" to "+", "प्लस" to "+", "धन" to "+", "plus" to "+",
            "घटा" to "-", "माइनस" to "-", "ऋण" to "-", "minus" to "-",
            "गुणा" to "*", "गुणे" to "*", "times" to "*", "into" to "*",
            "भाग" to "/", "बटा" to "/", "divided by" to "/", "÷" to "/", "×" to "*", "−" to "-", "–" to "-")
        for ((w, o) in words) s = s.replace(w, " $o ")
        // 2.42.0: Hindi written in English letters, and money words between a number and its phrase
        s = s.replace(Regex("(?<=\\d)\\s*(?:rupaye|rupaya|rupees|rupee|rs\\.?|रुपये|रुपए|रुपया|रु\\.)(?![\\p{L}])", RegexOption.IGNORE_CASE), " ")
        for ((w, h) in ROMAN) s = s.replace(Regex("(?<![\\p{L}])(?:$w)(?![\\p{L}])", RegexOption.IGNORE_CASE), h)
        s = s.replace(Regex("(?<=\\d)\\s*[xX]\\s*(?=[\\d(])"), " * ")
        return s
    }

    // ---------------- expression evaluator (+ - * / ^ % ( ) sqrt) ----------------
    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun peek(): Char? { ws(); return if (i < s.length) s[i] else null }
        fun expr(): BigDecimal {
            var v = term()
            while (true) {
                when (peek()) {
                    '+' -> { i++; v = v.add(term(), MC) }
                    '-' -> { i++; v = v.subtract(term(), MC) }
                    else -> return v
                }
            }
        }
        fun term(): BigDecimal {
            var v = power()
            while (true) {
                when (peek()) {
                    '*' -> { i++; v = v.multiply(power(), MC) }
                    '/' -> { i++; val d = power(); if (d.signum() == 0) throw ArithmeticException("शून्य से भाग"); v = v.divide(d, MC) }
                    else -> return v
                }
            }
        }
        fun power(): BigDecimal {
            val b = unary()
            if (peek() == '^') {
                i++
                val e = power()
                val ei = try { e.intValueExact() } catch (x: ArithmeticException) { return BigDecimal(Math.pow(b.toDouble(), e.toDouble()), MC) }
                if (ei < 0) return BigDecimal.ONE.divide(b.pow(-ei, MC), MC)
                if (ei > 999) throw ArithmeticException("घात बहुत बड़ी")
                return b.pow(ei, MC)
            }
            return b
        }
        fun unary(): BigDecimal {
            return when (peek()) {
                '-' -> { i++; unary().negate() }
                '+' -> { i++; unary() }
                else -> postfix(atom())
            }
        }
        fun postfix(v0: BigDecimal): BigDecimal {
            var v = v0
            while (peek() == '%') { i++; v = v.divide(BigDecimal(100), MC) }
            return v
        }
        fun atom(): BigDecimal {
            val c = peek() ?: throw IllegalArgumentException("अधूरा")
            if (c == '(') { i++; val v = expr(); if (peek() != ')') throw IllegalArgumentException("कोष्ठक बंद नहीं"); i++; return v }
            if (s.startsWith("sqrt", i) || c == '√') {
                i += if (c == '√') 1 else 4
                val v = atom()
                if (v.signum() < 0) throw ArithmeticException("ऋण का वर्गमूल")
                return v.sqrt(MC)
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException("अंक नहीं: '" + s.substring(st).take(10) + "'")
            return BigDecimal(s.substring(st, i))
        }
    }

    fun eval(expr: String): BigDecimal {
        val p = P(normalize(expr).lowercase().replace(Regex("\\s+"), " ").trim())
        val v = p.expr()
        if (p.peek() != null) throw IllegalArgumentException("समझ नहीं आया: '" + p.s.substring(p.i).take(12) + "'")
        return v
    }

    fun fmt(v: BigDecimal, places: Int = 4): String {
        val r = v.setScale(places, RoundingMode.HALF_UP).stripTrailingZeros()
        val plain = r.toPlainString()
        return if (plain == "-0") "0" else plain
    }

    /** Indian grouping: 1234567 -> 12,34,567 */
    fun indian(v: BigDecimal): String {
        val neg = v.signum() < 0
        val p = fmt(v.abs(), 2)
        val ip = p.substringBefore('.'); val fp = if (p.contains('.')) "." + p.substringAfter('.') else ""
        val g = if (ip.length <= 3) ip else {
            val last3 = ip.takeLast(3); var rest = ip.dropLast(3); val parts = ArrayList<String>()
            while (rest.length > 2) { parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2) }
            if (rest.isNotEmpty()) parts.add(0, rest)
            parts.joinToString(",") + "," + last3
        }
        return (if (neg) "-" else "") + g + fp
    }

    /** Only arithmetic symbols and numbers left after normalizing: a pure sum. */
    fun isExpression(text: String): Boolean {
        val t = normalize(text).trim().trimEnd('=', '?', '।', ' ').replace(Regex("^(हिसाब|गणना|calc|calculate)\\s*[:：-]?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*(कितना|कितने|क्या)\\s*(होगा|हुआ|है|होंगे)?\\s*$"), "")
        if (!Regex("\\d").containsMatchIn(t)) return false
        if (!Regex("[-+*/^%√]|sqrt").containsMatchIn(t)) return false
        return Regex("^[\\d\\s.+\\-*/^%()√sqrt]+$").matches(t)
    }

    private fun exprPart(text: String): String = normalize(text).trim().trimEnd('=', '?', '।', ' ')
        .replace(Regex("^(हिसाब|गणना|calc|calculate)\\s*[:：-]?\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*(कितना|कितने|क्या)\\s*(होगा|हुआ|है|होंगे)?\\s*$"), "")

    // ---------------- percent phrases ----------------
    private val pctOf = Regex("([\\d.]+)\\s*(?:का|of|के)\\s*([\\d.]+)\\s*(?:%|प्रतिशत|percent)")
    private val pctOf2 = Regex("([\\d.]+)\\s*(?:%|प्रतिशत|percent)\\s*(?:का|of)?\\s*([\\d.]+)")
    private val pctChange = Regex("([\\d.]+)\\s*(?:से|to|->|→)\\s*([\\d.]+)\\s*(?:कितना|कितने)?\\s*(?:प्रतिशत|%|percent)")

    fun percent(text: String): String? {
        val t = normalize(text)
        pctChange.find(t)?.let { m ->
            val a = BigDecimal(m.groupValues[1]); val b = BigDecimal(m.groupValues[2])
            if (a.signum() == 0) return null
            val ch = b.subtract(a).divide(a, MC).multiply(BigDecimal(100))
            return "${fmt(a)} से ${fmt(b)}: बदलाव ${fmt(ch, 2)}% (" + (if (ch.signum() >= 0) "बढ़त" else "घटत") + ")"
        }
        pctOf.find(t)?.let { m ->
            val base = BigDecimal(m.groupValues[1]); val p = BigDecimal(m.groupValues[2])
            return "${fmt(base)} का ${fmt(p)}% = ${fmt(base.multiply(p).divide(BigDecimal(100), MC))}"
        }
        pctOf2.find(t)?.let { m ->
            val p = BigDecimal(m.groupValues[1]); val base = BigDecimal(m.groupValues[2])
            return "${fmt(base)} का ${fmt(p)}% = ${fmt(base.multiply(p).divide(BigDecimal(100), MC))}"
        }
        return null
    }

    // ---------------- units ----------------
    private class U(val kind: String, val toBase: BigDecimal, val name: String)
    private val units: List<Pair<Regex, U>> by lazy {
        fun u(k: String, f: String, n: String, vararg names: String) = Pair(Regex("^(" + names.joinToString("|") + ")$", RegexOption.IGNORE_CASE), U(k, BigDecimal(f), n))
        listOf(
            u("len", "0.001", "मिमी", "mm", "मिमी", "मिलीमीटर", "millimeter", "millimetre"),
            u("len", "0.01", "सेमी", "cm", "सेमी", "सेंटीमीटर", "centimeter", "centimetre"),
            u("len", "1", "मीटर", "m", "मीटर", "meter", "metre", "मी"),
            u("len", "1000", "किमी", "km", "किमी", "किलोमीटर", "kilometer", "kilometre"),
            u("len", "0.0254", "इंच", "in", "inch", "inches", "इंच"),
            u("len", "0.3048", "फुट", "ft", "feet", "foot", "फुट", "फीट", "फ़ुट", "फ़ीट"),
            u("len", "0.9144", "गज", "yd", "yard", "yards", "गज"),
            u("area", "0.09290304", "वर्ग फुट", "sqft", "sq ft", "sq\\.ft", "square feet", "वर्ग फुट", "वर्गफुट", "वर्ग फीट", "स्क्वायर फुट", "स्क्वायर फीट"),
            u("area", "1", "वर्ग मीटर", "sqm", "sq m", "m2", "m²", "square meter", "square metre", "वर्ग मीटर", "वर्गमीटर"),
            u("area", "0.83612736", "वर्ग गज", "sqyd", "sq yd", "square yard", "वर्ग गज"),
            u("area", "4046.8564224", "एकड़", "acre", "acres", "एकड़", "एकड"),
            u("area", "10000", "हेक्टेयर", "hectare", "ha", "हेक्टेयर"),
            u("vol", "0.028316846592", "घन फुट", "cft", "cu ft", "cubic feet", "घन फुट", "घनफुट", "क्यूबिक फुट", "क्यूबिक फीट"),
            u("vol", "1", "घन मीटर", "cum", "cu m", "m3", "m³", "cubic meter", "cubic metre", "घन मीटर", "घनमीटर"),
            u("vol", "2.8316846592", "ब्रास", "brass", "ब्रास"),
            u("vol", "0.001", "लीटर", "l", "liter", "litre", "लीटर"),
            u("mass", "0.001", "ग्राम", "g", "gram", "grams", "ग्राम"),
            u("mass", "1", "किलो", "kg", "kilo", "kilogram", "किलो", "किलोग्राम"),
            u("mass", "100", "क्विंटल", "quintal", "क्विंटल"),
            u("mass", "1000", "टन", "ton", "tonne", "टन"),
            u("num", "1000", "हज़ार", "thousand", "हज़ार", "हजार"),
            u("num", "100000", "लाख", "lakh", "lac", "लाख"),
            u("num", "10000000", "करोड़", "crore", "करोड़", "करोड"),
            u("num", "1000000", "मिलियन", "million", "मिलियन"),
        )
    }
    private fun unitOf(w: String): U? = units.firstOrNull { it.first.matches(w.trim()) }?.second

    private val convRe = Regex("([\\d.]+)\\s*([^\\d\\s=]+(?:\\s[^\\d\\s=]+)?)\\s*(?:को|से|=|in|to|में|मे|कितने|कितना|कितनी)\\s*([^\\d=?]+?)\\s*(?:में|मे|बदलो|बताओ|कितना|कितने|क्या)?\\s*(?:होगा|होंगे|है|हुआ)?\\s*[?।]?$", RegexOption.IGNORE_CASE)

    fun convert(text: String): String? {
        val t = normalize(text).trim().trimEnd('?', '।', ' ')
        val m = convRe.find(t) ?: return null
        val v = BigDecimal(m.groupValues[1])
        val a = unitOf(m.groupValues[2]) ?: return null
        val tw = m.groupValues[3].trim().removeSuffix("में").removeSuffix("मे").trim()
        val b = unitOf(tw) ?: return null
        if (a.kind != b.kind) return null
        val out = v.multiply(a.toBase, MC).divide(b.toBase, MC)
        return "${fmt(v)} ${a.name} = ${fmt(out)} ${b.name}"
    }

    // ---------------- building material (common thumb rules, IS-style) ----------------
    /** Lengths with units (10 फुट, 9 इंच, 3.5 m) turned into metres. A bare number counts as feet (site habit). */
    fun dims(text: String): List<BigDecimal> {
        val t = normalize(text)
        val out = ArrayList<BigDecimal>()
        Regex("([\\d.]+)\\s*(mm|मिमी|cm|सेमी|m\\b|मीटर|मी\\b|inch|इंच|in\\b|ft|feet|फुट|फीट|फ़ुट|फ़ीट)?", RegexOption.IGNORE_CASE).findAll(t).forEach { m ->
            val n = m.groupValues[1].toBigDecimalOrNull() ?: return@forEach
            val un = m.groupValues[2].lowercase()
            val f = when {
                un.isEmpty() -> "0.3048"
                un in listOf("mm", "मिमी") -> "0.001"
                un in listOf("cm", "सेमी") -> "0.01"
                un.startsWith("m") && un != "mm" || un == "मीटर" || un == "मी" -> "1"
                un in listOf("inch", "इंच", "in") -> "0.0254"
                else -> "0.3048"
            }
            out.add(n.multiply(BigDecimal(f), MC))
        }
        return out
    }

    private fun ratio(t: String): List<BigDecimal>? = Regex("(\\d+(?:\\.\\d+)?)\\s*:\\s*(\\d+(?:\\.\\d+)?)(?:\\s*:\\s*(\\d+(?:\\.\\d+)?))?").find(t)?.let { m ->
        m.groupValues.drop(1).filter { it.isNotEmpty() }.map { BigDecimal(it) } }

    private val CEMENT_BAG_M3 = BigDecimal("0.0347")   // one 50 kg bag
    private val M3_CFT = BigDecimal("35.3147")

    fun material(text: String): String? {
        val t = normalize(text).lowercase()
        val noRatio = t.replace(Regex("\\d+(?:\\.\\d+)?\\s*:\\s*\\d+(?:\\.\\d+)?(?:\\s*:\\s*\\d+(?:\\.\\d+)?)?"), " ")
        val volGiven = Regex("([\\d.]+)\\s*(घन मीटर|cum|m3|m³|घन फुट|cft|cubic feet|ब्रास|brass)").find(noRatio)
        fun volM3(d: List<BigDecimal>): BigDecimal? = volGiven?.let { v ->
            val n = BigDecimal(v.groupValues[1]); val u = v.groupValues[2]
            when { u.contains("फुट") || u == "cft" || u.contains("feet") -> n.multiply(BigDecimal("0.028316846592"), MC); u.contains("ब्रास") || u == "brass" -> n.multiply(BigDecimal("2.8316846592"), MC); else -> n }
        } ?: if (d.size >= 3) d[0].multiply(d[1], MC).multiply(d[2], MC) else null
        val sb = StringBuilder()
        when {
            Regex("सरिया|steel|rod|छड़|बार").containsMatchIn(t) && Regex("mm|मिमी").containsMatchIn(t) -> {
                val dia = Regex("(\\d+(?:\\.\\d+)?)\\s*(mm|मिमी)").find(t)?.groupValues?.get(1)?.let { BigDecimal(it) } ?: return null
                val rest = t.replace(Regex("\\d+(?:\\.\\d+)?\\s*(mm|मिमी)"), " ")
                val len = dims(rest).firstOrNull() ?: BigDecimal.ONE
                val perM = dia.multiply(dia).divide(BigDecimal(162), MC)
                sb.append("सरिया ${fmt(dia)} मिमी: ${fmt(perM, 3)} किलो प्रति मीटर (सूत्र D²/162)")
                if (len.compareTo(BigDecimal.ONE) != 0) sb.append("\nलंबाई ${fmt(len, 2)} मीटर = ${fmt(perM.multiply(len, MC), 2)} किलो")
            }
            Regex("ईंट|brick").containsMatchIn(t) -> {
                val v = volM3(dims(noRatio)) ?: return null
                val bricks = v.multiply(BigDecimal(500), MC)
                val wetMortar = v.multiply(BigDecimal("0.30"), MC); val dry = wetMortar.multiply(BigDecimal("1.33"), MC)
                val r = ratio(t) ?: listOf(BigDecimal.ONE, BigDecimal(6))
                val sum = r[0].add(r[1])
                val cem = dry.multiply(r[0], MC).divide(sum, MC).divide(CEMENT_BAG_M3, MC)
                val sand = dry.multiply(r[1], MC).divide(sum, MC)
                sb.append("ईंट की चिनाई ${fmt(v, 3)} घन मीटर (${fmt(v.multiply(M3_CFT, MC), 1)} घन फुट):\n")
                sb.append("• ईंटें लगभग ${fmt(bricks, 0)} (500 प्रति घन मीटर, मसाले सहित; 5% टूट-फूट जोड़ें: ${fmt(bricks.multiply(BigDecimal("1.05"), MC), 0)})\n")
                sb.append("• मसाला ${fmt(r[0], 0)}:${fmt(r[1], 0)}: सीमेंट ${fmt(cem, 1)} बोरी, रेत ${fmt(sand, 2)} घन मीटर (${fmt(sand.multiply(M3_CFT, MC), 1)} घन फुट)")
            }
            Regex("प्लास्टर|plaster").containsMatchIn(t) -> {
                val thick = Regex("(\\d+(?:\\.\\d+)?)\\s*(mm|मिमी)").find(t)?.groupValues?.get(1)?.let { BigDecimal(it).divide(BigDecimal(1000), MC) } ?: BigDecimal("0.012")
                val rest = noRatio.replace(Regex("\\d+(?:\\.\\d+)?\\s*(mm|मिमी)"), " ")
                val areaGiven = Regex("([\\d.]+)\\s*(वर्ग फुट|sqft|sq ft|वर्ग मीटर|sqm|m2)").find(rest)
                val area = areaGiven?.let { a -> val n = BigDecimal(a.groupValues[1]); if (a.groupValues[2].contains("फुट") || a.groupValues[2].contains("ft")) n.multiply(BigDecimal("0.09290304"), MC) else n }
                    ?: dims(rest).let { d -> if (d.size >= 2) d[0].multiply(d[1], MC) else null } ?: return null
                val r = ratio(t) ?: listOf(BigDecimal.ONE, BigDecimal(4))
                val dry = area.multiply(thick, MC).multiply(BigDecimal("1.27"), MC)
                val sum = r[0].add(r[1])
                val cem = dry.multiply(r[0], MC).divide(sum, MC).divide(CEMENT_BAG_M3, MC)
                val sand = dry.multiply(r[1], MC).divide(sum, MC)
                sb.append("प्लास्टर ${fmt(area, 2)} वर्ग मीटर (${fmt(area.divide(BigDecimal("0.09290304"), MC), 1)} वर्ग फुट), ${fmt(thick.multiply(BigDecimal(1000)), 0)} मिमी मोटा, ${fmt(r[0], 0)}:${fmt(r[1], 0)}:\n")
                sb.append("• सीमेंट ${fmt(cem, 2)} बोरी • रेत ${fmt(sand, 3)} घन मीटर (${fmt(sand.multiply(M3_CFT, MC), 1)} घन फुट)")
            }
            Regex("कंक्रीट|concrete|ढलाई|rcc|पीसीसी|pcc|आरसीसी|स्लैब|slab").containsMatchIn(t) -> {
                val v = volM3(dims(noRatio)) ?: return null
                val r = ratio(t) ?: listOf(BigDecimal.ONE, BigDecimal("1.5"), BigDecimal(3))
                if (r.size < 3) return null
                val dry = v.multiply(BigDecimal("1.54"), MC)
                val sum = r[0].add(r[1]).add(r[2])
                val cem = dry.multiply(r[0], MC).divide(sum, MC)
                sb.append("कंक्रीट ${fmt(r[0], 1)}:${fmt(r[1], 1)}:${fmt(r[2], 1)}, ${fmt(v, 3)} घन मीटर (${fmt(v.multiply(M3_CFT, MC), 1)} घन फुट):\n")
                sb.append("• सीमेंट ${fmt(cem.divide(CEMENT_BAG_M3, MC), 1)} बोरी\n")
                sb.append("• रेत ${fmt(dry.multiply(r[1], MC).divide(sum, MC), 3)} घन मीटर (${fmt(dry.multiply(r[1], MC).divide(sum, MC).multiply(M3_CFT, MC), 1)} घन फुट)\n")
                sb.append("• गिट्टी ${fmt(dry.multiply(r[2], MC).divide(sum, MC), 3)} घन मीटर (${fmt(dry.multiply(r[2], MC).divide(sum, MC).multiply(M3_CFT, MC), 1)} घन फुट)")
            }
            Regex("पेंट|paint|रंग").containsMatchIn(t) -> {
                val coats = Regex("(\\d)\\s*(परत|कोट|coat)").find(t)?.groupValues?.get(1)?.let { BigDecimal(it) } ?: BigDecimal(2)
                val rest = t.replace(Regex("\\d\\s*(परत|कोट|coat)s?"), " ")
                val areaGiven = Regex("([\\d.]+)\\s*(वर्ग फुट|sqft|sq ft|वर्ग मीटर|sqm)").find(rest)
                val sqft = areaGiven?.let { a -> val n = BigDecimal(a.groupValues[1]); if (a.groupValues[2].contains("मीटर") || a.groupValues[2] == "sqm") n.divide(BigDecimal("0.09290304"), MC) else n }
                    ?: dims(rest).let { d -> if (d.size >= 2) d[0].multiply(d[1], MC).divide(BigDecimal("0.09290304"), MC) else null } ?: return null
                val lit = sqft.multiply(coats, MC).divide(BigDecimal(110), MC)
                sb.append("पेंट ${fmt(sqft, 0)} वर्ग फुट, ${fmt(coats, 0)} परत: लगभग ${fmt(lit, 1)} लीटर (1 लीटर ≈ 110 वर्ग फुट एक परत; कंपनी का डिब्बा देखें)")
            }
            Regex("टाइल|tile").containsMatchIn(t) -> {
                val d = dims(t)
                if (d.size < 4) return null
                val room = d[0].multiply(d[1], MC); val tile = d[2].multiply(d[3], MC)
                val n = room.divide(tile, MC)
                sb.append("कमरा ${fmt(room.divide(BigDecimal("0.09290304"), MC), 1)} वर्ग फुट ÷ टाइल ${fmt(tile.divide(BigDecimal("0.09290304"), MC), 2)} वर्ग फुट = ${fmt(n.setScale(0, RoundingMode.CEILING), 0)} टाइल; 5% ज़्यादा लें: ${fmt(n.multiply(BigDecimal("1.05"), MC).setScale(0, RoundingMode.CEILING), 0)}")
            }
            else -> return null
        }
        return sb.toString() + "\n(अंगूठे-नियम का हिसाब; असली काम में इंजीनियर/ठेकेदार से मिलान करें)"
    }

    // ---------------- dates ----------------
    private val months = mapOf(
        "जनवरी" to 1, "फरवरी" to 2, "फ़रवरी" to 2, "मार्च" to 3, "अप्रैल" to 4, "मई" to 5, "जून" to 6, "जुलाई" to 7, "अगस्त" to 8, "सितंबर" to 9, "सितम्बर" to 9, "अक्टूबर" to 10, "नवंबर" to 11, "नवम्बर" to 11, "दिसंबर" to 12, "दिसम्बर" to 12,
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12)

    fun dates(text: String, today: LocalDate = LocalDate.now()): List<LocalDate> {
        val t = normalize(text).lowercase()
        val out = ArrayList<Pair<Int, LocalDate>>()
        Regex("(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{2,4})").findAll(t).forEach { m ->
            val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
            try { out.add(Pair(m.range.first, LocalDate.of(y, m.groupValues[2].toInt(), m.groupValues[1].toInt()))) } catch (e: Exception) { }
        }
        Regex("(\\d{1,2})\\s*([\\p{L}\\p{M}]+)\\.?\\s*(\\d{4})?").findAll(t).forEach { m ->
            val mo = months.entries.firstOrNull { m.groupValues[2].startsWith(it.key) }?.value ?: return@forEach
            val y = m.groupValues[3].toIntOrNull() ?: today.year
            try { out.add(Pair(m.range.first, LocalDate.of(y, mo, m.groupValues[1].toInt()))) } catch (e: Exception) { }
        }
        if (Regex("आज|today").containsMatchIn(t)) out.add(Pair(t.indexOf(if (t.contains("आज")) "आज" else "today"), today))
        return out.sortedBy { it.first }.map { it.second }
    }

    fun dateMath(text: String, today: LocalDate = LocalDate.now()): String? {
        val t = normalize(text).lowercase()
        if (!Regex("दिन|day|तारीख|तारीख़|date|हफ़्ते|हफ्ते|week|महीने|month").containsMatchIn(t)) return null
        val add = Regex("(\\d+)\\s*(दिन|day|days|हफ़्ते|हफ्ते|week|weeks|महीने|month|months)\\s*(बाद|later|after|पहले|before|ago)").find(t)
        if (add != null) {
            val n = add.groupValues[1].toLong()
            val base = dates(t.replace(add.value, " "), today).firstOrNull() ?: today
            val back = add.groupValues[3] in listOf("पहले", "before", "ago")
            val u = add.groupValues[2]
            val d = when {
                u.startsWith("हफ") || u.startsWith("week") -> if (back) base.minusWeeks(n) else base.plusWeeks(n)
                u.startsWith("महीन") || u.startsWith("month") -> if (back) base.minusMonths(n) else base.plusMonths(n)
                else -> if (back) base.minusDays(n) else base.plusDays(n)
            }
            return "${hindiDate(base)} से ${add.groupValues[1]} ${u} ${add.groupValues[3]}: ${hindiDate(d)} (${dayName(d)})"
        }
        val ds = dates(t, today)
        if (ds.size >= 2 && Regex("कितने|how many|बीच|between|तक").containsMatchIn(t)) {
            val a = ds[0]; val b = ds[1]
            val days = ChronoUnit.DAYS.between(a, b)
            return "${hindiDate(a)} से ${hindiDate(b)} तक: ${kotlin.math.abs(days)} दिन (${kotlin.math.abs(days) / 7} हफ़्ते ${kotlin.math.abs(days) % 7} दिन)"
        }
        return null
    }

    private val hiMonths = listOf("जनवरी", "फरवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर")
    fun hindiDate(d: LocalDate) = "${d.dayOfMonth} ${hiMonths[d.monthValue - 1]} ${d.year}"
    private fun dayName(d: LocalDate) = listOf("सोमवार", "मंगलवार", "बुधवार", "गुरुवार", "शुक्रवार", "शनिवार", "रविवार")[d.dayOfWeek.value - 1]

    // ---------------- number lists and trade figures ----------------
    fun numbers(text: String): List<BigDecimal> = Regex("(?<![\\d.])[-+]?\\d+(?:\\.\\d+)?").findAll(normalize(text)).mapNotNull { it.value.toBigDecimalOrNull() }.toList()

    fun listStats(text: String): String? {
        val t = normalize(text).lowercase()
        val want = Regex("औसत|average|avg|mean|जोड़|जोड|योग|sum|total|कुल|सबसे बड़ा|सबसे छोटा|max|min|माध्यिका|median").find(t) ?: return null
        val ns = numbers(t.substring(want.range.last + 1).ifBlank { t })
        if (ns.size < 2) return null
        val sum = ns.fold(BigDecimal.ZERO) { a, b -> a.add(b, MC) }
        val avg = sum.divide(BigDecimal(ns.size), MC)
        val sorted = ns.sorted()
        val med = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else sorted[sorted.size / 2 - 1].add(sorted[sorted.size / 2]).divide(BigDecimal(2), MC)
        return "${ns.size} अंक • जोड़ ${fmt(sum)} • औसत ${fmt(avg, 3)} • सबसे छोटा ${fmt(sorted.first())} • सबसे बड़ा ${fmt(sorted.last())} • माध्यिका ${fmt(med, 3)}"
    }

    data class Trades(val n: Int, val total: BigDecimal, val wins: Int, val losses: Int, val avgWin: BigDecimal, val avgLoss: BigDecimal, val maxDrawdown: BigDecimal, val best: BigDecimal, val worst: BigDecimal) {
        fun winRate(): BigDecimal = if (n == 0) BigDecimal.ZERO else BigDecimal(wins * 100).divide(BigDecimal(n), MC)
        fun text(): String = "$n सौदे • कुल ${if (total.signum() >= 0) "+" else ""}${indian(total)} • जीते $wins, हारे $losses • जीत-दर ${fmt(winRate(), 1)}%\n" +
            "• औसत जीत +${indian(avgWin)} • औसत हार ${indian(avgLoss)} • सबसे अच्छा +${indian(best)} • सबसे बुरा ${indian(worst)}\n" +
            "• सबसे बड़ी गिरावट (ऊँचाई से नीचे) ${indian(maxDrawdown)}"
    }

    fun trades(pnl: List<BigDecimal>): Trades {
        var eq = BigDecimal.ZERO; var peak = BigDecimal.ZERO; var dd = BigDecimal.ZERO
        for (p in pnl) { eq = eq.add(p); if (eq > peak) peak = eq; val d = eq.subtract(peak); if (d < dd) dd = d }
        val w = pnl.filter { it.signum() > 0 }; val l = pnl.filter { it.signum() < 0 }
        fun avg(x: List<BigDecimal>) = if (x.isEmpty()) BigDecimal.ZERO else x.fold(BigDecimal.ZERO) { a, b -> a.add(b) }.divide(BigDecimal(x.size), MC)
        return Trades(pnl.size, pnl.fold(BigDecimal.ZERO) { a, b -> a.add(b) }, w.size, l.size, avg(w), avg(l), dd, pnl.maxOrNull() ?: BigDecimal.ZERO, pnl.minOrNull() ?: BigDecimal.ZERO)
    }

    /** Profit/loss figures from report lines that talk about P&L (₹ amounts with a sign). */
    fun pnlFromReport(report: String): List<BigDecimal> = report.lines()
        .filter { Regex("p&l|pnl|p/l|लाभ|हानि|नुकसान|मुनाफ़ा|मुनाफा|profit|loss", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        .flatMap { l -> Regex("(?:₹|rs\\.?|inr)?\\s*([+-]\\s?\\d[\\d,]*(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).findAll(l).mapNotNull { it.groupValues[1].replace(" ", "").replace(",", "").toBigDecimalOrNull() }.toList() }

    // ---------------- 2.42.0: interest and room area ----------------
    private fun amount(n: String, u: String?): BigDecimal {
        val v = BigDecimal(n)
        return when {
            u == null -> v
            u.startsWith("लाख") -> v.multiply(BigDecimal(100000))
            u.startsWith("करोड़") || u.startsWith("करोड") -> v.multiply(BigDecimal(10000000))
            u.startsWith("हज़ार") || u.startsWith("हजार") -> v.multiply(BigDecimal(1000))
            else -> v
        }
    }
    private val interestRe = Regex("([\\d.]+)\\s*(लाख|करोड़|करोड|हज़ार|हजार)?\\s*(?:पर|का|की|के)?\\s*([\\d.]+)\\s*%\\s*(?:सालाना|प्रति साल|वार्षिक)?\\s*(चक्रवृद्धि)?\\s*(?:साधारण)?\\s*ब्याज.{0,25}?([\\d.]+)\\s*(साल|वर्ष|महीने|महीना|माह)")

    fun interest(text: String): String? {
        val t = normalize(text)
        if (!t.contains("ब्याज")) return null
        val m = interestRe.find(t) ?: return null
        val p = amount(m.groupValues[1], m.groupValues[2].ifEmpty { null })
        val r = BigDecimal(m.groupValues[3])
        var y = BigDecimal(m.groupValues[5])
        if (m.groupValues[6].startsWith("मही") || m.groupValues[6] == "माह") y = y.divide(BigDecimal(12), MC)
        val si = p.multiply(r, MC).multiply(y, MC).divide(BigDecimal(100), MC)
        val years = y.toDouble()
        val ci = if (years == Math.floor(years) && years <= 100) p.multiply(BigDecimal.ONE.add(r.divide(BigDecimal(100), MC)).pow(years.toInt(), MC), MC).subtract(p) else null
        val compound = m.groupValues[4].isNotEmpty() || t.contains("चक्रवृद्धि")
        val siLine = "साधारण ब्याज = " + indian(p) + " × " + fmt(r) + "% × " + fmt(y, 2) + " साल = " + indian(si) + " (कुल " + indian(p.add(si)) + ")"
        val ciLine = ci?.let { "चक्रवृद्धि (सालाना) ब्याज = " + indian(it) + " (कुल " + indian(p.add(it)) + ")" }
        return if (compound && ciLine != null) ciLine + "\n" + siLine else siLine + (ciLine?.let { "\n" + it } ?: "")
    }

    private val areaRe = Regex("([\\d.]+)\\s*(?:फुट|फीट|feet|ft|मीटर|meter|metre|m)?\\s*\\*\\s*([\\d.]+)\\s*(फुट|फीट|feet|ft|foot|मीटर|meter|metre|m)?(?![\\p{L}\\d]).{0,30}?क्षेत्रफल", RegexOption.IGNORE_CASE)

    fun area(text: String): String? {
        val t = normalize(text)
        val m = areaRe.find(t) ?: return null
        val a = BigDecimal(m.groupValues[1]); val b = BigDecimal(m.groupValues[2])
        val v = a.multiply(b, MC)
        val metres = m.groupValues[3].let { it.startsWith("मी") || it.startsWith("met") || it == "m" }
        return if (metres) fmt(a) + " × " + fmt(b) + " मीटर का क्षेत्रफल = " + fmt(v, 2) + " वर्ग मीटर (" + fmt(v.multiply(BigDecimal("10.7639104"), MC), 1) + " वर्ग फुट)"
        else fmt(a) + " × " + fmt(b) + " फुट का क्षेत्रफल = " + fmt(v, 2) + " वर्ग फुट (" + fmt(v.multiply(BigDecimal("0.09290304"), MC), 2) + " वर्ग मीटर)"
    }

    // ---------------- one entry point ----------------
    /** The app's own exact answer, or null when the text is not a calculation it knows. */
    fun answer(text: String, today: LocalDate = LocalDate.now()): String? {
        if (text.length > 400) return null
        try { material(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { interest(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { area(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { dateMath(text, today)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { convert(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { percent(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        try { listStats(text)?.let { return "🧮 $it" } } catch (e: Exception) { }
        if (isExpression(text)) {
            return try {
                val e = exprPart(text)
                val v = eval(e)
                "🧮 " + e.replace(Regex("\\s+"), " ").trim() + " = " + fmt(v, 6) + (if (v.abs() >= BigDecimal(100000)) " (" + indian(v) + ")" else "")
            } catch (x: Exception) { "🧮 हिसाब नहीं हो सका: " + (x.message ?: x.javaClass.simpleName) }
        }
        return null
    }

    /** For the AI tool and the answer check: a plain expression's value as text, or an error line. */
    fun tool(expr: String): String = try {
        answer(expr)?.removePrefix("🧮 ") ?: (fmt(eval(expr), 8))
    } catch (e: Exception) { "हिसाब नहीं हुआ: " + (e.message ?: e.javaClass.simpleName) }

    /** Wrong sums written in an AI answer ("12 × 15 = 170"): each becomes a correction line. */
    fun checkText(answer: String): List<String> {
        val bad = ArrayList<String>()
        val t = normalize(answer)
        Regex("(?<![\\d.])(\\d+(?:\\.\\d+)?)\\s*([-+*/])\\s*(\\d+(?:\\.\\d+)?)\\s*=\\s*(-?\\d+(?:\\.\\d+)?)(?![\\d.])").findAll(t).forEach { m ->
            try {
                val right = eval(m.groupValues[1] + m.groupValues[2] + m.groupValues[3])
                val said = BigDecimal(m.groupValues[4])
                val tol = right.abs().multiply(BigDecimal("0.005")).max(BigDecimal("0.01"))
                if (right.subtract(said).abs() > tol) bad.add("${m.groupValues[1]} ${m.groupValues[2]} ${m.groupValues[3]} = ${fmt(said)} नहीं, ${fmt(right, 4)} है")
            } catch (e: Exception) { }
        }
        return bad.distinct().take(6)
    }
}
