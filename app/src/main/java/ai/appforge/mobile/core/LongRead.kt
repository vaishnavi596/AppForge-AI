package ai.appforge.mobile.core

/** 2.41.0: long text (a forwarded message, a log, a document) is read in pieces: each piece gets a short note (what it says, numbers, names,
 *  questions), then the question is asked once with all notes plus the most relevant pieces word for word. Nothing is cut silently. */
object LongRead {
    const val LONG = 6000
    const val PIECE = 12000   // 2.63.0: bigger pieces, fewer AI calls (was 4500)

    /** Pieces on paragraph / line boundaries, each at most [size] chars. */
    fun chunk(text: String, size: Int = PIECE): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        fun flush() { if (sb.isNotBlank()) out.add(sb.toString().trim()); sb.setLength(0) }
        for (para in text.split(Regex("\\n\\s*\\n"))) {
            if (sb.length + para.length + 2 > size) flush()
            if (para.length > size) {
                for (line in para.lines()) {
                    if (sb.length + line.length + 1 > size) flush()
                    if (line.length > size) line.chunked(size).forEach { out.add(it) } else sb.append(line).append('\n')
                }
            } else sb.append(para).append("\n\n")
        }
        flush()
        return out
    }

    /** The question part: the owner's own words around the long text (short lines before/after), or a default. */
    fun ask(text: String): String {
        val lines = text.lines()
        val head = lines.take(3).filter { it.length in 4..300 && Regex("[?]|क्या|कैसे|बताओ|समझाओ|सार|जाँचो|देखो").containsMatchIn(it) }
        val tail = lines.takeLast(3).filter { it.length in 4..300 && Regex("[?]|क्या|कैसे|बताओ|समझाओ|सार|जाँचो|देखो").containsMatchIn(it) }
        val q = (head + tail).distinct().joinToString(" ")
        return q.ifBlank { "इस पूरे पाठ का सार बताइए: मुख्य बातें, ज़रूरी आँकड़े और नाम, और मुझे क्या करना है" }
    }

    private fun tokens(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length >= 2 }.toSet()

    /** Pieces that share the rarest words with the question (to be sent word for word). Words found in every piece count for nothing. */
    fun relevant(pieces: List<String>, question: String, n: Int = 2): List<Int> {
        val w = tokens(question).filter { it.length >= 3 || it.all { c -> c.isDigit() } }
        if (w.isEmpty() || pieces.isEmpty()) return emptyList()
        val sets = pieces.map { tokens(it) }
        val idf = w.associateWith { k -> val df = sets.count { k in it }; if (df == 0) 0.0 else Math.log((pieces.size + 1.0) / df) }
        return pieces.indices.map { i -> i to w.sumOf { k -> if (k in sets[i]) idf[k]!! else 0.0 } }.filter { it.second > 0.01 }.sortedByDescending { it.second }.take(n).map { it.first }.sorted()
    }

    /** Reads all pieces with the fast model and returns the evidence text for the packet. say = status line. */
    private val KEYLINE = Regex("BK1 |⚠|❌|✖|⛔|error|Error|ERROR|fail|FAIL|Exception|429|502|503|timeout|TIMEOUT|रुका|रुकी|ग़लत|गलत|फेल|पुराना|stale|STALE|बंद है|नहीं चला|नहीं लगा|WAIT|PENDING|STUCK|ROLLBACK")
    private val HEADLINE = Regex("^(==.*==|#+ .+|[A-Z]{1,3}[|:] ?.*|[^\\s:]{1,30}: .{0,120})$")

    /** 2.63.0: a pasted BOT KING / Doctor report is not read piece by piece by the AI: the app keeps its opening, every section line
     *  and every line with a warning, an error or a code, in their own order, and the AI gets that once. */
    fun reportDigest(text: String, maxChars: Int = 14000): String {
        val lines = text.lines()
        val keep = LinkedHashSet<Int>()
        lines.indices.take(40).forEach { keep.add(it) }
        lines.forEachIndexed { i, l -> val t = l.trim(); if (t.isNotEmpty() && (KEYLINE.containsMatchIn(t) || HEADLINE.matches(t))) keep.add(i) }
        val sb = StringBuilder("चिपकाई रिपोर्ट (" + text.length + " अक्षर, " + lines.size + " लाइनें) — ऐप ने शुरुआत, हर हिस्से की लाइन और हर चेतावनी/त्रुटि वाली लाइन ख़ुद चुनी (" + keep.size + " लाइनें):\n")
        var last = -1
        for (i in keep.sorted()) {
            if (sb.length > maxChars) { sb.append("…(बाक़ी चुनी लाइनें जगह की कमी से छोड़ीं)\n"); break }
            if (last >= 0 && i > last + 1) sb.append("…\n")
            sb.append(lines[i].take(300)).append('\n'); last = i
        }
        return sb.toString()
    }

    fun read(nvKey: String, text: String, question: String, say: (String) -> Unit): String {
        val pieces = chunk(text).take(12)
        val notes = arrayOfNulls<String>(pieces.size)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)   // 2.63.0: three pieces at a time, none waits more than 40 s
        say("लंबा पाठ: " + pieces.size + " टुकड़े, 3 एक साथ पढ़ रहा")
        val jobs = pieces.mapIndexed { i, p -> pool.submit<String> {
            val r = AiClient.nvidiaDirect(nvKey, listOf(ChatTurn("user", "यह एक लंबे पाठ का टुकड़ा " + (i + 1) + "/" + pieces.size + " है। 5-8 छोटी पंक्तियों में लिखें: क्या कहा गया, सारे आँकड़े/तारीख़/नाम जस के तस, और कोई माँग या सवाल। अपनी राय नहीं।\n\n" + p)), true)
            "टुकड़ा " + (i + 1) + ": " + (if (r.error == null) r.text.trim() else p.take(600) + " …")
        } }
        jobs.forEachIndexed { i, j -> notes[i] = try { j.get(40, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { "टुकड़ा " + (i + 1) + " (40 सेकंड में नहीं पढ़ा, शुरुआत जस की तस): " + pieces[i].take(600) + " …" } }
        pool.shutdownNow()
        val keep = relevant(pieces, question)
        val sb = StringBuilder("लंबा पाठ (" + text.length + " अक्षर, " + pieces.size + " टुकड़े) — हर टुकड़े का सार:\n")
        notes.forEach { sb.append(it ?: "").append("\n") }
        keep.forEach { sb.append("\nटुकड़ा ").append(it + 1).append(" (जस का तस):\n").append(pieces[it]) }
        return sb.toString()
    }
}
