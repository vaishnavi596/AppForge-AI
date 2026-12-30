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

internal fun AppCore.renderHome() {   // 2.75.0: look B: raised coloured cards, the GitHub strip first, nothing lost (moved items listed in the build notes)
    Look.light = prefs.getString("home_look", "dark") == "light"
    base("4G AI", "", "home")
    content.setBackgroundColor(Look.PAGE)
    (content.parent as? View)?.setBackgroundColor(Look.PAGE)   // the space below the cards too (light set)
    ((content.parent as? View)?.parent as? View)?.setBackgroundColor(Look.PAGE)
    content.setPadding(dp(8), dp(8), dp(8), dp(12))
    // 1) the GitHub job strip (hidden when no job ran in the last 2 hours)
    content.addView(ghStripView())
    ghStripRefresh()
    GhJob.expiryNote(prefs)?.let { n -> content.addView(homeCard(Look.AMBER_H, "⚠ GitHub काम-चाबी", n) { renderSettings("keys") }) }
    if (prefs.all.keys.none { it.startsWith("secret_") }) {   // 2.72.3: a freshly installed app: bring the keys back from the sealed file first
        val kc = homeCard(Look.AMBER_H, "🔓 नया ऐप?", "पुराने ऐप की चाबियों वाली फ़ाइल से चाबियाँ, BOT KING लॉगिन, याद और चैट वापस लाएँ।") { keyImportPick() }
        content.addView(kc)
    }
    // 2) four state cards, two to a row
    val have = listOf("nvidia", "gemini", "claude", "groq", "openrouter").count { secrets.has(it) }
    val keys = homeCard(Look.AMBER_H, "🔑 चाबियाँ", "$have में से 5 AI ✓ • मुख्य: " + mainAiName() + "\nGitHub " + (if (secrets.has("github")) "✓" else "✗") + " • BOT KING " + (if (secrets.has("botking")) "✓" else "✗")) { renderSettings("keys") }
    val ci = homeCard(Look.INDIGO_H, "⚙ CI", "देख रहा…") { renderCi() }
    content.addView(row2(keys, ci))
    val bk = homeCard(Look.VIOLET_H, "👑 BOT KING", (if (secrets.has("botking")) "जुड़ा" else "नहीं जुड़ा") + " • निगरानी, रिपोर्ट जाँच, जर्नल") { renderBotKing() }
    val mem = homeCard(Look.TEAL_H, "📒 याद", notebook.all().size.toString() + "/" + Notebook.KEEP + " चालू • कुल " + notebook.total()) { renderNotebook() }
    content.addView(row2(bk, mem))
    val ciText = (ci.getChildAt(1) as? TextView)
    Thread {
        val s0 = try { CiStatus.summary(secrets.get("github") ?: "") } catch (e: Exception) { "CI: पता नहीं" }
        runOnUiThread { ciText?.text = s0.removePrefix("CI: "); ciText?.setTextColor(if (s0.contains("लाल")) Look.FAIL else if (s0.contains("हरा")) Look.PASS else Look.INK2) }
    }.start()
    // 3) ask from home: the chat is one tap away
    val ask = field("यहाँ पूछें…")
    ask.maxLines = 3
    ask.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    val go = action("भेजो", true) { val t = ask.text.toString().trim(); if (t.isNotEmpty()) chatWith(t, true) else renderChat() }
    content.addView(row(ask, action("🎤") { renderChat(); startVoice() }, go))
    // 4) quick actions, three to a row, pressable
    content.addView(row3(homeButton(Look.INDIGO_H, "💬 चैट") { renderChat() }, homeButton(Look.INDIGO_H, "🔧 CI और मदद") { renderCi() }, homeButton(Look.VIOLET_H, "👑 BOT KING") { renderBotKing() }))
    content.addView(row3(homeButton(Look.TEAL_H, "📒 याद") { renderNotebook() }, homeButton(Look.SLATE_H, "⚙ सेटिंग") { renderSettings() }, homeButton(Look.CORAL_H, "📷 कैमरा") { renderChat(); capturePhoto() }))
    content.addView(chipRow(
        "ऐप बदलो:" to { chatWith("ऐप बदलो: ", false) },
        "चारों से:" to { chatWith("चारों से: ", false) },
        "🕑 GitHub काम" to { chatWith("GitHub काम सूची", true) },
        "🔑 चाबी जाँचो" to { chatWith("GitHub चाबी जाँचो", true) }))
    val recent = chat.filter { it.role == "user" && it.text.isNotBlank() && !it.text.startsWith("🖼") }.map { it.text.trim() }.distinct().takeLast(3).reversed()
    if (recent.isNotEmpty()) {
        content.addView(label("हाल के सवाल (दबाएँ: डिब्बे में आ जाएगा)", 11f, Look.INK2, true))
        recent.forEach { q ->
            content.addView(TextView(this).apply {
                text = "› " + q.lines().first().take(80); textSize = 12f; setTextColor(Look.INK); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(8), dp(4), dp(8), dp(4)); isClickable = true; setOnClickListener { chatWith(q, false) }
            })
        }
    }
    content.addView(label("4G AI $VERSION • सुरक्षा: कोड बदलना, सर्वर कमांड, डेटा हटाना और deploy बिना मालिक की मंज़ूरी के नहीं होते।", 10f, Look.INK2))
}

/** A raised coloured card: a bold title and one or two short lines; the whole card is a button. */
internal fun AppCore.homeCard(h: Look.Hue, title: String, body: String, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = Look.pressable(this@homeCard, h.bg, h.edge)
    setPadding(dp(12), dp(10), dp(12), dp(12))
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    addView(TextView(this@homeCard).apply { text = title; textSize = 15f; setTextColor(Look.INK); setTypeface(typeface, Typeface.BOLD) })
    addView(TextView(this@homeCard).apply { text = body; textSize = 12f; setTextColor(Look.INK2); maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
    isClickable = true
    setOnClickListener { onClick() }
}

internal fun AppCore.homeButton(h: Look.Hue, text0: String, onClick: () -> Unit): TextView = TextView(this).apply {
    text = text0; textSize = 13f; setTextColor(Look.INK); gravity = Gravity.CENTER
    background = Look.pressable(this@homeButton, h.bg, h.edge, 12)
    setPadding(dp(6), dp(14), dp(6), dp(16))
    isClickable = true
    setOnClickListener { onClick() }
}

internal fun AppCore.row2(a: View, b: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    listOf(a, b).forEach { v -> v.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }; addView(v) }
}
internal fun AppCore.row3(a: View, b: View, c: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    listOf(a, b, c).forEach { v -> v.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }; addView(v) }
}
