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
import ai.appforge.mobile.core.AppCore.Msg
import ai.appforge.mobile.core.AppCore.Companion.VERSION
import ai.appforge.mobile.core.AppCore.Companion.BG
import ai.appforge.mobile.core.AppCore.Companion.PANEL
import ai.appforge.mobile.core.AppCore.Companion.PANEL2
import ai.appforge.mobile.core.AppCore.Companion.GOLD
import ai.appforge.mobile.core.AppCore.Companion.TEXT
import ai.appforge.mobile.core.AppCore.Companion.MUTED
import ai.appforge.mobile.core.AppCore.Companion.GREEN
import ai.appforge.mobile.core.AppCore.Companion.RED


// 2.44.0: the new home (one screen, no scrolling): live state, ask from home, quick commands, 5 tiles, recent questions.

internal fun AppCore.mainAiName(): String = when {
    secrets.has("claude") && prefs.getBoolean("primary_claude", false) -> "Claude"
    secrets.has("nvidia") && prefs.getBoolean("primary_nv", true) -> "NVIDIA"
    secrets.has("gemini") -> "Gemini"
    secrets.has("nvidia") -> "NVIDIA"
    else -> "कोई नहीं"
}

/** opens the chat with this text in the box; send=true asks it at once. */
internal fun AppCore.chatWith(text: String, sendNow: Boolean) {
    renderChat()
    val f = chatInput ?: return
    if (sendNow) { quickSend(text); return }
    f.setText(text); f.setSelection(f.text.length); f.requestFocus()
}

internal fun AppCore.renderHome() {
    base("4G AI", "", "home")
    val yes = { k: String -> if (secrets.has(k)) "✓" else "✗" }
    val st = card()
    st.addView(label("AI: NVIDIA " + yes("nvidia") + " • Gemini " + yes("gemini") + " • Claude " + yes("claude") + " • Groq " + yes("groq") + " • OpenRouter " + yes("openrouter") + "  |  मुख्य: " + mainAiName(), 12f, TEXT))
    val ciL = label("CI: देख रहा…", 12f, MUTED)
    st.addView(ciL)
    st.addView(label("BOT KING: " + (if (secrets.has("botking")) "जुड़ा" else "नहीं जुड़ा") + "  |  याद " + notebook.all().size + "  |  परीक्षा: " + examTileText().substringBefore(" • कोड"), 12f, TEXT))
    content.addView(st)
    if (prefs.all.keys.none { it.startsWith("secret_") }) {   // 2.72.3: a freshly installed app: bring the keys back from the sealed file first
        val kc = card(GOLD)
        kc.addView(label("नया ऐप? पुराने ऐप में बनाई चाबियों वाली फ़ाइल से सारी चाबियाँ, BOT KING लॉगिन, याद और चैट वापस लाएँ।", 12f, TEXT))
        kc.addView(action("🔓 चाबियाँ वापस लाएँ", true) { keyImportPick() })
        content.addView(kc)
    }
    Thread {
        val s = try { CiStatus.summary(secrets.get("github") ?: "") } catch (e: Exception) { "CI: पता नहीं" }
        runOnUiThread { ciL.text = s; ciL.setTextColor(if (s.contains("लाल")) RED else if (s.contains("हरा")) GREEN else MUTED) }
    }.start()
    // ask from home
    val ask = field("यहाँ पूछें…")
    ask.maxLines = 3
    ask.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    val go = action("भेजो", true) { val t = ask.text.toString().trim(); if (t.isNotEmpty()) chatWith(t, true) else renderChat() }
    content.addView(row(ask, action("🎤") { renderChat(); startVoice() }, go))
    content.addView(chipRow(
        "CI देखो" to { chatWith("CI देखो", true) },
        "workflow सूची" to { chatWith("workflow सूची", true) },
        "मदद पैकेज" to { copyHelpPack() },
        "चारों से:" to { chatWith("चारों से: ", false) },
        "ऐप बदलो:" to { chatWith("ऐप बदलो: ", false) }))
    content.addView(row(
        tileS("🗨", "AI चैट", chat.size.toString() + " संदेश • कैमरा, फ़ाइल '+' में") { renderChat() },
        tileS("👑", "BOT KING", "निगरानी • रिपोर्ट जाँच • जर्नल") { renderBotKing() }))
    content.addView(row(
        tileS("🔧", "CI और मदद", "वर्कफ़्लो • फेल स्टेप • मदद पैकेज") { renderCi() },
        tileS("📒", "याद", notebook.all().size.toString() + " जवाब • बैकअप") { renderNotebook() }))
    content.addView(row(tileS("⚙", "सेटिंग", "चाबियाँ • AI • अनुमतियाँ • सेहत (डॉक्टर, परीक्षा, रिपोर्ट)") { renderSettings() }))
    val recent = chat.filter { it.role == "user" && it.text.isNotBlank() && !it.text.startsWith("🖼") }.map { it.text.trim() }.distinct().takeLast(3).reversed()
    if (recent.isNotEmpty()) {
        content.addView(label("हाल के सवाल (दबाएँ: डिब्बे में आ जाएगा)", 12f, GOLD, true))
        recent.forEach { q ->
            val c = card()
            c.setPadding(dp(10), dp(6), dp(10), dp(6))
            c.addView(TextView(this).apply { text = q.lines().first().take(90); textSize = 13f; setTextColor(TEXT); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.isClickable = true
            c.setOnClickListener { chatWith(q, false) }
            content.addView(c)
        }
    }
    content.addView(label("सुरक्षा: कोड बदलना, सर्वर कमांड, डेटा हटाना और deploy बिना मालिक की मंज़ूरी के नहीं होते।", 10f, MUTED))
}
