package ai.appforge.mobile.core

/**
 * 2.40.0: the exam. 10 questions in each of the three sections (study, building/architect, code) answered by the
 * app's OWN understanding, without any AI: the knowledge packs (Knowledge) and, for code, the CI-error reader and the
 * sure-fix book (CiErrors + FixBook). A question passes when the answer holds enough of the expected words.
 * Result x/10 per section. Used by the owner (परीक्षा page) and by Guard (a self-made change whose exam drops is undone).
 */
object Exam {
    /** kind "kb": answered from the knowledge packs. kind "fix": q is a CI log line; the sure-fix book must find the right fix. */
    data class Q(val section: String, val q: String, val expect: List<String>, val kind: String = "kb", val src: String = "")
    data class Mark(val q: Q, val pass: Boolean, val got: String)
    data class Result(val marks: List<Mark>) {
        fun score(section: String): Int = marks.count { it.q.section == section && it.pass }
        fun total(): Int = marks.count { it.pass }
        fun line(): String = SECTIONS.joinToString(" | ") { s -> NAMES[s] + " " + score(s) + "/10" } + "  (कुल " + total() + "/" + MAX + ")"
    }

    val SECTIONS = listOf("study", "build", "code", "brain")
    val NAMES = mapOf("study" to "पढ़ाई", "build" to "बिल्डिंग", "code" to "कोड", "brain" to "हिसाब-समझ")
    val MAX: Int get() = QUESTIONS.size

    private const val KT = "package ai.appforge.mobile.core\n\nimport java.io.File\n\nobject Demo {\n    fun load(t: String) = JSONObject(t)\n    fun readCount(): Int = 1\n    fun go() = readCuont()\n}\n"

    val QUESTIONS: List<Q> = listOf(
        // ---- पढ़ाई (कक्षा 6-8 गणित, विज्ञान) ----
        Q("study", "प्रकाश संश्लेषण में पौधे क्या बनाते हैं?", listOf("क्लोरोफिल", "कार्बन", "ऑक्सीजन")),
        Q("study", "पदार्थ की तीन अवस्थाएँ कौन-सी हैं?", listOf("ठोस", "द्रव", "गैस")),
        Q("study", "अम्ल और क्षार की पहचान लिटमस से कैसे करें?", listOf("लिटमस", "लाल", "नीला")),
        Q("study", "सरल ब्याज का सूत्र क्या है?", listOf("मूलधन", "दर", "समय")),
        Q("study", "दो भिन्नों को कैसे जोड़ते हैं?", listOf("हर", "अंश")),
        Q("study", "आयत का क्षेत्रफल और परिमिति कैसे निकालें?", listOf("आयत", "परिमिति", "2(ल")),
        Q("study", "माध्य माध्यिका और बहुलक में क्या अंतर है?", listOf("माध्य", "माध्यिका", "बहुलक")),
        Q("study", "मनुष्य का पाचन तंत्र कैसे काम करता है?", listOf("आमाशय", "आंत")),
        Q("study", "प्रकाश का परावर्तन क्या है?", listOf("परावर्तन", "दर्पण")),
        Q("study", "प्रतिशत में लाभ कैसे निकालें?", listOf("लाभ", "क्रय")),
        // ---- बिल्डिंग / आर्किटेक्ट ----
        Q("build", "इपॉक्सी फर्श कैसे बनता है?", listOf("प्राइमर", "रेज़िन", "हार्डनर")),
        Q("build", "बाथरूम के लिए कौन-सा फर्श ठीक है?", listOf("फिसलन", "टाइल")),
        Q("build", "मकराना मार्बल की पहचान क्या है?", listOf("मकराना", "सफ़ेद")),
        Q("build", "कमरे के लिए कितनी टाइल लगेंगी कैसे निकालें?", listOf("क्षेत्रफल", "टाइल")),
        Q("build", "दीवार के लिए डिस्टेंपर और इमल्शन में क्या अंतर है?", listOf("डिस्टेंपर", "इमल्शन")),
        Q("build", "रंगों का 60-30-10 नियम क्या है?", listOf("60", "30", "10")),
        Q("build", "दीवार में सीलन और नमी को कैसे रोकें?", listOf("वाटरप्रूफ", "नमी")),
        Q("build", "RCC में क्योरिंग कितने दिन करनी चाहिए?", listOf("क्योरिंग", "दिन")),
        Q("build", "फॉल्स सीलिंग POP और जिप्सम में क्या अंतर है?", listOf("जिप्सम", "POP")),
        Q("build", "AAC ब्लॉक और ईंट में क्या फ़र्क है?", listOf("AAC", "ईंट")),
        // ---- कोड: ज्ञान-पन्ना (5) ----
        Q("code", "GitHub Actions में फेल हुआ रन कैसे पढ़ें?", listOf("Actions", "job", "step")),
        Q("code", "4G AI में शेल और कोर क्या हैं?", listOf("शेल", "कोर", "ota")),
        Q("code", "git में नई शाखा कैसे बनाते हैं?", listOf("checkout", "नई शाखा")),
        Q("code", "सर्वर पर सेवा का लॉग कैसे देखें linux?", listOf("journalctl", "systemctl")),
        Q("code", "कोड बदलने का सुरक्षित तरीका क्या है?", listOf("टेस्ट", "CI")),
        // ---- कोड: ख़ुद-सुधार (5) - CI की असली ग़लती पढ़ना और पक्का सुधार ----
        Q("code", "2026-12-11T10:00:00.1234567Z e: file:///home/runner/work/AppForge-AI/AppForge-AI/app/src/main/java/ai/appforge/mobile/core/Demo.kt:6:28 Unresolved reference 'JSONObject'.",
            listOf("app/src/main/java/ai/appforge/mobile/core/Demo.kt", "6"), "parse"),
        Q("code", "e: file:///w/app/src/main/java/ai/appforge/mobile/core/Demo.kt:6:28 Unresolved reference 'JSONObject'.", listOf("import org.json.JSONObject"), "fix", KT),
        Q("code", "e: file:///w/app/src/main/java/ai/appforge/mobile/core/Demo.kt:8:15 Unresolved reference 'readCuont'.", listOf("go() = readCount()"), "fix", KT),
        Q("code", "e: file:///w/app/src/main/java/ai/appforge/mobile/core/Demo.kt:3:8 Unresolved reference 'File'.", listOf("—"), "nofix", KT),
        Q("code", "ai.appforge.mobile.core.FixBookTest > importIsAdded FAILED", listOf("test:FixBookTest", "importIsAdded"), "parse"),
        // ---- 2.41.0 हिसाब-समझ: ऐप का अपना हिसाब, सवाल बाँटना, जवाब जाँचना (बिना AI) ----
        Q("brain", "12 x 15 + 30", listOf("210"), "calc"),
        Q("brain", "2500 का 18%", listOf("450"), "calc"),
        Q("brain", "10 फुट कितने मीटर", listOf("3.048"), "calc"),
        Q("brain", "2.5 करोड़ कितने लाख", listOf("250"), "calc"),
        Q("brain", "सरिया 12 मिमी का वज़न", listOf("0.889"), "calc"),
        Q("brain", "1:2:4 कंक्रीट 1 घन मीटर", listOf("6.3 बोरी"), "calc"),
        Q("brain", "1. दीवार में कितनी ईंट?\n2. सीमेंट कितना?\n3. काम कितने दिन?", listOf("3"), "split"),
        Q("brain", "12 x 15 कितना होगा? और छत के लिए कौन-सी सरिया ठीक रहेगी?", listOf("1+1"), "solve"),
        Q("brain", "कुल लागत: 12 x 15 = 170 रुपये", listOf("180"), "check"),
        Q("brain", "1. सरिया कौन-सी?\n2. नींव कितनी गहरी?\n3. छत कितनी मोटी?", listOf("2"), "missing")
    )

    private fun norm(s: String) = s.lowercase().replace('ँ', 'ं').replace("़", "")

    fun answerOf(q: Q): String = when (q.kind) {
        "kb" -> Knowledge.direct(q.q)?.second ?: Knowledge.search(q.q, 1).firstOrNull()?.entry?.body ?: ""
        "parse" -> CiErrors.parse(q.q).joinToString("\n") { it.file + " " + it.line + " " + it.msg }
        "fix", "nofix" -> {
            val e = CiErrors.parse(q.q).firstOrNull()
            val ed = e?.let { FixBook.tryFix(it.copy(file = "Demo.kt"), q.src) }
            if (ed == null) "—" else q.src.replace(ed.old, ed.new)
        }
        "calc" -> Calc.answer(q.q) ?: ""
        "split" -> Brain.split(q.q).size.toString()
        "solve" -> Brain.plan(q.q, listOf("कैलकुलेटर" to { t: String -> Calc.answer(t) })).let { it.solved.size.toString() + "+" + it.open.size }
        "check" -> Calc.checkText(q.q).joinToString("\n")
        "missing" -> Brain.missingParts("1. 12 मिमी\n3. 5 इंच", Brain.plan(q.q, emptyList())).joinToString(",") { it.n.toString() }
        else -> ""
    }

    fun pass(q: Q, got: String): Boolean {
        if (q.kind == "nofix") return got == "—"   // a name already imported must NOT be "fixed" again (a wrong sure-fix is worse than none)
        if (got.isBlank()) return false
        val g = norm(got)
        val hit = q.expect.count { g.contains(norm(it)) }
        return if (q.kind == "kb") hit * 3 >= q.expect.size * 2 else hit == q.expect.size
    }

    fun run(): Result = Result(QUESTIONS.map { q ->
        val got = try { answerOf(q) } catch (t: Throwable) { "" }
        Mark(q, pass(q, got), got)
    })

    // ---- history (last 10 runs) as lines "time<TAB>study<TAB>build<TAB>code<TAB>version" ----
    private const val KEY = "exam_hist"

    fun save(p: android.content.SharedPreferences, r: Result, version: String) {
        val old = (p.getString(KEY, "") ?: "").lines().filter { it.isNotBlank() }
        val line = listOf(System.currentTimeMillis().toString(), r.score("study").toString(), r.score("build").toString(), r.score("code").toString(), version, r.score("brain").toString()).joinToString("\t")
        p.edit().putString(KEY, (old + line).takeLast(10).joinToString("\n")).apply()
    }

    fun history(p: android.content.SharedPreferences): List<List<String>> =
        (p.getString(KEY, "") ?: "").lines().filter { it.isNotBlank() }.map { it.split("\t") }.filter { it.size >= 4 }
}
