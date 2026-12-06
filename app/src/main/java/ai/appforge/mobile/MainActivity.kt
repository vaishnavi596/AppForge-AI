package ai.appforge.mobile

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val reportText: String
        get() = """
            AppForge AI - Diagnostic Report
            App version: 1.0.0 (foundation build)
            Package: ai.appforge.mobile
            Android version: ${Build.VERSION.RELEASE}
            Android SDK: ${Build.VERSION.SDK_INT}

            Current status:
            - Android app shell launches.
            - Copyable diagnostic report is available.
            - Project Manager: planned, not implemented.
            - Owner Policy Settings: documented, not implemented in the app yet.
            - AI chat/coordinator: not implemented yet.
            - Voice, visual studio and server tools: not implemented yet.

            If reporting a problem, add what you tapped and what appeared on screen.
            Do not include passwords, API keys, private tokens or other secrets.
        """.trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 36, 24, 32)
        }

        content.addView(TextView(this).apply {
            text = "AppForge AI"
            textSize = 30f
            gravity = Gravity.CENTER
        })

        content.addView(TextView(this).apply {
            text = "आपका AI Software Studio"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 20)
        })

        content.addView(TextView(this).apply {
            text = "Version 1.0.0 • शुरुआती टेस्ट बिल्ड\n\n" +
                "यह पहला Android foundation build है। अभी इसमें पूरा AI चैट, " +
                "Project Manager और बाकी automation सुविधाएँ नहीं जोड़ी गई हैं।\n\n" +
                "आप नीचे दिया गया टेक्स्ट चुनकर कॉपी कर सकते हैं। " +
                "या पूरा diagnostic report एक बटन से कॉपी करके मुझे भेज सकते हैं।"
            textSize = 16f
            setLineSpacing(5f, 1.0f)
            setTextIsSelectable(true)
        })

        content.addView(Button(this).apply {
            text = "पूरा टेक्स्ट कॉपी करें"
            isAllCaps = false
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("AppForge AI diagnostic report", reportText))
                Toast.makeText(this@MainActivity, "रिपोर्ट कॉपी हो गई। अब इसे यहाँ पेस्ट करें।", Toast.LENGTH_LONG).show()
            }
        })

        content.addView(TextView(this).apply {
            text = "कॉपी होने वाली रिपोर्ट (इस टेक्स्ट को दबाकर भी Select/Copy कर सकते हैं):"
            textSize = 14f
            setPadding(0, 20, 0, 8)
        })

        content.addView(TextView(this).apply {
            text = reportText
            textSize = 14f
            setTextIsSelectable(true)
            setTextIsFocusable(true)
            setPadding(12, 12, 12, 12)
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        setContentView(scroll)
    }
}
