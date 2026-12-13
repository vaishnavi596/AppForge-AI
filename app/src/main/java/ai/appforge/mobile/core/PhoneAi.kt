package ai.appforge.mobile.core

/** 2.46.0: the phone's own small AI (suggested Qwen2.5 1.5B, ~1.6 GB .task file; Gemma 3 1B as the light one). Pure Kotlin parts: what it is asked, how its answer is read,
 *  and the fixed check. The phone side (engine, model file, settings) is in PhoneAiApp.kt. */
object PhoneAi {
    val TOOLS = listOf("clock", "phone", "list", "memory", "file", "github", "none")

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
        return (if (out.trimStart().startsWith("Message(") && m != null) m.groupValues[1] else out).trim()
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
