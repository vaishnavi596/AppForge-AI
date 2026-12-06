package ai.appforge.mobile

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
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
        base("AppForge AI", "आपका AI Software Studio • Version 1.1.0")
        content.addView(label("चुना हुआ प्रोजेक्ट: ${selectedProject()}", 18f))
        content.addView(label("यह बिल्ड स्थानीय Project Manager, Owner Policy और शुरुआती Task Coordinator देता है।"))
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
            App version: 1.1.0 (Project Manager foundation)
            Package: ai.appforge.mobile
            Android version: ${Build.VERSION.RELEASE}
            Android SDK: ${Build.VERSION.SDK_INT}
            Project Manager: local project create/select available
            Owner Policy Settings: local research/build/test/repository-read controls available
            AI Coordinator: local task planner available; no cloud AI execution
            Voice, visual studio, remote GitHub editing and server tools: not implemented yet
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

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
