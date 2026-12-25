package ai.appforge.mobile.core

/** 2.46.0: the phone's own small AI (2.72.0: suggested Ternary Bonsai 4B, 0.9 GB .gguf; the older .task models still load). Pure Kotlin parts: what it is asked, how its answer is read,
 *  and the fixed check. The phone side (engine, model file, settings) is in PhoneAiApp.kt. */
object PhoneAi {
    val TOOLS = listOf("clock", "phone", "list", "memory", "file", "github", "none")

    /** 2.46.2: the one-button download (Qwen2.5 1.5B, Apache-2.0, not gated). Size from the model's own listing. */
    /** 2.72.0: Ternary Bonsai 4B (PrismML, Apache-2.0), best of four in the 24 Dec trial. The PTQ1_0 packing of the same weights, run by
     *  PrismML's llama.cpp: on an ARM computer it read questions 4x and wrote 2.6x faster than the Q2_0 file on upstream llama.cpp. */
    const val DL_FILE = "Ternary-Bonsai-2-4B-PTQ1_0.gguf"
    const val DL_URL = "https://huggingface.co/prism-ml/Ternary-Bonsai-2-4B-gguf/resolve/main/" + DL_FILE
    const val DL_SIZE = 949000000L   // about 0.9 GB; the download takes the server's own size

    /** 2.72.0: the phone AI stays on only if it is right and quick enough on the 10 fixed questions. */
    fun gate(ok: Int, answered: Int, avgSec: Double): Boolean = ok >= 7 && answered >= 8 && avgSec <= 20.0

    // "bytes 0-99/1597913616" or "bytes (star)/1597913616" -> 1597913616; anything else -> -1
    fun rangeTotal(h: String?): Long = h?.substringAfterLast('/', "")?.trim()?.toLongOrNull() ?: -1L

    /** Big enough, and not an error page (HTML / JSON) saved by mistake. */
    fun looksLikeModel(size: Long, head: ByteArray): Boolean =
        size > 300L * 1_048_576L && (head.isEmpty() || (head[0] != '<'.code.toByte() && head[0] != '{'.code.toByte()))

    fun progressLine(got: Long, total: Long, mbPerSec: Double): String {
        val pct = if (total > 0) (got * 100 / total).toInt() else 0
        val left = if (mbPerSec > 0.05 && total > got) ((total - got) / 1_048_576.0 / mbPerSec).toLong() else -1L
        val eta = if (left < 0) "" else if (left >= 60) " • लगभग " + (left / 60) + " मिनट बाक़ी" else " • लगभग $left सेकंड बाक़ी"
        return "⬇ डाउनलोड: " + (got / 1_048_576L) + " / " + (total / 1_048_576L) + " MB ($pct%) • " + String.format(java.util.Locale.US, "%.1f", mbPerSec) + " MB/s" + eta
    }

    /** The short question that makes the small model pick one source/tool. */
    fun routePrompt(question: String): String =
        "You choose ONE tool for a question asked in a Hindi phone app. Tools:\n" +
        "clock = current time, date or weekday\n" +
        "phone = this phone's battery, charging, internet, storage, Android\n" +
        "list = a numbered list given earlier (\"5 नंबर\", \"तीसरा सुधार\", \"point 2\")\n" +
        "memory = something said, decided or learned earlier (\"याद\", \"पहले बताया था\")\n" +
        "file = the file, PDF or photo the user attached\n" +
        "github = code, GitHub, CI, build, error, workflow, BOT KING or TV app code\n" +
        "none = anything else (general knowledge, advice, chat)\n" +
        "Examples:\nअभी कितने बजे हैं → clock\nबैटरी कितनी है → phone\n2 नंबर वाला क़दम फिर से बताओ → list\n" +
        "build क्यों फेल हुआ → github\nचाय कैसे बनती है → none\n" +
        "Reply with only the tool name.\nQuestion: " + question.take(400).replace("\n", " ")

    /** The tool named in the model's reply; "none" when it named none. */
    fun parseRoute(out: String): String {
        val t = clean(out).lowercase()
        return TOOLS.map { it to Regex("\\b" + it + "\\b").find(t)?.range?.first }.filter { it.second != null }.minByOrNull { it.second!! }?.first ?: "none"
    }

    /** The short offline answer prompt (used only when no online AI answered). */
    fun answerPrompt(question: String): String =
        "नीचे के सवाल का छोटा, सीधा जवाब सरल हिंदी में दीजिए, 6 पंक्तियों से कम। जो पक्का न पता हो उसे साफ़ 'पक्का नहीं' कहिए।\nसवाल: " + question.take(600)

    /** The engine gets raw text, so the model's own chat format is added here (chosen by the model file's name). */
    fun wrap(prompt: String, modelName: String): String {
        val n = modelName.lowercase()
        return when {
            n.contains("gemma") -> "<start_of_turn>user\n" + prompt + "<end_of_turn>\n<start_of_turn>model\n"
            n.contains("qwen") -> "<|im_start|>system\nYou are a helpful assistant.<|im_end|>\n<|im_start|>user\n" + prompt + "<|im_end|>\n<|im_start|>assistant\n"
            else -> prompt
        }
    }

    /** Some engine builds print the reply as a message object; keep only the words. */
    fun clean(out: String): String {
        val m = Regex("text=(.*?)\\)\\]?\\)?$", RegexOption.DOT_MATCHES_ALL).find(out.trim())
        return unbyte((if (out.trimStart().startsWith("Message(") && m != null) m.groupValues[1] else out).trim())
    }

    private val BYTE_OF: Map<Char, Int> by lazy {   // GPT-2 / Qwen byte-level BPE: the text of a token is bytes written as visible characters ("Ġ" = space)
        val keep = (33..126) + (161..172) + (174..255)
        val m = HashMap<Char, Int>()
        var n = 0
        for (b in 0..255) { if (b in keep) m[b.toChar()] = b else { m[(256 + n).toChar()] = b; n++ } }
        m
    }

    /** 2.59.0: 2.58 showed "Ġà¤¨à¤®..." - the engine returned the raw byte-characters. Turn them back into bytes and read as UTF-8. */
    fun unbyte(t: String): String {
        if (!(t.contains('Ġ') || t.contains("à¤") || t.contains("à¥"))) return t
        val bytes = java.io.ByteArrayOutputStream()
        for (c in t) { val b = BYTE_OF[c]; if (b != null) bytes.write(b) else bytes.write(c.toString().toByteArray(Charsets.UTF_8)) }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /** 2.59.0: a reply that is broken characters or one letter repeated is shown to nobody. */
    fun usable(t: String): Boolean {
        val s = t.trim()
        if (s.length < 8) return false
        if (s.count { it == '\uFFFD' } > s.length / 30) return false
        if (Regex("(.)\\1{5,}").containsMatchIn(s)) return false
        val letters = s.count { it.isLetter() || it in '\u0900'..'\u097F' }
        return letters * 2 >= s.length
    }

    /** Fixed check for Settings → health: question and the tool it should pick. */
    val CHECKS = listOf(
        "अभी कितने बजे हैं?" to "clock",
        "आज कौन सा दिन है" to "clock",
        "बैटरी कितनी बची है" to "phone",
        "फ़ोन में नेट चल रहा है क्या" to "phone",
        "5 नंबर वाला सुधार कहाँ गया" to "list",
        "पहले जो मैंने बताया था वो याद है?" to "memory",
        "इस PDF में कुल रकम कितनी लिखी है" to "file",
        "GitHub पर आख़िरी build क्यों फेल हुआ" to "github",
        "BOT KING के कोड में stop loss कहाँ है" to "github",
        "आम खाने के क्या फ़ायदे हैं" to "none")

    /** Hindi name of a tool for the steps line. */
    fun hindi(tool: String): String = when (tool) {
        "clock" -> "घड़ी"; "phone" -> "फ़ोन का हाल"; "list" -> "पिछली सूची"; "memory" -> "याद"
        "file" -> "जुड़ी फ़ाइल"; "github" -> "GitHub/कोड"; else -> "कोई टूल नहीं"
    }
}
