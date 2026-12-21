package ai.appforge.mobile.core

/**
 * Layer 1 — the app's own "हल-किताब": known problems and their fixes, no internet and no AI.
 * Two kinds of rules: (a) a BOT KING server report pasted into the chat / report screen is read line by line,
 * (b) ordinary questions are matched by keywords.
 */
object Playbook {
    data class Finding(val level: String, val title: String, val fix: String)

    private fun num(re: Regex, text: String): Double? =
        re.find(text)?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()

    fun isBotKingReport(text: String): Boolean =
        text.contains("BOT KING सर्वर रिपोर्ट") || (text.contains("अपडेट:") && text.contains("सर्वर RAM"))

    /** Reads a BOT KING server report and returns what is wrong and what to do. */
    fun readReport(text: String): List<Finding> {
        val out = mutableListOf<Finding>()
        val open = text.contains("बाज़ार खुला")
        Regex("अपडेट: (\\S+)").find(text)?.groupValues?.get(1)?.let { st ->
            when {
                st.startsWith("FAILED") -> out.add(Finding("❌", "सर्वर अपडेट फेल ($st)",
                    "रिपोर्ट में 'अपडेट क्यों रुका' वाली लाइन देखें। वह न हो तो 10 मिनट रुकें, सर्वर खुद दोबारा कोशिश करता है। लगातार 3 बार फेल हो तो Claude से पूछें।"))
                st.startsWith("WAITING_FOR_CI") -> out.add(Finding("⏳", "नया कोड CI जाँच के इंतज़ार में",
                    "GitHub पर workflow पूरा होने दें (10-15 मिनट)। लाल हो तो 'error' लिखकर Claude को बताएँ।"))
                st.startsWith("BLOCKED") -> out.add(Finding("❌", "अपडेट रोका गया ($st)", "यह सुरक्षा-रोक है; Claude को यही लाइन भेजें।"))
                else -> {}
            }
        }
        if (open && text.contains("लाइव टिक फ़ीड: नहीं जुड़ा"))
            out.add(Finding("❌", "बाज़ार खुला है पर लाइव टिक फ़ीड नहीं जुड़ा",
                "उसी लाइन में 'त्रुटि' पढ़ें। 'handshake refused / 401' = Dhan चाबी या Data API सदस्यता; 'socket closed' = 1-2 मिनट में खुद जुड़ेगा। तब तक बॉट पुराने तरीके से चलता है।"))
        num(Regex("stale\\s+(\\d+) बार"), text)?.let {
            if (it >= 300) out.add(Finding("⚠", "आँकड़े पुराने (stale) $it बार — बॉट रुकता रहा",
                "'कैंडल-सर्वे' और '429 किसका' देखें। ज़्यादातर Dhan की रोक; दोपहर में बार-बार हो तो Claude को रिपोर्ट भेजें।"))
        }
        num(Regex("कैंडल-सर्वे: .*सबसे लंबा (\\d+) s"), text)?.let {
            if (it > 150) out.add(Finding("⚠", "कैंडल का एक चक्कर $it सेकंड तक गया", "डेटा धीमा; 429 की गिनती देखें। लगातार हो तो Claude को बताएँ।"))
        }
        num(Regex("खाली \\d+ MB \\((\\d+(?:\\.\\d+)?)%\\)"), text)?.let {
            if (it < 8) out.add(Finding("⚠", "सर्वर RAM बहुत कम ($it% खाली)",
                "सिम्युलेटर चल रहा हो तो यह सामान्य है, पूरा होने दें। बाज़ार में बार-बार हो तो RAM-सूची में सबसे बड़ा प्रोसेस देखें।"))
        }
        num(Regex("Dhan टोकन: .*बचे (\\d+(?:\\.\\d+)?) घंटे"), text)?.let {
            if (it < 2) out.add(Finding("⚠", "Dhan टोकन के सिर्फ़ $it घंटे बचे",
                "रात में यह सामान्य है (टोकन रोज़ नया बनता है)। सुबह 9 बजे तक नया न बने तो Dhan में लॉगिन/चाबी देखें।"))
        }
        num(Regex("429 कुल (\\d+)"), text)?.let {
            if (open && it > 40) out.add(Finding("⚠", "10 मिनट में $it बार Dhan 429 (रोक)",
                "'429 किसका' देखें: 'हमारी अपनी रोक' ज़्यादा हो तो सर्वर खुद धीमा कर रहा है, चिंता नहीं; 'असली Dhan' ज़्यादा हो तो Claude को बताएँ।"))
        }
        if (text.contains("टोली-चक्र रुका")) out.add(Finding("❌", "54→11 टोली-चक्र रुका है",
            "बॉट का चक्र 5 मिनट से नहीं चला। 'ऑटो-बोट: चालू' है या नहीं देखें; चालू हो तो Claude को रिपोर्ट भेजें।"))
        if (text.contains("PAPER_UNAVAILABLE")) out.add(Finding("⚠", "ऐप सर्वर-रिपोर्ट नहीं ला पाया (PAPER_UNAVAILABLE)",
            "सर्वर व्यस्त/रीस्टार्ट हो रहा था। 1-2 मिनट बाद फिर दबाएँ।"))
        Regex("जाँच: (\\d+) में से (\\d+) ठीक • ध्यान दें: (.*)").find(text)?.let { m ->
            out.add(Finding("ℹ", "डॉक्टर: ${m.groupValues[1]} में से ${m.groupValues[2]} ठीक", "ध्यान दें: " + m.groupValues[3].take(200) +
                " • daily(names=..) अपने-आप रात में भरता है, चिंता नहीं।"))
        }
        if (out.isEmpty()) out.add(Finding("✅", "रिपोर्ट में कोई जानी-पहचानी गड़बड़ी नहीं मिली", "सब सामान्य दिखता है। फिर भी शक हो तो 'AI से पूछें'।"))
        return out
    }

    private data class Rule(val words: List<String>, val title: String, val answer: String)

    private val rules = listOf(
        Rule(listOf("paper_unavailable"), "PAPER_UNAVAILABLE (सर्वर रिपोर्ट नहीं मिली)",
            "सर्वर उस पल व्यस्त था या अपडेट के बाद रीस्टार्ट हो रहा था। 2-3 मिनट रुककर रिपोर्ट फिर खींचें। बार-बार आए तो सर्वर RAM भरी हो सकती है (सिम्युलेटर चल रहा हो तो भारी रहता है): तब यही लाइन Claude को भेजें।"),
        Rule(listOf("exceeded", "quota"), "Gemini की मुफ़्त सीमा पूरी",
            "मुफ़्त सीमा रोज़ नई होती है। तब तक AI सेटिंग में NVIDIA चाबी सेव करें (ऐप 1.5 में): Gemini रुकने पर जवाब अपने-आप NVIDIA से आएगा।"),
        Rule(listOf("रिपोर्ट", "कहाँ"), "BOT KING रिपोर्ट कहाँ मिलेगी",
            "Options → 'ऑर्डर डैशबोर्ड' → सबसे नीचे 'सर्वर रिपोर्ट' → 'मार्केट जाँच' → 'कॉपी करें'। यहाँ AppForge में '📋 रिपोर्ट जाँच' में चिपकाएँ।"),
        Rule(listOf("सिम्युलेटर"), "सिम्युलेटर का नतीजा",
            "रोज़ बाज़ार बंद होने के बाद (16:15 के बाद) सर्वर पिछले 25 दिन चलाता है, ~1-1.5 घंटा। नतीजा रिपोर्ट में 'सिम्युलेटर (...)' लाइन में। अपडेट लगने से यह दोबारा शुरू होता है।"),
        Rule(listOf("अपडेट", "नहीं"), "सर्वर अपडेट नहीं लगा",
            "रिपोर्ट की दूसरी लाइन 'अपडेट:' देखें। WAITING_FOR_CI = GitHub जाँच चल रही; FAILED = 'अपडेट क्यों रुका' लाइन पढ़ें; UP_TO_DATE = लग चुका।"),
        Rule(listOf("ota"), "ऐप का नया कोड (OTA)",
            "ऐप पूरा बंद करके खोलें; ऊपर 'कोड…' नंबर बढ़ा दिखे तो नया कोड लग गया।"),
        Rule(listOf("चाबी"), "AI चाबी",
            "सेटिंग → चाबियाँ में Gemini चाबी (AIza...) चिपकाकर सेव करें। चाबी फ़ोन के ताले में रहती है; किसी को चैट में न भेजें।"),
        Rule(listOf("429"), "Dhan 429",
            "429 = Dhan ने थोड़ी देर रुकने को कहा। सर्वर खुद 14 सेकंड रुककर दोबारा लेता है; रिपोर्ट में 'असली Dhan' बनाम 'हमारी अपनी रोक' देखें।"),
        Rule(listOf("स्टॉप", "लॉस"), "बॉट का स्टॉप-लॉस",
            "बॉट के सौदे बाज़ार की स्थिति से चलते हैं: स्टॉप, पैसे की दिशा (futures OI), टारगेट, ट्रेल और मुनाफ़ा-लॉक; जाँच हर 1 सेकंड। हाथ से बंद करने का बटन हमेशा है।"),
        Rule(listOf("टोली"), "54 → 11 टोलियाँ",
            "चुने 8 शेयर + 3 इंडेक्स = 11 चालू। बाकी 43 शेयर 4 टोलियों में; हर ~90 सेकंड चुने नामों की तुलना एक टोली से, ज़्यादा से ज़्यादा 2 बदलाव। Watchlist में टोलियाँ दिखती हैं।"),
    )

    /** 2.61.0: long or many-line text (a pasted Doctor report, a log) is not a short question for the keyword rules. */
    fun pasted(text: String): Boolean = text.length > 240 || text.trim().lines().size > 4

    /** Keyword rules for an ordinary question; null when no rule fits. */
    fun answer(question: String): Pair<String, String>? {
        if (pasted(question)) return null   // 2.61.0: a pasted report/log is read by the AI, never answered from a keyword rule
        val q = question.lowercase()
        // 2.42.0: an English keyword must be a whole word ("ota" is not inside "hota"), and a question about a crash or an
        // error gets a rule only when the rule itself is about that trouble
        val trouble = Regex("क्रैश|crash|बंद हो|error|एरर|fail|फेल|गड़बड़|bug|बग|exception").containsMatchIn(q)
        fun has(w: String): Boolean = if (Regex("^[a-z0-9 ]+$").matches(w.lowercase())) Regex("(?<![a-z0-9])" + Regex.escape(w.lowercase()) + "(?![a-z0-9])").containsMatchIn(q) else q.contains(w.lowercase())
        return rules.firstOrNull { r -> r.words.all { has(it) } && (!trouble || Regex("क्रैश|crash|बंद हो|error|एरर|fail|फेल|गड़बड़|bug|बग|exception|रुका|नहीं लगा|नहीं चल|नहीं खुल", RegexOption.IGNORE_CASE).containsMatchIn(r.title)) }?.let { it.title to it.answer }
    }
}
