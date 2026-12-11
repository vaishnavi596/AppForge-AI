package ai.appforge.mobile.core

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import ai.appforge.mobile.CoreApi
import ai.appforge.mobile.ShellInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * AppForge AI 1.3 — dark compact UI + a 4-layer answer chain:
 * 1 हल-किताब (own rules) → 2 याद (saved answers) → 3 नेट (free web look-up) → 4 AI (Gemini; Claude later).
 */
class AppCore(private val act: Activity) : ContextWrapper(act), CoreApi {
    companion object {
        const val VERSION = "2.40.0"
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
    private val review by lazy { SelfReview(prefs) }
    private fun topicOf(q: String): String = when {
        Regex("बॉट|बोट|\\bbot|किंग|king|वर्किंग|\\bv3\\b|सिम|सर्वर", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "BOT KING"
        Regex("टीवी|\\btv\\b|हब|\\bhub\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "TV ऐप"
        Regex("4g|ऐप|app|ओटा|ota|कोड|ci\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "4G AI"
        else -> "आम"
    }
    private val notebook by lazy { Notebook(prefs).also { nb -> nb.onChange = { MemorySync.schedule({ secrets.get("github") ?: "" }, nb) } } }
    private lateinit var content: LinearLayout

    /** One chat line: role user/model, src = rules/memory/web/ai/info, q = the question it answers. */
    data class Msg(val role: String, val text: String, val src: String = "", val q: String = "")

    private val chat = mutableListOf<Msg>()
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var chatInput: EditText? = null
    private var busy = false
    private val voiceRequest = 41
    private val imgRequest = 42
    private val camRequest = 43   // 2.40.0: photo from the phone's own camera app
    private val vidRequest = 44   // 2.40.0: video from the phone's own camera app
    @Volatile private var examLast: Exam.Result? = null
    @Volatile private var pendingImgSmall: String = ""   // 2.28.0: the same picture, small enough for NVIDIA's inline limit
    @Volatile private var pendingImg: String? = null   // 2.27.0: a picked picture (JPEG, base64) waiting for the question
    private val ui = Handler(Looper.getMainLooper())
    private var bkTimer: Runnable? = null
    private var bkBusy = false

    private fun projects(): MutableSet<String> =
        prefs.getStringSet("projects", setOf("Global TV Hub", "BOT KING V3"))!!.toMutableSet()

    private fun selectedProject(): String =
        prefs.getString("selected_project", projects().firstOrNull() ?: "Global TV Hub")!!

    private fun saveProjects(items: Set<String>) = prefs.edit().putStringSet("projects", items).apply()

    // ---- the Activity the shell owns: thin delegates so the screens below stay as they were ----
    private val window get() = act.window
    private fun setContentView(v: View) = act.setContentView(v)
    private fun runOnUiThread(r: () -> Unit) = act.runOnUiThread { r() }
    @Suppress("DEPRECATION")
    private fun startActivityForResult(i: Intent, code: Int) = act.startActivityForResult(i, code)

    override fun start() {
        window.statusBarColor = BG
        window.navigationBarColor = BG
        try {   // 2.21.0: the old mis-named default project becomes BOT KING V3
            val ps = prefs.getStringSet("projects", null)
            if (ps != null && ps.contains("Voting King V3")) saveProjects(ps.map { if (it == "Voting King V3") "BOT KING V3" else it }.toSet())
            if (prefs.getString("selected_project", "") == "Voting King V3") prefs.edit().putString("selected_project", "BOT KING V3").apply()
        } catch (e: Exception) { }
        if (!prefs.contains("projects")) saveProjects(setOf("Global TV Hub", "BOT KING V3"))
        if (!prefs.contains("selected_project")) prefs.edit().putString("selected_project", "BOT KING V3").apply()
        AiClient.nvModel = prefs.getString("nv_model", AiClient.NVIDIA_MODEL) ?: AiClient.NVIDIA_MODEL
        AiClient.nvFallbackOn = prefs.getBoolean("nv_fallback", true)
        try {   // 2.18.0: the tool loop waits while the app is in the background
            act.application.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(a: Activity) { Agent.inForeground = true }
                override fun onActivityPaused(a: Activity) { Agent.inForeground = false }
                override fun onActivityCreated(a: Activity, s: android.os.Bundle?) {}
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, s: android.os.Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
        } catch (e: Exception) { }
        Thread { try { AiClient.nvidiaCheckAvailable(secrets.get("nvidia") ?: "") } catch (e: Exception) { } }.start()
        RepoTools.extra = RepoTools.parseExtra(prefs.getString("extra_repos", "") ?: "")
        try { val j = org.json.JSONObject(prefs.getString("nv_speed", "{}") ?: "{}"); AiClient.nvSpeed = j.keys().asSequence().associateWith { j.getDouble(it) } } catch (e: Exception) { }
        loadChat()
        try { Knowledge.init(filesDir); Thread { try { if (Knowledge.refresh()) runOnUiThread { try { renderHome() } catch (e: Exception) { } } } catch (e: Exception) { } }.start() } catch (e: Exception) { }   // 2.37.0: own knowledge packs
        try { seedMemory() } catch (e: Exception) { }
        Thread {   // 2.40.0: a self-made change is examined once its new code runs; marks lower -> it is undone
            try {
                var n = 0
                while (Knowledge.count() == 0 && n < 30) { Thread.sleep(2000L); n++ }
                Guard.checkAfterUpdate(prefs, secrets.get("github") ?: "", VERSION)
            } catch (e: Throwable) { }
        }.start()
        Thread { try { MemorySync.restore(secrets.get("github") ?: "", notebook) } catch (e: Exception) { }
            try {   // 2.20.0: empty chat after a reinstall -> bring the backed-up conversation back
                if (chat.isEmpty()) { val js = MemorySync.chatRestore(secrets.get("github") ?: ""); if (js.length > 2) runOnUiThread { try { prefs.edit().putString("chat_v2", js).apply(); loadChat(); renderHome() } catch (e: Exception) { } } }
            } catch (e: Exception) { }
            try { val last = prefs.getLong("compact_at", 0L); if (System.currentTimeMillis() - last > 7L * 86400000) { notebook.compactWeekly(); prefs.edit().putLong("compact_at", System.currentTimeMillis()).apply() } } catch (e: Exception) { }
            try { notebook.purgeBad() } catch (e: Exception) { }
            try { review.daily(secrets.get("nvidia") ?: "", notebook) } catch (e: Exception) { } }.start()
        renderHome()
    }

    override fun onBack(): Boolean {
        if (prefs.getString("screen", "home") != "home") { renderHome(); return true }
        return false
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
        if (screen != "botking") stopBkTimer()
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
        fitInsets(root)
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
    /** 1.5.1: edge-to-edge (target 35) - keep the title below the status bar and the typing box above the keyboard. */
    private fun fitInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, ins ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
        root.requestApplyInsets()
    }

    private fun renderHome() {
        base("AppForge AI", "प्रोजेक्ट: ${selectedProject()} • AI: ${if (secrets.has("gemini")) "Gemini ✓" else "चाबी नहीं"}", "home")
        content.addView(row(
            tile("🗨", "AI चैट", "हल-किताब → याद → नेट → AI") { renderChat() },
            tile("📋", "रिपोर्ट जाँच", "BOT KING रिपोर्ट चिपकाएँ") { renderReportCheck() }))
        content.addView(row(
            tile("📒", "याद (नोटबुक)", "${notebook.all().size} सेव जवाब • ${MemorySync.status} • ${Knowledge.status}") { renderNotebook() },
            tile("📁", "प्रोजेक्ट", "${projects().size} प्रोजेक्ट") { renderProjects() }))
        content.addView(row(
            tile("⚙", "AI सेटिंग", "चाबी • मॉडल • नेट") { renderAiSettings() },
            tile("🛡", "नीति", "मालिक की अनुमतियाँ") { renderPolicies() }))
        content.addView(row(
            tile("👑", "BOT KING निगरानी", if (secrets.has("botking")) "जुड़ा • सर्वर, CI, सुधार" else "मोबाइल + PIN से जोड़ें") { renderBotKing() },
            tile("🩺", "ऐप रिपोर्ट", "देखें / कॉपी") { showReport() }))
        content.addView(row(
            tile("📓", "जर्नल और सारांश", "काम पढ़ें • सारांश • अपना नोट लिखें") { renderJournal() },
            tile("🩺", "डॉक्टर", "संस्करण • नया कोड • एरर") { renderDoctor() }))
        content.addView(row(
            tile("🔧", "CI स्थिति", "दोनों रेपो के वर्कफ़्लो • फेल स्टेप • मदद-पैकेज") { renderCi() },
            tile("🆘", "मदद-पैकेज", "अटके काम की जानकारी कॉपी करें") { copyHelpPack() }))
        content.addView(row(
            tile("📝", "परीक्षा", examTileText()) { renderExam() },
            tile("📷", "कैमरा से पढ़ो", "फ़ोटो • वीडियो → पढ़कर याद में") { renderChat(); capturePhoto() }))
        content.addView(label("सुरक्षा: कोड बदलना, सर्वर कमांड, डेटा हटाना और deploy बिना मालिक की मंज़ूरी के नहीं होते।", 11f, MUTED))
    }

    // ---------------- chat: the 4-layer answer chain ----------------
    /** 2.20.0: starter knowledge so the AI starts useful (added once; the owner can delete any of it in the Notebook). */
    private fun seedMemory() {
        if (prefs.getInt("seed_v", 0) >= 1) return
        val s = listOf(
            "मालिक कौन/भाषा" to "मालिक हिंदी में काम करते हैं; जवाब छोटे, सरल हिंदी में, मुख्य बात पहले। कमांड और कोड कॉपी-बटन वाले कोड-ब्लॉक में दें।",
            "ऐप-बदलाव का नियम" to "छोटे-छोटे बिल्ड नहीं: सारे सुधार जमा करके एक बार। कोड सुधार OTA से फ़ोन तक जाते हैं; पूरा APK सिर्फ़ तब जब OTA से न हो सके। पहले CI जाँचें, फिर अगला क़दम।",
            "रेपो और जगहें" to "4G AI = vaishnavi596/AppForge-AI (OTA सिर्फ़ main से), BOT KING = vaishnavi596/volume-king (शाखा pilot/v1-pure-original-clone-phone-20261120), TV = vaishnavi596/tv-app, याद का निजी बैकअप = vaishnavi596/4g-ai-memory।",
            "BOT KING सर्वर" to "Oracle VM (945 MB RAM), पेपर-ट्रेडिंग, लाइव ऑर्डर बंद। सर्वर ख़ुद CI-पास कोड से अपडेट होता है। निजी डेटा-फ़ोल्डर /home/opc/botking-clone-v2-private; Dhan टोकन /etc/bot-king/dhan-token।",
            "कोड/कमांड देने का तरीक़ा" to "ज़रूरत हो तो पूरा चलने-लायक़ कोड लिखें (फ़ाइल का नाम और कहाँ रखना है बताकर)। Windows पर PowerShell/CMD कमांड और सर्वर पर bash कमांड अलग-अलग कोड-ब्लॉक में, एक-एक स्टेप, और साथ में एक पंक्ति कि कमांड क्या करती है। कोई कमांड डेटा हटाने वाली हो तो साफ़ चेतावनी दें और बिना मंज़ूरी न चलवाएँ।",
            "जवाब का अनुशासन" to "पहले असली फ़ाइल/CI पढ़ें, फिर बोलें; जो नहीं पढ़ा वह साफ़ कहें। फ़ाइल:लाइन का हवाला दें। अंदाज़े को पक्की बात न बताएँ।")
        s.forEach { (q, a) -> if (notebook.all().none { it.q == q }) notebook.add(q, a) }
        prefs.edit().putInt("seed_v", 1).apply()
    }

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
        try { val js = arr.toString(); MemorySync.chatSchedule({ secrets.get("github") ?: "" }, { prefs.getString("chat_v2", js) ?: js }) } catch (e: Exception) { }
    }

    private fun srcLabel(src: String): String = when (src) {
        "rules" -> "📘 हल-किताब"
        "memory" -> "📒 याद"
        "web" -> "🌐 नेट"
        "ai" -> "🤖 AI"
        "img" -> "🎨 चित्र"
        "cam" -> "📷 कैमरा"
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
        if (m.src == "img" || m.src == "cam") {   // 2.27.0: a drawn picture; 2.40.0: a camera photo / video frame
            try {
                val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                val bmp = android.graphics.BitmapFactory.decodeFile(m.text, o)
                if (bmp != null) { val iv = ImageView(this); iv.setImageBitmap(bmp); iv.adjustViewBounds = true; iv.maxHeight = dp(380); box.addView(iv) } else box.addView(label("(चित्र की फ़ाइल नहीं मिली — फ़ोन बदलने/ऐप हटाने पर यह जाती है)", 12f, MUTED))
            } catch (e: Throwable) { box.addView(label("(चित्र खुल नहीं सका)", 12f, MUTED)) }
            val br = row()
            if (m.src == "img") br.addView(action("💾 गैलरी में सेव") { saveToGallery(m.text) })
            if (m.src == "img" && m.q.isNotEmpty()) br.addView(action("↻ दोबारा बनाओ") { if (!busy) runGenJob(m.q) })
            if (m.src == "cam" && m.q.isNotEmpty()) br.addView(label(m.q, 11f, MUTED))
            box.addView(br)
            return box
        }
        box.addView(label(m.text, 14f, if (m.src == "info") MUTED else TEXT))
        if (!mine) box.addView(action("📋 कॉपी") { copyText("AppForge", m.text) })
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

    private fun copyText(label: String, text: String) {
        val cb = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("कॉपी हो गया")
    }

    /** What a bigger AI needs when this app is stuck: the last question, the last answer, the CI state. */
    private fun copyHelpPack() {
        val q = chat.lastOrNull { it.role == "user" }?.text ?: ""
        val a = chat.lastOrNull { it.role != "user" }?.text ?: ""
        Thread {
            val ci = try { CiStatus.report(secrets.get("github") ?: "") } catch (e: Exception) { "CI नहीं मिला" }
            val pack = "AppForge AI v$VERSION — मदद चाहिए\nसवाल/काम: $q\n\nऐप का जवाब या अटकन:\n$a\n\nCI स्थिति:\n$ci\n\nकोड: github.com/vaishnavi596/AppForge-AI (core फ़ोल्डर), github.com/vaishnavi596/volume-king (backend)"
            runOnUiThread { copyText("help", pack); add(Msg("model", "🆘 मदद-पैकेज कॉपी हो गया — किसी बड़े AI में चिपकाएँ", "info")) }
        }.start()
    }

    private fun renderCi() {
        base("CI स्थिति", "GitHub वर्कफ़्लो: दोनों रेपो • ताज़ा 4-4 दौड़ें", "ci")
        val out = label("देख रहा हूँ…", 13f, TEXT)
        content.addView(out)
        var last = ""
        content.addView(row(action("🔄 फिर देखें") { renderCi() }, action("📋 कॉपी") { copyText("ci", last) }, action("🆘 मदद-पैकेज") { copyHelpPack() }))
        Thread {
            val r = try { CiStatus.report(secrets.get("github") ?: "") } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }
            last = r
            runOnUiThread { out.text = r }
        }.start()
    }

    // ---- 2.10.0/2.11.0: live work status INSIDE the chat (under the question, above the answer): spinner, who is being asked (net / Gemini / NVIDIA + model), seconds per step, stall warning ----
    @Volatile private var gen = 0
    private var selfResumed = false
    @Volatile private var stageText = ""
    @Volatile private var stageSince = 0L
    @Volatile private var workStart = 0L
    @Volatile private var usedSource = ""
    private val steps = java.util.Collections.synchronizedList(ArrayList<Pair<String, Long>>())
    private var statusRow: LinearLayout? = null
    private var statusLine: TextView? = null
    private var stepsLine: TextView? = null
    private var statusSpin: ProgressBar? = null
    private var statusRetry: Button? = null
    private var statusStop: Button? = null
    private var chatSpacer: View? = null
    private var lastUserView: View? = null
    private var tickOn = false
    private var pendingQuestion = ""

    private fun stage(t: String) {
        val now = System.currentTimeMillis()
        if (stageText.isNotEmpty() && stageText != t) steps.add(Pair(stageText, now - stageSince))
        stageText = t; stageSince = now
    }

    /** 2.26.0: the whole run as one copyable log (every step with its seconds, counts of reads / retries / timeouts / model switches), pasted into the chat after each job. */
    private fun workLog(result: String): String {
        val list = synchronized(steps) { ArrayList(steps) }
        val total = (System.currentTimeMillis() - workStart) / 1000
        fun cnt(p: String) = list.count { it.first.contains(p) }
        val sb = StringBuilder("📋 काम का लॉग (कॉपी करके भेजें)\n")
        sb.append("ऐप ").append(VERSION).append(" • ").append(java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale("hi", "IN")).format(java.util.Date(workStart))).append(" • कुल ").append(total).append(" सेकंड • ").append(result).append("\n")
        sb.append("सवाल: ").append(pendingQuestion.take(120)).append("\n")
        if (usedSource.isNotEmpty()) sb.append("जवाब का स्रोत: ").append(usedSource).append("\n")
        sb.append("गिनती: फ़ाइल/हिस्से पढ़े ").append(cnt("पढ़ रहा:")).append(" • AI को भेजे चरण ").append(list.size).append(" • नेट टूटा/फिर कोशिश ").append(cnt("नेट टूटा") + cnt("फिर कोशिश")).append(" • टाइमआउट ").append(cnt("टाइमआउट")).append(" • मॉडल बदले ").append(cnt("अगला मॉडल")).append(" • जाँच-दोबारा ").append(cnt("🔍")).append("\n")
        sb.append("चरण:\n")
        list.forEachIndexed { i, s -> sb.append(i + 1).append(". ").append(s.first.take(220)).append(" — ").append((s.second / 100) / 10.0).append("s\n") }
        return sb.toString().take(7000)
    }

    private fun stepsText(): String = synchronized(steps) { steps.takeLast(5).joinToString("  ›  ") { "✓ " + it.first + " " + (it.second / 100) / 10.0 + "s" } }

    private fun insertInChat(v: View) {
        val box = chatBox ?: return
        val sp = chatSpacer
        val idx = if (sp != null && sp.parent === box) box.indexOfChild(sp) else -1
        if (idx >= 0) box.addView(v, idx) else box.addView(v)
    }

    private fun scrollQuestionToTop() {
        val sc = chatScroll ?: return
        val v = lastUserView ?: return
        sc.postDelayed({ try { sc.smoothScrollTo(0, maxOf(0, v.top - dp(4))) } catch (e: Exception) { } }, 120)
    }

    private fun makeStatusStrip(): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.background = rounded(PANEL, GOLD, 10)
        col.setPadding(dp(10), dp(6), dp(10), dp(6))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(0), dp(4), dp(24), dp(4))
        col.layoutParams = lp
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val sp = ProgressBar(this)
        sp.layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
        val tv = label("", 12f, GOLD, true)
        tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tv.setPadding(dp(8), 0, 0, 0)
        val rb = action("↻ फिर कोशिश") { if (pendingQuestion.isNotEmpty()) { busy = false; askAi(pendingQuestion) } }
        rb.visibility = View.GONE
        val stopBtn = action("⏹ रोकें") {
            gen++   // the running thread's result is ignored from now on
            keepAlive(false)
            SelfEdit.cancel = true
            prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
            busy = false
            if (tickOn) {
                tickOn = false
                stage("")
                statusSpin?.visibility = View.GONE; statusRetry?.visibility = View.GONE; statusStop?.visibility = View.GONE
                statusLine?.setTextColor(RED); statusLine?.setPadding(0, 0, 0, 0)
                statusLine?.text = "⏹ रोक दिया • " + ((System.currentTimeMillis() - workStart) / 1000) + " सेकंड"
                stepsLine?.text = stepsText()
                try { add(Msg("model", workLog("⏹ आपने रोका"), "info")) } catch (e: Exception) { }
            }
        }
        r.addView(sp); r.addView(tv)
        val r2 = LinearLayout(this)   // 2.17.1: the buttons sit on their own row, so the status text keeps the full width
        r2.orientation = LinearLayout.HORIZONTAL
        r2.addView(rb); r2.addView(stopBtn)
        statusStop = stopBtn
        val st = label("", 11f, MUTED)
        col.addView(r); col.addView(r2); col.addView(st)
        statusRow = col; statusLine = tv; stepsLine = st; statusSpin = sp; statusRetry = rb
        return col
    }

    private fun runSelfJob(label: String, job: ((String) -> Unit) -> Unit) {
        if (busy) return
        busy = true
        val myGen = ++gen
        startWork(label)
        prefs.edit().remove("pending_q").apply()   // a restart resumes through SelfEdit.pending, never by asking again
        Thread {
            try {
                job { m ->
                    runOnUiThread {
                        if (myGen != gen) return@runOnUiThread
                        if (m.startsWith("⏱")) stage(m.removePrefix("⏱").trim()) else add(Msg("model", m, "info"))
                    }
                }
            } catch (e: Exception) { runOnUiThread { add(Msg("model", "⚠ गड़बड़ी: " + e.javaClass.simpleName, "info")) } }
            runOnUiThread { if (myGen == gen) { busy = false; finishWork(true) } }
        }.start()
    }

    /** 2.19.0: the shell's foreground service keeps the job alive with the screen off (older APK without it: silently nothing). */
    private fun keepAlive(on: Boolean, text: String = "AI काम कर रहा है…") {
        try { if (on) ai.appforge.mobile.KeepAliveService.start(this, text) else ai.appforge.mobile.KeepAliveService.stop(this) } catch (t: Throwable) { }
    }

    private fun startWork(q: String) {
        keepAlive(true, "AI काम कर रहा है: " + q.take(40))
        pendingQuestion = q
        prefs.edit().putString("pending_q", q).putLong("pending_at", System.currentTimeMillis()).apply()
        if (!tickOn) {
            workStart = System.currentTimeMillis(); stageText = ""; stageSince = workStart; usedSource = ""; steps.clear()
            val strip = makeStatusStrip()
            insertInChat(strip)
            scrollQuestionToTop()
            tickOn = true; ui.post(tick)
        }
        stage("सवाल भेजा")
    }

    private fun finishWork(ok: Boolean) {
        keepAlive(false)
        prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
        if (!tickOn) return
        stage("")   // closes the last step
        tickOn = false
        val sec = (System.currentTimeMillis() - workStart) / 1000.0
        statusSpin?.visibility = View.GONE; statusRetry?.visibility = View.GONE; statusStop?.visibility = View.GONE
        statusLine?.setTextColor(if (ok) GREEN else RED)
        statusLine?.setPadding(0, 0, 0, 0)
        statusLine?.text = (if (ok) "✔ पूरा • " else "⚠ रुका • ") + (Math.round(sec * 10) / 10.0) + " सेकंड" + (if (usedSource.isNotEmpty()) " • " + usedSource else "")
        stepsLine?.text = stepsText()
        try { add(Msg("model", workLog(if (ok) "✔ पूरा" else "⚠ रुका"), "info")) } catch (e: Exception) { }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!tickOn) return
            val now = System.currentTimeMillis()
            val total = (now - workStart) / 1000
            val stuck = (now - stageSince) / 1000
            val warn = stuck >= 300
            statusLine?.setTextColor(if (warn) RED else GOLD)
            statusLine?.text = (if (warn) "⚠ बहुत देर से कोई जवाब नहीं: " else "") + stageText + " • " + stuck + " से • कुल " + total + " से"
            stepsLine?.text = stepsText()
            statusRetry?.visibility = if (warn) View.VISIBLE else View.GONE
            ui.postDelayed(this, 1000)
        }
    }

    private fun isNetErr(e: String?): Boolean {
        val m = (e ?: "").lowercase()
        return listOf("unknownhost", "unable to resolve", "timeout", "timed out", "failed to connect", "network", "connect", "नेट", "ioexception", "socket").any { m.contains(it) }
    }

    private fun renderChat() {
        stopBkTimer()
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
        lastUserView = null
        chat.forEach { val v = bubble(it); if (it.role == "user") lastUserView = v; box.addView(v) }
        val spacer = View(this)
        spacer.layoutParams = LinearLayout.LayoutParams(1, dp(460))
        box.addView(spacer)
        chatSpacer = spacer
        val scroll = ScrollView(this)
        scroll.addView(box)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        root.addView(scroll)
        val input = field("यहाँ लिखें या 🎤 दबाकर बोलें…")
        input.maxLines = 5
        input.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val btns = row(action("📎") { pickImage() }, action("📷") { capturePhoto() }, action("🎥") { captureVideo() }, action("🎤") { startVoice() }, action("➤", true) { send() })
        for (i in 0 until btns.childCount) btns.getChildAt(i).layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(4), dp(3), 0) }
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(input); addView(btns) }   // 2.30.0: input full width, buttons in one row below
        bottom.setPadding(dp(8), dp(6), dp(8), dp(8))
        bottom.setBackgroundColor(PANEL)
        root.addView(bottom)
        chatBox = box
        chatScroll = scroll
        chatInput = input
        fitInsets(root)
        setContentView(root)
        if (busy && tickOn) { insertInChat(makeStatusStrip()); ui.post(tick) }   // work still running: show the strip again
        else if (!busy && !selfResumed && SelfEdit.let { it.restore(prefs); it.pending != null }) {   // 2.15: app reopened with a change waiting: carry on
            selfResumed = true
            runSelfJob("बदलाव जारी") { say -> SelfEdit.resume(secrets.get("github") ?: "", say) }
        }
        else {   // 2.10.0: an unfinished question (app was closed / killed / net lost) is picked up again, at most twice
            val pq = prefs.getString("pending_q", "") ?: ""
            val pn = prefs.getInt("pending_n", 0)
            if (pq.isNotEmpty() && pn < 2) {
                prefs.edit().putInt("pending_n", pn + 1).apply()
                add(Msg("model", "↻ पिछला सवाल अधूरा रह गया था — वहीं से फिर शुरू कर रहा हूँ।", "info"))
                ui.postDelayed({ if (!busy) askAi(pq) }, 800)
            } else if (pq.isNotEmpty()) prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
        }
        scrollQuestionToTop()
    }

    private fun add(m: Msg) {
        chat.add(m)
        saveChat()
        val v = bubble(m)
        if (m.role == "user") lastUserView = v
        insertInChat(v)
        if (m.role == "user") scrollQuestionToTop()
    }

    private fun send() {
        val input = chatInput ?: return
        val text = input.text.toString().trim()
        if ((text.isEmpty() && pendingImg == null) || busy) return
        input.setText("")
        val img = pendingImg
        if (img != null) {   // 2.27.0: a picture is attached -> Gemini reads it, then the question goes the normal strict way
            pendingImg = null
            input.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"
            add(Msg("user", "🖼 (तस्वीर जुड़ी) " + text))
            runImageJob(text, img)
            return
        }
        add(Msg("user", text))
        val drawNoun = Regex("(तस्वीर|तसवीर|चित्र|फोटो|फ़ोटो|इमेज|image|picture|कार्ड|card|लोगो|logo|पोस्टर|poster|वॉलपेपर|wallpaper)", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val drawVerb = Regex("(बनाओ|बना\\s*दो|बना\\s*दीजिए|बनाइए|बनाएँ|बनाना|बनाकर|दिखाओ|दिखा\\s*दो|दिखाइए|generate|create|draw|show)", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (drawNoun && drawVerb && text.length < 300 && !Regex("(कोड|auto_bot|\\.py|\\.kt)").containsMatchIn(text)) { runGenJob(text.trim().trimEnd('।', '.', '?', ' ')); return }   // 2.30.0: "एक car का चित्र बनाओ तो" works too
        // 0a. 2.6: CI view, help pack, and a hint for loose "change yourself" talk
        val t0 = text.trim('।', '.', ' ', '?')
        if (Regex("^(ci देखो|सीआई देखो|वर्कफ़्लो देखो|workflow देखो|ci स्थिति)$", RegexOption.IGNORE_CASE).matches(t0)) {
            Thread { val r = try { CiStatus.report(secrets.get("github") ?: "") } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")) } }.start()
            return
        }
        if (t0 == "मदद पैकेज" || t0 == "मदद-पैकेज") { copyHelpPack(); return }
        if (!text.startsWith("ऐप बदलो") && Regex("(अपने आप|खुद|ख़ुद).{0,20}(सुधार|बदल)").containsMatchIn(text) && text.length < 140) {
            add(Msg("model", "ऐप से अपना कोड बदलवाने के लिए शुरुआत में 'ऐप बदलो:' (4G AI), 'बॉट बदलो:' (BOT KING) या 'टीवी बदलो:' (TV ऐप) लिखें, जैसे:\nऐप बदलो: चैट के अक्षर बड़े करो\nबॉट बदलो: स्टॉप की सीमा बदलो\nCI देखने के लिए 'CI देखो' लिखें।", "info"))
            return
        }
        // 0. 2.5 self-edit commands
        val ghTok = secrets.get("github") ?: ""
        val selfReq = Regex("^(ऐप बदलो|ऐप सुधारो|खुद को बदलो|अपना कोड बदलो|बॉट बदलो|बोट बदलो|BOT KING बदलो|बॉट किंग बदलो|टीवी बदलो|टीवी ऐप बदलो|TV बदलो)\\s*[:：-]?\\s*(.+)$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(text)
        SelfEdit.restore(prefs)
        val selfTarget = selfReq?.groupValues?.get(1)?.lowercase()?.let { k -> if (k.startsWith("बॉट") || k.startsWith("बोट") || k.startsWith("bot")) SelfEdit.BK else if (k.startsWith("टीवी") || k.startsWith("tv")) SelfEdit.TV else SelfEdit.APP } ?: SelfEdit.APP
        val selfCmd = text.trim('।', '.', ' ')
        if (selfReq != null || (SelfEdit.pending != null && selfCmd in listOf("जाँचो", "लगाओ", "रद्द"))) {
            if (selfReq != null) {   // 2.15: same status strip, stop button and resume as the normal chat
                runSelfJob(text) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", selfReq.groupValues[2].trim(), selfTarget, say) }
                return
            }
            busy = true
            Thread {
                val r = try {
                    when {
                        selfCmd == "जाँचो" -> SelfEdit.check(ghTok)
                        selfCmd == "लगाओ" -> SelfEdit.apply(ghTok)
                        else -> SelfEdit.discard(ghTok)
                    }
                } catch (e: Exception) { "⚠ गड़बड़ी: " + e.javaClass.simpleName }
                runOnUiThread { busy = false; add(Msg("model", r, "info")) }
            }.start()
            return
        }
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
        // 1b. 2.37.0: the app's own knowledge packs (study / architecture / app-building), offline
        val kd = try { Knowledge.direct(text) } catch (e: Exception) { null }
        if (kd != null) { add(Msg("model", kd.first + "\n" + kd.second, "rules", text)); return }
        // 2. own memory
        val saved = notebook.find(text)
        if (saved != null) {
            add(Msg("model", saved.a + "\n\n(याद में सेव सवाल: " + saved.q + ")", "memory", text))
            return
        }
        // 3. free web look-up, then 4. AI
        busy = true
        startWork(text)
        stage("मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia)")
        val useWeb = prefs.getBoolean("free_web", true)
        Thread {
            val hit = if (useWeb) WebLookup.lookup(text) else null
            runOnUiThread {
                busy = false
                if (hit != null) {
                    usedSource = "नेट: " + hit.title.take(30); finishWork(true)
                    val src = if (hit.url.isNotEmpty()) "\n\nस्रोत: " + hit.title + " — " + hit.url else ""
                    add(Msg("model", hit.text + src, "web", text))
                } else if (prefs.getBoolean("auto_ai", true)) {
                    askAi(text)
                } else {
                    finishWork(false)
                    add(Msg("model", "हल-किताब, याद और नेट में सीधा जवाब नहीं मिला।", "info", text))
                }
            }
        }.start()
    }

    /** 2.16.0: the same question to all four NVIDIA models at once, then the strongest one writes ONE result (agreed / doubtful / different + best path). */
    private fun askAll(question: String) {
        if (busy) return
        val nvKey = secrets.get("nvidia") ?: ""
        if (nvKey.isBlank()) { add(Msg("model", "'चारों से' के लिए ⚙ AI सेटिंग में NVIDIA चाबी चाहिए।", "info")); return }
        busy = true
        startWork(question)
        val myGen = ++gen
        stage("चारों NVIDIA मॉडल से एक साथ पूछ रहा (अधिकतम 90 सेकंड)")
        val hist = mutableListOf<ChatTurn>()
        if (Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन", RegexOption.IGNORE_CASE).containsMatchIn(question)) { try { val c = botKingContext(); if (c.isNotEmpty()) hist.add(ChatTurn("user", c)) } catch (e: Exception) { } }
        hist.add(ChatTurn("user", question))
        val bkQ = Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन|रिपोर्ट", RegexOption.IGNORE_CASE).containsMatchIn(question)
        val ghTok = secrets.get("github") ?: ""
        Thread {
            // 2.35.0: "सच्चाई-पन्ना" - before the models answer, the two status files of BOT KING are read from GitHub, so system state (simulator off, token renewal, which rules are live)
            // comes from the files and not from the models' guesses. Without this the four models answered with 0 files read and invented problems.
            var truthNote = ""
            if (bkQ && ghTok.isNotBlank()) {
                val sb = StringBuilder()
                for (path in listOf("docs/BOT_KING_DECISIONS_20261209.md", "docs/BOT_KING_WORK_LOG.md")) {
                    val t = try { RepoTools.run("read_file", JSONObject().put("repo", "vaishnavi596/volume-king").put("path", path).put("start", 1).put("end", 300).toString(), ghTok) } catch (e: Exception) { "" }
                    if (t.isNotBlank() && !t.startsWith("फ़ाइल नहीं")) sb.append(t.take(9000)).append("\n\n")
                }
                if (sb.isNotBlank()) {
                    truthNote = "सच्चाई-पन्ना (GitHub से अभी पढ़ा; सिमुलेटर/टोकन/नियम/सुधारों की स्थिति सिर्फ़ इन्हीं से बताएँ। जो इनमें और रिपोर्ट में नहीं है उसे 'पक्का नहीं' लिखें, अपनी तरफ़ से समस्या न गढ़ें):\n" + sb
                    hist.add(maxOf(0, hist.size - 1), ChatTurn("user", truthNote))
                }
            }
            val runs = try { AiClient.nvidiaAll(nvKey, hist, "आप AppForge AI हैं। सरल हिंदी में सीधा और सटीक जवाब दें। जो पता नहीं उसे अनुमान न बताएँ। कोड/कमांड सुझाएँ तो बताएँ वह क्या करेगा। BOT KING के बारे में सिमुलेटर, टोकन और लागू नियमों की स्थिति सिर्फ़ दिए गए सच्चाई-पन्ने/रिपोर्ट से लें; जो दी गई सामग्री में नहीं है उसे 'पक्का नहीं' कहें और नई समस्याएँ न गढ़ें।") } catch (e: Exception) { emptyList() }
            if (myGen != gen) return@Thread
            val ok = runs.filter { it.answer.error == null }
            runOnUiThread { if (myGen == gen) stage("जवाब आए: " + ok.size + "/4 — सार बन रहा है") }
            val judged = if (ok.size >= 2) AiClient.nvidiaJudge(nvKey, question, ok) else null
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread
                busy = false
                finishWork(ok.isNotEmpty())
                val sb = StringBuilder("🔀 चारों से पूछा:\n")
                runs.forEach { r -> sb.append("• ").append(r.model.substringAfter('/')).append(" — ").append(if (r.answer.error == null) String.format("%.1f से ✓", r.sec) else "✗ " + r.answer.error.take(60)).append("\n") }
                val missing = AiClient.NV_CHOICES.filter { m -> runs.none { it.model == m } }
                if (missing.isNotEmpty()) sb.append("• समय में नहीं आए: ").append(missing.joinToString { it.substringAfter('/') }).append("\n")
                add(Msg("model", sb.toString().trim(), "info"))
                if (ok.isEmpty()) { add(Msg("model", "⚠ किसी मॉडल से जवाब नहीं मिला। चाबी/नेट देखें।", "info")); return@runOnUiThread }
                if (judged != null && judged.error == null) add(Msg("model", "🧭 सार और सबसे अच्छा रास्ता:\n" + judged.text, "ai", question))
                else ok.forEach { add(Msg("model", "🔹 " + it.model.substringAfter('/') + ":\n" + it.answer.text.take(3000), "ai", question)) }
                ok.forEach { add(Msg("model", "▸ " + it.model.substringAfter('/') + " का पूरा जवाब:\n" + it.answer.text.take(3000), "info")) }
            }
        }.start()
    }

    /** 2.21.0: language correction. Voice-typing / spelling variants of the owner's own names are mapped to the real names BEFORE the question goes anywhere,
     *  so "वोट किंग / voting king / बोट किंग" means BOT KING V3 (repo volume-king), not some other app. Returns the corrected text. */
    private fun fixLang(q: String): String {
        var t = q
        val rules = listOf(
            Regex("(वोटिंग|वोटिन|वोट|बोट|बॉट|बाट|bot|vote|voting)\\s*[- ]?(किंग|किन्ग|कींग|king)(\\s*(वर्ज़न|वर्जन|version|v)\\s*[- ]?(3|३|तीन))?", RegexOption.IGNORE_CASE) to "BOT KING V3",
            Regex("(फोर|4)\\s*जी\\s*(एआई|ए आई|ai)", RegexOption.IGNORE_CASE) to "4G AI",
            Regex("(टोकन|token)\\s*(रिनुअल|रिन्यूअल|रिन्यू|renewal)", RegexOption.IGNORE_CASE) to "टोकन रिन्यूअल")
        rules.forEach { (r, to) -> t = r.replace(t, to) }
        return t
    }

    /** 2.23.0: names the answer uses (`func()` or file.py) that appear in NONE of the code/context given to the AI = probably invented. */
    private fun unverifiedNames(answer: String, history: List<ChatTurn>): List<String> {
        val ctx = history.joinToString("\n") { it.text }
        val names = LinkedHashSet<String>()
        Regex("`([A-Za-z_][A-Za-z0-9_]{3,})\\(\\)`").findAll(answer).forEach { names.add(it.groupValues[1]) }
        Regex("\\b([A-Za-z_][A-Za-z0-9_]{2,}\\.py)\\b").findAll(answer).forEach { names.add(it.groupValues[1]) }
        return names.filter { !ctx.contains(it) }.take(8)
    }

    private fun askAi(rawQuestion: String) {
        if (busy) return
        val question = fixLang(rawQuestion)
        val allPre = Regex("^\\s*(चारों से|चारो से|सबसे)\\s*[:：-]?\\s*").find(question)
        if (allPre != null && question.length > allPre.value.length + 3) { askAll(question.substring(allPre.value.length)); return }
        val langFixed = question != rawQuestion
        val key = secrets.get("gemini") ?: ""
        val nvKey = secrets.get("nvidia") ?: ""
        if (key.isBlank() && nvKey.isBlank()) {
            add(Msg("model", "AI के लिए पहले ⚙ AI सेटिंग में Gemini या NVIDIA चाबी सेव करें।", "info"))
            return
        }
        busy = true
        val waiting = View(this)
        startWork(question)
        val myGen = ++gen
        chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        val model = prefs.getString("ai_model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
        val web = prefs.getBoolean("ai_web", true)
        val history = chat.filter { it.role == "user" || it.src == "ai" }
            .map { ChatTurn(if (it.role == "user") "user" else "model", it.text) }.toMutableList()
        if (history.lastOrNull()?.text != question) history.add(ChatTurn("user", question))
        history.add(history.size - 1, ChatTurn("user", "भाषा-नियम: मालिक बोलकर/जल्दी में लिखते हैं, इसलिए वर्तनी या नाम बिगड़ सकते हैं। उनका असली मतलब समझें (BOT KING V3 = रेपो volume-king; 4G AI = AppForge-AI; Dhan = ब्रोकर)। जवाब की पहली पंक्ति में 'मैंने समझा: …' लिखकर अपना समझा हुआ मतलब बताएँ" + (if (langFixed) " (ऐप ने सवाल में नाम सुधारे: \"" + rawQuestion.take(80) + "\" → \"" + question.take(80) + "\")" else "") + "; फिर सीधे सही, सुधरी हुई सरल हिंदी में जवाब दें।"))
        if (Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन|सिम्युलेटर", RegexOption.IGNORE_CASE).containsMatchIn(question)) {
            val ctx = botKingContext()   // 1.4: the watched BOT KING state goes with the question
            if (ctx.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", ctx))
        }
        val learnOn = prefs.getBoolean("learn", true)
        if (learnOn) {   // 2.2: what the app learned earlier goes with the question
            val mem = notebook.relevant(question, 4)
            if (mem.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", "आपकी याद (पहले की बातों से सीखा), ज़रूरी लगे तो ही काम में लें:\n" + mem.joinToString("\n") { "• " + it.a.take(220) }))
        }
        try { val kc = Knowledge.contextFor(question); if (kc.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", kc)) } catch (e: Exception) { }   // 2.37.0: the AI is asked last, with the best knowledge entries as context
        val nvPrimary = prefs.getBoolean("primary_nv", true) && nvKey.isNotBlank()
        val fresh = Regex("आज|ताज़ा|ताजा|न्यूज़|समाचार|भाव|कीमत|latest|news|price|today", RegexOption.IGNORE_CASE).containsMatchIn(question)
        val codeQ = Regex("बॉट|बोट|\\bbot|किंग|king|वर्किंग|वर्जन ?3|\\bv3\\b|सिम्युलेटर|सिम |कैंडल|गेटवे|रनर", RegexOption.IGNORE_CASE).containsMatchIn(question)
        var codeRead = false
        val tvQ = Regex("टीवी|\\btv\\b|ग्लोबल|हब|\\bhub\\b|smartlink|स्मार्टलिंक|check_links|catalog", RegexOption.IGNORE_CASE).containsMatchIn(question) && !codeQ
        val ciQ = Regex("गिटहब|गिट हब|github|वर्कफ़्लो|वर्कफ्लो|workflow|\\bci\\b|actions|एक्शन|रिपॉजिटरी|रिपोजिटरी|रेपो|\\brepo\\b|जाँच सक|रिस्पॉन्सिबल|एरर|\\berror\\b|फेल|\\bfail|बिल्ड|\\bbuild\\b|ऐप बदलो|सुधार|कमी|दिक्कत", RegexOption.IGNORE_CASE).containsMatchIn(question)
        val memQ = Regex("मेमोरी|याद|नोटबुक|बैकअप|memory", RegexOption.IGNORE_CASE).containsMatchIn(question)
        if (memQ) history.add(history.size - 1, ChatTurn("user", "ऐप की अपनी याद (असली, अभी की): नोटबुक में ${notebook.all().size} बातें • " + MemorySync.status + " • बैकअप निजी GitHub रेपो ${MemorySync.REPO} में होता है" + (if (review.lastList().isNotEmpty()) " • ऐप की ताज़ा सुधार-सूची:\n" + review.lastList() else "") + "\nइसी के आधार पर जवाब दो; यह मत कहना कि याद/मेमोरी नहीं है।"))
        stage("स्रोत पढ़ रहा (याद / GitHub / कोड)")
        Thread {
            if (ciQ) {   // 2.9.1: GitHub questions get the REAL CI status + workflow files, so the AI never says "I cannot see GitHub"
                try {
                    val tok = secrets.get("github") ?: ""
                    stage("GitHub से CI और फ़ाइलें पढ़ रहा")
                    val ci = try { CiStatus.report(tok) } catch (e: Exception) { "CI नहीं मिला" }
                    history.add(history.size - 1, ChatTurn("user", "GitHub की असली जानकारी (ऐप ने अभी GitHub से पढ़ी — इसलिए यह मत कहना कि GitHub नहीं देख सकते; इसी पर जवाब दो):\n" + ci))
                    val repo = if (Regex("बॉट|बोट|bot|king|किंग|volume|वॉल्यूम|सर्वर", RegexOption.IGNORE_CASE).containsMatchIn(question)) "vaishnavi596/volume-king" else if (tvQ) RepoReader.TV else "vaishnavi596/AppForge-AI"
                    val wf = RepoReader.read(repo, question + " workflow ci", tok)
                    if (wf.isNotEmpty()) { history.add(history.size - 1, ChatTurn("user", wf)); codeRead = true }
                } catch (e: Exception) {
                }
            }
            if (tvQ) {   stage("TV ऐप का कोड (GitHub) पढ़ रहा")   // 2.6.1: the TV hub app's own repo
                try {
                    val code = RepoReader.read(RepoReader.TV, question, secrets.get("github") ?: "")
                    if (code.isNotEmpty()) { history.add(history.size - 1, ChatTurn("user", code)); codeRead = true }
                    val st = RepoReader.status
                    if (st.isNotEmpty()) runOnUiThread { add(Msg("model", st, "info")) }
                } catch (e: Exception) {
                }
            }
            if (codeQ) {   CodeReader.token = secrets.get("github") ?: ""; stage("BOT KING का कोड (GitHub) पढ़ रहा")   // 2.3: read the real BOT KING code that the question is about
                try {
                    val code = CodeReader.read(question + " " + (prefs.getString("bk_report", "") ?: "").lines().filter { it.startsWith("सिम") || it.startsWith("कैंडल") }.joinToString(" "))
                    if (code.isNotEmpty()) { history.add(history.size - 1, ChatTurn("user", code)); codeRead = true }
                    val rat = prefs.getLong("bk_report_at", 0L)
                    if (rat > 0) history.add(history.size - 1, ChatTurn("user", "ध्यान: जो BOT KING रिपोर्ट ऐप में सेव है वह " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(rat)) + " की है। उसके आँकड़ों को 'उस समय के' कहें, 'अभी के' नहीं।"))
                    val st = CodeReader.status
                    if (st.isNotEmpty()) runOnUiThread { add(Msg("model", st, "info")) }
                } catch (e: Exception) {
                }
            }
            fun viaNv(): AiAnswer {
                val fastOk = !(codeQ || tvQ || ciQ) && AiClient.nvModel == AiClient.NVIDIA_MODEL
                stage("NVIDIA • " + (if (fastOk) AiClient.NV_FAST else AiClient.nvModel).substringAfter('/') + " से पूछ रहा" + (if (fastOk) " (तेज़ मॉडल)" else ""))
                val ghTok = secrets.get("github") ?: ""
                if ((codeQ || tvQ || ciQ) && ghTok.isNotBlank() && nvKey.isNotBlank() && prefs.getBoolean("agent_on", true)) {   // 2.17.0: the AI reads the repos itself through read-only tools (the token stays on the phone)
                    stage("AI ख़ुद कोड पढ़ेगा (टूल-रास्ता)")
                    val rep = (prefs.getString("bk_report", "") ?: "")
                    val histA = ArrayList(history)
                    if (rep.length > 200 && codeQ) histA.add(maxOf(0, histA.size - 1), ChatTurn("user", "सर्वर की BOT KING रिपोर्ट (ऐप में सेव; जीते-हारे सौदे, निकलने के कारण, फ़िल्टर यहीं देखें; समय: " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(prefs.getLong("bk_report_at", 0L))) + "):\n" + rep.take(9000)))
                    val ar = Agent.runLane(nvKey, histA, ghTok) { m -> runOnUiThread { stage(m) } }
                    if (ar.error == null) {
                        bump("nv_ok"); usedSource = "NVIDIA " + ar.model.substringAfter('/') + " (टूल)"
                        return AiAnswer(ar.text + "\n\n📚 " + ar.coverage, emptyList())
                    }
                    stage("टूल-रास्ता नहीं चला (" + ar.error.take(40) + ") — पुराना रास्ता")
                }
                AiClient.nvNote = { m -> runOnUiThread { stage(m) } }
                val r = try { if (prefs.getBoolean("nv_english", false) && key.isNotBlank()) AiClient.nvidiaViaEnglish(nvKey, key, model, history) else AiClient.nvidiaDirect(nvKey, history, fastOk) } finally { AiClient.nvNote = null }
                bump(if (r.error == null) "nv_ok" else "nv_err")
                if (r.error == null) usedSource = "NVIDIA " + (AiClient.nvUsed.ifBlank { AiClient.nvModel }).substringAfter('/')
                return r
            }
            fun viaGem(): AiAnswer {
                stage("Gemini • " + model + (if (web) " + Google खोज" else "") + " से पूछ रहा")
                val r = AiClient.ask(key, model, history, web)
                bump(if (r.error == null) "gemini_ok" else "gemini_err")
                if (r.error == null) usedSource = "Gemini " + model
                return r
            }
            val agentEligible = (codeQ || tvQ || ciQ) && (secrets.get("github") ?: "").isNotBlank() && nvKey.isNotBlank() && prefs.getBoolean("agent_on", true)   // 2.25.0: code/CI questions always go the strict NVIDIA reading way, even when they mention "today"
            fun compute(): AiAnswer {
            var ans: AiAnswer
            if (nvPrimary) {
                // NVIDIA first. Questions that need today's facts try Gemini first (it can search Google), when its key is there.
                if (fresh && key.isNotBlank() && !agentEligible) {
                    ans = viaGem()
                    if (ans.error != null) { val r = viaNv(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(Gemini रुका था: जवाब NVIDIA से)", emptyList()) }
                } else {
                    ans = viaNv()
                    if (ans.error != null && key.isNotBlank()) { val r = viaGem(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(NVIDIA रुका था: जवाब Gemini से)", r.sources) }
                }
            } else {
                ans = if (key.isNotBlank()) viaGem() else AiAnswer("", emptyList(), "Gemini चाबी नहीं")
                if (ans.error != null && nvKey.isNotBlank()) { val r = viaNv(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(Gemini रुका था: जवाब NVIDIA से)", emptyList()) }
            }
            return ans
            }
            var ans = compute()
            var tries = 0
            while (ans.error != null && isNetErr(ans.error) && tries < 5) {   // 2.10.0: net lost -> wait and try again by itself
                tries++
                val wait = 5 * tries
                stage("नेट नहीं मिला — " + wait + " सेकंड में फिर कोशिश (" + tries + "/5)")
                try { Thread.sleep(wait * 1000L) } catch (e: Exception) { }
                stage("फिर कोशिश " + tries + "/5")
                ans = compute()
            }
            if (ans.error == null && Notebook.isDenial(ans.text)) {   // 2.13.0: the AI said "I have no access / paste it" -> the APP reads everything itself and asks again, with the real data
                stage("AI ने 'एक्सेस नहीं' कहा — ऐप खुद GitHub/याद/सर्वर पढ़कर दोबारा पूछ रहा")
                try {
                    val tok = secrets.get("github") ?: ""
                    val ci = try { CiStatus.report(tok) } catch (e: Exception) { "CI नहीं मिला" }
                    val own = RepoReader.read("vaishnavi596/AppForge-AI", question + " workflow ci", tok)
                    val bk = RepoReader.read("vaishnavi596/volume-king", question + " workflow ci", tok)
                    val mem = "ऐप की याद: ${notebook.all().size} बातें • " + MemorySync.status + " • बैकअप निजी रेपो ${MemorySync.REPO}" + (if (review.lastList().isNotEmpty()) "\nसुधार-सूची:\n" + review.lastList() else "")
                    val bkc = try { botKingContext() } catch (e: Exception) { "" }
                    history.add(history.size - 1, ChatTurn("user", "ऐप ने अभी खुद ये असली जानकारी पढ़ी है (इसलिए 'एक्सेस नहीं है / पेस्ट करो' मत कहना — इसी के आधार पर सीधा जवाब या हल दो; जो इसमें नहीं है उसे 'इसमें नहीं मिला' कहो):\nGITHUB CI:\n" + ci + "\n\n" + mem + (if (bkc.isNotEmpty()) "\n\nBOT KING निगरानी:\n" + bkc else "") + "\n\n" + own.take(9000) + "\n\n" + bk.take(9000)))
                    codeRead = true
                    val again = compute()
                    if (again.error == null && !Notebook.isDenial(again.text)) ans = AiAnswer(again.text + "\n\n(✔ पहले AI ने 'एक्सेस नहीं' कहा था; ऐप ने खुद पढ़कर दोबारा पूछा)", again.sources)
                    else if (again.error == null) ans = AiAnswer("ऐप ने GitHub, याद और सर्वर खुद पढ़ लिए, पर AI फिर भी बिना पढ़े जवाब दे रहा है। इसलिए सीधा असली डेटा:\n\n" + ci + "\n\n" + mem, ans.sources)
                } catch (e: Exception) {
                }
            }
            val serious = codeQ || tvQ || ciQ
            if (ans.error == null && serious && codeRead && nvKey.isNotBlank() && ans.text.length > 400 && RepoTools.readCount() > 0) {   // 2.4/2.9: second NVIDIA pass cross-checks the draft against the real code and states its confidence
                stage("NVIDIA • " + AiClient.nvModel.substringAfter('/') + " से कोड-मिलान (दूसरी जाँच)")
                try {
                    val h2 = ArrayList(history)
                    h2.add(ChatTurn("model", ans.text))
                    h2.add(ChatTurn("user", "ऊपर के जवाब को जाँचो। पहले देखो कि मालिक ने असल में क्या पूछा था और जवाब ठीक उसी का है या नहीं; सवाल कोड का न हो तो कोड की बातें हटाकर सीधा जवाब दो। जो फ़ाइल या फ़ंक्शन ऊपर दिए कोड और सूची में नहीं मिलता उसे हटाओ। अंतिम जवाब सरल बोलचाल की हिंदी में, छोटा, बिना तालिका और बिना भारी चिह्नों के लिखो। कोड के बदलाव की बात हो तभी फ़ाइल, फ़ंक्शन और क्या बदलना है बताओ। जो पक्का नहीं उसे साफ़ कहो। सबसे आख़िर में अलग पंक्ति में सिर्फ़ यह लिखो: 'भरोसा: ऊँचा' या 'भरोसा: मध्यम' या 'भरोसा: कम', फिर ' — ' और 5-8 शब्दों में आधार (जैसे 'कोड की फ़ाइल से मिलान हुआ' या 'सिर्फ़ अंदाज़ा')।"))
                    val r2 = AiClient.nvidiaDirect(nvKey, h2)
                    bump(if (r2.error == null) "nv_ok" else "nv_err")
                    if (r2.error == null && r2.text.length > 30) ans = AiAnswer(r2.text.trim() + "\n(✔ कोड से दो बार जाँचा)", ans.sources)
                } catch (e: Exception) {
                }
            } else if (ans.error == null && serious && !codeRead) {
                ans = AiAnswer(ans.text + "\n\nभरोसा: कम — कोड पढ़ नहीं पाया, यह सिर्फ़ अंदाज़ा है", ans.sources)
            }
            if (ans.error == null && serious && codeRead) {   // 2.23.0: names that were not in the code the AI was given are flagged, and the confidence is lowered
                val miss = try { unverifiedNames(ans.text, history) } catch (e: Exception) { emptyList() }
                if (miss.isNotEmpty()) {
                    val body = ans.text.lines().filter { !it.trim().startsWith("भरोसा:") && !it.contains("कोड से दो बार जाँचा") }.joinToString("\n").trimEnd()
                    ans = AiAnswer(body + "\n\n⚠ अनजाँचे नाम (पढ़े गए कोड में नहीं मिले, ग़लत हो सकते हैं): " + miss.joinToString(", ") + "\nभरोसा: कम — ऊपर के कुछ नाम पढ़े कोड से मेल नहीं खाए", ans.sources)
                }
            }
            if (ans.error == null && serious) {   // 2.9: every serious answer is logged with its confidence for the daily self-review
                val cl = ans.text.lines().lastOrNull { it.contains("भरोसा:") } ?: ""
                review.log(question, ans.text, if (cl.contains("ऊँचा")) "ऊँचा" else if (cl.contains("कम")) "कम" else if (cl.contains("मध्यम")) "मध्यम" else "अज्ञात")
            }
            if (ans.error == null && learnOn && nvKey.isNotBlank() && ans.text.length > 30) {   // learn from this exchange (background, never blocks the answer)
                Thread {
                    try {
                        AiClient.learn(nvKey, question, ans.text).forEach { notebook.addLearned(it, topicOf(question)) }
                    } catch (e: Exception) {
                        ShellInfo.note("सीखना: " + e.javaClass.simpleName)
                    }
                }.start()
            }
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread   // a newer 'फिर कोशिश' run owns the screen now
                busy = false
                finishWork(ans.error == null)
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
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलिए… (रुकें तो 5 सेकंड तक सुनता रहेगा)")
        i.putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 5000L)   // 2.4.1: it used to stop at the first short pause
        i.putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 5000L)
        i.putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", 15000L)
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, voiceRequest)
        } catch (e: Exception) {
            toast("इस फ़ोन में बोलकर लिखना उपलब्ध नहीं")
        }
    }

    // ---- 2.27.0: pictures. A screenshot is read by Gemini (text, errors, what is shown); that text then goes to the normal strict pipeline (NVIDIA etc.) together with the question. "तस्वीर बनाओ: …" draws with Gemini. ----
    private fun pickImage() {
        try {
            val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(i, "तस्वीर चुनें"), imgRequest)
        } catch (e: Exception) { toast("तस्वीर चुनने की सुविधा नहीं मिली") }
    }

    private fun loadPicked(data: Intent?) {
        val uri = data?.data ?: return
        Thread {
            try {
                val bmp0 = contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw RuntimeException("खुली नहीं")
                val k = 1600f / maxOf(bmp0.width, bmp0.height)
                val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp0, (bmp0.width * k).toInt(), (bmp0.height * k).toInt(), true) else bmp0
                val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bo)
                pendingImg = android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
                var side = 1500f; var q = 60; var small = ""
                for (tries in 0 until 6) {   // NVIDIA takes an inline picture only up to about 180 KB of text: shrink until it fits
                    val ks = side / maxOf(bmp0.width, bmp0.height)
                    val b2 = if (ks < 1f) android.graphics.Bitmap.createScaledBitmap(bmp0, (bmp0.width * ks).toInt(), (bmp0.height * ks).toInt(), true) else bmp0
                    val o2 = java.io.ByteArrayOutputStream(); b2.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, o2)
                    small = android.util.Base64.encodeToString(o2.toByteArray(), android.util.Base64.NO_WRAP)
                    if (small.length < 175000) break
                    side *= 0.8f; q = maxOf(40, q - 5)
                }
                pendingImgSmall = if (small.length < 180000) small else ""
                runOnUiThread { chatInput?.hint = "📎 तस्वीर जुड़ी है — सवाल लिखकर ➤ दबाएँ (खाली छोड़ें तो बस पढ़कर बताऊँगा)"; toast("तस्वीर जुड़ गई") }
            } catch (e: Throwable) { runOnUiThread { toast("तस्वीर पढ़ नहीं सका: " + e.javaClass.simpleName) } }
        }.start()
    }

    private fun runImageJob(text: String, img: String) {
        val key = secrets.get("gemini") ?: ""
        val nvKey = secrets.get("nvidia") ?: ""
        if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "तस्वीर पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
        val small = pendingImgSmall
        busy = true
        startWork("🖼 तस्वीर: " + text.take(60))
        val myGen = gen
        val readPrompt = "यह एक स्क्रीनशॉट/तस्वीर है। (1) इसमें जो भी लिखा है (एरर, संदेश, कोड, आँकड़े) ज्यों का त्यों उतारो। (2) फिर 3-4 पंक्तियों में सरल हिंदी में बताओ कि तस्वीर में क्या दिख रहा है और कुछ गड़बड़ दिखे तो क्या।"
        Thread {
            var txt: String? = null; var who = ""; var err = ""
            if (nvKey.isNotBlank() && small.isNotBlank()) {   // 2.28.0: NVIDIA first (no daily limit), Gemini only when NVIDIA cannot
                runOnUiThread { stage("NVIDIA तस्वीर पढ़ रहा") }
                val (t, m) = try { AiClient.nvidiaVision(nvKey, small, readPrompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
                if (t != null) { txt = t; who = "NVIDIA " + m } else err = "NVIDIA: " + m
            }
            if (txt == null && key.isNotBlank()) {
                runOnUiThread { stage("Gemini तस्वीर पढ़ रहा" + (if (err.isNotEmpty()) " (" + err.take(50) + ")" else "")) }
                val r = try { AiClient.geminiVision(key, img, readPrompt) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                if (r.error == null && r.text.isNotBlank()) { txt = r.text; who = "Gemini" } else err += " • Gemini: " + (r.error ?: "ख़ाली")
            }
            val out = txt; val by = who; val why = err
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread
                busy = false
                if (out == null) { add(Msg("model", "⚠ तस्वीर नहीं पढ़ी जा सकी: $why", "info")); finishWork(false); return@runOnUiThread }
                usedSource = "तस्वीर: $by"
                add(Msg("model", "🖼 तस्वीर से पढ़ा ($by):\n" + out.trim(), "info"))
                finishWork(true)
                if (text.isNotBlank()) askAi(text + "\n\n[ऐप ने तस्वीर/स्क्रीनशॉट से यह पाठ पढ़ा, इसी के आधार पर जवाब दें]\n" + out.trim().take(3500))
            }
        }.start()
    }

    // ---------------- 2.40.0: camera (the phone's own camera app: no new permission, so it comes by OTA) ----------------
    private fun stamp(): String = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

    /** A new gallery entry for the camera app to write into (Android 10+; older phones get null). */
    private fun newMediaUri(video: Boolean): Uri? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "4gai_" + stamp() + if (video) ".mp4" else ".jpg")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) Camera.VIDEO_DIR else Camera.PHOTO_DIR)
            }
            contentResolver.insert(if (video) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
        } catch (e: Exception) { null }
    }

    private fun dropUri(u: String?) { if (!u.isNullOrBlank()) try { contentResolver.delete(Uri.parse(u), null, null) } catch (e: Exception) { } }

    private fun capturePhoto() = startCapture(false)
    private fun captureVideo() = startCapture(true)

    private fun startCapture(video: Boolean) {
        if (busy) { toast("पहले चल रहा काम पूरा होने दें"); return }
        val uri = newMediaUri(video)
        val i = Intent(if (video) android.provider.MediaStore.ACTION_VIDEO_CAPTURE else android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
        if (uri != null) {
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            i.clipData = ClipData.newRawUri("", uri)
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (video) i.putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, 60)
        prefs.edit().putString("cam_uri", uri?.toString() ?: "").apply()   // survives the screen being rebuilt while the camera is open
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, if (video) vidRequest else camRequest)
        } catch (e: Exception) {
            dropUri(uri?.toString())
            toast("इस फ़ोन में कैमरा-ऐप नहीं खुला: " + e.javaClass.simpleName)
        }
    }

    /** Opens a picture from the gallery entry without loading all its pixels (a 12 MP photo would not fit in memory). */
    private fun decodeSampled(uri: Uri, maxSide: Int): android.graphics.Bitmap? {
        val b = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, b) }
        if (b.outWidth <= 0) return null
        var ss = 1
        while (maxOf(b.outWidth, b.outHeight) / (ss * 2) >= maxSide) ss *= 2
        val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = ss }
        return contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    }

    private fun scaled(bmp: android.graphics.Bitmap, side: Float): android.graphics.Bitmap {
        val k = side / maxOf(bmp.width, bmp.height)
        return if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true) else bmp
    }

    private fun jpegB64(bmp: android.graphics.Bitmap, q: Int): String {
        val o = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, o)
        return android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP)
    }

    /** Small enough for NVIDIA's inline picture limit (~180 KB of text). */
    private fun nvSmall(bmp: android.graphics.Bitmap, start: Float = 1500f): String {
        var side = start; var q = 60; var small = ""
        for (tries in 0 until 7) {
            small = jpegB64(scaled(bmp, side), q)
            if (small.length < 175000) return small
            side *= 0.8f; q = maxOf(40, q - 5)
        }
        return if (small.length < 180000) small else ""
    }

    private fun keepThumb(bmp: android.graphics.Bitmap, caption: String) {
        try {
            val f = java.io.File(filesDir, "cam_" + System.currentTimeMillis() + ".jpg")
            java.io.FileOutputStream(f).use { scaled(bmp, 1024f).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
            add(Msg("model", f.absolutePath, "cam", caption))
        } catch (e: Exception) { }
    }

    private fun gallName(u: Uri?): String = try {
        if (u == null) "" else contentResolver.query(u, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "" } ?: ""
    } catch (e: Exception) { "" }

    private fun onCaptured(video: Boolean, resultCode: Int, data: Intent?) {
        val saved = prefs.getString("cam_uri", "") ?: ""
        prefs.edit().remove("cam_uri").apply()
        if (resultCode != Activity.RESULT_OK) { dropUri(saved); toast(if (video) "वीडियो नहीं लिया" else "फ़ोटो नहीं ली"); return }
        if (prefs.getString("screen", "") != "chat") renderChat()
        if (video) {
            // some camera apps ignore the given place and return their own; an empty given entry is then removed
            val back = data?.data
            val use = if (back != null && back.toString() != saved) { try { val sz = if (saved.isNotBlank()) contentResolver.openFileDescriptor(Uri.parse(saved), "r")?.use { it.statSize } ?: 0L else 0L; if (sz <= 0L) dropUri(saved) } catch (e: Exception) { dropUri(saved) }; back } else if (saved.isNotBlank()) Uri.parse(saved) else back
            if (use == null) { toast("वीडियो की फ़ाइल नहीं मिली"); return }
            runVideoRead(use)
            return
        }
        Thread {
            try {
                var bmp: android.graphics.Bitmap? = null
                var name = ""
                if (saved.isNotBlank()) { val u = Uri.parse(saved); bmp = decodeSampled(u, 1600); name = gallName(u) }
                if (bmp == null) {   // older Android: the camera app returns only a small picture
                    @Suppress("DEPRECATION")
                    bmp = data?.extras?.get("data") as? android.graphics.Bitmap
                    data?.data?.let { u -> if (bmp == null) { bmp = decodeSampled(u, 1600); name = gallName(u) } }
                }
                val b = bmp ?: throw RuntimeException("फ़ोटो खुली नहीं")
                val big = jpegB64(scaled(b, 1600f), 82)
                val small = nvSmall(b)
                runOnUiThread {
                    keepThumb(b, if (name.isNotEmpty()) "गैलरी: " + Camera.PHOTO_DIR + "/" + name else "गैलरी में सेव नहीं (पुराना Android)")
                    runPhotoRead(big, small, name)
                }
            } catch (e: Throwable) { runOnUiThread { toast("फ़ोटो पढ़ नहीं सका: " + e.javaClass.simpleName) } }
        }.start()
    }

    private fun whenText(): String = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())

    private fun runPhotoRead(big: String, small: String, name: String) {
        val key = secrets.get("gemini") ?: ""
        val nvKey = secrets.get("nvidia") ?: ""
        if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "फ़ोटो गैलरी में सेव है। पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
        busy = true
        startWork("📷 फ़ोटो पढ़ना")
        val myGen = gen
        Thread {
            var txt: String? = null; var who = ""; var err = ""
            if (nvKey.isNotBlank() && small.isNotBlank()) {
                runOnUiThread { stage("NVIDIA फ़ोटो पढ़ रहा") }
                val (t, m) = try { AiClient.nvidiaVision(nvKey, small, Camera.PHOTO_PROMPT) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
                if (t != null) { txt = t; who = "NVIDIA " + m } else err = "NVIDIA: " + m
            }
            if (txt == null && key.isNotBlank()) {
                runOnUiThread { stage("Gemini फ़ोटो पढ़ रहा" + (if (err.isNotEmpty()) " (" + err.take(50) + ")" else "")) }
                val r = try { AiClient.geminiVision(key, big, Camera.PHOTO_PROMPT) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                if (r.error == null && r.text.isNotBlank()) { txt = r.text; who = "Gemini" } else err += " • Gemini: " + (r.error ?: "ख़ाली")
            }
            val out = txt; val by = who; val why = err
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread
                busy = false
                if (out == null) { add(Msg("model", "⚠ फ़ोटो गैलरी में है, पर पढ़ी नहीं जा सकी: $why", "info")); finishWork(false); return@runOnUiThread }
                usedSource = "कैमरा फ़ोटो: $by"
                val title = Camera.noteTitle(false, whenText(), name)
                try { notebook.add(title, out.trim()) } catch (e: Exception) { }
                add(Msg("model", "📷 फ़ोटो से पढ़ा ($by) • याद में सेव:\n" + out.trim(), "info"))
                finishWork(true)
            }
        }.start()
    }

    private fun runVideoRead(uri: Uri) {
        val key = secrets.get("gemini") ?: ""
        val nvKey = secrets.get("nvidia") ?: ""
        if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "वीडियो गैलरी में सेव है। पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
        busy = true
        startWork("🎥 वीडियो पढ़ना")
        val myGen = gen
        Thread {
            val frames = ArrayList<String>()
            var who = ""; var err = ""; var name = ""
            try {
                name = gallName(uri)
                runOnUiThread { stage("🎥 वीडियो से फ़्रेम निकाल रहा") }
                val mr = android.media.MediaMetadataRetriever()
                val pics = ArrayList<Pair<Long, android.graphics.Bitmap>>()
                try {
                    mr.setDataSource(act, uri)
                    val dur = mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    for (t in Camera.frameTimesMs(dur)) {
                        val bmp = if (Build.VERSION.SDK_INT >= 27) mr.getScaledFrameAtTime(t * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 960)
                            else mr.getFrameAtTime(t * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (bmp != null) pics.add(Pair(t, scaled(bmp, 960f)))
                    }
                } finally { try { mr.release() } catch (e: Exception) { } }
                if (pics.isEmpty()) throw RuntimeException("कोई फ़्रेम नहीं निकला")
                runOnUiThread { keepThumb(pics[0].second, (if (name.isNotEmpty()) "गैलरी: " + Camera.VIDEO_DIR + "/" + name + " • " else "") + pics.size + " फ़्रेम पढ़े जा रहे") }
                pics.forEachIndexed { i, (t, bmp) ->
                    if (myGen != gen) return@Thread
                    runOnUiThread { stage("🎥 फ़्रेम " + (i + 1) + "/" + pics.size + " पढ़ रहा") }
                    val prompt = Camera.framePrompt(i, pics.size, t / 1000.0)
                    var got: String? = null
                    if (nvKey.isNotBlank()) {
                        val small = nvSmall(bmp, 960f)
                        val (tx, m) = try { AiClient.nvidiaVision(nvKey, small, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
                        if (tx != null) { got = tx; who = "NVIDIA " + m } else err = "NVIDIA: " + m
                    }
                    if (got == null && key.isNotBlank()) {
                        val r = try { AiClient.geminiVision(key, jpegB64(bmp, 80), prompt) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                        if (r.error == null && r.text.isNotBlank()) { got = r.text; who = "Gemini" } else err = "Gemini: " + (r.error ?: "ख़ाली")
                    }
                    frames.add(got?.trim() ?: "(यह फ़्रेम पढ़ा नहीं गया)")
                }
            } catch (e: Throwable) { err = (if (err.isNotEmpty()) "$err • " else "") + (e.message ?: e.javaClass.simpleName) }
            var summary = ""
            if (frames.any { !it.startsWith("(यह फ़्रेम") } && nvKey.isNotBlank()) {
                runOnUiThread { stage("🎥 पूरे वीडियो का सार लिख रहा") }
                val r = try { AiClient.nvidiaChain(nvKey, listOf(ChatTurn("user", Camera.summaryPrompt(frames))), Camera.SUM_SYS, false) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                if (r.error == null) summary = r.text.trim()
            }
            val ok = frames.any { !it.startsWith("(यह फ़्रेम") }
            val body = (if (summary.isNotEmpty()) summary + "\n\n" else "") + "फ़्रेम-दर-फ़्रेम:\n" + frames.mapIndexed { i, f -> (i + 1).toString() + ". " + f }.joinToString("\n")
            val by = who; val why = err; val nm = name
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread
                busy = false
                if (!ok) { add(Msg("model", "⚠ वीडियो गैलरी में है, पर पढ़ा नहीं जा सका: $why", "info")); finishWork(false); return@runOnUiThread }
                usedSource = "कैमरा वीडियो: $by"
                try { notebook.add(Camera.noteTitle(true, whenText(), nm), body) } catch (e: Exception) { }
                add(Msg("model", "🎥 वीडियो से पढ़ा ($by, आवाज़ नहीं पढ़ी) • याद में सेव:\n" + body, "info"))
                finishWork(true)
            }
        }.start()
    }

    // ---------------- 2.40.0: exam (the app's own understanding, without AI) ----------------
    private fun examTileText(): String {
        val h = try { Exam.history(prefs).lastOrNull() } catch (e: Exception) { null }
        return if (h == null) "पढ़ाई • बिल्डिंग • कोड, x/10" else "पढ़ाई ${h[1]}/10 • बिल्डिंग ${h[2]}/10 • कोड ${h[3]}/10"
    }

    private fun renderExam() {
        base("परीक्षा", "ऐप की अपनी समझ, बिना AI: हर हिस्से के 10 सवाल (ज्ञान-पन्ना + CI ग़लती पढ़ना + पक्का सुधार)", "exam")
        val status = label(Knowledge.status, 12f, MUTED)
        content.addView(row(action("▶ परीक्षा चलाओ", true) {
            status.text = "⏳ चल रही है…"
            Thread {
                val r = try { Exam.run() } catch (e: Throwable) { null }
                runOnUiThread {
                    if (r == null) { status.text = "⚠ परीक्षा नहीं चली" } else { examLast = r; Exam.save(prefs, r, VERSION); renderExam() }
                }
            }.start()
        }, action("← होम") { renderHome() }))
        content.addView(status)
        if (Knowledge.count() == 0) content.addView(label("⚠ ज्ञान-पन्ना अभी नहीं उतरा: पढ़ाई/बिल्डिंग के नंबर 0 आएँगे। नेट चालू करके ऐप दोबारा खोलें।", 12f, RED))
        val r = examLast
        val c = card(GOLD)
        if (r != null) {
            Exam.SECTIONS.forEach { sct -> val sc = r.score(sct); c.addView(label(Exam.NAMES[sct] + "  " + sc + "/10", 15f, if (sc >= 8) GREEN else if (sc >= 5) GOLD else RED, true)) }
            c.addView(label("कुल " + r.total() + "/30", 12f, MUTED))
        } else c.addView(label("अभी इस बार नहीं चली। '▶ परीक्षा चलाओ' दबाएँ।", 13f, MUTED))
        content.addView(c)
        if (r != null) {
            val bad = r.marks.filter { !it.pass }
            val f = card()
            f.addView(label(if (bad.isEmpty()) "✅ सब सवाल पास" else "✗ फेल सवाल (" + bad.size + ")", 13f, if (bad.isEmpty()) GREEN else RED, true))
            bad.take(12).forEach { m -> f.addView(label("• [" + Exam.NAMES[m.q.section] + "] " + m.q.q.take(90) + "\n   चाहिए: " + m.q.expect.joinToString(", "), 11f)) }
            content.addView(f)
        }
        val g = card()
        g.addView(label("🛡 अपने-आप वापसी", 13f, GOLD, true))
        val pend = Guard.pendingText(prefs)
        g.addView(label(if (pend.isNotEmpty()) pend else if (Guard.lastLine.isNotEmpty()) Guard.lastLine else "ऐप अपना बदलाव लगाने से पहले नंबर लिखता है; नया कोड आने पर नंबर गिरे तो बदलाव वापस।", 11f))
        g.addView(label("📗 पक्की किताब: 2 तय नियम (छूटा import, एक-अक्षर की वर्तनी) + सीखे सुधार " + FixBook.count(prefs), 11f))
        content.addView(g)
        val hist = Exam.history(prefs)
        if (hist.isNotEmpty()) {
            val hc = card()
            hc.addView(label("पिछली परीक्षाएँ", 13f, GOLD, true))
            hist.reversed().forEach { h -> hc.addView(label(java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(h[0].toLongOrNull() ?: 0L)) + " • " + h[1] + " | " + h[2] + " | " + h[3] + (if (h.size > 4) " • " + h[4] else ""), 11f)) }
            content.addView(hc)
        }
    }

    private fun runGenJob(prompt: String) {
        val key = secrets.get("gemini") ?: ""
        val nvKey = secrets.get("nvidia") ?: ""
        if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "चित्र बनाने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
        busy = true
        startWork("🎨 चित्र: " + prompt.take(60))
        stage("NVIDIA चित्र बना रहा")
        val myGen = gen
        Thread {
            var res: Pair<ByteArray?, String> = Pair(null, "")
            if (nvKey.isNotBlank()) res = try { AiClient.nvidiaImage(nvKey, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }   // 2.29.0: NVIDIA first, Gemini only as backup
            if (res.first == null && key.isNotBlank()) {
                runOnUiThread { stage("Gemini चित्र बना रहा" + (if (res.second.isNotEmpty()) " (NVIDIA: " + res.second.take(300) + ")" else "")) }
                res = try { AiClient.geminiImage(key, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
            }
            if (res.first == null) {
                runOnUiThread { stage("मुफ़्त चित्र-सेवा आज़मा रहा") }
                val enPrompt = if (nvKey.isNotBlank() && Regex("[\\u0900-\\u097F]").containsMatchIn(prompt)) AiClient.imagePromptEnglish(nvKey, prompt) else prompt
                runOnUiThread { stage("मुफ़्त चित्र-सेवा: " + enPrompt.take(70)) }
                val r2 = if (enPrompt.isBlank()) Pair<ByteArray?, String>(null, "अंग्रेज़ी में नहीं बदल पाया — अंग्रेज़ी में लिखकर देखें") else try { AiClient.freeImage(enPrompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
                res = if (r2.first != null) r2 else Pair(null, res.second + " | " + r2.second)
            }
            val (bytes, info) = res
            runOnUiThread {
                if (myGen != gen) return@runOnUiThread
                busy = false
                if (bytes == null) { add(Msg("model", "⚠ चित्र नहीं बना: $info", "info")); finishWork(false); return@runOnUiThread }
                try {
                    val f = java.io.File(filesDir, "gen_" + System.currentTimeMillis() + "." + info)
                    f.writeBytes(bytes)
                    add(Msg("model", f.absolutePath, "img", prompt))
                    finishWork(true)
                } catch (e: Exception) { add(Msg("model", "⚠ चित्र सेव नहीं हुआ: " + e.javaClass.simpleName, "info")); finishWork(false) }
            }
        }.start()
    }

    private fun saveToGallery(path: String) {
        try {
            val f = java.io.File(path)
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, f.name)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, if (f.name.endsWith("jpg")) "image/jpeg" else "image/png")
                if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AppForgeAI")
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw RuntimeException("जगह नहीं मिली")
            contentResolver.openOutputStream(uri)!!.use { it.write(f.readBytes()) }
            toast("गैलरी में सेव हुआ (Pictures/AppForgeAI)")
        } catch (e: Exception) { toast("सेव नहीं हुआ: " + e.javaClass.simpleName) }
    }

    override fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == imgRequest && resultCode == Activity.RESULT_OK) { loadPicked(data); return }
        if (requestCode == camRequest || requestCode == vidRequest) { onCaptured(requestCode == vidRequest, resultCode, data); return }
        if (requestCode == voiceRequest && resultCode == Activity.RESULT_OK) {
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
        val bk = label("बैकअप: " + MemorySync.status, 12f, MUTED)
        content.addView(bk)
        if (review.lastList().isNotEmpty()) {
            val rc = card()
            rc.addView(label("🔧 ऐप की अपनी सुधार-सूची (" + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(review.lastAt())) + ")", 13f, GOLD, true))
            rc.addView(label(review.lastList(), 12f))
            rc.addView(label("'याद:' वाली बातें ऐप ने खुद याद में जोड़ दीं। 'कोड:' वाली सिर्फ़ सुझाव हैं — चैट में 'ऐप बदलो: …' लिखकर लगवाओ (CI हरी होने पर ही लगेगा)।", 11f, MUTED))
            content.addView(rc)
        }
        content.addView(action("☁ अभी बैकअप जाँचें/करें") {
            bk.text = "जाँच चल रही है…"
            Thread { val r = try { MemorySync.diagnose(secrets.get("github") ?: "", notebook) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }
                runOnUiThread { bk.text = r } }.start()
        })
        val items = notebook.all().reversed()
        if (items.isEmpty()) content.addView(label("अभी कुछ सेव नहीं है।", 13f, MUTED))
        items.forEach { e ->
            val c = card()
            c.addView(label((if (e.s > 0) "✅ " else if (e.s < 0) "🚫 " else "") + "❓ " + e.q, 13f, if (e.s < 0) MUTED else GOLD, true))
            c.addView(label(e.a.take(600), 13f, if (e.s < 0) MUTED else TEXT))
            c.addView(row(action("👍 सही") { notebook.mark(e.q, if (e.s > 0) 0 else 1); renderNotebook() },
                action("👎 गलत") { notebook.mark(e.q, if (e.s < 0) 0 else -1); renderNotebook() }))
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
        content.addView(label("AI सेवा: Gemini + NVIDIA Nemotron (मुफ़्त) • Claude बाद में", 14f, GOLD, true))
        content.addView(label("स्थिति: चाबी " + (if (has) "सेव है ✓" else "नहीं है"), 13f, if (has) GREEN else RED))
        val keyField = field(if (has) "चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "Gemini चाबी (AIza...) यहाँ चिपकाएँ")
        keyField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        content.addView(keyField)
        content.addView(label("मॉडल (आम तौर पर न बदलें):", 12f, MUTED))
        val modelField = field("मॉडल")
        modelField.setText(prefs.getString("ai_model", AiClient.DEFAULT_MODEL))
        content.addView(modelField)
        val hasNv = secrets.has("nvidia")
        content.addView(label("दूसरा AI: NVIDIA Nemotron (मुफ़्त) • Gemini रुके तो यह चलेगा • चाबी " + (if (hasNv) "सेव है ✓" else "नहीं है"), 13f, if (hasNv) GREEN else MUTED))
        val nvField = field(if (hasNv) "NVIDIA चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "NVIDIA चाबी (nvapi-...) यहाँ चिपकाएँ")
        nvField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        content.addView(nvField)
        content.addView(label("NVIDIA मॉडल (अभी: " + AiClient.nvModel + ") — दबाकर चुनें, फिर 'तीनों से परीक्षण' चलाएँ:", 12f, MUTED))
        AiClient.NV_CHOICES.forEach { m ->
            content.addView(action((if (m == AiClient.nvModel) "● " else "○ ") + m.substringAfter('/')) {
                AiClient.nvModel = m; prefs.edit().putString("nv_model", m).apply(); toast("NVIDIA मॉडल: $m"); renderAiSettings()
            })
        }
        val hasGh = secrets.has("github")
        content.addView(label("ऐप ख़ुद को बदले (चैट में 'ऐप बदलो: …') • GitHub टोकन " + (if (hasGh) "सेव है ✓" else "नहीं है") + " • 3 रेपो: AppForge-AI, volume-king, tv-app (Contents + Actions पढ़ना/लिखना)", 12f, if (hasGh) GREEN else MUTED))
        val ghField = field(if (hasGh) "GitHub टोकन सेव है (बदलनी हो तो नया चिपकाएँ)" else "GitHub टोकन (github_pat_...) यहाँ चिपकाएँ")
        ghField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        content.addView(ghField)
        content.addView(check("nv_fallback", "NVIDIA का एक मॉडल फेल हो तो अगले मॉडल पर अपने-आप जाए (रोज़ के सवाल: तेज़ पहले; कोड/कठिन: बड़ा मॉडल पहले)", true).also { cb -> cb.setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("nv_fallback", v).apply(); AiClient.nvFallbackOn = v } })
        val speedOut = label(if (AiClient.nvSpeed.isEmpty()) "गति-जाँच अभी नहीं हुई — तेज़ लेन का क्रम: " + AiClient.nvFastLane().joinToString(" → ") { it.substringAfter('/') } else "नापी गति: " + AiClient.nvSpeed.entries.sortedBy { it.value }.joinToString(" • ") { it.key.substringAfter('/') + " " + String.format("%.1f", it.value) + " से" }, 12f, MUTED)
        content.addView(speedOut)
        content.addView(action("⚡ चारों मॉडल की गति-जाँच") {
            val nk = secrets.get("nvidia") ?: ""
            if (nk.isBlank()) { toast("पहले NVIDIA चाबी सेव करें"); return@action }
            speedOut.text = "चारों से एक साथ पूछ रहा… (अधिकतम 70 सेकंड)"
            Thread {
                val runs = try { AiClient.nvidiaBenchmark(nk) } catch (e: Exception) { emptyList() }
                val j = org.json.JSONObject(); AiClient.nvSpeed.forEach { (k, v) -> j.put(k, v) }
                prefs.edit().putString("nv_speed", j.toString()).apply()
                runOnUiThread {
                    speedOut.text = runs.joinToString("\n") { (if (it.answer.error == null) "✓ " else "✗ ") + it.model.substringAfter('/') + " — " + String.format("%.1f", it.sec) + " से" + (if (it.answer.error != null) " (" + it.answer.error.take(50) + ")" else "") } + "\nतेज़ लेन अब: " + AiClient.nvFastLane().joinToString(" → ") { it.substringAfter('/') }
                }
            }.start()
        })
        content.addView(check("agent_on", "कोड/CI/ऐप के सवाल पर AI ख़ुद फ़ाइलें पढ़े (टूल-रास्ता; टोकन फ़ोन में ही रहता है, AI सिर्फ़ पढ़ा हुआ हिस्सा देखता है)", true))
        content.addView(label("AI जो ऐप पढ़ सकता है: " + RepoTools.repos().joinToString(" • ") { it.name } + "  — नया ऐप जोड़ने के लिए हर लाइन में: नाम=owner/repo@शाखा", 12f, MUTED))
        val repoField = field("जोड़े गए ऐप (जैसे: मेरा ऐप=vaishnavi596/my-app@main)")
        repoField.setText(prefs.getString("extra_repos", "") ?: "")
        content.addView(repoField)
        content.addView(action("➕ ऐप-सूची सेव करें") {
            val txt = repoField.text.toString().trim()
            val parsed = RepoTools.parseExtra(txt)
            prefs.edit().putString("extra_repos", txt).apply()
            RepoTools.extra = parsed
            toast(parsed.size.toString() + " ऐप जुड़े • AI अब इन्हें भी पढ़ सकता है")
            renderAiSettings()
        })
        content.addView(check("primary_nv", "NVIDIA मुख्य AI (Gemini सिर्फ़ बैकअप और आज की ताज़ा जानकारी के लिए)", true))
        content.addView(check("learn", "ऐप हमारी बातचीत से सीखकर याद बनाए (हर जवाब के बाद छोटा सीखना)", true))
        content.addView(check("nv_english", "Nemotron को हिंदी → अंग्रेज़ी → हिंदी रास्ते से पूछें (Gemini अनुवाद करे; परीक्षण में सीधा रास्ता ही बेहतर निकला)", false))
        content.addView(check("free_web", "पहले मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia)", true))
        content.addView(check("auto_ai", "कहीं हल न मिले तो अपने-आप AI से पूछें", true))
        content.addView(check("ai_web", "AI जवाब में Google नेट-सर्च इस्तेमाल करे", true))
        val save = action("सेव करें", true) {
            val k = keyField.text.toString().trim()
            if (k.isNotEmpty()) secrets.put("gemini", k)
            val nk = nvField.text.toString().trim()
            if (nk.isNotEmpty()) secrets.put("nvidia", nk)
            val gk = ghField.text.toString().trim()
            if (gk.isNotEmpty()) secrets.put("github", gk)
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
        val removeNv = action("NVIDIA चाबी हटाएँ") {
            secrets.put("nvidia", "")
            toast("NVIDIA चाबी हटा दी")
            renderAiSettings()
        }
        content.addView(row(save, remove, removeNv))
        content.addView(label("तीन तरह का परीक्षण: एक ही सवाल A सीधे Nemotron • B हिंदी→अंग्रेज़ी→Nemotron→हिंदी • C Gemini", 12f, MUTED))
        val testField = field("परीक्षण का सवाल (जैसे: स्टॉप-लॉस क्या होता है?)")
        content.addView(testField)
        val testOut = label("", 13f, TEXT)
        val runTest = action("तीनों से परीक्षण") {
            val q = testField.text.toString().trim()
            val gk = secrets.get("gemini") ?: ""
            val nk2 = secrets.get("nvidia") ?: ""
            if (q.isEmpty()) { toast("पहले सवाल लिखें"); return@action }
            if (nk2.isBlank()) { toast("पहले NVIDIA चाबी सेव करें"); return@action }
            testOut.text = "⏳ तीनों से पूछ रहा हूँ…"
            val mdl = prefs.getString("ai_model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
            Thread {
                val hist = listOf(ChatTurn("user", q))
                val t0 = System.currentTimeMillis()
                val a = AiClient.nvidiaDirect(nk2, hist)
                val t1 = System.currentTimeMillis()
                val b = if (gk.isBlank()) AiAnswer("", emptyList(), "Gemini चाबी चाहिए (अनुवाद के लिए)") else AiClient.nvidiaViaEnglish(nk2, gk, mdl, hist)
                val t2 = System.currentTimeMillis()
                val c = if (gk.isBlank()) AiAnswer("", emptyList(), "Gemini चाबी नहीं") else AiClient.ask(gk, mdl, hist, false)
                val t3 = System.currentTimeMillis()
                fun show(n: String, r: AiAnswer, ms: Long) = n + " (" + (ms / 1000) + " s)\n" + (r.error?.let { "⚠ " + it } ?: r.text.take(900))
                runOnUiThread {
                    testOut.text = show("A • सीधे Nemotron", a, t1 - t0) + "\n\n" + show("B • अनुवाद वाला रास्ता", b, t2 - t1) + "\n\n" + show("C • Gemini", c, t3 - t2)
                }
            }.start()
        }
        content.addView(row(runTest))
        content.addView(testOut)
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
        "BOT KING watch: ${if (secrets.has("botking")) "connected" else "not connected"} • last check ${prefs.getString("bk_at", "-")} • fixes remembered ${prefs.getStringSet("bk_seen", emptySet())?.size ?: 0}",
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

    // ---------------- 1.4.0: BOT KING watch (read-only) ----------------
    private fun stopBkTimer() {
        bkTimer?.let { ui.removeCallbacks(it) }
        bkTimer = null
    }

    private fun bkServer(): String = prefs.getString("bk_server", BotKing.DEFAULT_SERVER) ?: BotKing.DEFAULT_SERVER

    private fun botKingContext(): String {
        val report = prefs.getString("bk_report", "") ?: ""
        val keys = if (report.isEmpty()) emptyList() else BotKing.keyLines(report)
        val findings = if (report.isEmpty()) emptyList() else Playbook.readReport(report)
        val fixes = try {
            val arr = JSONArray(prefs.getString("bk_fixes", "[]"))
            (0 until arr.length()).map { val o = arr.getJSONObject(it); BotKing.Fix(o.optString("s"), o.optString("t"), "", o.optString("d")) }
        } catch (e: Exception) { emptyList() }
        if (keys.isEmpty() && fixes.isEmpty()) return ""
        val sum = prefs.getString("jr_summary", "") ?: ""
        return BotKing.aiContext(keys, findings, fixes, (prefs.getString("bk_log", "") ?: "") + (if (sum.isEmpty()) "" else "\nकाम का सारांश:\n" + sum))
    }

    private fun dayKey(back: Int = 0): String {
        val c = java.util.Calendar.getInstance(); c.add(java.util.Calendar.DAY_OF_YEAR, -back)
        return java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(c.time)
    }

    private fun bump(name: String) {
        val k = "u_" + dayKey() + "_" + name
        prefs.edit().putInt(k, prefs.getInt(k, 0) + 1).apply()
    }

    private fun usageLine(back: Int): String {
        val d = dayKey(back)
        fun n(x: String) = prefs.getInt("u_" + d + "_" + x, 0)
        return (if (back == 0) "आज" else "कल") + ": Gemini ✓" + n("gemini_ok") + " ✗" + n("gemini_err") + " • Nemotron (Gemini रुकने पर) ✓" + n("nv_ok") + " ✗" + n("nv_err")
    }

    /** One short "today's state" line-set per day in the memory (the same day is replaced, only the last 7 days stay). */
    private fun saveDailyDigest(report: String) {
        val keep = BotKing.keyLines(report)
        val pick = mutableListOf<String>()
        keep.firstOrNull { it.startsWith("रिपोर्ट 20") }?.let { pick.add(it) }
        listOf("ऑटो-बोट:", "सिम्युलेटर", "सिम प्रगति", "Dhan टोकन", "अपडेट:", "जाँच:").forEach { p -> keep.firstOrNull { it.startsWith(p) }?.let { pick.add(it) } }
        if (pick.isEmpty()) return
        val day = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
        val prefix = "BOT KING आज का हाल "
        notebook.add(prefix + day, pick.joinToString("\n"))
        notebook.all().filter { it.q.startsWith(prefix) }.sortedBy { it.t }.dropLast(7).forEach { notebook.remove(it.q) }
    }

    private fun renderDoctor() {
        base("डॉक्टर", "कौन-सा कोड चल रहा है • GitHub से नया कोड • एरर का लॉग", "doctor")
        val c = card(GOLD)
        c.addView(label("ऐप " + VERSION + " • खोल v" + ShellInfo.SHELL_API, 14f, GOLD, true))
        c.addView(label("चल रहा कोड: " + ShellInfo.source, 13f))
        c.addView(label("नया कोड देखना: " + (if (ShellInfo.checking.isEmpty()) "अभी नहीं देखा" else ShellInfo.checking), 12f, MUTED))
        c.addView(label("📝 " + examTileText() + " • 📗 सीखे सुधार " + FixBook.count(prefs) + (if (Guard.pendingText(prefs).isNotEmpty()) " • 🛡 " + Guard.pendingText(prefs) else ""), 12f, MUTED))
        content.addView(c)
        val u = card()
        u.addView(label("AI का इस्तेमाल (मुफ़्त सीमा का हिसाब)", 14f, GOLD, true))
        u.addView(label(usageLine(0), 12f))
        u.addView(label(usageLine(1), 12f, MUTED))
        content.addView(u)
        content.addView(row(action("🔄 नया कोड अभी देखें", true) {
            ShellInfo.checkNow?.invoke()
            toast("देख रहा हूँ… कुछ सेकंड बाद यह पन्ना फिर खोलें")
        }, action("← होम") { renderHome() }))
        val lg = ShellInfo.log()
        val l = card()
        l.addView(label("एरर / बदलाव का लॉग", 14f, GOLD, true))
        l.addView(label(if (lg.isEmpty()) "अभी कोई एरर नहीं ✓" else lg.lines().takeLast(25).reversed().joinToString("\n"), 12f, if (lg.isEmpty()) GREEN else TEXT))
        content.addView(l)
        content.addView(row(action("लॉग कॉपी करें") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("doctor", "AppForge " + VERSION + " • " + ShellInfo.source + "\n" + lg))
            toast("कॉपी हुआ")
        }, action("लॉग साफ़ करें") { ShellInfo.clear(); renderDoctor() }))
    }

    private fun renderJournal() {
        base("जर्नल और सारांश", "BOT KING का काम-लॉग (GitHub) पढ़ें • सारांश याद में • अपना नोट जर्नल में लिखें", "journal")
        val tokenKey = "github"
        val status = label(prefs.getString("jr_status", "") ?: "", 12f, MUTED)
        content.addView(row(action("🔄 लॉग पढ़ें + सारांश", true) {
            status.text = "⏳ GitHub से पढ़ रहा है…"
            Thread {
                val log = Journal.recentLog()
                val items = Journal.summarize(log, 12)
                runOnUiThread {
                    if (items.isEmpty()) {
                        status.text = "⚠ लॉग नहीं मिला (" + Journal.lastWhy + ") — नेट देखें"
                    } else {
                        val txt = Journal.summaryText(items)
                        prefs.edit().putString("jr_summary", txt).putString("jr_status", "सारांश बना • " + items.size + " ताज़ा काम").apply()
                        notebook.add("BOT KING के ताज़ा काम का सारांश", txt)   // the saved summary is also the app's memory
                        renderJournal()
                    }
                }
            }.start()
        }, action("← होम") { renderHome() }))
        content.addView(status)
        val sum = prefs.getString("jr_summary", "") ?: ""
        if (sum.isNotEmpty()) {
            val c = card(GOLD)
            c.addView(label("ताज़ा काम का सारांश (याद में भी सेव)", 14f, GOLD, true))
            c.addView(label(sum, 12f))
            content.addView(c)
        }
        content.addView(label("✍ अपना नोट (जर्नल में लिखें)", 14f, GOLD, true))
        val tok = secrets.has(tokenKey)
        content.addView(label("GitHub चाबी: " + (if (tok) "सेव है ✓" else "नहीं है") + " • सिर्फ़ AppForge-AI रिपॉज़िटरी, Contents: Read and write • जर्नल अलग शाखा 'journal' में जाती है (कोई बिल्ड/सर्वर नहीं)", 12f, if (tok) GREEN else MUTED))
        val tokField = field(if (tok) "चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "GitHub चाबी (github_pat_...) यहाँ चिपकाएँ")
        tokField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        content.addView(tokField)
        val note = field("आज का नोट / फ़ैसला", 4)
        content.addView(note)
        val out = label("", 12f, MUTED)
        content.addView(row(action("📝 जर्नल में लिखें", true) {
            val t = tokField.text.toString().trim()
            if (t.isNotEmpty()) secrets.put(tokenKey, t)
            val key = secrets.get(tokenKey) ?: ""
            val txt = note.text.toString().trim()
            if (key.isBlank()) { toast("पहले GitHub चाबी सेव करें"); return@action }
            if (txt.isEmpty()) { toast("नोट ख़ाली है"); return@action }
            out.text = "⏳ लिख रहा है…"
            Thread {
                val whenText = java.text.SimpleDateFormat("dd MMM yyyy HH:mm", java.util.Locale.US).format(java.util.Date())
                val err = Journal.append(key, whenText, txt)
                runOnUiThread {
                    if (err == null) { toast("जर्नल में लिख दिया"); notebook.add("जर्नल नोट " + whenText, txt); renderJournal() } else out.text = "⚠ " + err
                }
            }.start()
        }, action("📖 मेरी जर्नल पढ़ें") {
            val key = secrets.get(tokenKey) ?: ""
            if (key.isBlank()) { toast("पहले GitHub चाबी सेव करें"); return@action }
            out.text = "⏳ पढ़ रहा है…"
            Thread {
                val (txt, why) = Journal.readMine(key)
                runOnUiThread { out.text = if (txt == null) "⚠ " + why else if (txt.isBlank()) "जर्नल अभी ख़ाली है" else txt.takeLast(2500) }
            }.start()
        }))
        content.addView(out)
        if (tok) content.addView(action("GitHub चाबी हटाएँ") { secrets.put(tokenKey, ""); toast("चाबी हटा दी"); renderJournal() })
    }

    private fun renderBotKing() {
        base("BOT KING निगरानी", "सिर्फ़ देखना: सर्वर रिपोर्ट, CI और सुधार • कोई ऑर्डर या सर्वर-काम नहीं", "botking")
        if (!secrets.has("botking")) {
            content.addView(label("BOT KING ऐप वाले मोबाइल नंबर और 6 अंक के PIN से एक बार जोड़ें। ऐप को सिर्फ़ पढ़ने वाली सत्र-चाबी मिलती है, जो इसी फ़ोन के ताले में रहती है।", 13f, MUTED))
            val server = field("सर्वर").apply { setText(bkServer()) }
            val mobile = field("मोबाइल नंबर").apply { inputType = InputType.TYPE_CLASS_PHONE }
            val pin = field("6 अंक का PIN").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
            content.addView(server); content.addView(mobile); content.addView(pin)
            val status = label("", 13f, MUTED)
            content.addView(row(action("जुड़ें", true) {
                status.text = "जुड़ रहा है…"
                val srv = server.text.toString().trim().ifEmpty { BotKing.DEFAULT_SERVER }
                val m = mobile.text.toString(); val p = pin.text.toString()
                Thread {
                    val (key, why) = BotKing.login(srv, m, p)
                    runOnUiThread {
                        if (key != null) {
                            secrets.put("botking", key)
                            prefs.edit().putString("bk_server", srv).apply()
                            toast("BOT KING से जुड़ गया")
                            renderBotKing()
                        } else status.text = "⚠ $why"
                    }
                }.start()
            }, action("← होम") { renderHome() }))
            content.addView(status)
            return
        }
        content.addView(row(action("🔄 अभी देखें", true) { refreshBotKing(true) },
            action("🤖 सुधार कैसे?") {
                renderChat()
                val q = "BOT KING में अभी सबसे ज़रूरी सुधार क्या हैं और कैसे करें?"
                add(Msg("user", q))
                askAi(q)
            }, action("← होम") { renderHome() }))
        content.addView(label("आख़िरी जाँच: " + (prefs.getString("bk_at", "अभी नहीं") ?: "") + " • खुला रहने पर हर 5 मिनट अपने-आप", 11f, MUTED))
        val report = prefs.getString("bk_report", "") ?: ""
        if (report.isNotEmpty()) {
            val c = card(GOLD)
            c.addView(label("सर्वर (रिपोर्ट की ख़ास लाइनें)", 14f, GOLD, true))
            BotKing.keyLines(report).take(18).forEach { c.addView(label(it, 12f)) }
            content.addView(c)
            val f = card()
            f.addView(label("📘 हल-किताब की जाँच", 14f, GOLD, true))
            Playbook.readReport(report).forEach {
                f.addView(label(it.level + " " + it.title, 13f, if (it.level == "❌") RED else if (it.level == "✅") GREEN else TEXT, true))
                f.addView(label("→ " + it.fix, 12f, MUTED))
            }
            content.addView(f)
        }
        val runs = prefs.getString("bk_runs", "") ?: ""
        if (runs.isNotEmpty()) {
            val c = card()
            c.addView(label("GitHub CI (वर्कफ़्लो)", 14f, GOLD, true))
            runs.lines().forEach { c.addView(label(it, 12f, if (it.contains("❌")) RED else TEXT)) }
            content.addView(c)
        }
        try {
            val arr = JSONArray(prefs.getString("bk_fixes", "[]"))
            if (arr.length() > 0) {
                val c = card()
                c.addView(label("हाल के सुधार (याद में भी सेव)", 14f, GOLD, true))
                for (i in 0 until minOf(12, arr.length())) {
                    val o = arr.getJSONObject(i)
                    c.addView(label("• " + o.optString("t") + "  (" + o.optString("d").take(16).replace("T", " ") + ")", 12f))
                }
                content.addView(c)
            }
        } catch (e: Exception) {
        }
        content.addView(action("डिस्कनेक्ट (सत्र-चाबी हटाएँ)") {
            secrets.put("botking", "")
            toast("BOT KING सत्र हटाया")
            renderBotKing()
        })
        if (bkTimer == null) {
            val r = object : Runnable {
                override fun run() {
                    refreshBotKing(false)
                    ui.postDelayed(this, 5 * 60 * 1000L)
                }
            }
            bkTimer = r
            val last = prefs.getLong("bk_at_ms", 0L)
            ui.postDelayed(r, if (System.currentTimeMillis() - last > 5 * 60 * 1000L) 300L else 5 * 60 * 1000L)
        }
    }

    private fun refreshBotKing(manual: Boolean) {
        if (bkBusy) return
        val key = secrets.get("botking") ?: return
        bkBusy = true
        if (manual) toast("BOT KING देख रहा हूँ…")
        val server = bkServer()
        Thread {
            val (report, why) = BotKing.report(server, key, "market")
            val runs = BotKing.runs()
            val fixes = BotKing.fixes()
            val log = BotKing.workLogTail()
            runOnUiThread {
                bkBusy = false
                val now = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())
                val e = prefs.edit()
                if (report != null) { e.putString("bk_report", report); e.putLong("bk_report_at", System.currentTimeMillis()); try { saveDailyDigest(report) } catch (x: Exception) { ShellInfo.note("digest: " + x.javaClass.simpleName) } }
                if (runs.isNotEmpty()) e.putString("bk_runs", runs.joinToString("\n") {
                    (if (it.conclusion == "success") "✅" else if (it.conclusion == "failure") "❌" else "⏳") + " " + it.sha + " • " + it.name + " • " + it.at.take(16).replace("T", " ")
                })
                if (fixes.isNotEmpty()) {
                    val arr = JSONArray()
                    fixes.forEach { arr.put(JSONObject().put("s", it.sha).put("t", it.title).put("d", it.date)) }
                    e.putString("bk_fixes", arr.toString())
                    val seen = (prefs.getStringSet("bk_seen", emptySet()) ?: emptySet()).toMutableSet()
                    fixes.filter { it.sha !in seen }.forEach {
                        notebook.add("BOT KING सुधार: " + it.title, it.title + (if (it.body.isNotEmpty()) "\n" + it.body else "") + "\n(" + it.date.take(10) + ", " + it.sha + ")")
                        seen.add(it.sha)
                    }
                    e.putStringSet("bk_seen", seen)
                }
                if (log.isNotEmpty()) e.putString("bk_log", log)
                e.putString("bk_at", now + (if (report == null) " • ⚠ $why" else "")).putLong("bk_at_ms", System.currentTimeMillis()).apply()
                if (report == null && why.startsWith("सत्र")) secrets.put("botking", "")
                if (prefs.getString("screen", "") == "botking") renderBotKing()
            }
        }.start()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
