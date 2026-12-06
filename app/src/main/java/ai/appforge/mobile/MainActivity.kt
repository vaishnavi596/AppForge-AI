package ai.appforge.mobile

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 48, 28, 32)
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
            setPadding(0, 16, 0, 24)
        })

        content.addView(TextView(this).apply {
            text = "Version 1.0.0 • Foundation\n\n" +
                "यह शुरुआती Android shell है। आगे Project Manager, " +
                "Owner-Controlled Policy System, AI Coordinator और GitHub workspace जोड़े जाएँगे।\n\n" +
                "नियमों और अनुमतियों का नियंत्रण प्रोजेक्ट के मालिक के पास होगा। " +
                "तकनीकी, सेवा-प्रदाता और सुरक्षा सीमाएँ स्पष्ट रूप से बताई जाएँगी।\n\n" +
                "This is an early development build, not a finished product."
            textSize = 16f
            setLineSpacing(6f, 1.0f)
        })

        val scroll = ScrollView(this).apply {
            addView(content)
        }
        setContentView(scroll)
    }
}
