package ai.appforge.mobile.core

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.73.0: the owner speaks, nobody dictates a perfect sentence. Before any code work the app works out the job from plain spoken Hindi:
 * which app, which page or report line, what is seen now and what is wanted. It looks the owner's words up in the code itself
 * (the lines that really print what they describe), rewrites the job into the exact form the code writer needs, and shows
 * "मैंने यह समझा: … शुरू करूँ?" with हाँ / नहीं. No code is touched before the owner's yes. A plain question never starts a change.
 *
 * Word memory: a small shipped list (app names, misheard words, page and report-line names from the code; general phrases only,
 * the repo is public) plus pairs the owner taught by correcting a "मैंने यह समझा" line. Those stay on the phone, can be seen with
 * "शब्द-याद" and removed with "शब्द-याद हटाओ 3". A word with two meanings is only a hint ("यूट्यूब" is usually GitHub, but can be
 * YouTube), so the confirm line always shows. Only the few entries that match a message go to the AI, so small models are not flooded.
 */
object Samjho {
    data class Entry(val said: List<String>, val means: String)
    /** kind "m" = what a request meant (taught with "नहीं, …"); "v" = a word the voice wrote wrong and the owner fixed in the box (2.73.1). */
    data class Learned(val said: String, val meant: String, val at: Long, val kind: String = "m")
    data class Hit(val file: String, val line: Int, val text: String, val score: Double)
    data class Got(val app: String, val kind: String, val file: String, val seen: String, val want: String,
                   val request: String, val question: String, val more: String, val route: String, val heard: String = "")

    const val KEY = "intent_learned"
    const val MAX_LEARNED = 5000   // 2.76.0: was 200 (oldest went for good); the owner's corrections are never dropped now, and are backed up (memory/intent-learned.json)

    /** general words and names only (no keys, no private details): this list is in a public repo. */
    val SHIPPED: List<Entry> = listOf(
        Entry(listOf("यूट्यूब", "यू ट्यूब", "youtube", "यूट्यूब पर"), "बोलने में अक्सर GitHub ग़लत सुना जाता है (यूट्यूब = GitHub, शायद); सच में YouTube भी हो सकता है"),
        Entry(listOf("गिटहब", "गिट हब", "github", "गिथब"), "GitHub: जहाँ ऐप और बोट का कोड है; अपडेट वहीं की जाँच (CI) से होकर जाता है"),
        Entry(listOf("फ़ोर जी", "फोर जी", "4जी", "4g", "4 जी", "फोरजी", "4g ai", "एआई ऐप"), "4G AI = यही फ़ोन ऐप (APP)"),
        Entry(listOf("बोट", "बॉट", "बोट किंग", "बॉट किंग", "वोट किंग", "bot king", "botking", "बोट वाला ऐप"), "BOT KING V3 = शेयर बाज़ार वाला बोट (BK): सर्वर और फ़ोन ऐप"),
        Entry(listOf("टीवी", "tv ऐप", "टीवी ऐप"), "TV ऐप (TV)"),
        Entry(listOf("रिपोर्ट", "पूरी रिपोर्ट", "सर्वर रिपोर्ट", "हेल्थ रिपोर्ट"), "BOT KING की सर्वर रिपोर्ट: उसकी हर लाइन backend/server_report.py से बनती है"),
        Entry(listOf("सर्वर"), "BOT KING का सर्वर (Oracle); उसकी हालत रिपोर्ट में दिखती है"),
        Entry(listOf("क्रिप्टो", "crypto", "क्रिप्टो पेज", "क्रिप्टो वाला"), "BOT KING का क्रिप्टो पेज: src/crypto_page.py"),
        Entry(listOf("मॉर्निंग", "सुबह वाला", "रोज़ के 5", "रोज के 5", "पांच नाम", "पाँच नाम", "9:31", "नौ इकतीस"), "BOT KING का सुबह 09:31 वाला पेज (रोज़ के 5 नाम): src/v3_morning_page.py"),
        Entry(listOf("सर्वर डेस्क", "सुपर फाइव", "super five", "सुपर 5"), "BOT KING का सर्वर-डेस्क हिस्सा: src/v3_server_desk.py"),
        Entry(listOf("होम पेज", "होम वाला", "पहला पेज", "home page"), "BOT KING का होम पेज: कुछ कार्ड src/v3_morning_page.py में, बाकी होम src/main.py में (उस पर ताला)"),
        Entry(listOf("डेमो", "demo", "डेल्टा", "delta", "4 घंटे", "चार घंटे", "हेज"), "Delta / Demo वाले पेज और नियम: src/delta_rules_page.py, src/delta_demo_page.py (इन पर ताला है, फ़ोन से नहीं बदलते)"),
        Entry(listOf("सिम्युलेटर", "सिमुलेटर", "सिम वाला", "सिम्युलेशन"), "रात वाला सिम्युलेटर; रिपोर्ट में उसकी लाइनें (जैसे NT लाइन, 'सिम दिन')"),
        Entry(listOf("कैंडल", "candle", "कैंडल वाली"), "रिपोर्ट की '1-मिनट कैंडल' लाइन / कैंडल फ़ाइल"),
        Entry(listOf("none", "नन", "नोन", "नान", "नल"), "कोड में मान न होने पर None छप जाता है; कोड में वह जगह %s होती है"),
        Entry(listOf("परसेंट", "प्रतिशत", "percent", "पर्सेंट"), "% का निशान"),
        Entry(listOf("सेकंड", "सेकेंड"), "समय सेकंड में (कोड में 'सेकंड' या s)"),
        Entry(listOf("चैट", "बातचीत", "पुरानी बात"), "4G AI की चैट (ChatView)"),
        Entry(listOf("कॉपी", "copy"), "4G AI में जवाब के नीचे 'कॉपी' बटन"),
        Entry(listOf("आवाज़", "आवाज", "माइक", "बोलकर", "बोलते हैं", "🎤"), "4G AI में 🎤 से बोलकर लिखना (आवाज़ पहचान)"),
        Entry(listOf("अपडेट लगा", "लगा कि नहीं", "लगा या नहीं", "चढ़ा कि नहीं"), "पिछला अपडेट पहुँचा या नहीं: GitHub की जाँच (CI) देखना"),
        Entry(listOf("सीआई", "ci", "वर्कफ्लो", "वर्कफ़्लो", "एक्शन"), "GitHub की जाँच (CI / workflow)"),
        Entry(listOf("ठीक कर दो", "सही कर दो", "सही करना", "ठीक करना", "हटा दो", "बदल दो", "बना दो", "दिखाओ", "दिखना चाहिए"), "मालिक कुछ बदलवाना चाहते हैं (बदलाव)"),
        Entry(listOf("कितना", "क्यों", "क्या हुआ", "चल रहा है ना", "बताओ"), "सवाल हो सकता है, बदलाव नहीं"),
    )

    @Volatile var learned: MutableList<Learned> = ArrayList()

    fun load(prefs: SharedPreferences) {
        learned = try {
            val a = JSONArray(prefs.getString(KEY, "[]"))
            (0 until a.length()).map { val o = a.getJSONObject(it); Learned(o.optString("s"), o.optString("m"), o.optLong("t"), o.optString("k", "m").ifEmpty { "m" }) }.toMutableList()
        } catch (e: Exception) { ArrayList() }
    }

    fun save(prefs: SharedPreferences) {
        val a = JSONArray()
        learned.takeLast(MAX_LEARNED).forEach { a.put(JSONObject().put("s", it.said).put("m", it.meant).put("t", it.at).put("k", it.kind)) }
        prefs.edit().putString(KEY, a.toString()).commit()
    }

    fun learn(said: String, meant: String, now: Long = System.currentTimeMillis(), kind: String = "m") {
        val sd = said.trim().take(300); val m = meant.trim().take(300)
        if (sd.length < (if (kind == "v") 2 else 3) || m.length < 2 || sd == m) return
        learned.removeAll { it.said == sd && it.kind == kind }
        learned.add(Learned(sd, m, now, kind))
        while (learned.size > MAX_LEARNED) learned.removeAt(0)
    }

    fun forget(n: Int): Boolean { if (n < 1 || n > learned.size) return false; learned.removeAt(n - 1); return true }

    /** "शब्द-याद" / "शब्द याद" / "word memory": show. With "हटाओ N" / "delete N": remove learned N. */
    fun memAsk(text: String): Pair<Boolean, Int?>? {
        val t = text.trim().lowercase()
        val m = Regex("^(?:शब्द[- ]?याद|शब्द की याद|word memory)\\s*(?:(?:हटाओ|हटा दो|मिटाओ|delete|remove)\\s*(\\d+))?\\s*[।.]?$").find(t) ?: return null
        return true to m.groupValues[1].toIntOrNull()
    }

    fun memText(): String {
        val sb = StringBuilder("📒 शब्द-याद\n")
        sb.append("ऐप के साथ आई ").append(SHIPPED.size).append(" आम बातें (जैसे 'यूट्यूब' अक्सर GitHub, 'रिपोर्ट' = सर्वर रिपोर्ट)।\n")
        if (learned.isEmpty()) sb.append("आपकी सिखाई बातें: अभी कोई नहीं। 'मैंने यह समझा' ग़लत हो तो 'नहीं, …' लिखकर सही बात बताइए, मैं याद रखूँगा।")
        else {
            sb.append("आपकी सिखाई बातें (").append(learned.size).append("):\n")
            learned.forEachIndexed { i, l -> sb.append(i + 1).append(if (l.kind == "v") ". 🎤 सुना '" else ". '").append(l.said.take(70)).append("' → '").append(l.meant.take(90)).append("'\n") }
            sb.append("किसी को हटाना हो तो लिखें: शब्द-याद हटाओ <नंबर>")
        }
        return sb.toString()
    }

    private fun norm(s: String) = s.lowercase().replace('़', ' ').replace("\u200c", "").replace("\u200d", "")

    /** the shipped and learned entries that match this message (at most 8 lines; learned ones first). */
    fun hints(text: String, max: Int = 8): List<String> {
        val t = norm(text)
        val out = ArrayList<String>()
        val tw = SelfEdit.words(text).map { norm(it) }.filter { it.length >= 3 }.toSet()
        for (l in learned.reversed()) {
            if (l.kind != "m") continue
            val lw = SelfEdit.words(l.said).map { norm(it) }.filter { it.length >= 3 }.toSet()
            if (lw.isNotEmpty() && lw.intersect(tw).size >= minOf(2, lw.size)) out.add("मालिक ने पहले सिखाया: '" + l.said.take(80) + "' का मतलब '" + l.meant.take(120) + "'")
            if (out.size >= 3) break
        }
        for (e in SHIPPED) if (e.said.any { k -> t.contains(norm(k)) }) out.add(e.said.first() + " → " + e.means)
        return out.distinct().take(max)
    }

    private val CHANGE = Regex("(?:ठीक\\s*कर|सही\\s*कर|सही\\s*करना|ठीक\\s*करना|सुधार|बदल|हटा|मिटा|जोड़|जोड|बना\\s*दो|बनाओ|बना\\s*दें|बड़ा\\s*कर|बडा\\s*कर|छोटा\\s*कर|दिखाओ|दिखा\\s*दो|दिखना\\s*चाहिए|दिखाना\\s*है|मोड़|मोड|कर\\s*दो|कर\\s*दें|करना\\s*है|लगा\\s*दो|लिखा\\s*आए|आना\\s*चाहिए|\\bfix\\b|change|add)")
    private val COMPLAIN = Regex("(?:आ\\s*रहा|आ\\s*रही|आता\\s*है|आती\\s*है|दिखता|दिख\\s*रहा|दिख\\s*रही|नहीं\\s*पकड़|नहीं\\s*पकड|देर\\s*लग|ग़लत|गलत|खराब|ख़राब|अटक|None|\\bनन\\b|नहीं\\s*दबता|दबता\\s*नहीं|समझ\\s*में\\s*नहीं|छपता)")

    /** worth an intent step: a change word or a complaint about what is shown, or a question that names a check of the last update. */
    fun workish(text: String): Boolean {
        val t = text.trim()
        if (t.length < 6 || t.length > 700) return false
        if (CHANGE.containsMatchIn(t) || COMPLAIN.containsMatchIn(t)) return true
        return Regex("(?:अपडेट|यूट्यूब|गिटहब|github).{0,30}(?:लगा|देख|चेक|जाँच|जांच)", RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    /** which code to search: BK, APP, TV words in the message (or the shipped names); both BK and APP when nothing names one. */
    fun targets(text: String): List<String> {
        val t = norm(text)
        val bk = Regex("बोट|बॉट|किंग|king|रिपोर्ट|सर्वर|क्रिप्टो|crypto|मॉर्निंग|सुबह|होम|डेमो|demo|डेल्टा|delta|सिम्यु|सिमु|कैंडल|vix|विक्स|ram|hटा|शेयर|निफ्टी|nifty|सौदा|सौदे|पेज").containsMatchIn(t)
        val app = Regex("4g|4जी|फ़ोर|फोर|चैट|कॉपी|copy|माइक|आवाज|बटन|एआई|ai\\b|ऐप में|एप में").containsMatchIn(t)
        val tv = Regex("टीवी|\\btv\\b").containsMatchIn(t)
        val out = ArrayList<String>()
        if (bk) out.add("BK"); if (app) out.add("APP"); if (tv) out.add("TV")
        if (out.isEmpty()) { out.add("BK"); out.add("APP") }
        return out
    }

    private val STOP = setOf("भाई", "वाला", "वाली", "वाले", "उसमें", "उसको", "इसको", "इसमें", "जो", "वो", "है", "हैं", "में", "का", "की", "के", "को", "कर",
        "दो", "ना", "आता", "आती", "रहा", "रही", "लिखा", "लिखी", "पर", "से", "भी", "और", "तो", "ही", "यह", "ये", "थोड़ा", "बहुत", "ठीक", "सही", "करना",
        "दिखता", "दिखाओ", "चाहिए", "जब", "जबकि", "उनको", "हम", "हमें", "मुझे", "एक", "कुछ", "जैसे", "the", "and", "करो", "देख", "लेना", "बना", "होता", "होना",
        "ऊपर", "नीचे", "ज्यादा", "ज़्यादा", "पुरानी", "बात", "उसका", "इसका", "दबाते", "बोलते")

    /** search words: the owner's words without filler, plus what the shipped words mean in code (None -> %s, परसेंट -> %). */
    fun searchWords(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (w in SelfEdit.words(text)) { val n = w.trim(); if (n.length >= 2 && n.lowercase() !in STOP && n !in STOP) out.add(n) }
        val t = norm(text)
        if (Regex("none|\\bनन\\b|नोन").containsMatchIn(t)) { out.add("%s"); out.add("None") }
        Regex("([A-Za-z\\u0900-\\u097F]{1,6})\\s*(?:None|नन|नोन)", RegexOption.IGNORE_CASE).findAll(text).forEach { out.add(it.groupValues[1] + "%s") }   // "hटा None" -> "hटा%s", "d None" -> "d%s"
        Regex("(?:None|नन|नोन)\\s*([A-Za-z]{1,4})\\b", RegexOption.IGNORE_CASE).findAll(text).forEach { out.add("%s" + it.groupValues[1]) }   // "None MB" -> "%sMB"
        Regex("\\d{2,}").findAll(text).forEach { out.add(it.value) }
        if (t.contains("माइनस")) out.add("-")
        if (Regex("परसेंट|प्रतिशत|percent").containsMatchIn(t)) out.add("%%")
        if (t.contains("कैंडल")) out.add("कैंडल")
        if (t.contains("सिम्यु") || t.contains("सिमु")) { out.add("सिम"); out.add("_nt_line") }
        if (t.contains("कॉपी")) out.add("\"कॉपी\"")
        if (t.contains("आवाज") || t.contains("माइक")) { out.add("RecognizerIntent"); out.add("🎤") }
        if (t.contains("प्रतिशत") || t.contains("परसेंट")) out.add("%")
        return out.toList().take(24)
    }

    /** lines of code that hold the most (and rarest) of the owner's words. A line that prints text (quotes) counts more. */
    fun codeHits(files: Map<String, String>, text: String, max: Int = 10): List<Hit> {
        val boost = Regex("(?:src|backend|app)/[\\w/]+\\.(?:py|kt)").findAll(hints(text).joinToString(" ")).map { it.value }.toSet()
        val words = searchWords(text).map { it.lowercase() }.filter { it.length >= 2 }
        if (words.isEmpty() || files.isEmpty()) return emptyList()
        val df = HashMap<String, Int>()
        val src = files.filterKeys { !it.startsWith("tests/") && !it.contains("/test_") && !it.contains("/test/") && !it.endsWith("/Samjho.kt") }
        for ((_, body) in src) { val b = body.lowercase(); for (w in words) if (b.contains(w)) df[w] = (df[w] ?: 0) + 1 }
        val n = src.size.coerceAtLeast(1)
        val out = ArrayList<Hit>()
        for ((f, body) in src) {
            val ls = body.lines()
            for ((i, l) in ls.withIndex()) {
                if (l.length > 400) continue
                val tr = l.trimStart()
                if (tr.startsWith("//") || tr.startsWith("*") || tr.startsWith("/*") || tr.startsWith("#") || l.contains("Regex(") || l.contains("Entry(listOf") || l.contains("Rule(listOf")) continue   // word lists and notes, not what the screen shows
                val low = l.lowercase()
                var s = 0.0; var k = 0
                for (w in words) if (low.contains(w)) { s += Math.log(1.0 + n.toDouble() / (df[w] ?: 1)) * (if (w.contains("%s")) 2.0 else 1.0); k++ }
                if (k == 0) continue
                if (k >= 2 && (l.contains('"') || l.contains('\''))) s *= 1.5
                if (f in boost) s *= 2.5
                if (k >= 2) out.add(Hit(f, i + 1, l.trim().take(220), s))
            }
        }
        return out.sortedByDescending { it.score }.distinctBy { it.file + ":" + it.line }.take(max)
    }

    fun prompt(text: String, hints: List<String>, hits: Map<String, List<Hit>>, guide: String, lockNote: String): String {
        val sb = StringBuilder()
        sb.append("You turn the owner's spoken Hindi message into one clear job. The owner dictates on a phone: words may be misheard, sentences are half, and they never quote code.\n")
        sb.append("Apps: BK = BOT KING V3 (share-market bot; server report lines come from backend/server_report.py, phone pages are src/*.py, Python). ")
        sb.append("APP = 4G AI (this Android app, Kotlin files under app/src/main/java/ai/appforge/mobile/core/). TV = TV app.\n")
        if (lockNote.isNotBlank()) sb.append(lockNote).append("\n")
        if (guide.isNotBlank()) sb.append(guide.take(1200)).append("\n")
        if (hints.isNotEmpty()) sb.append("\nWord memory (hints, not rules):\n").append(hints.joinToString("\n") { "- $it" }).append("\n")
        for ((app, hs) in hits) if (hs.isNotEmpty()) {
            sb.append("\nCode lines in ").append(app).append(" that hold the owner's words:\n")
            hs.forEach { sb.append(it.file).append(":").append(it.line).append(": ").append(it.text).append("\n") }
        }
        sb.append("\nOwner's message: ").append(text.trim()).append("\n\n")
        sb.append("Decide kind:\n")
        sb.append("- \"change\": they want something in an app changed or fixed, and the code lines above show where.\n")
        sb.append("- \"question\": they want an answer or a check (numbers, why, is it running, did the update go through). A question is never a change.\n")
        sb.append("- \"ask\": they want a change but you cannot tell exactly what or where (several places fit, nothing fits, or what they want instead is unclear). Then write ONE short question in simple Hindi.\n")
        sb.append("If the message has two matters, take the first and put the rest in \"more\". Use only a file from the code lines above or from the word memory.\n")
        sb.append("For change, write \"request\" in Hindi in this form: \"<which report line or page> में '<the text it shows now>' छपता है। <what should show instead>; <what must stay as it is>. सिर्फ़ यही ठीक करो।\" Keep the shown text in single quotes, short (the part the owner talks about), written as the owner sees it: %s, %d and %.0f become None or a number, %% becomes %.\n")
        sb.append("When None shows because a value is missing, the usual wish is '-' in its place while real values stay as they are; never promise a 'right value' the data does not have.\n")
        sb.append("A complaint that a label is hard to understand is a change wish: kind \"ask\" with a question about the wording they want, unless they ask what it means.\n")
        sb.append("If the word memory says the place is locked, still give kind \"change\" with that file: the app tells the owner it is locked.\n")
        sb.append("route: \"ci\" only for a question whether the last update / GitHub check went through, else \"none\".\n")
        sb.append("Answer JSON only: {\"app\":\"BK|APP|TV|NONE\",\"kind\":\"change|question|ask\",\"file\":\"path or empty\",\"seen\":\"short Hindi\",\"want\":\"short Hindi\",\"request\":\"...\",\"question\":\"...\",\"more\":\"...\",\"route\":\"ci|none\"}")
        return sb.toString()
    }

    fun parse(raw: String): Got? = try {
        val o = JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
        val kind = o.optString("kind").trim().lowercase()
        if (kind !in setOf("change", "question", "ask")) null
        else Got(o.optString("app").trim().uppercase().ifEmpty { "NONE" }, kind, o.optString("file").trim(), o.optString("seen").trim(), o.optString("want").trim(),
            o.optString("request").trim(), o.optString("question").trim(), o.optString("more").trim(), o.optString("route").trim().lowercase())
    } catch (e: Exception) { null }

    /** the app's own checks after the AI: a BOT KING file outside the allow-list or a trade rule = locked; a change with no request or no place = ask. */
    /** the quoted shown text, as the owner sees it: "%s"/"%d" -> None, "%%" -> "%" (the code writer's search turns None back into %s). */
    fun cleanQuote(request: String): String = Regex("'([^'\\n]{2,140})'").replace(request) { m ->
        "'" + m.groupValues[1].replace("%%", "%").replace(Regex("%[-+ 0#]*\\d*(?:\\.\\d+)?[sdif]"), "None") + "'"
    }

    fun check(g0: Got, text: String, bkFiles: Set<String>): Got {
        val g = g0.copy(request = cleanQuote(g0.request))
        if (g.kind != "change") return g
        if (g.request.isBlank() || g.file.isBlank()) return g.copy(kind = "ask", question = g.question.ifBlank { "कौन सी जगह (कौन सा पेज या रिपोर्ट की कौन सी लाइन) बदलनी है, थोड़ा और बताइए?" })
        if (g.app == "BK") {
            if (SelfEdit.ruleAsk(g.request) || SelfEdit.ruleAsk(text)) return g.copy(kind = "locked")
            if (!BkGuide.allowed(g.file)) return g.copy(kind = "locked")
            if (bkFiles.isNotEmpty() && g.file !in bkFiles) return g.copy(kind = "ask", question = g.question.ifBlank { "मुझे यह जगह कोड में पक्की नहीं मिली। कौन सा पेज या रिपोर्ट की कौन सी लाइन है?" })
        }
        return g
    }

    /** trade rules first, without asking any AI: "स्टॉप लॉस 7 से 10 कर दो" is never a phone change. */
    fun ruleFirst(text: String): Boolean = SelfEdit.ruleAsk(text) && Regex("\\d").containsMatchIn(text) && CHANGE.containsMatchIn(text)

    /** 2.73.2: a code file in the owner's words. */
    fun place(file: String): String = when (file) {
        "backend/server_report.py" -> "सर्वर की पूरी रिपोर्ट"
        "src/crypto_page.py" -> "क्रिप्टो पेज"
        "src/v3_morning_page.py" -> "होम / सुबह 09:31 वाला पेज"
        "src/v3_server_desk.py" -> "सर्वर-डेस्क (Super Five)"
        "src/i18n.py" -> "ऐप के अनुवाद वाले शब्द"
        else -> when {
            file.endsWith("ChatView.kt") || file.endsWith("ChatAsk.kt") -> "4G AI की चैट"
            file.endsWith("Settings.kt") -> "4G AI की सेटिंग"
            file.endsWith(".kt") -> "4G AI का " + file.substringAfterLast('/').removeSuffix(".kt") + " हिस्सा"
            else -> file.substringAfterLast('/')
        }
    }

    fun appName(app: String) = when (app) { "BK" -> "BOT KING"; "TV" -> "TV ऐप"; else -> "4G AI" }

    fun card(g: Got): String {
        val sb = StringBuilder()
        if (g.heard.isNotBlank()) sb.append("🎤 आपकी बोली मैंने ऐसे पढ़ी: ").append(g.heard.take(200)).append("\n")
        sb.append("🧭 मैंने यह समझा: ").append(appName(g.app))
        if (g.file.isNotBlank()) sb.append(" • ").append(place(g.file))
        val dev = Regex("\\p{IsDevanagari}")
        if ((g.seen.isNotBlank() && !dev.containsMatchIn(g.seen)) || (g.want.isNotBlank() && !dev.containsMatchIn(g.want)))   // 2.73.7: Gemini lite wrote these in English on 29 Dec
            sb.append("\nकाम: ").append(g.request.lines().first().take(240))
        else sb.append("\nअभी: ").append(g.seen.ifBlank { "—" }.take(160)).append("\nचाहिए: ").append(g.want.ifBlank { "—" }.take(160))
        if (g.more.isNotBlank()) sb.append("\nदूसरी बात (").append(g.more.take(80)).append(") इसके बाद अलग से करेंगे।")
        sb.append("\nशुरू करूँ? ग़लत समझा हो तो 'नहीं, …' लिखकर सही बात बताइए, मैं याद रखूँगा।")
        return sb.toString()
    }

    fun lockText(g: Got, text: String): String =
        if (SelfEdit.ruleAsk(text) || SelfEdit.ruleAsk(g.request)) "🔒 यह सौदे के नियम या Demo/Delta जैसा बदलाव लगता है (" + text.trim().take(60) + "). ऐसे बदलाव फ़ोन से नहीं होते; Claude से कहिए।"
        else Plain.more("🔒 यह जगह (" + (if (g.file.isBlank()) "यह पेज" else place(g.file)) + ") अभी फ़ोन से नहीं बदलती। अभी सिर्फ़ रिपोर्ट और कुछ दिखने वाले पेज बदलते हैं; इसे Claude से कहिए।", g.file)

    const val SYS = "You read a phone owner's spoken Hindi and return one JSON object only. Never invent files. Prefer asking one short question over guessing."

    data class Result(val got: Got?, val who: String, val error: String?, val oldNote: String = "")

    /** the AI that reads the job: Gemini first (best Hindi), then NVIDIA, Groq, OpenRouter (free). */
    fun askAi(prompt: String, gem: String, nv: String, groq: String, or: String): Pair<Got?, String> = askWith(prompt, gem, nv, groq, or) { parse(it) }

    /** one prompt through the free models in order; the first answer that [read] accepts wins. */
    fun <T> askWith(prompt: String, gem: String, nv: String, groq: String, or: String, read: (String) -> T?): Pair<T?, String> {
        val h = listOf(ChatTurn("user", prompt))
        val tries = ArrayList<Pair<String, () -> AiAnswer>>()
        // trial 25 Dec on GitHub: NVIDIA answered all 20 in 15-22 s once its thinking was capped; Gemini timed out (60 s) or was busy (503), then its day's limit ran out
        if (nv.isNotBlank()) tries.add("NVIDIA" to { AiClient.nvidia(nv, h, SYS, AiClient.NVIDIA_MODEL, maxTokens = 4000, thinkBudget = 800) })
        if (gem.isNotBlank()) {
            tries.add("Gemini lite" to { AiClient.geminiSys(gem, prompt, SYS, "gemini-flash-lite-latest", 0, 30000) })
            tries.add("Gemini" to { AiClient.geminiSys(gem, prompt, SYS, AiClient.DEFAULT_MODEL, 512, 45000) })
        }
        if (groq.isNotBlank()) tries.add("Groq" to { Groq.ask(groq, h, SYS) })
        if (or.isNotBlank()) tries.add("OpenRouter" to { OpenRouter.ask(or, h, SYS) })
        val fails = ArrayList<String>()
        for ((who, f) in tries) {
            val a = try { f() } catch (e: Exception) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            val g = if (a.error == null) read(a.text) else null
            if (g != null) return g to who
            fails.add(who + ": " + (a.error ?: "JSON नहीं").take(40))
        }
        return null to fails.joinToString("; ")
    }

    val LOCK_NOTE = "BK changes from the phone are allowed only in these files: " + BkGuide.ALLOW.joinToString() +
        ". Trade rules (stop, target, lot, orders), Demo/Delta, records and the server updater are never changed from the phone."

    /** 2.73.1: words the owner's projects use, for reading dictated text (general names only: this list is in a public repo). */
    val PROJECT_WORDS = listOf("BOT KING V3 (बोट किंग वर्जन 3)", "4G AI", "TV ऐप", "सर्वर रिपोर्ट / पूरी रिपोर्ट", "रिपोर्ट की लाइनें: India VIX, 1-मिनट कैंडल, भाव, सिम्युलेटर, NT, W3, WS, RAM, UP, CS, EP",
        "None (कोड में मान न होने पर छपता है)", "NIFTY, BANKNIFTY, SENSEX, BSE", "क्रिप्टो पेज, सुबह 09:31 वाला पेज, होम पेज, Demo / Delta पेज", "GitHub, CI, OpenRouter, Gemini, NVIDIA, Dhan")

    fun voicePrompt(guesses: List<String>, hints: List<String>): String {
        val sb = StringBuilder()
        sb.append("The owner dictated one message in Hindi on a phone. Speech-to-text often turns the owner's project words into ordinary Hindi words that sound alike ")
        sb.append("(for example 'BOT KING' written as 'बोट किंग' or 'हॉट किंग'). Below are the phone's guesses, best first, and the words the owner's projects use.\n")
        sb.append("Write the sentence the owner most likely said, in Hindi with the project words in their real spelling. Change a word only when the project words and the rest of the sentence make the reading clearly better; ")
        sb.append("an ordinary sentence about ordinary things stays exactly as it is. If two readings are equally likely, say so.\n\nPhone's guesses:\n")
        guesses.take(5).forEachIndexed { i, g -> sb.append(i + 1).append(". ").append(g.trim().take(400)).append("\n") }
        sb.append("\nProject words:\n").append(PROJECT_WORDS.joinToString("\n") { "- $it" }).append("\n")
        if (hints.isNotEmpty()) sb.append("Word memory (hints):\n").append(hints.joinToString("\n") { "- $it" }).append("\n")
        sb.append("\nAnswer JSON only: {\"heard\":\"the likely sentence\",\"sure\":true|false,\"other\":\"a second reading or empty\"}")
        return sb.toString()
    }

    data class Heard(val text: String, val sure: Boolean, val other: String)

    fun parseHeard(raw: String): Heard? = try {
        val o = JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
        val h = o.optString("heard").trim()
        if (h.isEmpty()) null else Heard(h.take(500), o.optBoolean("sure", false), o.optString("other").trim().take(300))
    } catch (e: Exception) { null }

    /** the whole step: word memory, code search in the named app(s), one AI call, the app's own checks.
     *  2.73.1: [voice] = the phone's guesses when the message was dictated: first one AI call reads the likely sentence from all of them. */
    fun understand(gh: String, gem: String, nv: String, groq: String, or: String, text0: String, voice: List<String>? = null, say: (String) -> Unit): Result {
        var text = text0
        var heard = ""
        if (!voice.isNullOrEmpty()) {
            say("⏱ बोली हुई बात को सही शब्दों में पढ़ रहा")
            val (h, _) = askWith(voicePrompt(listOf(text0) + voice.filter { it.trim() != text0.trim() }, hints(text0)), gem, nv, groq, or) { parseHeard(it) }
            if (h != null) {
                if (!h.sure && h.other.isNotBlank() && h.other != h.text)
                    return Result(Got("NONE", "ask", "", "", "", "", "मैंने आपकी बोली दो तरह से पढ़ी: '" + h.text.take(120) + "' या '" + h.other.take(120) + "'। कौन सी सही है? (अपने शब्दों में लिख भी सकते हैं)", "", "none", h.text), "AI", null)
                if (h.text != text0.trim()) { heard = h.text; text = h.text }
            }
        }
        val r = understandText(gh, gem, nv, groq, or, text, say)
        return if (heard.isEmpty() || r.got == null) r else r.copy(got = r.got.copy(heard = heard))
    }

    private fun understandText(gh: String, gem: String, nv: String, groq: String, or: String, text: String, say: (String) -> Unit): Result {
        if (ruleFirst(text)) return Result(Got("BK", "locked", "", "", "", "", "", "", "none"), "ऐप", null)
        val hits = LinkedHashMap<String, List<Hit>>()
        var bkFiles: Set<String> = emptySet()
        if (gh.isNotBlank()) for (tg in targets(text)) {
            val t = when (tg) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
            say("⏱ " + appName(tg) + " के कोड में आपके शब्द खोज रहा")
            val files = SelfEdit.filesOf(gh, t)
            if (tg == "BK") bkFiles = files.keys
            hits[tg] = codeHits(files, text)
        }
        say("⏱ आपकी बात समझ रहा (AI से एक छोटा सवाल)")
        val (g, who) = askAi(prompt(text, hints(text), hits, "", LOCK_NOTE), gem, nv, groq, or)
        if (g == null) return Result(null, who, who)
        return Result(check(g, text, bkFiles), who, null)
    }
}
