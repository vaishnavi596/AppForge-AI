package ai.appforge.mobile

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("appforge_owner", Context.MODE_PRIVATE) }
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private val secrets by lazy { SecretBox(prefs) }
    private val chat = mutableListOf<ChatTurn>()
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var chatInput: EditText? = null
    private var busy = false
    private val voiceRequest = 41

    private fun projects(): MutableSet<String> =
        prefs.getStringSet("projects", setOf("Global TV Hub", "Voting King V3"))!!.toMutableSet()

    private fun selectedProject(): String =
        prefs.getString("selected_project", projects().firstOrNull() ?: "Global TV Hub")!!

    private fun saveProjects(items: Set<String>) {
        prefs.edit().putStringSet("projects", items).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!prefs.contains("projects")) saveProjects(setOf("Global TV Hub", "Voting King V3"))
        if (!prefs.contains("selected_project")) prefs.edit().putString("selected_project", "Global TV Hub").apply()
        loadChat()
        renderHome()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float = 16f): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, dp(7), 0, dp(7))
            setTextIsSelectable(true)
        }

    private fun action(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun base(title: String, subtitle: String) {
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        content.addView(label(title, 27f))
        content.addView(label(subtitle, 14f))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        setContentView(scroll)
    }

    private fun renderHome() {
        base("AppForge AI", "आपका AI Software Studio • Version 1.2.0")
        content.addView(label("चुना हुआ प्रोजेक्ट: ${selectedProject()}", 18f))
        content.addView(action("🗨 AI चैट (हिंदी • नेट-सर्च • 🎤)") { renderChat() })
        content.addView(action("⚙ AI सेटिंग (सेवा • चाबी)") { renderAiSettings() })
        content.addView(action("Project Manager खोलें") { renderProjects() })
        content.addView(action("Owner Policy Settings") { renderPolicies() })
        content.addView(action("AI Coordinator / Task Planner") { renderCoordinator() })
        content.addView(action("Diagnostic Report देखें / Select-Copy") { showReport() })
        content.addView(action("Diagnostic Report एक क्लिक में कॉपी करें") { copyReport() })
        content.addView(label("सुरक्षा: कोड लिखना, सर्वर कमांड, डेटा हटाना और production deploy अभी approval के बिना निष्पादित नहीं होते।", 13f))
    }

    private fun renderProjects() {
        base("Project Manager", "प्रोजेक्ट इस फोन में सुरक्षित रूप से स्थानीय रूप से सेव होते हैं।")
        content.addView(action("+ नया प्रोजेक्ट जोड़ें") { addProjectDialog() })
        projects().sorted().forEach { project ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            row.addView(label((if (project == selectedProject()) "✓ " else "") + project, 18f))
            row.addView(action(if (project == selectedProject()) "चुना हुआ प्रोजेक्ट" else "इस प्रोजेक्ट को चुनें") {
                prefs.edit().putString("selected_project", project).apply()
                renderProjects()
            })
            content.addView(row)
        }
        content.addView(action("मुख्य स्क्रीन") { renderHome() })
    }

    private fun addProjectDialog() {
        val field = EditText(this).apply { hint = "जैसे: मेरा नया Android ऐप" }
        AlertDialog.Builder(this)
            .setTitle("नया प्रोजेक्ट")
            .setMessage("प्रोजेक्ट का नाम लिखें")
            .setView(field)
            .setNegativeButton("रद्द") { _, _ -> }
            .setPositiveButton("जोड़ें") { _, _ ->
                val name = field.text.toString().trim()
                if (name.isNotEmpty()) {
                    val items = projects()
                    if (items.add(name)) {
                        saveProjects(items)
                        prefs.edit().putString("selected_project", name).apply()
                    }
                    renderProjects()
                } else toast("प्रोजेक्ट का नाम खाली नहीं हो सकता")
            }.show()
    }

    private fun renderPolicies() {
        base("Owner Policy Settings", "ये सेटिंग्स इस डिवाइस पर लागू हैं; ये provider limits या server permissions नहीं बदलतीं।")
        addPolicySwitch("policy.research", "Research / जानकारी जुटाने की अनुमति", true)
        addPolicySwitch("policy.build", "Build चलाने की अनुमति", true)
        addPolicySwitch("policy.test", "Tests चलाने की अनुमति", true)
        addPolicySwitch("policy.repo_read", "Repository पढ़ने की अनुमति", true)
        content.addView(label("हमेशा owner approval आवश्यक:", 17f))
        content.addView(label("• Repository में code लिखना / बदलना\n• Server command चलाना\n• Production deploy / release\n• Data या files delete करना"))
        content.addView(label("इन critical actions के लिए इस foundation build में कोई auto-allow switch नहीं है।"))
        content.addView(action("मुख्य स्क्रीन") { renderHome() })
    }

    private fun addPolicySwitch(key: String, title: String, defaultValue: Boolean) {
        val check = CheckBox(this).apply {
            text = title
            textSize = 16f
            isChecked = prefs.getBoolean(key, defaultValue)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
        }
        content.addView(check)
    }

    private fun renderCoordinator() {
        base("AI Coordinator", "यह शुरुआती local task planner है; अभी किसी cloud AI model या repository से जुड़ा नहीं है।")
        content.addView(label("प्रोजेक्ट: ${selectedProject()}", 17f))
        val request = EditText(this).apply {
            hint = "बताइए, इस प्रोजेक्ट में क्या बनाना या सुधारना है?"
            minLines = 3
            gravity = Gravity.TOP
        }
        content.addView(request)
        status = label("आपका निर्देश यहाँ task plan में बदलेगा।")
        content.addView(action("Task Plan बनाएँ") {
            val text = request.text.toString().trim()
            if (text.isEmpty()) {
                status.text = "पहले अपना काम लिखें।"
            } else {
                status.text = createPlan(text)
            }
        })
        content.addView(status)
        content.addView(action("मुख्य स्क्रीन") { renderHome() })
    }

    private fun createPlan(request: String): String {
        val lower = request.lowercase()
        val steps = mutableListOf<String>()
        steps.add("1. लक्ष्य और acceptance criteria स्पष्ट करें")
        if (lower.contains("design") || lower.contains("ui") || lower.contains("screen") || lower.contains("डिजाइन") || lower.contains("स्क्रीन"))
            steps.add("2. UI स्क्रीन और user flow की रूपरेखा बनाएँ")
        if (lower.contains("api") || lower.contains("database") || lower.contains("server") || lower.contains("डेटाबेस"))
            steps.add("3. API, database और server dependencies की समीक्षा करें")
        if (lower.contains("bug") || lower.contains("error") || lower.contains("fix") || lower.contains("एरर") || lower.contains("सुधार"))
            steps.add("4. समस्या को reproduce करके root cause और fix तय करें")
        steps.add("${steps.size + 1}. बदलाव को isolated branch में लागू करने की तैयारी करें")
        steps.add("${steps.size + 1}. Build, automated tests और device verification करें")
        steps.add("${steps.size + 1}. Production या destructive action से पहले owner approval लें")
        return "प्रोजेक्ट: ${selectedProject()}\nआपका निर्देश: $request\n\nप्रस्तावित कार्य योजना:\n" +
            steps.joinToString("\n") +
            "\n\nस्थिति: Plan तैयार। कोई code या server बदलाव execute नहीं हुआ।"
    }

    private fun diagnosticReport(): String = """
            AppForge AI - Diagnostic Report
            App version: 1.2.0 (AI chat)
            Package: ai.appforge.mobile
            Android version: ${Build.VERSION.RELEASE}
            Android SDK: ${Build.VERSION.SDK_INT}
            Project Manager: local project create/select available
            Owner Policy Settings: local research/build/test/repository-read controls available
            AI Coordinator: local task planner available
            AI chat: ${prefs.getString("ai_provider", "Gemini")} • model ${prefs.getString("ai_model", AiClient.DEFAULT_MODEL)} • key saved: ${if (secrets.has("gemini")) "yes" else "no"} • web search: ${prefs.getBoolean("ai_web", true)}
            Voice input: Android speech-to-text (hi-IN)
            Visual studio, remote GitHub editing and server tools: not implemented yet
            Selected project: ${selectedProject()}
            Do not include passwords, API keys, private tokens or other secrets.
        """.trimIndent()

    private fun showReport() {
        base("Diagnostic Report", "नीचे के टेक्स्ट को दबाकर Select/Copy करें।")
        content.addView(label(diagnosticReport(), 14f))
        content.addView(action("पूरी रिपोर्ट कॉपी करें") { copyReport() })
        content.addView(action("मुख्य स्क्रीन") { renderHome() })
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("AppForge AI diagnostic report", diagnosticReport()))
        toast("Diagnostic report कॉपी हो गई")
    }

    // ---------------- 1.2.0: AI chat (Gemini free tier now, Claude later) ----------------
    private fun loadChat() {
        chat.clear()
        val raw = prefs.getString("chat_history", null) ?: return
        try {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                chat.add(ChatTurn(o.getString("r"), o.getString("t")))
            }
        } catch (e: Exception) {
            chat.clear()
        }
    }

    private fun saveChat() {
        val arr = org.json.JSONArray()
        chat.takeLast(40).forEach { arr.put(org.json.JSONObject().put("r", it.role).put("t", it.text)) }
        prefs.edit().putString("chat_history", arr.toString()).apply()
    }

    private fun bubble(turn: ChatTurn): TextView =
        label((if (turn.role == "user") "आप: " else "AI: ") + turn.text, 15f).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(if (turn.role == "user") 0xFFE8F0FE.toInt() else 0xFFF1F3F4.toInt())
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, dp(4), 0, dp(4))
            layoutParams = lp
        }

    private fun renderChat() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(16), dp(12), dp(8))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(label("AI चैट • ${prefs.getString("ai_provider", "Gemini")}", 20f).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        top.addView(action("⚙") { renderAiSettings() })
        top.addView(action("नई बात") {
            chat.clear(); saveChat(); renderChat()
        })
        top.addView(action("←") { renderHome() })
        root.addView(top)
        if (!secrets.has("gemini")) root.addView(label("पहले ⚙ सेटिंग में Gemini चाबी एक बार चिपकाकर सेव करें।", 14f))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chat.forEach { box.addView(bubble(it)) }
        val scroll = ScrollView(this).apply {
            addView(box)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(scroll)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(this).apply {
            hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"
            minLines = 1
            maxLines = 5
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(input)
        row.addView(action("🎤") { startVoice() })
        row.addView(action("➤") { send() })
        root.addView(row)
        chatBox = box; chatScroll = scroll; chatInput = input
        setContentView(root)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun send() {
        val input = chatInput ?: return
        val text = input.text.toString().trim()
        if (text.isEmpty() || busy) return
        val key = secrets.get("gemini")
        if (key.isNullOrBlank()) {
            toast("पहले ⚙ सेटिंग में चाबी सेव करें"); return
        }
        busy = true
        input.setText("")
        val turn = ChatTurn("user", text)
        chat.add(turn); saveChat()
        chatBox?.addView(bubble(turn))
        val waiting = label("AI सोच रहा है…", 14f)
        chatBox?.addView(waiting)
        chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        val model = prefs.getString("ai_model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
        val web = prefs.getBoolean("ai_web", true)
        val history = chat.toList()
        Thread {
            val ans = AiClient.ask(key, model, history, web)
            runOnUiThread {
                busy = false
                chatBox?.removeView(waiting)
                if (ans.error != null) {
                    chatBox?.addView(label("⚠ " + ans.error, 14f))
                } else {
                    val src = if (ans.sources.isEmpty()) "" else "\n\nस्रोत:\n" + ans.sources.joinToString("\n") { "• ${it.first} — ${it.second}" }
                    val reply = ChatTurn("model", ans.text + src)
                    chat.add(reply); saveChat()
                    chatBox?.addView(bubble(reply))
                }
                chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
            }
        }.start()
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलिए…")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, voiceRequest)
        } catch (e: Exception) {
            toast("इस फ़ोन में बोलकर लिखना उपलब्ध नहीं")
        }
    }

    @Deprecated("Activity result API is not used in this plain-View app")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == voiceRequest && resultCode == RESULT_OK) {
            val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            chatInput?.let { it.setText((it.text.toString() + " " + said).trim()); it.setSelection(it.text.length) }
        }
    }

    private fun renderAiSettings() {
        base("AI सेटिंग", "चाबी इसी फ़ोन में ताले (Android Keystore) में रहती है • APK या GitHub कोड में नहीं जाती")
        content.addView(label("AI सेवा: Gemini (मुफ़्त स्तर) • Claude बाद में जुड़ेगा", 16f))
        val keyField = EditText(this).apply {
            hint = if (secrets.has("gemini")) "चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "Gemini चाबी (AIza...) यहाँ चिपकाएँ"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        content.addView(keyField)
        val modelField = EditText(this).apply {
            hint = "मॉडल"
            setText(prefs.getString("ai_model", AiClient.DEFAULT_MODEL))
        }
        content.addView(label("मॉडल (आम तौर पर बदलें नहीं):", 13f))
        content.addView(modelField)
        val web = CheckBox(this).apply {
            text = "जवाब में नेट-सर्च (Google) इस्तेमाल करें"
            isChecked = prefs.getBoolean("ai_web", true)
        }
        content.addView(web)
        content.addView(action("सेव करें") {
            val k = keyField.text.toString().trim()
            if (k.isNotEmpty()) secrets.put("gemini", k)
            prefs.edit().putString("ai_model", modelField.text.toString().trim().ifEmpty { AiClient.DEFAULT_MODEL })
                .putBoolean("ai_web", web.isChecked).putString("ai_provider", "Gemini").apply()
            toast(if (secrets.has("gemini")) "सेव हुआ • चाबी ताले में" else "सेव हुआ • चाबी अभी नहीं डाली")
            renderAiSettings()
        })
        content.addView(action("चाबी हटाएँ") { secrets.put("gemini", ""); toast("चाबी हटा दी"); renderAiSettings() })
        content.addView(action("मुफ़्त चाबी कहाँ से? (aistudio.google.com)") {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) } catch (e: Exception) { toast("ब्राउज़र नहीं खुला") }
        })
        content.addView(label("स्थिति: चाबी ${if (secrets.has("gemini")) "सेव है ✓" else "नहीं है"}", 14f))
        content.addView(action("AI चैट खोलें") { renderChat() })
        content.addView(action("मुख्य स्क्रीन") { renderHome() })
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
