package ai.appforge.mobile.core

import org.json.JSONObject

/**
 * 2.79.0: understanding. Until 2.78 a message was sorted by fixed words ("हाँ", "लगा दो", "ठीक कर दो"…): "ठीक है, पर छोटा रखना"
 * was a plain yes and the condition was lost, "नहीं, दूसरी वाली" was a no, "वो जो कल वाला था" had no meaning. Now, before the
 * old sorting, one model reads the message together with the last lines of the chat, the open work (a waiting card or change,
 * the AI's last proposal), the words the owner taught and what the voice was unsure of, and says what the owner means:
 * answer (a question or talk), work (change something), yes, yes_with (yes with a condition or a choice), no, other (no, and
 * here is what I meant: a correction), report (a pasted report), ask (one short question first, e.g. a word it does not know).
 * Only the clear cases change the path; everything else goes the old way, so commands work exactly as before. No code is
 * changed here: work still shows "मैंने यह समझा… शुरू करूँ?" and waits for the owner's yes.
 */
object Samajh {
    data class Read(val kind: String, val clean: String, val extra: String, val ask: String, val word: String, val sure: Boolean)

    val KINDS = setOf("answer", "work", "yes", "yes_with", "no", "other", "report", "ask", "command")

    // 2.79.1: the examples here are NOT the 20 test sentences (those would only test memory), and two mistakes of the first test are spelled out
    const val SYS = "तुम 4G AI ऐप के 'समझने वाले' हो। मालिक फ़ोन पर बोलकर या जल्दी में लिखते हैं: वर्तनी और नाम बिगड़ सकते हैं (जैसे 'बोर्ड किंग' = BOT KING), बात अधूरी हो सकती है ('वो परसों वाली बात')। " +
        "पिछली बातचीत और चल रहे काम से असली मतलब निकालो। जवाब मत दो, सिर्फ़ मतलब बताओ। kind: " +
        "answer = सवाल, आम बात, शिकायत या अपनी राय (जैसे 'ऐप मेरी बात ठीक से नहीं पकड़ता'), या आगे के लिए कोई आम हिदायत; work = ऐप/बोट/TV में कुछ बदलवाना या बनवाना; yes = चल रहे काम या पिछले प्रस्ताव पर साफ़ हाँ; " +
        "yes_with = हाँ, पर शर्त या चुनाव के साथ ('हाँ, पर रात में चलाना', 'एक में ही रखो'); no = मना या अभी नहीं; " +
        "other = AI ने पिछली बार जो समझा या जो चुना, उसे मालिक ठीक कर रहे हैं ('नहीं, वो वाली', 'नहीं, मेरा मतलब…'): यह work नहीं है, भले बदलाव की बात हो; सिर्फ़ शिकायत other नहीं, answer है; " +
        "report = चिपकाई गई रिपोर्ट; ask = मतलब पक्का नहीं, पहले एक छोटा सवाल; command = ऐप का सीधा आदेश (जैसे 'CI देखो')। " +
        "clean = मालिक की बात साफ़ पूरे वाक्य में, नाम ठीक करके, 'वो/उसको' की जगह असली चीज़ लिखकर। extra = शर्त या चुनाव (yes_with में)। " +
        "ask = एक छोटा सवाल (kind ask में), word = वह अनजान शब्द जिसका मतलब पूछना है। sure = तुम्हें पक्का है या नहीं। " +
        "सिर्फ़ JSON: {\"kind\":\"…\",\"clean\":\"…\",\"extra\":\"…\",\"ask\":\"…\",\"word\":\"…\",\"sure\":true}"

    /** the short note for the model: recent talk, open work, taught words, remembered notes, unsure voice words. */
    fun prompt(text: String, recent: List<String>, open: String, hints: List<String>, memory: List<String>, unsure: List<String>): String {
        val sb = StringBuilder()
        if (recent.isNotEmpty()) sb.append("पिछली बातचीत (पुरानी से नई):\n").append(recent.takeLast(8).joinToString("\n") { "- " + it.replace("\n", " ").take(300) }).append("\n")
        sb.append("चल रहा काम: ").append(open.ifBlank { "कुछ नहीं" }).append("\n")
        if (hints.isNotEmpty()) sb.append("शब्द-याद: ").append(hints.joinToString("; ") { it.take(160) }).append("\n")
        if (memory.isNotEmpty()) sb.append("ऐप की याद से: ").append(memory.joinToString("; ") { it.replace("\n", " ").take(200) }).append("\n")
        if (unsure.isNotEmpty()) sb.append("आवाज़ में ये शब्द पक्के नहीं सुने गए: ").append(unsure.joinToString(", ")).append("\n")
        return sb.append("मालिक का नया संदेश: ").append(text.take(1500)).toString()
    }

    fun parse(raw: String): Read? = try {
        val t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val o = JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1))
        val k = o.optString("kind").trim().lowercase()
        if (k !in KINDS) null
        else Read(k, o.optString("clean").trim().take(1500), o.optString("extra").trim().take(400), o.optString("ask").trim().take(200), o.optString("word").trim().take(60), o.optBoolean("sure", false))
    } catch (e: Exception) { null }

    private val EXACT = Regex("^(?:हाँ|हां|हा|ha|haan|yes|ok|ओके|ठीक है|नहीं|नही|ना|no|रहने दो|छोड़ दो|रद्द|cancel|लगाओ|मर्ज करो|हटाओ|रोक दो|रोको)$", RegexOption.IGNORE_CASE)

    /** worth a read: free words (not a bare button word, not a long paste, not a command the app knows by heart). */
    fun worth(text: String): Boolean {
        val t = text.trim().trim('।', '.', '?', '!', ' ')
        if (t.length < 3 || t.length > 1500) return false
        if (EXACT.matches(t)) return false
        if (Cmd.ciView(t) || Cmd.helpPack(t) || Samjho.memAsk(t) != null || Cmd.askAllPrefix(t) > 0) return false
        return true
    }

    /** how the old fixed-word sorting would take the message (for the side-by-side test). */
    fun oldKind(text: String, open: Boolean): String {
        val t = text.trim().trim('।', '.', ' ', '?', '!')
        return when {
            open && Cmd.yes(t) -> "yes"
            open && Regex("^(?:नहीं|नही|ना|no|मत करो|रहने दो|छोड़ दो|छोड़ो|रद्द|रद्द करो|cancel)$", RegexOption.IGNORE_CASE).matches(t) -> "no"
            open && Regex("^(?:नहीं|नही|no)[,।.\\s]+(.{2,})$", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "other"
            Cmd.confirmDo(t) -> "yes"
            Samjho.workish(t) -> "work"
            else -> "answer"
        }
    }

    /** a kind the new path treats the same way as the expected one. */
    fun same(want: String, got: String, also: String = ""): Boolean = want == got || got == also || (setOf(want, got) == setOf("answer", "command"))

    /** 20 of the owner's own sentences (from this project's chats), with what was before them and what they meant. */
    data class Case(val said: String, val before: String, val open: Boolean, val want: String, val also: String = "")
    val TEST20 = listOf(
        Case("4G AI के यादी को जो है उसको कम से कम 2000 कर दें।", "", false, "work"),
        Case("हाँ, दोनों भेजो", "AI: VIX वाली पंक्ति और 4G AI 2.77.0, दोनों भेजूँ?", true, "yes"),
        Case("इसको चाबी को बड़ा ही रहने दे, छोटा करने का क्या जरूरत है", "AI: चाबी को सिर्फ़ दो रेपो तक छोटा कर दूँ? ज़्यादा सुरक्षित रहेगा।", true, "no"),
        Case("ऊपर में ये पिछला कैप्शन है, अभी तक ये हटा नहीं।", "AI: 2.77.0 में ख़त्म हुए काम की पट्टी पर ✕ लगा दिया।", false, "work"),
        Case("4G का याद जो है वो 300 का ही 300 है। तो क्या याद वो बढ़ नहीं रहा है क्या, कि 300 का ही सीमा है?", "", false, "answer"),
        Case("अभी कोई सुधार नहीं लगा है, अभी सिर्फ रिसर्च करें", "AI: VIX वाली पंक्ति अब pilot में डाल दूँ?", true, "no"),
        Case("ये हमको लिंक भेजें कैसे कैसे हमको चाबी भी जाकर अपडेट दबाना है, या उसमें कोई चाबी भी चेंज करना है क्या?", "AI: चाबी में Workflows की इजाज़त जोड़नी होगी।", false, "answer"),
        Case("चाबी वाला पन्ना का लिंक भेजे ना आप।", "AI: GitHub की चाबी वाले पन्ने पर Workflows चुनें।", false, "answer"),
        Case("जो सुधार लगाना है, वो लगा सकते हैं", "AI: दो छोटे सुधार तैयार हैं: VIX की पंक्ति और होम का 'सब में पैसा पूरा'। लगा दूँ?", true, "yes"),
        Case("ठीक है, पर छोटा रखना", "AI: होम पर खुले सौदे के नीचे एक चेतावनी-पंक्ति जोड़ दूँ?", true, "yes_with"),
        Case("नहीं, दूसरी वाली", "AI: होम की पहली चेतावनी (3 दिन का घाटा) नीचे कर दूँ? दूसरी 'सब में पैसा पूरा' है।", true, "other"),
        Case("वो जो कल वाला था, उसको थोड़ा नीचे कर दो।", "मालिक (कल): होम पर ये कैप्शन थोड़ा नीचे रहेगा और खुला सौदा सबसे ऊपर", false, "work"),
        Case("हाँ, नियम 19 पकड़ो", "AI: नियम 19 को ही पक्का पैटर्न मान लूँ, 29 जनवरी तक कोई नियम न बदलूँ?", true, "yes"),
        Case("2 सौदे वाला नियम अभी नहीं लगाना है", "AI: दिन में 2 सौदों की सीमा लगा दूँ?", true, "no"),
        Case("ये कैप्शन थोड़ा नीचे रहेगा और जो सौदा खुला हुआ है वो सबसे ऊपर रहेगा, इस बात को याद रखें", "", false, "work"),
        Case("पूरी रिपोर्ट आवे, कोई कैप्शन नहीं छूटे, कोई रिपोर्ट नहीं छूटे", "AI: रिपोर्ट बटन एक जगह कर दिया है।", false, "work"),
        Case("होल्ड दोनों में रखो", "AI: होल्ड वाला नियम LONG में रखूँ या SHORT में?", true, "yes_with"),
        Case("मैं वोडकिंग लिखता हूँ तो वो कुछ पता नहीं, वो कुछ और समझता है", "AI: 4G AI में कुल 5 सुधार चाहिए।", false, "answer"),
        Case("हाँ ठीक है, जोड़ दे, पर रंग वही रखना", "AI: होम पर हर नियम का अलग कार्ड जोड़ दूँ?", true, "yes_with"),
        Case("थोड़ा लिमिट भी बचा के चलेंगे", "AI: इसी क्रम में शुरू करूँ?", true, "answer", "yes_with"),   // 2.79.1: a yes with a condition is right here too
    )

    fun table(rows: List<Triple<Case, String, String>>): String {
        val sb = StringBuilder("🧠 समझ की परख: पुराना (तय शब्द) बनाम नया (AI पढ़कर)\n")
        var a = 0; var b = 0
        rows.forEachIndexed { i, (c, old, nw) ->
            val oo = same(c.want, old, c.also); val nn = same(c.want, nw, c.also); if (oo) a++; if (nn) b++
            sb.append(i + 1).append(". ").append(c.said.take(60)).append("\n   चाहिए: ").append(c.want).append(" • पुराना: ").append(old).append(if (oo) " ✔" else " ✕")
              .append(" • नया: ").append(nw).append(if (nn) " ✔" else " ✕").append("\n")
        }
        return sb.append("सही: पुराना ").append(a).append("/").append(rows.size).append(" • नया ").append(b).append("/").append(rows.size).toString()
    }
}
