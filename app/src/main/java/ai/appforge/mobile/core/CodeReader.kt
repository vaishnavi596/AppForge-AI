package ai.appforge.mobile.core

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.3.0 - READ THE REAL BOT KING CODE. For a BOT KING question the app fetches the source files that matter from GitHub
 * (public repo, read-only; the auto-made code map on branch codemap helps choose files), cuts out the parts around the question's words (with file:line) and hands that code to the AI.
 * Nothing is written anywhere; no server action.
 */
object CodeReader {
    private const val REPO = BotKing.REPO
    private const val BRANCH = BotKing.BRANCH
    private val DIRS = listOf("backend", "src")
    private const val MAX_FILES = 3
    private const val PER_FILE = 9000
    private const val TOTAL = 24000

    /** What happened on the last read, shown to the owner above the answer. */
    @Volatile var status: String = ""

    @Volatile private var listing: Map<String, Int> = emptyMap()   // path -> size
    @Volatile private var lastCode = 0
    @Volatile private var listedAt = 0L
    private val cache = HashMap<String, Pair<Long, String>>()

    /** question words (Hindi or English) -> source files and code words to look for. */
    private val TOPICS = listOf(
        Triple(Regex("कैंडल|सर्वे|sweep|candle", RegexOption.IGNORE_CASE), listOf("clone_signal_runner.py"), listOf("sweep", "box_fetch_loop", "tier_a", "candle")),
        Triple(Regex("सिम्युलेटर|सिम |simulat|sim_", RegexOption.IGNORE_CASE), listOf("sim_bot.py", "clone_signal_runner.py"), listOf("sim_", "spread", "run_day", "world")),
        Triple(Regex("टोकन|renew|नवीनीकरण", RegexOption.IGNORE_CASE), listOf("dhan_renewal_scheduler.py", "dhan_web_token_renew.py"), listOf("renew", "token", "expiry")),
        Triple(Regex("ऑटो-?बोट|auto.?bot|सौदा|ट्रेड|स्टॉप|टारगेट|एवरेज|trade", RegexOption.IGNORE_CASE), listOf("auto_bot.py"), listOf("stop", "target", "average", "entry", "trend_gate", "flow")),
        Triple(Regex("पैसा|flow|फ्यूचर्स|बिल्ड", RegexOption.IGNORE_CASE), listOf("market_flow.py", "auto_bot.py"), listOf("flow", "buildup", "recorder")),
        Triple(Regex("सलाहकार|advisor|प्लान|संभावना", RegexOption.IGNORE_CASE), listOf("trade_advisor.py"), listOf("option_entry", "assess", "plan")),
        Triple(Regex("रिपोर्ट|report", RegexOption.IGNORE_CASE), listOf("server_report.py"), listOf("lines.append")),
        Triple(Regex("गेटवे|मेमोरी|pin|पिन|लॉगिन|gateway", RegexOption.IGNORE_CASE), listOf("clone_v2_gateway.py", "pin_login.py"), listOf("pin", "rss", "memory")),
        Triple(Regex("पेपर|paper|ऑर्डर|order", RegexOption.IGNORE_CASE), listOf("paper_engine.py", "clone_v2_gateway.py"), listOf("paper", "order", "close")),
        Triple(Regex("बॉक्स|box|फ़िल्टर|filter|वर्ग", RegexOption.IGNORE_CASE), listOf("box_table.py", "auto_bot.py"), listOf("box", "filter")),
    )

    @Volatile var token: String = ""

    private fun http(url: String, accept: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "GET"
            c.connectTimeout = 15000
            c.readTimeout = 40000
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "AppForgeAI/2.3")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })   // 2.13.1: without the token GitHub answers 403 (60 calls/hour per shared phone network)
            val code = c.responseCode
            code to ((if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            -1 to e.javaClass.simpleName
        } finally {
            c.disconnect()
        }
    }

    private fun refreshListing() {
        if (listing.isNotEmpty() && System.currentTimeMillis() - listedAt < 6 * 3600_000L) return
        val out = HashMap<String, Int>()
        for (d in DIRS) {
            val (code, text) = http("https://api.github.com/repos/$REPO/contents/$d?ref=$BRANCH", "application/vnd.github+json")
            lastCode = code
            if (code != 200) continue
            try {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name")
                    if (o.optString("type") == "file" && name.endsWith(".py")) out[o.optString("path")] = o.optInt("size")
                }
            } catch (e: Exception) {
            }
        }
        if (out.isNotEmpty()) { listing = out; listedAt = System.currentTimeMillis() }
    }

    @Volatile private var mapSections: Map<String, String> = emptyMap()   // "backend/x.py" -> its map text
    @Volatile private var mapAt = 0L

    /** The auto-generated map (branch codemap): every module, function, what it says it does, who calls it. */
    private fun loadMap() {
        if (mapSections.isNotEmpty() && System.currentTimeMillis() - mapAt < 3600_000L) return
        val (code, text) = http("https://api.github.com/repos/$REPO/contents/CODE_MAP.md?ref=codemap", "application/vnd.github.raw")
        if (code !in 200..299 || text.isBlank()) return
        val out = LinkedHashMap<String, String>()
        for (part in text.split("\n## ").drop(1)) {
            val head = part.substringBefore(" (")
            if (head.contains(".py")) out[head.trim()] = "## " + part
        }
        if (out.isNotEmpty()) { mapSections = out; mapAt = System.currentTimeMillis() }
    }

    /** Best modules by how many of the words their map text holds (function names and what they say). */
    private fun fromMap(words: List<String>, have: Set<String>): List<String> {
        if (mapSections.isEmpty() || words.isEmpty()) return emptyList()
        val scored = mapSections.entries.map { e ->
            val t = e.value.lowercase()
            var sc = 0
            for (w in words) { val k = w.lowercase(); if (k.length >= 4) sc += minOf(6, t.windowed(k.length).count { it == k }) }
            e.key to sc
        }.filter { it.second >= 3 && it.first.substringAfterLast('/') !in have && !it.first.contains("/test") }
        return scored.sortedByDescending { it.second }.take(2).map { it.first.substringAfterLast('/') }
    }

    private fun source(path: String): String? {
        val hit = cache[path]
        if (hit != null && System.currentTimeMillis() - hit.first < 3600_000L) return hit.second
        val (code, text) = http("https://api.github.com/repos/$REPO/contents/$path?ref=$BRANCH", "application/vnd.github.raw")
        if (code !in 200..299 || text.isBlank()) return null
        cache[path] = System.currentTimeMillis() to text
        return text
    }

    /** The files and the words to look for, from the question (and the watched report lines). */
    fun plan(question: String): Pair<List<String>, List<String>> {
        val files = LinkedHashSet<String>()
        val words = LinkedHashSet<String>()
        for ((rx, fs, ws) in TOPICS) if (rx.containsMatchIn(question)) { files.addAll(fs); words.addAll(ws) }
        // a file or function name written in the question itself
        Regex("[A-Za-z_][A-Za-z0-9_]{3,}").findAll(question).forEach { m ->
            val w = m.value
            if (w.contains('_') || w.length > 6) words.add(w.lowercase())
            listing.keys.firstOrNull { it.substringAfterLast('/').removeSuffix(".py").equals(w, true) }?.let { files.add(it.substringAfterLast('/')) }
        }
        return files.toList().take(MAX_FILES) to words.toList().take(14)
    }

    /** def/class lines (a map of the file) + windows around the lines that hit the words. */
    private fun excerpt(path: String, src: String, words: List<String>, budget: Int): String {
        val lines = src.lines()
        val sb = StringBuilder()
        sb.append("── ").append(path).append(" (").append(lines.size).append(" लाइन) ──\n")
        val defs = lines.withIndex().filter { it.value.startsWith("def ") || it.value.startsWith("class ") || it.value.startsWith("    def ") }
        sb.append("फ़ंक्शन-नक्शा: ").append(defs.joinToString(" ") { it.value.trim().removePrefix("def ").substringBefore("(") + ":" + (it.index + 1) }.take(1800)).append("\n")
        val score = IntArray(lines.size)
        val lw = words.map { it.lowercase() }
        for ((i, l) in lines.withIndex()) { val t = l.lowercase(); for (w in lw) if (t.contains(w)) score[i]++ }
        val picked = BooleanArray(lines.size)
        var used = 0
        val order = lines.indices.filter { score[it] > 0 }.sortedByDescending { score[it] }
        for (i in order) {
            if (used >= budget) break
            if (picked[i]) continue
            val lo = maxOf(0, i - 8); val hi = minOf(lines.size - 1, i + 28)
            for (j in lo..hi) if (!picked[j]) { picked[j] = true; used += lines[j].length + 1 }
        }
        var prev = -2
        for (j in lines.indices) {
            if (!picked[j]) continue
            if (j != prev + 1) sb.append("…\n")
            sb.append(j + 1).append(": ").append(lines[j].take(200)).append("\n")
            prev = j
        }
        return sb.toString()
    }

    /** The real file names (so the AI can not invent any). */
    private fun fileNames(): String {
        if (listing.isEmpty()) return ""
        val byDir = listing.keys.sorted().groupBy { it.substringBefore('/') }
        return "BOT KING की असली फ़ाइलें (सिर्फ़ यही हैं; इनके बाहर के नाम, जैसे gateway/, simulator/, toli/, .yaml, .sh, मत लिखना): " +
            byDir.entries.joinToString(" | ") { it.key + ": " + it.value.joinToString(" ") { f -> f.substringAfter('/') } }
    }

    /** Text for the AI, or "" when nothing matched or GitHub could not be reached. */
    fun read(question: String): String {
        status = ""
        refreshListing()
        loadMap()
        if (listing.isEmpty()) { status = "⚠ कोड नहीं पढ़ पाया: GitHub की फ़ाइल-सूची नहीं मिली (HTTP $lastCode) — जवाब बिना कोड के है, भरोसा कम"; return "" }
        val (base, words) = plan(question)
        var files = (base + fromMap(words, base.toSet())).take(MAX_FILES + 1)
        // 2.23.0: questions about filters / improvements / loss-profit / entries are decided in auto_bot.py - it is always read first for them
        if (Regex("फ़िल्टर|फिल्टर|सुधार|लॉस|प्रॉफिट|नुकसान|मुनाफ़ा|ट्रेड|एंट्री|स्टॉप|टारगेट|filter|loss|profit|entry|stop", RegexOption.IGNORE_CASE).containsMatchIn(question) && "auto_bot.py" !in files)
            files = (listOf("auto_bot.py") + files).take(MAX_FILES + 1)
        val names = fileNames()
        if (files.isEmpty()) { status = "ℹ इस सवाल के लिए कोई फ़ाइल नहीं चुनी जा सकी (सिर्फ़ फ़ाइलों के नाम दिए)"; return names }
        val sb = StringBuilder(names + "\n")
        sb.append("BOT KING का असली कोड (GitHub, शाखा $BRANCH) — यह सिर्फ़ संदर्भ है। पहले यह तय करें कि मालिक असल में क्या पूछ रहा है और सवाल का सीधा जवाब दें; कोड तभी इस्तेमाल करें जब सवाल उसी के बारे में हो, वरना इसे भूल जाएँ। कोड के बारे में हो तो, फ़ाइल:लाइन बताएँ; जो इस कोड में न दिखे उसे 'कोड में नहीं मिला' कहें, अपनी तरफ़ से फ़ाइल/फ़ंक्शन के नाम न गढ़ें।\n")
        val read = ArrayList<String>()
        for (f in files) {
            if (sb.length >= TOTAL) break
            val path = listing.keys.firstOrNull { it.substringAfterLast('/') == f } ?: continue
            val src = source(path) ?: continue
            read.add(path.substringAfterLast('/'))
            mapSections[path]?.let { sb.append("[नक्शा] ").append(it.lines().take(40).joinToString("\n").take(2500)).append("\n") }
            sb.append(excerpt(path, src, words, PER_FILE)).append("\n")
        }
        status = if (read.isEmpty()) "⚠ चुनी फ़ाइलें (${files.joinToString(", ")}) उतार नहीं पाया — जवाब में कोड नहीं है" else "📖 कोड पढ़ा: " + read.joinToString(", ")
        return if (read.isEmpty()) names else sb.toString().take(TOTAL + 4000)
    }
}
