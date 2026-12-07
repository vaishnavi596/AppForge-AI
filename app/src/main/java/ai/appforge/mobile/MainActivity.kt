package ai.appforge.mobile

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * AppForge AI 1.3 — dark compact UI + a 4-layer answer chain:
 * 1 हल-किताब (own rules) → 2 याद (saved answers) → 3 नेट (free web look-up) → 4 AI (Gemini; Claude later).
 */
class MainActivity : Activity() {
    companion object {
        const val VERSION = "1.3.0"
        const val BG = 0xFF0B1622.toInt()
        const val PANEL = 0xFF13293A.toInt()
        const val PANEL2 = 0xFF1B3A4F.toInt()
        const val GOLD = 0xFFE9B949.toInt()
        const val TEXT = 0xFFEAF1F6.toInt()
        const val MUTED = 0xFFA9BBC5.toInt()
        const val GREEN = 0xFF16C784.toInt()
        const val RED = 0xFFFF7890.toInt()
    }

    private val prefs by lazy { getSharedPreferences("appforge_owner", Context.MODE_PRIVATE) }
    private val secrets by lazy { SecretBox(prefs) }
    private val notebook by lazy { Notebook(prefs) }
    private lateinit var content: LinearLayout

    /** One chat line: role user/model, src = rules/memory/web/ai/info, q = the question it answers. */
    data class Msg(val role: String, val text: String, val src: String = "", val q: String = "")

    private val chat = mutableListOf<Msg>()
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var chatInput: EditText? = null
    private var busy = false
    private val voiceRequest = 41

    private fun projects(): MutableSet<String> =
        prefs.getStringSet("projects", setOf("Global TV Hub", "Voting King V3"))!!.toMutableSet()

    private fun selectedProject(): String =
        prefs.getString("selected_project", projects().firstOrNull() ?: "Global TV Hub")!!

    private fun saveProjects(items: Set<String>) = prefs.edit().putStringSet("projects", items).apply()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        if (!prefs.contains("projects")) saveProjects(setOf("Global TV Hub", "Voting King V3"))
        if (!prefs.contains("selected_project")) prefs.edit().putString("selected_project", "Voting King V3").apply()
        loadChat()
        renderHome()
    }

    @Deprecated("plain Activity back handling")
    override fun onBackPressed() {
        if (prefs.getString("screen", "home") != "home") renderHome() else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ---------------- small UI kit (dark, compact) ----------------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, stroke: Int? = null, r: Int = 10): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun label(value: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(0, dp(3), 0, dp(3))
            setTextIsSelectable(true)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun action(text: String, primary: Boolean = false, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            setTextColor(if (primary) BG else GOLD)
            background = rounded(if (primary) GOLD else PANEL, if (primary) null else GOLD)
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, dp(3), dp(6), dp(3))
            layoutParams = lp
            setOnClickListener { onClick() }
        }

    private fun field(hintText: String, lines: Int = 1): EditText = EditText(this).apply {
        hint = hintText
        setHintTextColor(MUTED)
        setTextColor(TEXT)
        textSize = 14f
        minLines = lines
        gravity = Gravity.TOP or Gravity.START
        background = rounded(PANEL, PANEL2)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }

    private fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    private fun header(title: String, sub: String): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PANEL)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        val name = label("⚡ $title", 20f, GOLD, true)
        name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        bar.addView(row(name, label("v$VERSION", 12f, MUTED)))
        if (sub.isNotEmpty()) bar.addView(label(sub, 12f, MUTED))
        return bar
    }

    private fun base(title: String, sub: String, screen: String) {
        prefs.edit().putString("screen", screen).apply()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        root.addView(header(title, sub))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(16))
        }
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(content)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        root.addView(scroll)
        setContentView(root)
    }

    private fun card(stroke: Int? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(PANEL, stroke, 10)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(4), 0, dp(4))
        layoutParams = lp
    }

    private fun tile(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.background = rounded(PANEL, PANEL2, 12)
        t.setPadding(dp(12), dp(12), dp(12), dp(12))
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        t.layoutParams = lp
        t.addView(TextView(this).apply { text = icon; textSize = 24f })
        t.addView(TextView(this).apply { text = title; textSize = 15f; setTextColor(GOLD); setTypeface(typeface, Typeface.BOLD) })
        t.addView(TextView(this).apply { text = sub; textSize = 11f; setTextColor(MUTED) })
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    private fun spacer(): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    // ---------------- home ----------------
    private fun renderHome() {
        base("AppForge AI", "प्रोजेक्ट: ${selectedProject()} • AI: ${if (secrets.has("gemini")) "Gemini ✓" else "चाबी नहीं"}", "home")
        content.addView(row(
            tile("🗨", "AI चैट", "हल-किताब → याद → नेट → AI") { renderChat() },
            tile("📋", "रिपोर्ट जाँच", "BOT KING रिपोर्ट चिपकाएँ") { renderReportCheck() }))
        content.addView(row(
            tile("📒", "याद (नोटबुक)", "${notebook.all().size} सेव जवाब") { renderNotebook() },
            tile("📁", "प्रोजेक्ट", "${projects().size} प्रोजेक्ट") { renderProjects() }))
        content.addView(row(
            tile("⚙", "AI सेटिंग", "चाबी • मॉडल • नेट") { renderAiSettings() },
            tile("🛡", "नीति", "मालिक की अनुमतियाँ") { renderPolicies() }))
        content.addView(row(tile("🩺", "ऐप रिपोर्ट", "देखें / कॉपी") { showReport() }, spacer()))
        content.addView(label("सुरक्षा: कोड बदलना, सर्वर कमांड, डेटा हटाना और deploy बिना मालिक की मंज़ूरी के नहीं होते।", 11f, MUTED))
    }

    // ---------------- chat: the 4-layer answer chain ----------------
    private fun loadChat() {
        chat.clear()
        try {
            val arr = JSONArray(prefs.getString("chat_v2", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                chat.add(Msg(o.getString("r"), o.getString("t"), o.optString("s"), o.optString("q")))
            }
        } catch (e: Exception) {
            chat.clear()
        }
    }

    private fun saveChat() {
        val arr = JSONArray()
        chat.takeLast(60).forEach { arr.put(JSONObject().put("r", it.role).put("t", it.text).put("s", it.src).put("q", it.q)) }
        prefs.edit().putString("chat_v2", arr.toString()).apply()
    }

    private fun srcLabel(src: String): String = when (src) {
        "rules" -> "📘 हल-किताब"
        "memory" -> "📒 याद"
        "web" -> "🌐 नेट"
        "ai" -> "🤖 AI"
        else -> "ℹ"
    }

    private fun bubble(m: Msg): View {
        val mine = m.role == "user"
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = rounded(if (mine) PANEL2 else PANEL, if (mine) GOLD else null, 12)
        box.setPadding(dp(10), dp(8), dp(10), dp(8))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(if (mine) dp(36) else 0, dp(4), if (mine) 0 else dp(24), dp(4))
        box.layoutParams = lp
        if (!mine) box.addView(label(srcLabel(m.src), 11f, GOLD, true))
        box.addView(label(m.text, 14f, if (m.src == "info") MUTED else TEXT))
        if (!mine && m.q.isNotEmpty()) {
            val btns = row()
            if (m.src == "ai" || m.src == "web") btns.addView(action("📌 याद रखो") {
                notebook.add(m.q, m.text)
                toast("याद में सेव हुआ")
            })
            if (m.src != "ai") btns.addView(action("🤖 AI से पूछें") { askAi(m.q) })
            box.addView(btns)
        }
        return box
    }

    private fun renderChat() {
        prefs.edit().putString("screen", "chat").apply()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        val top = header("AI चैट", "पहले हल-किताब → याद → नेट; ज़रूरत पर AI")
        top.addView(row(action("← होम") { renderHome() }, action("⚙") { renderAiSettings() },
            action("🧹 नई बात") {
                chat.clear()
                saveChat()
                renderChat()
            }))
        root.addView(top)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(10), dp(6), dp(10), dp(6))
        if (chat.isEmpty()) box.addView(label("कुछ भी पूछें, या BOT KING की रिपोर्ट चिपकाएँ — पहले ऐप खुद हल ढूँढेगा।", 13f, MUTED))
        chat.forEach { box.addView(bubble(it)) }
        val scroll = ScrollView(this)
        scroll.addView(box)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        root.addView(scroll)
        val input = field("यहाँ लिखें या 🎤 दबाकर बोलें…")
        input.maxLines = 5
        input.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val bottom = row(input, action("🎤") { startVoice() }, action("➤", true) { send() })
        bottom.setPadding(dp(8), dp(6), dp(8), dp(8))
        bottom.setBackgroundColor(PANEL)
        root.addView(bottom)
        chatBox = box
        chatScroll = scroll
        chatInput = input
        setContentView(root)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun add(m: Msg) {
        chat.add(m)
        saveChat()
        chatBox?.addView(bubble(m))
        chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun send() {
        val input = chatInput ?: return
        val text = input.text.toString().trim()
        if (text.isEmpty() || busy) return
        input.setText("")
        add(Msg("user", text))
        // 1. own rules: a pasted BOT KING report, or a known question
        if (Playbook.isBotKingReport(text)) {
            val f = Playbook.readReport(text)
            add(Msg("model", f.joinToString("\n\n") { "${it.level} ${it.title}\n→ ${it.fix}" }, "rules", "BOT KING रिपोर्ट की जाँच"))
            return
        }
        val rule = Playbook.answer(text)
        if (rule != null) {
            add(Msg("model", rule.first + "\n" + rule.second, "rules", text))
            return
        }
        // 2. own memory
        val saved = notebook.find(text)
        if (saved != null) {
            add(Msg("model", saved.a + "\n\n(याद में सेव सवाल: " + saved.q + ")", "memory", text))
            return
        }
        // 3. free web look-up, then 4. AI
        busy = true
        val waiting = label("🌐 नेट पर ढूँढ रहा हूँ…", 12f, MUTED)
        chatBox?.addView(waiting)
        val useWeb = prefs.getBoolean("free_web", true)
        Thread {
            val hit = if (useWeb) WebLookup.lookup(text) else null
            runOnUiThread {
                chatBox?.removeView(waiting)
                busy = false
                if (hit != null) {
                    val src = if (hit.url.isNotEmpty()) "\n\nस्रोत: " + hit.title + " — " + hit.url else ""
                    add(Msg("model", hit.text + src, "web", text))
                } else if (prefs.getBoolean("auto_ai", true)) {
                    askAi(text)
                } else {
                    add(Msg("model", "हल-किताब, याद और नेट में सीधा जवाब नहीं मिला।", "info", text))
                }
            }
        }.start()
    }

    private fun askAi(question: String) {
        if (busy) return
        val key = secrets.get("gemini")
        if (key.isNullOrBlank()) {
            add(Msg("model", "AI के लिए पहले ⚙ AI सेटिंग में Gemini चाबी सेव करें।", "info"))
            return
        }
        busy = true
        val waiting = label("🤖 AI सोच रहा है…", 12f, MUTED)
        chatBox?.addView(waiting)
        chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        val model = prefs.getString("ai_model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
        val web = prefs.getBoolean("ai_web", true)
        val history = chat.filter { it.role == "user" || it.src == "ai" }
            .map { ChatTurn(if (it.role == "user") "user" else "model", it.text) }.toMutableList()
        if (history.lastOrNull()?.text != question) history.add(ChatTurn("user", question))
        Thread {
            val ans = AiClient.ask(key, model, history, web)
            runOnUiThread {
                busy = false
                chatBox?.removeView(waiting)
                if (ans.error != null) {
                    add(Msg("model", "⚠ " + ans.error, "info"))
                } else {
                    val src = if (ans.sources.isEmpty()) "" else "\n\nस्रोत:\n" + ans.sources.joinToString("\n") { "• " + it.first + " — " + it.second }
                    add(Msg("model", ans.text + src, "ai", question))
                }
            }
        }.start()
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलिए…")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, voiceRequest)
        } catch (e: Exception) {
            toast("इस फ़ोन में बोलकर लिखना उपलब्ध नहीं")
        }
    }

    @Deprecated("plain Activity result handling")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == voiceRequest && resultCode == RESULT_OK) {
            val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            val f = chatInput ?: return
            f.setText((f.text.toString() + " " + said).trim())
            f.setSelection(f.text.length)
        }
    }

    // ---------------- BOT KING report check (layer 1 only, no internet) ----------------
    private fun renderReportCheck() {
        base("रिपोर्ट जाँच", "BOT KING → Options → ऑर्डर डैशबोर्ड → नीचे 'मार्केट जाँच' → 'कॉपी करें' → यहाँ चिपकाएँ", "report_check")
        val input = field("रिपोर्ट यहाँ चिपकाएँ…", 6)
        content.addView(input)
        val out = LinearLayout(this)
        out.orientation = LinearLayout.VERTICAL
        val check = action("🔍 जाँचें", true) {
            out.removeAllViews()
            val text = input.text.toString()
            if (text.isBlank()) {
                toast("पहले रिपोर्ट चिपकाएँ")
            } else {
                Playbook.readReport(text).forEach { f ->
                    val c = card()
                    val color = if (f.level == "❌") RED else if (f.level == "✅") GREEN else GOLD
                    c.addView(label(f.level + " " + f.title, 14f, color, true))
                    c.addView(label("→ " + f.fix, 13f))
                    out.addView(c)
                }
            }
        }
        val paste = action("📥 चिपकाएँ") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cb.primaryClip
            input.setText(if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else "")
        }
        content.addView(row(check, paste, action("← होम") { renderHome() }))
        content.addView(out)
    }

    // ---------------- notebook (layer 2) ----------------
    private fun renderNotebook() {
        base("याद (नोटबुक)", "AI/नेट के अच्छे जवाब '📌 याद रखो' से यहाँ आते हैं; अगली बार ऐप पहले यहीं ढूँढता है", "notebook")
        content.addView(row(action("+ खुद जोड़ें", true) { addNoteDialog() }, action("← होम") { renderHome() }))
        val items = notebook.all().reversed()
        if (items.isEmpty()) content.addView(label("अभी कुछ सेव नहीं है।", 13f, MUTED))
        items.forEach { e ->
            val c = card()
            c.addView(label("❓ " + e.q, 13f, GOLD, true))
            c.addView(label(e.a.take(600), 13f))
            c.addView(action("हटाएँ") {
                notebook.remove(e.q)
                renderNotebook()
            })
            content.addView(c)
        }
    }

    private fun addNoteDialog() {
        val q = field("सवाल (जैसे: अपडेट नहीं लगा तो क्या करें)")
        val a = field("जवाब", 3)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), 0)
        box.addView(q)
        box.addView(a)
        AlertDialog.Builder(this).setTitle("याद में जोड़ें").setView(box)
            .setNegativeButton("रद्द") { _, _ -> }
            .setPositiveButton("सेव") { _, _ ->
                if (q.text.isNotBlank() && a.text.isNotBlank()) {
                    notebook.add(q.text.toString(), a.text.toString())
                    renderNotebook()
                }
            }.show()
    }

    // ---------------- settings ----------------
    private fun check(key: String, title: String, def: Boolean): CheckBox = CheckBox(this).apply {
        text = title
        textSize = 14f
        setTextColor(TEXT)
        isChecked = prefs.getBoolean(key, def)
        setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
    }

    private fun renderAiSettings() {
        base("AI सेटिंग", "चाबी इसी फ़ोन के ताले (Android Keystore) में • APK या GitHub कोड में नहीं जाती", "ai_settings")
        val has = secrets.has("gemini")
        content.addView(label("AI सेवा: Gemini (मुफ़्त स्तर) • Claude बाद में", 14f, GOLD, true))
        content.addView(label("स्थिति: चाबी " + (if (has) "सेव है ✓" else "नहीं है"), 13f, if (has) GREEN else RED))
        val keyField = field(if (has) "चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "Gemini चाबी (AIza...) यहाँ चिपकाएँ")
        keyField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        content.addView(keyField)
        content.addView(label("मॉडल (आम तौर पर न बदलें):", 12f, MUTED))
        val modelField = field("मॉडल")
        modelField.setText(prefs.getString("ai_model", AiClient.DEFAULT_MODEL))
        content.addView(modelField)
        content.addView(check("free_web", "पहले मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia)", true))
        content.addView(check("auto_ai", "कहीं हल न मिले तो अपने-आप AI से पूछें", true))
        content.addView(check("ai_web", "AI जवाब में Google नेट-सर्च इस्तेमाल करे", true))
        val save = action("सेव करें", true) {
            val k = keyField.text.toString().trim()
            if (k.isNotEmpty()) secrets.put("gemini", k)
            prefs.edit().putString("ai_model", modelField.text.toString().trim().ifEmpty { AiClient.DEFAULT_MODEL })
                .putString("ai_provider", "Gemini").apply()
            toast(if (secrets.has("gemini")) "सेव हुआ • चाबी ताले में" else "सेव हुआ • चाबी अभी नहीं डाली")
            renderAiSettings()
        }
        val remove = action("चाबी हटाएँ") {
            secrets.put("gemini", "")
            toast("चाबी हटा दी")
            renderAiSettings()
        }
        content.addView(row(save, remove))
        val studio = action("मुफ़्त चाबी (aistudio)") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            } catch (e: Exception) {
                toast("ब्राउज़र नहीं खुला")
            }
        }
        content.addView(row(studio, action("AI चैट") { renderChat() }, action("← होम") { renderHome() }))
    }

    // ---------------- projects / policies / app report ----------------
    private fun renderProjects() {
        base("प्रोजेक्ट", "प्रोजेक्ट इसी फ़ोन में सेव होते हैं", "projects")
        content.addView(row(action("+ नया प्रोजेक्ट", true) { addProjectDialog() }, action("← होम") { renderHome() }))
        projects().sorted().forEach { p ->
            val on = p == selectedProject()
            val c = card(if (on) GOLD else null)
            c.orientation = LinearLayout.HORIZONTAL
            c.gravity = Gravity.CENTER_VERTICAL
            val name = label((if (on) "✓ " else "") + p, 15f, if (on) GOLD else TEXT, on)
            name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            c.addView(name)
            if (!on) c.addView(action("चुनें") {
                prefs.edit().putString("selected_project", p).apply()
                renderProjects()
            })
            content.addView(c)
        }
    }

    private fun addProjectDialog() {
        val f = field("जैसे: मेरा नया Android ऐप")
        val box = LinearLayout(this)
        box.setPadding(dp(16), dp(8), dp(16), 0)
        box.addView(f)
        AlertDialog.Builder(this).setTitle("नया प्रोजेक्ट").setView(box)
            .setNegativeButton("रद्द") { _, _ -> }
            .setPositiveButton("जोड़ें") { _, _ ->
                val name = f.text.toString().trim()
                if (name.isNotEmpty()) {
                    val items = projects()
                    if (items.add(name)) {
                        saveProjects(items)
                        prefs.edit().putString("selected_project", name).apply()
                    }
                    renderProjects()
                } else {
                    toast("नाम खाली नहीं हो सकता")
                }
            }.show()
    }

    private fun renderPolicies() {
        base("मालिक की नीति", "ये सेटिंग इस फ़ोन पर लागू हैं", "policies")
        content.addView(check("policy.research", "नेट से जानकारी जुटाने की अनुमति", true))
        content.addView(check("policy.build", "Build चलाने की अनुमति", true))
        content.addView(check("policy.test", "Tests चलाने की अनुमति", true))
        content.addView(check("policy.repo_read", "Repository पढ़ने की अनुमति", true))
        content.addView(label("हमेशा मालिक की मंज़ूरी ज़रूरी:", 14f, GOLD, true))
        content.addView(label("• Repository में कोड लिखना / बदलना\n• सर्वर कमांड चलाना\n• Production deploy / release\n• डेटा या फ़ाइलें हटाना", 13f))
        content.addView(action("← होम") { renderHome() })
    }

    private fun appReport(): String = listOf(
        "AppForge AI - Diagnostic Report",
        "App version: $VERSION (dark UI + 4-layer answers)",
        "Package: ai.appforge.mobile • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
        "Project: ${selectedProject()}",
        "AI: ${prefs.getString("ai_provider", "Gemini")} • model ${prefs.getString("ai_model", AiClient.DEFAULT_MODEL)} • key saved: ${if (secrets.has("gemini")) "yes" else "no"}",
        "Layers: rules on • memory ${notebook.all().size} entries • free web ${prefs.getBoolean("free_web", true)} • auto AI ${prefs.getBoolean("auto_ai", true)} • AI web search ${prefs.getBoolean("ai_web", true)}",
        "Chat lines saved: ${chat.size}",
        "Not yet: GitHub editing, server commands, Claude provider",
        "No passwords, API keys or tokens are included in this report."
    ).joinToString("\n")

    private fun showReport() {
        base("ऐप रिपोर्ट", "टेक्स्ट दबाकर चुनें, या एक टैप में कॉपी करें", "app_report")
        content.addView(label(appReport(), 13f))
        val copy = action("📋 कॉपी करें", true) {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("AppForge AI report", appReport()))
            toast("रिपोर्ट कॉपी हो गई")
        }
        content.addView(row(copy, action("← होम") { renderHome() }))
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
