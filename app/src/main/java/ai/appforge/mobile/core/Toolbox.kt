package ai.appforge.mobile.core

import java.time.LocalDateTime

/** 2.45.0: one tool box for every question. The AI may answer with one line "TOOL: name | what", the app runs that tool on the phone
 *  and asks once more with the result. The app also answers plain time / date questions itself. Pure Kotlin parts; the phone side is in Assist.kt. */
object Toolbox {
    val NAMES = linkedMapOf(
        "clock" to "अभी का समय, तारीख़ और दिन (फ़ोन की घड़ी, भारत समय)",
        "phone" to "फ़ोन का हाल: बैटरी, चार्जिंग, नेट (Wi-Fi/मोबाइल), ख़ाली जगह, ऐप और Android वर्ज़न",
        "list" to "ऐप की सहेजी सूचियाँ (पहले दिए सुधार/क़दम) और उनके नंबर",
        "memory" to "ऐप की याद (पहले के सवाल-जवाब) में खोज",
        "file" to "आख़िरी जुड़ी फ़ाइल में खोज (नाम, साइज़, तारीख़ और सवाल से जुड़े हिस्से)",
        "workflow" to "GitHub वर्कफ़्लो चलाने का प्रस्ताव (चलेगा मालिक की 'हाँ' पर ही)")

    val GUIDE = "अगर जवाब के लिए ऐसी पक्की जानकारी चाहिए जो आपके पास नहीं (अभी का समय, फ़ोन का हाल, मालिक की पहले की सूची, जुड़ी फ़ाइल, ऐप की याद), " +
        "तो पूरे जवाब की जगह सिर्फ़ एक पंक्ति लिखें: TOOL: नाम | क्या चाहिए — ऐप वह टूल चलाकर नतीजा भेजेगा। नाम: " +
        NAMES.keys.joinToString(", ") + "। ज़रूरत न हो तो सीधा जवाब दें।"

    private val REQ = Regex("^\\s*(?:\\*\\*)?TOOL\\s*:\\s*([a-zA-Z_]+)\\s*(?:\\|\\s*(.*?))?\\s*(?:\\*\\*)?\\s*$", RegexOption.MULTILINE)

    /** Tool requests in an AI answer (at most 3, only known names). */
    fun requests(answer: String): List<Pair<String, String>> =
        REQ.findAll(answer).map { it.groupValues[1].lowercase() to it.groupValues[2].trim() }.filter { it.first in NAMES }.distinct().take(3).toList()

    /** true when the answer is only tool requests (nothing else worth showing). */
    fun onlyRequests(answer: String): Boolean = requests(answer).isNotEmpty() && REQ.replace(answer, "").isBlank()

    private val DAYS = listOf("सोमवार", "मंगलवार", "बुधवार", "गुरुवार", "शुक्रवार", "शनिवार", "रविवार")
    private val MONTHS = listOf("जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर")

    fun clock(now: LocalDateTime): String {
        val h = now.hour; val h12 = if (h % 12 == 0) 12 else h % 12
        val part = when (h) { in 4..11 -> "सुबह"; in 12..15 -> "दोपहर"; in 16..19 -> "शाम"; else -> "रात" }
        return "🕐 अभी " + part + " के " + h12 + ":" + now.minute.toString().padStart(2, '0') + " बजे हैं (" + h.toString().padStart(2, '0') + ":" +
            now.minute.toString().padStart(2, '0') + ", फ़ोन की घड़ी)।\n📅 आज " + DAYS[now.dayOfWeek.value - 1] + ", " + now.dayOfMonth + " " +
            MONTHS[now.monthValue - 1] + " " + now.year + " है।"
    }

    private val TIME_Q = Regex("(?:कितने\\s*बजे|क्या\\s*(?:टाइम|समय)\\s*(?:हुआ|है|हो)|(?:टाइम|समय)\\s*(?:क्या|कितना)\\s*(?:हुआ|है|हो)|kitne\\s*baje|time\\s*kya|kya\\s*time|samay\\s*kya|what\\s*time|current\\s*time|आज\\s*(?:कौन\\s*सा|कौनसा|क्या)\\s*(?:दिन|वार)|आज\\s*(?:की|क्या)\\s*(?:तारीख|तारीख़|डेट)|आज\\s*(?:कितनी|कौन\\s*सी)\\s*(?:तारीख|तारीख़)|aaj\\s*(?:kya|kaun\\s*sa|konsa)\\s*(?:din|date|tarikh)|today'?s?\\s*date|what\\s*day\\s*is)", RegexOption.IGNORE_CASE)

    /** A plain "what time / what day / today's date" question → the phone clock answers; null otherwise (date maths stays with Calc). */
    fun clockAnswer(text: String, now: LocalDateTime): String? {
        if (text.length > 120 || !TIME_Q.containsMatchIn(text)) return null
        if (Regex("[0-9०-९]+\\s*(?:दिन|हफ्ते|हफ़्ते|महीने|साल|days?|weeks?|months?)\\s*(?:बाद|पहले|later|ago)", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
        return clock(now)
    }

    private val PHONE_Q = Regex("(?:बैटरी|battery|चार्जिंग|charging|(?:नेट|इंटरनेट|net|internet|wifi|वाईफाई|वाई-फाई)\\s*(?:चल|है|कौन|kaun|chal|on|connected)|ख़ाली\\s*जगह|खाली\\s*जगह|स्टोरेज|storage)", RegexOption.IGNORE_CASE)
    fun phoneQuestion(text: String): Boolean = text.length <= 140 && PHONE_Q.containsMatchIn(text) && !Regex("कैसे|क्यों|kaise|kyon|how|why", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** Facts gathered on the phone, written for the owner. */
    fun phoneText(f: Map<String, String>): String = "📱 फ़ोन का हाल (अभी):\n" + listOf(
        "बैटरी" to f["battery"], "चार्जिंग" to f["charging"], "नेट" to f["net"], "ख़ाली जगह" to f["free"],
        "4G AI" to f["app"], "Android" to f["android"], "समय-क्षेत्र" to f["zone"]).filter { !it.second.isNullOrBlank() }
        .joinToString("\n") { "• " + it.first + ": " + it.second }

    /** The question the AI is told for a workflow request: it is never started from here. */
    fun workflowText(name: String): String = "[कुछ चला नहीं — यह टूल सिर्फ़ जानकारी देता है] वर्कफ़्लो अपने-आप नहीं चलता। मालिक लिखें: \"" + (name.ifBlank { "<नाम>" }) +
        " वर्कफ़्लो चलाओ\" — ऐप नाम मिलाकर पूछेगा, और 'हाँ' पर ही चलेगा।"

    /** Parts of a long file that fit the question best (from LongRead's pieces), each with its piece number. */
    fun fileSearch(name: String, text: String, question: String, meta: String = ""): String {
        if (text.isBlank()) return "अभी कोई फ़ाइल जुड़ी नहीं है (📎 से फ़ाइल जोड़ें)।"
        val pieces = LongRead.chunk(text, 2500)
        val pick = (if (question.isBlank()) listOf(0) else LongRead.relevant(pieces, question, 3)).ifEmpty { listOf(0) }.distinct().sorted()
        return "फ़ाइल: " + name + " (" + text.length + " अक्षर, " + pieces.size + " हिस्से)" + (if (meta.isNotBlank()) "\n" + meta else "") + "\n\n" +
            pick.joinToString("\n\n") { "[हिस्सा " + (it + 1) + "/" + pieces.size + "]\n" + pieces[it] }
    }
}
