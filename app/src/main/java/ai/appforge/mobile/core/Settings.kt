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


// 2.44.0: one settings page in four parts (keys, AI, permissions, health). It takes the place of the old
// AI settings, policy, projects, doctor and app-report pages; the old names open the right part.

internal fun AppCore.renderAiSettings() = renderSettings("ai")
internal fun AppCore.renderPolicies() = renderSettings("perm")
internal fun AppCore.renderProjects() = renderSettings("perm")
internal fun AppCore.renderDoctor() = renderSettings("health")
internal fun AppCore.showReport() = renderSettings("health")

internal fun AppCore.renderSettings(tab: String = prefs.getString("set_tab", "keys") ?: "keys") {
    prefs.edit().putString("set_tab", tab).apply()
    base("सेटिंग", "", "settings")
    content.addView(row(action("← होम") { renderHome() }, action("AI चैट") { renderChat() }))
    content.addView(tabBar(listOf("keys" to "चाबियाँ", "ai" to "AI", "perm" to "अनुमतियाँ", "health" to "सेहत"), tab) { renderSettings(it) })
    when (tab) {
        "ai" -> setAi()
        "perm" -> setPerm()
        "health" -> setHealth()
        else -> setKeys()
    }
}

/** 2.72.0: after a reinstall the GitHub key brings back memory, chat, lists and settings at once (2.72.3: also after "चाबियाँ वापस लाएँ"). */
internal fun AppCore.afterGithubKey(v: String) {
    lastRestoreCall = System.currentTimeMillis()
    Thread {
        val m = try { MemorySync.restore(v, notebook) } catch (e: Exception) { "" }
        val s = try { MemorySync.settingsRestore(v, prefs) } catch (e: Exception) { "" }
        val ch = try { if (chat.isEmpty()) MemorySync.chatRestore(v) else "" } catch (e: Exception) { "" }
        runOnUiThread {
            if (ch.length > 2) try { prefs.edit().putString("chat_v2", ch).apply(); loadChat() } catch (e: Exception) { }
            val l = listOf(m, s).filter { it.isNotBlank() }.joinToString(" • ")
            if (l.isNotBlank()) toast(l)
        }
    }.start()
}
internal var lastRestoreCall = 0L

private fun AppCore.setKeys() {
    content.addView(label("चाबियाँ इसी फ़ोन के ताले (Android Keystore) में रहती हैं; APK या GitHub में नहीं जातीं।", 11f, MUTED))
    keyCarryCard()
    listOf(Triple("nvidia", "NVIDIA", "nvapi-…"), Triple("gemini", "Gemini", "AIza…"), Triple("claude", "Claude", "sk-ant-…"), Triple("groq", "Groq", "gsk_… console.groq.com पर बनी"), Triple("openrouter", "OpenRouter", "sk-or-… openrouter.ai पर बनी (सिर्फ़ मुफ़्त मॉडल)"), Triple("github", "GitHub", "github_pat_…"), Triple("fixcode", "सुधार-कोड", "आपका छोटा कोड")).forEach { (k, name, hint) ->
        val c = card()
        c.orientation = LinearLayout.HORIZONTAL
        c.gravity = Gravity.CENTER_VERTICAL
        c.setPadding(dp(10), dp(6), dp(6), dp(6))   // 2.72.4: the buttons were cut at the bottom
        val has = secrets.has(k)
        val n = label(name, 14f, GOLD, true); n.maxLines = 1; n.isSingleLine = true; n.layoutParams = LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.WRAP_CONTENT)   // 2.73.1: "OpenRouter" broke onto two lines at dp(80)
        val s = label(if (has) "सेव है" else "नहीं है", 12f, if (has) GREEN else MUTED); s.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        c.addView(n); c.addView(s)
        val b1 = mini(if (has) "बदलें" else "डालें") { keyDialog(k, name, hint) }
        c.addView(b1)
        if (has) c.addView(mini("हटाएँ") {
            AlertDialog.Builder(this).setTitle("$name चाबी हटाएँ?").setNegativeButton("नहीं", null)
                .setPositiveButton("हटाएँ") { _, _ -> secrets.put(k, ""); toast("$name चाबी हटा दी"); renderSettings("keys") }.show()
        })
        for (i in 2 until c.childCount) { val v = c.getChildAt(i); (v.layoutParams as? LinearLayout.LayoutParams)?.let { it.setMargins(0, 0, dp(5), 0); v.layoutParams = it }; v.setPadding(dp(10), dp(6), dp(10), dp(6)) }
        content.addView(c)
    }
    content.addView(label("GitHub चाबी: ऐप ख़ुद को बदले, जर्नल लिखे, CI देखे • 3 रेपो: AppForge-AI, volume-king, tv-app", 11f, MUTED))
    content.addView(row(action("मुफ़्त Gemini चाबी (aistudio)") {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) } catch (e: Exception) { toast("ब्राउज़र नहीं खुला") }
    }))
}

private fun AppCore.keyDialog(k: String, name: String, hint: String) {
    val f = field("$name चाबी ($hint) यहाँ चिपकाएँ")
    f.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val box = LinearLayout(this); box.setPadding(dp(16), dp(8), dp(16), 0); box.addView(f)
    f.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    AlertDialog.Builder(this).setTitle("$name चाबी").setView(box).setNegativeButton("रद्द", null)
        .setPositiveButton("सेव") { _, _ ->
            val v = f.text.toString().trim()
            if (v.isNotEmpty()) {
                secrets.put(k, v)
                if (k == "claude") AiClient.claudeModelId = ""
                if (k == "nvidia") Thread { try { AiClient.nvidiaCheckAvailable(v) } catch (e: Exception) { } }.start()
                if (k == "github") afterGithubKey(v)
                toast("$name चाबी ताले में सेव")
            }
            renderSettings("keys")
        }.show()
}

private fun AppCore.setAi() {
    phoneAiSection()   // 2.46.0
    content.addView(label("मुख्य AI (बाक़ी बैकअप रहेंगे):", 13f, GOLD, true))
    val main = mainAiName()
    content.addView(row(
        chip("NVIDIA", main == "NVIDIA") { if (!secrets.has("nvidia")) toast("पहले 'चाबियाँ' में NVIDIA चाबी डालें") else { prefs.edit().putBoolean("primary_nv", true).putBoolean("primary_claude", false).apply(); renderSettings("ai") } },
        chip("Gemini", main == "Gemini") { if (!secrets.has("gemini")) toast("पहले 'चाबियाँ' में Gemini चाबी डालें") else { prefs.edit().putBoolean("primary_nv", false).putBoolean("primary_claude", false).apply(); renderSettings("ai") } },
        chip("Claude", main == "Claude") { if (!secrets.has("claude")) toast("पहले 'चाबियाँ' में Claude चाबी डालें") else { prefs.edit().putBoolean("primary_claude", true).apply(); renderSettings("ai") } }))
    content.addView(label("NVIDIA मॉडल (अभी: " + AiClient.nvModel.substringAfter('/') + "):", 12f, MUTED))
    val mr = row()
    AiClient.NV_CHOICES.forEach { m -> mr.addView(chip(m.substringAfter('/'), m == AiClient.nvModel) { AiClient.nvModel = m; prefs.edit().putString("nv_model", m).apply(); toast("NVIDIA मॉडल: " + m.substringAfter('/')); renderSettings("ai") }) }
    content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(mr) })
    val modelField = field("Gemini मॉडल")
    modelField.setText(prefs.getString("ai_model", AiClient.DEFAULT_MODEL))
    modelField.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    content.addView(row(modelField, action("सेव") {
        prefs.edit().putString("ai_model", modelField.text.toString().trim().ifEmpty { AiClient.DEFAULT_MODEL }).putString("ai_provider", "Gemini").apply(); toast("Gemini मॉडल सेव")
    }))
    content.addView(action("🔎 Gemini चाबी जाँचें") {
        toast("Gemini चाबी जाँच रहा…")
        Thread {
            val r = try { AiClient.geminiCheck(secrets.get("gemini") ?: "") } catch (e: Throwable) { "Gemini जाँच नहीं हो पाई: " + e.javaClass.simpleName }
            val best = AiClient.lastBestGemini
            if (best.isNotEmpty()) { prefs.edit().putString("ai_model", best).putString("ai_provider", "Gemini").apply(); AiClient.gemModel = best }   // 2.48.3: auto-select the fastest working model
            runOnUiThread { showText("Gemini चाबी जाँच", r + if (best.isNotEmpty()) "\n\n✔ ऐप का Gemini मॉडल अपने-आप बदला: $best" else "\n\n✘ कोई मॉडल जवाब नहीं दे पाया — NVIDIA ही चलेगा") }   // 2.48.1: a dialog stays until closed (the toast vanished too fast)
        }.start()
    })
    content.addView(label("कैसे काम करे:", 13f, GOLD, true))
    listOf(
        Triple("auto_ai", "हल न मिले तो अपने-आप AI से पूछें", true),
        Triple("free_web", "पहले मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia)", true),
        Triple("ai_web", "AI जवाब में Google नेट-सर्च इस्तेमाल करे", true),
        Triple("stream_on", "जवाब शब्द-दर-शब्द आता दिखे (NVIDIA)", true),
        Triple("agent_on", "कोड/CI/ऐप के सवाल पर AI ख़ुद फ़ाइलें पढ़े", true),
        Triple("nv_fallback", "NVIDIA का एक मॉडल फेल हो तो अगले पर जाए", true),
        Triple("learn", "बातचीत से सीखकर याद बनाए", true),
        Triple("journal_auto", "हर काम के बाद जर्नल ख़ुद लिखे (GitHub)", true)
    ).forEach { (k, t, d) ->
        val cb = check(k, t, d)
        cb.textSize = 13f
        if (k == "nv_fallback") cb.setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(k, v).apply(); AiClient.nvFallbackOn = v }
        content.addView(cb)
    }
    content.addView(label("AI जो ऐप पढ़ सकता है: " + RepoTools.repos().joinToString(" • ") { it.name } + " • नया: हर लाइन में नाम=owner/repo@शाखा", 11f, MUTED))
    val repoField = field("जोड़े गए ऐप (जैसे: मेरा ऐप=vaishnavi596/my-app@main)")
    repoField.setText(prefs.getString("extra_repos", "") ?: "")
    content.addView(repoField)
    content.addView(action("ऐप-सूची सेव करें") {
        val txt = repoField.text.toString().trim()
        val parsed = RepoTools.parseExtra(txt)
        prefs.edit().putString("extra_repos", txt).apply()
        RepoTools.extra = parsed
        toast(parsed.size.toString() + " ऐप जुड़े")
        renderSettings("ai")
    })
}

private fun AppCore.setPerm() {
    content.addView(label("ऐप अपने-आप कर सकता है:", 13f, GOLD, true))
    content.addView(check("policy.research", "नेट से जानकारी जुटाना", true))
    content.addView(check("policy.build", "Build चलाना", true))
    content.addView(check("policy.test", "Tests चलाना", true))
    content.addView(check("policy.repo_read", "Repository पढ़ना", true))
    content.addView(label("हमेशा मालिक की मंज़ूरी ज़रूरी:", 13f, GOLD, true))
    content.addView(label("• Repository में कोड लिखना / बदलना\n• सर्वर कमांड चलाना\n• Production deploy / release\n• डेटा या फ़ाइलें हटाना", 12f))
    content.addView(label("प्रोजेक्ट (अभी: " + selectedProject() + "):", 13f, GOLD, true))
    val pr = row()
    projects().sorted().forEach { p -> pr.addView(chip(p, p == selectedProject()) { prefs.edit().putString("selected_project", p).apply(); renderSettings("perm") }) }
    pr.addView(chip("+ नया") { addProjectDialog() })
    content.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
}

private fun AppCore.setHealth() {
    val c = card(GOLD)
    c.addView(label("ऐप " + VERSION + " • खोल v" + shellApi(), 14f, GOLD, true))
    c.addView(label("चल रहा कोड: " + ShellInfo.source, 12f))
    c.addView(label("नया कोड देखना: " + (if (ShellInfo.checking.isEmpty()) "अभी नहीं देखा" else ShellInfo.checking), 11f, MUTED))
    c.addView(label("📝 " + examTileText() + " • 📗 सीखे सुधार " + FixBook.count(prefs) + (if (Guard.pendingText(prefs).isNotEmpty()) " • 🛡 " + Guard.pendingText(prefs) else ""), 11f, MUTED))
    c.addView(label("AI की मुफ़्त सीमा: " + usageLine(0), 11f))
    content.addView(c)
    content.addView(row(action("🔄 नया कोड देखें", true) { ShellInfo.checkNow?.invoke(); toast("देख रहा हूँ… कुछ सेकंड बाद यह हिस्सा फिर खोलें") },
        action("📝 परीक्षा") { renderExam() }))
    val speedOut = label(if (AiClient.nvSpeed.isEmpty()) "मॉडल गति-जाँच अभी नहीं हुई" else "गति: " + AiClient.nvSpeed.entries.sortedBy { it.value }.joinToString(" • ") { it.key.substringAfter('/') + " " + String.format("%.1f", it.value) + " से" }, 11f, MUTED)
    content.addView(row(action("⚡ मॉडल गति-जाँच") {
        val nk = secrets.get("nvidia") ?: ""
        if (nk.isBlank()) { toast("पहले NVIDIA चाबी डालें"); return@action }
        speedOut.text = "चारों से एक साथ पूछ रहा… (अधिकतम 70 सेकंड)"
        Thread {
            val runs = try { AiClient.nvidiaBenchmark(nk) } catch (e: Exception) { emptyList() }
            val j = org.json.JSONObject(); AiClient.nvSpeed.forEach { (k, v) -> j.put(k, v) }
            prefs.edit().putString("nv_speed", j.toString()).apply()
            runOnUiThread { speedOut.text = runs.joinToString("\n") { (if (it.answer.error == null) "✓ " else "✗ ") + it.model.substringAfter('/') + " — " + String.format("%.1f", it.sec) + " से" } + "\nतेज़ लेन: " + AiClient.nvFastLane().joinToString(" → ") { it.substringAfter('/') } }
        }.start()
    }))
    content.addView(speedOut)
    phoneAiCheckRow()   // 2.46.0
    val lg = ShellInfo.log()
    val l = card()
    l.addView(label("एरर / बदलाव का लॉग", 13f, GOLD, true))
    l.addView(label(if (lg.isEmpty()) "अभी कोई एरर नहीं ✓" else lg.lines().takeLast(25).reversed().joinToString("\n"), 11f, if (lg.isEmpty()) GREEN else TEXT))
    content.addView(l)
    content.addView(row(action("लॉग कॉपी") { copyText("doctor", "AppForge " + VERSION + " • " + ShellInfo.source + "\n" + lg) },
        action("लॉग साफ़") { ShellInfo.clear(); renderSettings("health") },
        action("📋 ऐप रिपोर्ट कॉपी") { copyText("AppForge AI report", appReport()) }))
    val rep = label(appReport(), 11f, MUTED)
    rep.visibility = View.GONE
    content.addView(chip("ऐप रिपोर्ट दिखाएँ / छिपाएँ") { rep.visibility = if (rep.visibility == View.GONE) View.VISIBLE else View.GONE })
    content.addView(rep)
}
