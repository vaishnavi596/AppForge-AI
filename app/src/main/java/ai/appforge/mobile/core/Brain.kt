package ai.appforge.mobile.core

/** 2.41.0: the app's own thinking order, before and after any AI:
 *  1 split the question into parts, 2 solve each part itself (calculator, rules, knowledge, memory, sure answers),
 *  3 list only the parts it could not solve, 4 pack those into one clear question (aim, what is already certain, evidence,
 *  what to answer, what to check, answer shape), 5 check the answer that comes back (every part answered, sums right).
 *  Pure Kotlin: the parts that decide are unit-tested. */
object Brain {
    data class Part(val n: Int, val text: String, val answer: String? = null, val source: String = "")
    data class Plan(val question: String, val kind: String, val parts: List<Part>) {
        val solved get() = parts.filter { it.answer != null }
        val open get() = parts.filter { it.answer == null }
        fun allSolved() = parts.isNotEmpty() && open.isEmpty()
        fun localAnswer(): String = if (parts.size == 1) parts[0].answer ?: "" else
            parts.joinToString("\n\n") { it.n.toString() + ". " + it.text + "\n" + (it.answer ?: "") }
        fun note(): String {
            if (solved.isEmpty()) return ""
            return "🧩 ऐप ने ख़ुद सुलझाया: " + solved.joinToString(", ") { "हिस्सा " + it.n + " (" + it.source + ")" } +
                (if (open.isNotEmpty()) "\n❓ ऐप नहीं सुलझा पाया, AI से पूछ रहा: " + open.joinToString(" • ") { it.n.toString() + ". " + it.text.take(70) } else "")
        }
    }

    const val CODE = "code"; const val BOTKING = "botking"; const val STUDY = "study"; const val BUILD = "build"; const val GENERAL = "general"

    fun kind(q: String): String = when {
        Regex("बॉट|बोट|\\bbot\\b|किंग|king|सौदा|ट्रेड|trade|स्कैनर|सिम्युलेटर|पेपर", RegexOption.IGNORE_CASE).containsMatchIn(q) -> BOTKING
        Regex("कोड|code|\\.kt|\\.py|फ़ंक्शन|फंक्शन|function|error|एरर|ग़लती|bug|बग|workflow|वर्कफ़्लो|ci\\b|github|गिटहब|ऐप बना|app", RegexOption.IGNORE_CASE).containsMatchIn(q) -> CODE
        Regex("मकान|घर|कमरा|दीवार|ईंट|सीमेंट|सरिया|छत|नींव|प्लास्टर|टाइल|नक्शा|नक़्शा|वास्तु|सीढ़ी|बिल्डिंग|निर्माण", RegexOption.IGNORE_CASE).containsMatchIn(q) -> BUILD
        Regex("कक्षा|गणित|विज्ञान|पढ़ाई|पाठ|सूत्र|परिभाषा|भिन्न|क्षेत्रफल|परिमाप|परिमिति|प्रकाश|बल|कोशिका|पौधे|अम्ल|क्षार", RegexOption.IGNORE_CASE).containsMatchIn(q) -> STUDY
        else -> GENERAL
    }

    /** Parts of a question: numbered lines, separate lines, or sentences that end in ? / ।  (at most 6). */
    fun split(q0: String): List<String> {
        val q = q0.trim()
        if (q.length < 25) return listOf(q)
        val numbered = Regex("(?m)^\\s*(\\d{1,2})[.)]\\s+(.+)$").findAll(q).map { it.groupValues[2].trim() }.filter { it.length >= 4 }.toList()
        if (numbered.size >= 2) return numbered.take(6)
        val lines = q.lines().map { it.trim().trimStart('-', '•', '*', ' ') }.filter { it.length >= 6 }
        if (lines.size in 2..6 && lines.all { it.length < 400 }) return lines
        val sents = Regex("[^?।!\\n]+[?।!]?").findAll(q).map { it.value.trim() }.filter { it.length >= 6 }.toList()
        val asks = sents.filter { it.endsWith("?") || Regex("क्या|कैसे|कितना|कितने|कितनी|क्यों|कब|कहाँ|कौन|बताओ|बताएँ|बताइए|समझाओ|निकालो|लिखो|बनाओ|जाँचो|देखो", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        return if (asks.size in 2..6) asks else listOf(q)
    }

    /** Each part tried by the app's own solvers, in order; the first one that answers wins. */
    fun plan(question: String, solvers: List<Pair<String, (String) -> String?>>): Plan {
        val parts = split(question).mapIndexed { i, t ->
            var got: Part = Part(i + 1, t)
            for ((name, f) in solvers) {
                val a = try { f(t) } catch (e: Exception) { null }
                if (!a.isNullOrBlank()) { got = Part(i + 1, t, a.trim(), name); break }
            }
            got
        }
        return Plan(question, kind(question), parts)
    }

    private val CHECKS = mapOf(
        CODE to listOf("फ़ाइल:लाइन के साथ बताएँ; जो फ़ाइल पढ़ी नहीं उसका नाम न गढ़ें", "बदलाव का उल्टा असर और जाँचने का तरीका बताएँ", "पढ़ा हुआ (पक्का) और अंदाज़ा अलग लिखें"),
        BOTKING to listOf("हर सुझाव के साथ: (क) रिपोर्ट की कौन-सी पंक्ति सबूत है (ख) कौन-सी फ़ाइल:लाइन बदलेगी (ग) उल्टा असर (घ) पेपर में कैसे जाँचें", "सबूत न हो तो 'डेटा चाहिए' लिखें", "नुकसान पर संकेत-सीमा ढीली करने का सुझाव न दें"),
        STUDY to listOf("कक्षा 6-8 के स्तर की सरल भाषा", "सूत्र, फिर एक हल किया उदाहरण", "परिभाषा पाठ्यपुस्तक जैसी"),
        BUILD to listOf("इकाई साफ़ लिखें (फुट/मीटर, वर्ग, घन)", "मात्रा का सूत्र दें, अंगूठे-नियम को नियम ही कहें", "सुरक्षा या मानक की बात हो तो इंजीनियर से मिलान की सलाह"),
        GENERAL to listOf("तथ्य और राय अलग रखें", "ताज़ा जानकारी (आज का भाव, ख़बर) का भरोसा न दें"))

    private val NAMES = mapOf(CODE to "कोड/ऐप", BOTKING to "BOT KING", STUDY to "पढ़ाई", BUILD to "बिल्डिंग/नाप", GENERAL to "आम")

    /** One clear question for any model (NVIDIA today, Claude later): the same text works for both. */
    fun packet(plan: Plan, evidence: List<String>, oldTalk: String, budget: Int = 26000): String {
        val sb = StringBuilder()
        sb.append("मालिक का सवाल (").append(NAMES[plan.kind]).append("):\n").append(plan.question.take(4000)).append("\n\n")
        if (plan.solved.isNotEmpty()) {
            sb.append("ऐप ने ख़ुद पक्का कर लिया है (इसे दोबारा न बदलें, बस इस्तेमाल करें):\n")
            plan.solved.forEach { sb.append("• हिस्सा ").append(it.n).append(" [").append(it.source).append("]: ").append(it.answer!!.take(900)).append("\n") }
            sb.append("\n")
        }
        if (oldTalk.isNotBlank()) sb.append("पहले की बात का सार:\n").append(oldTalk.take(4500)).append("\n\n")
        val room = budget - sb.length - 1800
        if (evidence.isNotEmpty() && room > 500) {
            sb.append("सबूत (ऐप ने अभी पढ़ा):\n")
            val each = maxOf(600, room / evidence.size)
            evidence.forEachIndexed { i, e -> val t = e.trim(); sb.append("[सबूत ").append(i + 1).append("] ").append(if (t.length > each) t.take(each) + "\n…(बाक़ी छोटा किया)" else t).append("\n\n") }
        }
        val open = plan.open
        sb.append("आपको क्या बताना है:\n")
        if (open.size <= 1 && plan.parts.size <= 1) sb.append("1. ").append(plan.question.take(600)).append("\n")
        else open.forEach { sb.append(it.n).append(". ").append(it.text.take(600)).append("\n") }
        sb.append("\nक्या जाँचना है:\n")
        (CHECKS[plan.kind] ?: emptyList()).forEach { sb.append("• ").append(it).append("\n") }
        sb.append("• मालिक को कोई कमांड बतानी हो तो सिर्फ़ ऐप की असली कमांड: ").append(COMMANDS).append("। कोई नई कमांड न गढ़ें\n")
        sb.append("• ").append(Toolbox.GUIDE).append("\n")
        sb.append("• हिसाब ख़ुद अंदाज़े से न करें: लंबा हिसाब हो तो ```js कोड-ब्लॉक दें जो console.log से नतीजा छापे; ऐप उसे फ़ोन पर चलाकर असली नतीजा जोड़ेगा\n")
        if (open.size >= 2) sb.append("\nजवाब का ढाँचा: हर हिस्से का जवाब उसी नंबर से (1., 2., …) शुरू करें; हर हिस्से के अंत में एक शब्द: पक्का / अंदाज़ा / नहीं पता। सरल हिंदी, छोटा।")
        else sb.append("\nजवाब का ढाँचा: सीधे काम की बात लिखें। हर लाइन के अंत में 'पक्का' न लिखें; सिर्फ़ जो बात अंदाज़ा हो या पता न हो, वहीं 'अंदाज़ा' या 'पता नहीं' लिखें। सरल हिंदी, छोटा।")
        sb.append(" सूत्र सादे अक्षरों में लिखें (LaTeX जैसे \\frac या \\[ \\] नहीं, फ़ोन पर नहीं दिखते)।")
        return sb.toString()
    }

    /** Older turns become one line each; the last few stay as they were. */
    fun oldTalk(turns: List<ChatTurn>, keep: Int = 8): Pair<String, List<ChatTurn>> {   // 2.50.0: 4 -> 8 recent turns in full, 16 -> 40 older ones as lines
        if (turns.size <= keep) return Pair("", turns)
        val old = turns.dropLast(keep).takeLast(40)
        val s = old.joinToString("\n") { t ->   // 2.45.0: a numbered list keeps all its items, so "5 नंबर" still means something later
            val head = (if (t.role == "user") "मालिक: " else "AI: ") + t.text.lines().firstOrNull { l -> l.isNotBlank() }.orEmpty().take(300)
            val l = Lists.extract(t.text)
            if (l == null) head else head + "\n" + l.items.take(12).mapIndexed { i, it -> "   " + (i + 1) + ". " + it.take(120) }.joinToString("\n")
        }
        return Pair(s, turns.takeLast(keep).map { ChatTurn(it.role, if (it.text.length > 2500) it.text.take(2500) + " …" else it.text) })
    }

    /** 2.50.0: what the AI's last answer proposed to do: ("APP|BK|TV", request, explicit). explicit = it named one of the app's own commands. */
    fun proposalOf(answer: String): Triple<String, String, Boolean>? {
        val m = Regex("(ऐप|बॉट|टीवी)\\s*बदलो\\s*[:：]\\s*([^`\"”\\n]{6,300})").find(answer)
        if (m != null) return Triple(when (m.groupValues[1]) { "बॉट" -> "BK"; "टीवी" -> "TV"; else -> "APP" }, m.groupValues[2].trim(), true)
        val body = answer.lines().filter { !it.trim().startsWith("भरोसा") && !it.trim().startsWith("आधार") && !it.contains("⚠") }.joinToString("\n").trim()
        val tail = body.takeLast(260)
        if (!Regex("(बनाऊँ|लगाऊँ|जोड़ दूँ|बदल दूँ|कर दूँ|करूँ|लगा दूँ|ठीक कर दूँ)\\s*[?？]\\s*[^\\n]{0,40}$").containsMatchIn(tail)) return null
        if (!Regex("बदलाव|सुधार|कोड|फ़ाइल|फिक्स|नियम|बिल्ड|ऐप|बॉट|सर्वर").containsMatchIn(body)) return null
        val kind = when { Regex("टीवी|\\bTV\\b").containsMatchIn(body) -> "TV"; Regex("बॉट|BOT KING|सर्वर|volume-king|रिपोर्ट").containsMatchIn(body) -> "BK"; else -> "APP" }
        return Triple(kind, body.takeLast(900), false)
    }

    /** 2.50.0: the AI says "I did it" (applied, started, pushed) - it cannot; only the owner's commands do things. */
    fun falseDoneClaim(text: String): Boolean = text.lines().any { l ->
        Regex("मैंने|मैं ").containsMatchIn(l) && Regex("लागू\\s*कर\\s*(दिए|दिया|दी|दीं)|शुरू\\s*कर\\s*(रहा|दिया)\\s*(हूँ|हूं|है)?|चला\\s*(रहा|दिया)\\s*(हूँ|हूं)|पुश\\s*कर\\s*(दिया|रहा)|बना\\s*दिया|बदल\\s*दिया|ठीक\\s*कर\\s*दिया|जोड़\\s*दिया|लगा\\s*दिया|कर\\s*दिए\\s*हैं|निगरानी\\s*चालू").containsMatchIn(l) }

    /** Parts of the packet the answer did not answer (no "n." line for them). */
    fun missingParts(answer: String, plan: Plan): List<Part> {
        val open = plan.open
        if (open.size < 2) return emptyList()
        return open.filter { p -> !Regex("(?m)^\\s*(\\*\\*)?(हिस्सा\\s*)?" + p.n + "\\s*[.):]").containsMatchIn(answer) }
    }

    /** 2.46.1: drop an opening "मैंने समझा: …" line and speak to the user as "आप", not "मालिक". */
    fun tidyOpening(text: String): String {
        var t = text.trimStart()
        val first = t.lineSequence().firstOrNull().orEmpty()
        if (Regex("^[*_#\\s]*(मैंने\\s+समझा|मैं\\s+समझा)").containsMatchIn(first)) {
            val rest = t.substringAfter('\n', "").trimStart()
            val after = first.replace(Regex("^[*_#\\s]*(मैंने|मैं)\\s+समझा[*_\\s]*[:：-]?[*_\\s]*"), "").trim()
            t = if (rest.isNotEmpty()) rest else after
        }
        return t.replace("मालिक को", "आपको").replace("मालिक के", "आपके").replace("मालिक की", "आपकी").replace("मालिक का", "आपका")
            .replace("मालिक ने", "आपने").replace("मालिक से", "आपसे").replace("मालिक", "आप")
    }

    /** 2.46.2: plain talk (greeting, "आप क्या कर सकते हैं", "कैसे हो", thanks): no web search for these. */
    fun chatTalk(t0: String): Boolean {
        val t = t0.trim()
        if (t.length > 120) return false
        if (capabilityAsk(t)) return true
        return Regex("^(हेलो|हैलो|हलो|हाय|नमस्ते|नमस्कार|प्रणाम|राम राम|hello|hi|hey|namaste|namaskar)[\\s!,.।?]*$|कैसे हो|कैसे हैं|कैसी हो|आप कौन|तुम कौन|kaise ho|kaun ho|धन्यवाद|शुक्रिया|थैंक|thank|^(ठीक है|ओके|ok|okay|अच्छा)[\\s!.।]*$", RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    /** 2.46.2: "आप क्या-क्या कर सकते हैं" / "what can you do": the app answers from its own true list (fast, no AI, no web). */
    fun capabilityAsk(t0: String): Boolean {
        val t = t0.trim()
        if (t.length > 90) return false
        if (Regex("bot|बॉट|बोट|किंग|king|सर्वर|टीवी|\\btv\\b|टोकन|token", RegexOption.IGNORE_CASE).containsMatchIn(t)) return false
        if (!Regex("आप|तुम|ऐप|aap|tum|you|app", RegexOption.IGNORE_CASE).containsMatchIn(t)) return false
        return Regex("(क्या|क्या-क्या|क्या क्या|कौन-कौन|कौन कौन)\\s*(से\\s*)?(काम\\s*)?(कर\\s*सक(ते|ती|ता)|करते\\s*हो|करते\\s*हैं|करता\\s*है)|(kya|kya-kya|kya kya)\\s*(kar\\s*sak|karte)|what\\s+can\\s+you\\s+do|आपकी\\s*(क्षमता|ख़ूबियाँ|खूबियां)|ऐप\\s*में\\s*क्या\\s*(है|हैं)", RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    /** The true list of what the app can do; phone = the phone AI's real state right now. */
    fun capabilityText(phone: String): String =
        "यह ऐप ये काम कर सकता है:\n" +
        "1. GitHub: CI की असली स्थिति, रेपो की फ़ाइलें और कोड पढ़ना (4G AI, BOT KING, TV)\n" +
        "2. मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia) और Gemini की Google-खोज, स्रोत के साथ\n" +
        "3. याद: पहले के सवाल-जवाब और सूचियाँ ('5 नंबर वाला' कहकर), बैकअप निजी रेपो में\n" +
        "4. फ़ोन की घड़ी, तारीख़, बैटरी, नेट और ख़ाली जगह बताना\n" +
        "5. तस्वीर, कैमरा की फ़ोटो-वीडियो, PDF और लंबी फ़ाइलें पढ़ना, उनकी जानकारी (नाम, साइज़, तारीख़) के साथ\n" +
        "6. फ़ोन का अपना AI (बिना नेट): " + phone + "\n" +
        "7. BOT KING की निगरानी\n" +
        "8. सादी बात से ऐप/बॉट/TV का कोड बदलवाना और GitHub वर्कफ़्लो चलाना, आपकी 'हाँ' पर ही\n" +
        "9. 'चारों से: <सवाल>' लिखकर चारों AI मॉडलों से एक साथ पूछना\n\n" +
        "लिखी जाने वाली कमांड: " + COMMANDS

    /** 2.46.2: a one-part answer whose lines all end in "— पक्का": drop that word (it said nothing). Lines with अंदाज़ा / नहीं पता stay. */
    fun dropSurePerLine(text: String): String {
        val re = Regex("\\s*[—–-]?\\s*\\(?पक्का\\)?[.।]?\\s*$")
        val lines = text.lines()
        if (lines.count { it.isNotBlank() && re.containsMatchIn(it) && !Regex("पक्का\\s+नहीं\\s*[.।]?\\s*$").containsMatchIn(it) } < 2) return text
        return lines.joinToString("\n") { l -> if (Regex("पक्का\\s+नहीं\\s*[.।]?\\s*$").containsMatchIn(l)) l else l.replace(re, "") }
    }

    /** 2.43.1: the app's real typed commands, given to the AI so it never makes one up. */
    const val COMMANDS = "CI देखो, workflow सूची, workflow चलाओ <नाम>, CI दोबारा चलाओ, ऐप बदलो: <बदलाव>, बॉट बदलो: <बदलाव>, टीवी बदलो: <बदलाव>, मदद पैकेज, चारों से: <सवाल>"

    /** Is this short text one of the app's own commands (any of the three ways of writing)? */
    fun isAppCommand(s0: String): Boolean {
        val s = s0.trim().trim('`', '*', '\'', '"', '“', '”', '‘', '’', ' ').replace(Regex("<[^>]*>|…|\\.\\.\\."), "x").trim()
        if (s.isEmpty()) return false
        return Cmd.wf(s) != null || Cmd.ciView(s) || Cmd.helpPack(s) || Cmd.selfEdit(s + " xyz") != null ||
            Cmd.askAllPrefix(s + " abcd abcd") > 0 || Cmd.selfFollow(s) != null || Cmd.yes(s)
    }

    /** Commands the AI told the owner to type that the app does not have. */
    fun fakeCommands(answer: String): List<String> {
        val out = LinkedHashSet<String>()
        val tell = Regex("कहें|कहिए|लिखें|लिखिए|बोलें|टाइप कर|आदेश द|कमांड|type|say", RegexOption.IGNORE_CASE)
        val quoted = Regex("`([^`\n]{2,60})`|\\*\\*([^*\n]{2,60})\\*\\*|'([^'\n]{2,60})'|\"([^\"\n]{2,60})\"|“([^”\n]{2,60})”")
        for (sent in answer.split(Regex("[।\n]|\\. "))) {
            if (!tell.containsMatchIn(sent)) continue
            for (m in quoted.findAll(sent)) {
                val q = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
                if (q.trim().split(Regex("\\s+")).size > 7 || q.contains("/") || q.contains("(")) continue
                if (!Regex("[\\p{L}]").containsMatchIn(q)) continue
                val after = sent.substring(m.range.last + 1).trimStart()
                val before = sent.substring(0, m.range.first)
                val isCmdSpot = Regex("^(?:\\*\\*)?\\s*(?:या|or|और|,)?\\s*(?:[`*'\"“][^`*'\"”]{2,60}[`*'\"”]\\s*)?(?:कहें|कहिए|लिखें|लिखिए|बोलें|टाइप)", RegexOption.IGNORE_CASE).containsMatchIn(after) ||
                    Regex("(?:आदेश|कमांड|command)\\s*(?:दें|लिखें)?\\s*[:：]?\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(before.trimEnd())
                if (isCmdSpot && !isAppCommand(q)) out.add(q.trim())
            }
        }
        return out.toList()
    }

    /** LaTeX that a phone chat cannot show, turned into plain text. */
    fun plainMath(text: String): String {
        if (!Regex("\\\\(?:frac|text|times|div|\\[|\\]|\\(|\\)|cdot|sqrt|le|ge|approx)").containsMatchIn(text) && !text.contains("$$")) return text
        var t = text
        repeat(3) { t = t.replace(Regex("\\\\frac\\s*\\{([^{}]*)\\}\\s*\\{([^{}]*)\\}"), "($1)/($2)") }
        t = t.replace(Regex("\\\\sqrt\\s*\\{([^{}]*)\\}"), "√($1)")
        t = t.replace(Regex("\\\\(?:text|mathrm|mathbf)\\s*\\{([^{}]*)\\}"), "$1")
        t = t.replace("\\times", "×").replace("\\div", "÷").replace("\\cdot", "·").replace("\\approx", "≈").replace("\\le", "≤").replace("\\ge", "≥")
        t = t.replace("\\[", "").replace("\\]", "").replace("\\(", "").replace("\\)", "").replace("$$", "")
        return t.replace(Regex("[ \\t]{2,}"), " ")
    }

    /** ```js blocks the model wrote for the app to run. */
    fun jsBlocks(answer: String): List<String> = Regex("```(?:js|javascript)\\s*\\n([\\s\\S]*?)```").findAll(answer).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() && it.length < 8000 }.take(3).toList()
}
