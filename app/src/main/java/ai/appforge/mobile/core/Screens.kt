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

// 2.41.0: part of AppCore, moved into its own file so each file stays small enough for the app to read and change itself.

internal fun AppCore.renderHome() {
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

internal fun AppCore.renderCi() {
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

// ---------------- 2.40.0: exam (the app's own understanding, without AI) ----------------
internal fun AppCore.examTileText(): String {
    val h = try { Exam.history(prefs).lastOrNull() } catch (e: Exception) { null }
    return if (h == null) "पढ़ाई • बिल्डिंग • कोड • हिसाब-समझ, x/10" else "पढ़ाई ${h[1]}/10 • बिल्डिंग ${h[2]}/10 • कोड ${h[3]}/10" + (if (h.size > 5) " • हिसाब-समझ ${h[5]}/10" else "")
}

internal fun AppCore.renderExam() {
    base("परीक्षा", "ऐप की अपनी समझ, बिना AI: हर हिस्से के 10 सवाल (ज्ञान-पन्ना + CI ग़लती पढ़ना + पक्का सुधार)", "exam")
    val status = label(Knowledge.status, 12f, MUTED)
    content.addView(row(action("▶ परीक्षा चलाओ", true) {
        status.text = "⏳ चल रही है…"
        Thread {
            val r = try { Exam.run() } catch (e: Throwable) { null }
            runOnUiThread {
                if (r == null) { status.text = "⚠ परीक्षा नहीं चली" } else { examLast = r; Exam.save(prefs, r, VERSION); journalNote("परीक्षा: " + r.line() + " • ऐप " + VERSION); renderExam() }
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
        hist.reversed().forEach { h -> hc.addView(label(java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(h[0].toLongOrNull() ?: 0L)) + " • " + h[1] + " | " + h[2] + " | " + h[3] + (if (h.size > 5) " | " + h[5] else "") + (if (h.size > 4) " • " + h[4] else ""), 11f)) }
        content.addView(hc)
    }
}

// ---------------- BOT KING report check (layer 1 only, no internet) ----------------
internal fun AppCore.renderReportCheck() {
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
internal fun AppCore.renderNotebook() {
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

internal fun AppCore.addNoteDialog() {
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
internal fun AppCore.check(key: String, title: String, def: Boolean): CheckBox = CheckBox(this).apply {
    text = title
    textSize = 14f
    setTextColor(TEXT)
    isChecked = prefs.getBoolean(key, def)
    setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
}

internal fun AppCore.renderAiSettings() {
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
    val hasCl = secrets.has("claude")
    content.addView(label("तीसरा AI: Claude (Anthropic) • ऐप वही साफ़ सवाल-पैकेट भेजता है, बस चाबी चाहिए • चाबी " + (if (hasCl) "सेव है ✓" else "नहीं है"), 13f, if (hasCl) GREEN else MUTED))
    val clField = field(if (hasCl) "Claude चाबी सेव है (बदलनी हो तो नई चिपकाएँ)" else "Claude चाबी (sk-ant-...) यहाँ चिपकाएँ")
    clField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    content.addView(clField)
    content.addView(check("primary_claude", "Claude चाबी हो तो Claude मुख्य AI (NVIDIA/Gemini बैकअप)", false))
    content.addView(check("stream_on", "जवाब शब्द-दर-शब्द आता दिखे (NVIDIA)", true))
    content.addView(check("journal_auto", "ऐप हर काम के बाद जर्नल ख़ुद लिखे (GitHub पर)", true))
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
        val ck = clField.text.toString().trim()
        if (ck.isNotEmpty()) { secrets.put("claude", ck); AiClient.claudeModelId = "" }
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
internal fun AppCore.renderProjects() {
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

internal fun AppCore.addProjectDialog() {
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

internal fun AppCore.renderPolicies() {
    base("मालिक की नीति", "ये सेटिंग इस फ़ोन पर लागू हैं", "policies")
    content.addView(check("policy.research", "नेट से जानकारी जुटाने की अनुमति", true))
    content.addView(check("policy.build", "Build चलाने की अनुमति", true))
    content.addView(check("policy.test", "Tests चलाने की अनुमति", true))
    content.addView(check("policy.repo_read", "Repository पढ़ने की अनुमति", true))
    content.addView(label("हमेशा मालिक की मंज़ूरी ज़रूरी:", 14f, GOLD, true))
    content.addView(label("• Repository में कोड लिखना / बदलना\n• सर्वर कमांड चलाना\n• Production deploy / release\n• डेटा या फ़ाइलें हटाना", 13f))
    content.addView(action("← होम") { renderHome() })
}

internal fun AppCore.appReport(): String = listOf(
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

internal fun AppCore.showReport() {
    base("ऐप रिपोर्ट", "टेक्स्ट दबाकर चुनें, या एक टैप में कॉपी करें", "app_report")
    content.addView(label(appReport(), 13f))
    val copy = action("📋 कॉपी करें", true) {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("AppForge AI report", appReport()))
        toast("रिपोर्ट कॉपी हो गई")
    }
    content.addView(row(copy, action("← होम") { renderHome() }))
}

internal fun AppCore.renderDoctor() {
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

internal fun AppCore.renderJournal() {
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
