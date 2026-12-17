package ai.appforge.mobile.core

/**
 * 2.42.0: one place that recognises the app's typed commands, in Hindi (देवनागरी),
 * Roman Hindi (suchi, chalao, dobara…) and plain English, with plural and small spelling
 * variants. Pure Kotlin so unit tests can check every variant; no model is ever asked.
 */
object Cmd {
    private val O = setOf(RegexOption.IGNORE_CASE)
    private fun r(p: String) = Regex(p, O)

    /** lower case, end punctuation off, spaces squeezed, nukta forms folded. */
    fun norm(s: String): String = s.trim().trim('।', '.', '?', '!', ' ', ',').lowercase()
        .replace("\u093C", "")   // drop nukta so फ़/फ, ज़/ज match alike
        .replace(Regex("\\s+"), " ").trim()

    // word groups ------------------------------------------------------------------
    private const val WF = "(?:वर्क ?फ्लो(?:ज|स|ओं)?|workflows?|work ?flows?|वर्कफलो)"
    private const val CI = "(?:ci|सीआई|सी आई|सी\\.आई\\.|builds?|बिल्ड|बिल्ड्स)"
    private const val LIST = "(?:सूची|सूचि|सुची|सुचि|लिस्ट|लिस्टिंग|lists?|listing|suchi|suchee|soochi|suchii|sachi|दिखाओ|दिखा दो|दिखाइए|दिखाएँ|dikhao|dikha do|dikhaiye|dikhaye|बताओ|बता दो|बताइए|batao|bata do|bataiye|\\bshow\\b|कौन कौन|कौन-कौन|kaun kaun|kon kon|कितने|kitne|सारे|saare|sare|\\ball\\b)"
    private const val RUN = "(?:चलाओ|चला दो|चलाइए|चलाएँ|चलाएं|चलाना|chalao|chala do|chalaiye|chalaye|chalana|chalado|run|start|trigger|dispatch|शुरू करो|shuru karo|चालू करो|chalu karo|chaalu karo)"
    private const val AGAIN = "(?:दोबारा|दुबारा|फिर से|फिरसे|रीरन|री-रन|री रन|rerun|re-run|re run|dobara|dobaara|dubara|dubaara|phir se|fir se|phirse|firse|retry|again)"
    private const val VIEW = "(?:देखो|देखें|देखिए|dekho|dekhe|dekhiye|status|स्टेटस|स्थिति|sthiti|हाल|haal|हालत|halat|check|चेक|जाँचो|जांचो|jancho|jaancho)"
    private const val ASK = "(?:कैसे|kaise|kese|\\bhow\\b|क्यों|kyon|kyun|kyu|\\bwhy\\b|\\bwhat\\b|क्या होता|kya hota|क्या है|kya hai|kya hota hai|मतलब|matlab|\\bmeaning\\b|\\bexplain\\b|समझाओ|samjhao|बनाना है|banana hai|सिखाओ|sikhao)"

    private fun short(t: String, n: Int = 80) = t.length <= n && !r(ASK).containsMatchIn(t)

    /** "CI देखो", "ci dekho", "check ci", "build status", "workflow dekho". */
    fun ciView(text: String): Boolean {
        val t = norm(text)
        if (t.length > 32) return false
        return r("^(?:$CI|$WF)\\s*(?:का|की|ka|ki|ke)?\\s*$VIEW$").matches(t) || r("^$VIEW\\s*(?:$CI)$").matches(t) || t == "ci स्थिति"
    }

    /** "मदद पैकेज", "madad package", "help pack". */
    fun helpPack(text: String): Boolean =
        r("^(?:मदद|madad|madat|help)[ -]?(?:पैकेज|पैक|package|pack|paket|pakej|packet)$").matches(norm(text))

    /** workflow commands: "list", "run" or "rerun"; null when it isn't one. */
    fun wf(text: String): String? {
        val t = norm(text)
        if (!short(t)) return null
        val hasWf = r(WF).containsMatchIn(t)
        val hasCi = r("(?:^|\\s)$CI(?:\\s|$)").containsMatchIn(t)
        return when {
            (hasWf || hasCi) && r(AGAIN).containsMatchIn(t) -> "rerun"
            hasWf && r(LIST).containsMatchIn(t) && !r(RUN).containsMatchIn(t) -> "list"
            hasWf && r(RUN).containsMatchIn(t) -> "run"
            else -> null
        }
    }

    /** the command words taken out, so only the workflow's own name is left. */
    fun stripWf(text: String): String = norm(text).replace(r("$WF|$RUN|$AGAIN|$LIST"), " ").replace(Regex("\\s+"), " ").trim()

    /** "हाँ चलाओ", "haan chalao", "yes", "ok", "ओके", "run". */
    fun yes(text: String): Boolean {
        val t = norm(text)
        if (t.isEmpty()) return false
        return r("^(?:(?:हाँ|हां|हा|हाँजी|हां जी|haan|haa|han|ha|haanji|haan ji|yes|y|ok|okay|ओके|ठीक है|theek hai|thik hai|ji|जी)\\s*)?(?:$RUN)?\\s*(?:करो|karo|kar do|कर दो)?$").matches(t)
    }

    /** 2.50.0: a plain go-ahead in everyday words: "ठीक है, लगा दें", "इसको लागू करें", "कर दो", "हाँ". */
    fun confirmDo(text: String): Boolean {
        val t = norm(text).replace(",", " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t.length > 40) return false
        if (yes(text)) return true
        return r("^(?:(?:हाँ|हां|हा|ठीक है|ठीक|ओके|ok|okay|जी|अच्छा)\\s*)?(?:(?:इसे|इसको|यह|ये|वो|इसको भी)\\s*)?(?:अभी\\s*)?(?:लगा दें|लगा दो|लगाओ|लगा दीजिए|लागू करें|लागू करो|लागू कर दो|लागू कर दें|लागू कीजिए|कर दें|कर दो|कीजिए|कर दीजिए|बनाओ|बना दो|बना दें|जोड़ दो|जोड़ दें|शुरू करें|शुरू करो|सुधार लगा दें|सुधार करें)$").matches(t)
    }

    /** 2.53.0: "आख़िरी सुधार वापस लो" / "सुधार हटाओ" / "undo". */
    fun revertAsk(text: String): Boolean {
        val t = norm(text)
        if (t.length > 60 || t.contains("?")) return false
        return r("^(?:(?:हाँ|हां|ठीक है|ओके|ok)\\s*)?(?:(?:आख़िरी|आखिरी|पिछला|पिछले|वो|वह|यह|ये|ऊपर वाला)\\s*)?(?:सुधार|बदलाव|ai-?fix|ऐप का बदलाव)\\s*(?:को\\s*)?(?:वापस ले लो|वापस लो|वापस कर दो|वापस करो|हटा दो|हटाओ|रद्द करो|रिवर्ट करो|उलट दो)$|^(?:undo|revert|अंडू|रिवर्ट)(?:\\s*(?:सुधार|fix))?$").containsMatchIn(t)
    }

    /** 2.51.0: "सुधार कर दो" / "सब सुधार लगा दो" / the owner's own short code (kept only on the phone). Returns null = not this command;
     *  empty list = apply ALL items of the latest saved list; numbers = only those items ("कोड 3 5", "5530 3 5"). */
    fun fixAsk(text: String, code: String): List<Int>? {
        val t = norm(text).replace(",", " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t.length > 70) return null
        val c = norm(code)
        if (c.length >= 3) {
            val tk = t.split(" ")
            val rest = when {
                tk[0] == c -> tk.drop(1)
                tk.size >= 2 && tk[0] in setOf("कोड", "code", "पिन", "pin", "सुधार-कोड") && tk[1] == c -> tk.drop(2)
                else -> null
            }
            if (rest != null) { val n = rest.mapNotNull { it.toIntOrNull() }; if (n.size == rest.size) return n }
        }
        val plain = r("^(?:(?:हाँ|हां|हा|ठीक है|ठीक|ओके|ok|okay|जी|अच्छा)\\s*)?(?:(?:ये|यह|इन|इन सब|सब|सारे|सभी|सारी|पूरे|सब के सब|सबको|सब को|सबकुछ|सब कुछ)\\s*)?(?:(?:पेंडिंग|बाक़ी|बाकी|ऊपर के|ऊपर वाले|सभी|सारे|सब)\\s*)?(?:सुधार|सुधारों|फिक्स|fixes?|बदलाव|सूची|लिस्ट|काम)?\\s*(?:को\\s*)?(?:अभी\\s*)?(?:सब\\s*)?(?:लगा दो|लगा दें|लगाओ|लगा दीजिए|लागू कर दो|लागू कर दें|लागू करो|लागू करें|लागू कीजिए|कर दो|कर दें|करो|कीजिए)$").matches(t)
        if (!plain && t.length <= 80 && !t.contains(":") && !t.contains("?") && !Regex("workflow|वर्कफ़्लो|वर्कफ्लो|ci |क्यों|कैसे|क्या|कौन|कब|नहीं|मत ").containsMatchIn(t) &&
            Regex("सुधार|फिक्स|fix|बदलाव").containsMatchIn(t) && Regex("लगा|लागू|कर दो|कर दें|करो|कीजिए|कर दीजिए|चला|शुरू").containsMatchIn(t)) return emptyList()   // 2.51.1: loose plain words ("सुधार लागू करो ना", "अब सुधार शुरू करो")
        return if (plain && (t.contains("सुधार") || t.contains("फिक्स") || t.contains("fix") || t.contains("सब") || t.contains("सारे") || t.contains("सभी") || t.contains("बदलाव") || t.contains("सूची") || t.contains("लिस्ट"))) emptyList() else null
    }

    /** 2.50.0: "ठीक है, चेक कर लें", "जाँच लें", "देख लें" with nothing else. */
    fun confirmCheck(text: String): Boolean {
        val t = norm(text).replace(",", " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t.length > 40) return false
        return r("^(?:(?:हाँ|हां|ठीक है|ठीक|ओके|ok|okay|जी|अच्छा)\\s*)?(?:एक बार\\s*)?(?:चेक कर लें|चेक कर लो|चेक करो|चेक करें|जाँच लें|जांच लें|जाँच लो|जांच लो|जाँचो|जांचो|देख लें|देख लो|देखो)$").matches(t)
    }

    /** after a self-edit is ready: "check", "apply" or "discard"; null otherwise. */
    fun selfFollow(text: String): String? {
        val t = norm(text)
        return when {
            r("^(?:जाँचो|जांचो|जाचो|जांच करो|जाँच करो|jancho|jaancho|janch karo|jaanch karo|check|check karo|test|test karo)$").matches(t) -> "check"
            r("^(?:लगाओ|लगा दो|lagao|laga do|lagado|apply|apply karo|merge|merge karo|मर्ज करो|मर्ज)$").matches(t) -> "apply"
            r("^(?:रद्द|रद्द करो|radd|rad|radd karo|cancel|cancel karo|hatao|हटाओ|discard|chhodo|छोड़ो|छोडो)$").matches(t) -> "discard"
            else -> null
        }
    }

    // self-edit prefixes: target words and verbs in all three ways of writing ---------------
    private const val T_BK = "(?:बॉट किंग|बोट किंग|बॉट|बोट|bot king|bot|बीके)"
    private const val T_TV = "(?:टीवी ऐप|टीवी एप|टीवी|tv app|tv)"
    private const val T_APP = "(?:ऐप|एप|app|apna code|अपना कोड|खुद को|ख़ुद को|khud ko|apne aap ko|अपने आप को)"
    private const val V_HI = "(?:बदलो|बदल दो|बदलिए|सुधारो|सुधार दो|सुधारिए|badlo|badal do|badaldo|badliye|sudharo|sudhar do|sudhaar do|sudhariye|thik karo|theek karo|ठीक करो)"
    private const val V_EN = "(?:change|fix|edit|improve|update)"
    private val selfRe = Regex("^\\s*(?:($T_BK|$T_TV|$T_APP)\\s*(?:को|ko)?\\s*$V_HI|$V_HI\\s+($T_BK|$T_TV|$T_APP)|($T_BK|$T_TV|$T_APP)\\s*$V_EN\\s*[:：-]|$V_EN\\s+(?:the\\s+|my\\s+)?($T_BK|$T_TV|$T_APP)\\s*[:：-])\\s*[:：-]?\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** "ऐप बदलो: …", "app badlo …", "bot sudharo …", "fix app: …" → (APP|BK|TV, the request). */
    fun selfEdit(text: String): Pair<String, String>? {
        val m = selfRe.find(text) ?: return null
        val target = (1..4).map { m.groupValues[it] }.firstOrNull { it.isNotEmpty() }?.lowercase() ?: return null
        val body = m.groupValues[5].trim()
        if (body.length < 3) return null
        val kind = when {
            r("^$T_BK$").matches(target) -> "BK"
            r("^$T_TV$").matches(target) -> "TV"
            else -> "APP"
        }
        return kind to body
    }

    // 2.45.0: a work request in plain words ("5 नंबर वाला सुधार लगा दो", "ऐप में डार्क मोड जोड़ दो") -------------------
    private const val DO = "(?:लगाओ|लगा दो|लगा दे|लगा दें|लगा दीजिए|लगाइए|लगा देना|सुधारो|सुधार दो|सुधार दे|सुधार दें|सुधार दीजिए|ठीक करो|ठीक कर दो|ठीक कर दे|ठीक कर दें|जोड़ो|जोड़ दो|जोड़ दे|जोड़ दें|जोडो|जोड दो|बना दो|बना दे|बना दें|हटाओ|हटा दो|हटा दे|बदल दो|बदल दे|बदल दें|कर दो|कर दे|कर दें|lagao|laga do|laga de|sudharo|sudhar do|sudhar de|thik karo|theek karo|thik kar do|theek kar do|jodo|jod do|jod de|bana do|bana de|hatao|hata do|badal do|kar do|kar de|implement|add it|apply it)"
    private const val THING = "(?:ऐप|एप|app|4g|बॉट|बोट|bot|किंग|king|टीवी|\\btv\\b|सुधार|sudhar|फ़ीचर|फीचर|feature|बटन|button|पेज|page|स्क्रीन|screen|टाइल|tile|सेटिंग|setting|मेनू|menu|डैशबोर्ड|dashboard|चैट|chat|कोड|code|बग|bug|गड़बड़ी|गलती|ग़लती)"

    /** A plain-words request to change code: (APP|BK|TV, the request) or null. Questions ("कैसे", "क्यों") are not requests. */
    fun workAsk(text: String): Pair<String, String>? {
        val t = norm(text)
        if (t.length < 6 || t.length > 400) return null
        if (selfEdit(text) != null || selfFollow(text) != null || wf(text) != null) return null
        if (r("(?:कैसे|kaise|kese|\\bhow\\b|क्यों|kyon|kyun|\\bwhy\\b|क्या होता|kya hota|मतलब|matlab|समझाओ|samjhao|बताओ कि|batao ki)").containsMatchIn(t)) return null
        // 2.52.4: "और कितने सुधारों की ज़रूरत है, एक बार चेक करें" is a QUESTION / check, not an order to change code
        if (r("(?:कितने|कितना|कितनी|kitne|kitna|क्या|kya|\\?|ज़रूरत है|जरूरत है|चेक करें|चेक करो|जाँचें|जांचें|जाँच करें|जांच करें|देखें|देखो|बताइए|बताएँ|बताओ|check)").containsMatchIn(text.lowercase()) &&
            !r("(?:कर दो|कर दें|करो|लगाओ|लगा दो|लगा दें|बना दो|बनाओ|बदलो|जोड़ दो|हटा दो|ठीक करो|लागू)").containsMatchIn(t)) return null
        if (!r(DO).containsMatchIn(t)) return null
        val hasRef = Lists.ref(text) != null
        if (!hasRef && !r(THING).containsMatchIn(t)) return null
        val kind = when {
            r("$T_BK|किंग|king").containsMatchIn(t) -> "BK"
            r(T_TV).containsMatchIn(t) -> "TV"
            else -> "APP"
        }
        return kind to text.trim()
    }

    /** a loose "change yourself" sentence that should get the how-to hint. */
    fun selfHint(text: String): Boolean = text.length < 140 &&
        r("(?:अपने आप|खुद|ख़ुद|apne aap|apne ap|khud|khud se|yourself|by itself).{0,20}(?:सुधार|बदल|sudhar|badal|improve|change|fix)").containsMatchIn(text)

    /** "चारों से: …", "charon se …", "sabhi se …", "ask all: …" → length of the prefix, or 0. */
    // 2.46.2: "सबसे" needs a colon now ("सबसे अच्छा फ़ोन…" is a normal question, not a call to all four)
    private val ALL = r("^\\s*(?:(?:चारों से|चारो से|चारों मॉडल से|सभी से|charon se|charo se|chaaron se|sabhi se)\\s*[:：-]?|(?:सबसे|sabse|sab se|all|ask all)\\s*[:：-])\\s*")
    fun askAllPrefix(text: String): Int {
        val m = ALL.find(text) ?: return 0
        return if (text.trim().length > m.value.trim().length + 3) m.value.length else 0
    }

    /** 2.46.2: "चारों से:" with no question after it: ask which question, send nothing to the AI. */
    fun askAllEmpty(text: String): Boolean {
        val m = ALL.find(text) ?: return false
        return text.trim().length <= m.value.trim().length + 3
    }

    /** picture-making words, for "एक car का चित्र बनाओ" / "ek photo banao" / "draw a cat". */
    fun drawAsk(text: String): Boolean {
        val noun = r("(?:तस्वीर|तसवीर|चित्र|फोटो|फ़ोटो|इमेज|image|picture|pic|photo|foto|tasveer|tasvir|chitra|chitr|कार्ड|card|लोगो|logo|पोस्टर|poster|वॉलपेपर|wallpaper|drawing|painting)").containsMatchIn(text)
        val verb = r("(?:बनाओ|बना\\s*दो|बना\\s*दीजिए|बनाइए|बनाएँ|बनाना|बनाकर|दिखाओ|दिखा\\s*दो|दिखाइए|banao|bana do|banado|banaiye|banaye|bana ke|dikhao|dikha do|generate|create|draw|make|show)").containsMatchIn(text)
        return noun && verb && text.length < 300 && !r("(?:कोड|code|auto_bot|\\.py|\\.kt)").containsMatchIn(text)
    }
}
