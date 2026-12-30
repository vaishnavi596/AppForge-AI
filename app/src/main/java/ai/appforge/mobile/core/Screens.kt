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

internal fun AppCore.renderCi() {
    base("CI और मदद", "GitHub वर्कफ़्लो: दोनों रेपो • ताज़ा 4-4 दौड़ें", "ci")
    content.addView(row(action("← होम") { renderHome() }, action("📋 workflow सूची") { chatWith("workflow सूची", true) }, action("🆘 मदद-पैकेज कॉपी") { copyHelpPack() }))
    val out = label("देख रहा हूँ…", 13f, TEXT)
    content.addView(out)
    var last = ""
    content.addView(row(action("🔄 फिर देखें") { renderCi() }, action("📋 कॉपी") { copyText("ci", last) }))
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
    base("BOT KING: रिपोर्ट जाँच", "BOT KING → Options → ऑर्डर डैशबोर्ड → नीचे 'मार्केट जाँच' → 'कॉपी करें' → यहाँ चिपकाएँ", "report_check")
    bkTabs("report")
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
    val bk = label(MemorySync.status, 12f, MUTED)   // the status already starts with "बैकअप"
    content.addView(bk)
    if (review.lastList().isNotEmpty()) {
        val rc = card()
        rc.addView(label("🔧 ऐप की अपनी सुधार-सूची (" + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(review.lastAt())) + ")", 13f, GOLD, true))
        rc.addView(label(review.lastList(), 12f))
        rc.addView(label("'याद:' वाली बातें ऐप ने खुद याद में जोड़ दीं। 'कोड:' वाली सिर्फ़ सुझाव हैं — चैट में 'ऐप बदलो: …' लिखकर लगवाओ (CI हरी होने पर ही लगेगा)।", 11f, MUTED))
        content.addView(rc)
    }
    content.addView(action("☁ अभी पूरा बैकअप करें (याद, चैट, सूचियाँ, सेटिंग)") {   // 2.72.2: everything that can come back after a reinstall, in one press
        bk.text = "बैकअप चल रहा है…"
        Thread {
            val tk = secrets.get("github") ?: ""
            val r = try { MemorySync.diagnose(tk, notebook) } catch (e: Exception) { "⚠ याद: " + e.javaClass.simpleName }
            val ch = try { MemorySync.chatBackup(tk, prefs.getString("chat_v2", "[]") ?: "[]").ifBlank { "चैट बैकअप: टोकन नहीं" } } catch (e: Exception) { "⚠ चैट: " + e.javaClass.simpleName }
            val st = try { MemorySync.settingsBackup(tk, prefs).ifBlank { "सेटिंग बैकअप: टोकन नहीं" } } catch (e: Exception) { "⚠ सेटिंग: " + e.javaClass.simpleName }
            val at = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())
            runOnUiThread { bk.text = r + "\n" + ch + " • " + st + " • समय " + at + "\n(चाबियाँ और BOT KING लॉगिन कभी बैकअप में नहीं जाते: नया ऐप लगाने के बाद दोबारा डालें)" }
        }.start()
    })
    // 2.76.0: how much is kept, the filter, and what was taken out (one press brings it back)
    val taken = notebook.taken()
    content.addView(label("चालू याद " + notebook.all().size + "/" + Notebook.KEEP + " • संग्रह में " + notebook.archive().size + " • कुल " + notebook.total() + " (कुछ भी मिटता नहीं; पुरानी बातें संग्रह में रहती हैं और खोज में काम आती हैं)", 12f, MUTED))
    prefs.getString("memfilter_last", "")?.takeIf { it.isNotBlank() }?.let { content.addView(label(it + " • " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(prefs.getLong("memfilter_at", 0L))), 12f, MUTED)) }
    // 2.78.0: with up to 2,000 memories the check runs off the screen's thread (the page opens at once; the counts follow a moment later)
    val judgeLine = label("छँटाई की परख: गिन रहा है…", 12f, MUTED)
    content.addView(judgeLine)
    content.addView(row(action("🧹 अभी छाँटो (पहले बैकअप)") {
        bk.text = "पहले पूरा बैकअप, फिर छँटाई…"
        Thread { val r = try { MemorySync.filterIfDue(secrets.get("github") ?: "", notebook, prefs, force = true) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }
            runOnUiThread { toast(r.take(120)); renderNotebook() } }.start()
    }, action("🗂 हटाई हुई याद (" + taken.size + ")") { renderTakenMemory() }))
    val doubtBox = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
    content.addView(doubtBox)
    val snap = notebook.all()
    Thread {
        val verdicts = try { MemFilter.judgeCached(snap) } catch (e: Exception) { emptyList() }
        runOnUiThread {
            judgeLine.text = "छँटाई की परख: " + MemFilter.counts(verdicts).joinToString(" • ") { it.first.hi + " " + it.second }
            val doubt = verdicts.filter { it.kind == MemFilter.Kind.DOUBT }
            if (doubt.isNotEmpty()) {
                val dc = card()
                dc.addView(label("❔ ये " + doubt.size + " बातें शायद अब पुरानी हैं; आप तय करें (हटाने पर भी 'हटाई हुई याद' में रहेंगी)", 13f, GOLD, true))
                doubt.take(10).forEach { v -> dc.addView(label("• " + MemFilter.body(v.e).take(160), 12f)); dc.addView(row(action("रखो") { notebook.mark(v.e.q, 1); renderNotebook() }, action("हटाओ") { notebook.moveOut(mapOf(v.e.q to "शक वाली: आपने हटाई")); renderNotebook() })) }
                doubtBox.addView(dc)
            }
        }
    }.start()
    val all = notebook.all().reversed()
    val items = all.take(60)
    if (items.isEmpty()) content.addView(label("अभी कुछ सेव नहीं है।", 13f, MUTED))
    if (all.size > items.size) content.addView(label("नई 60 दिख रही हैं; बाक़ी " + (all.size - items.size) + " भी याद में हैं और खोज में काम आती हैं।", 11f, MUTED))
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

/** 2.76.0: "हटाई हुई याद": what the owner, the filter or the bad-line rule took out, with the reason; one press brings each back. */
internal fun AppCore.renderTakenMemory() {
    base("हटाई हुई याद", "यहाँ से कुछ नहीं मिटता; 'वापस लाओ' दबाते ही बात फिर याद में आ जाती है", "notebook")
    content.addView(row(action("← याद") { renderNotebook() }, action("← होम") { renderHome() }))
    val list = notebook.taken()
    if (list.isEmpty()) content.addView(label("अभी कुछ नहीं हटाया गया।", 13f, MUTED))
    list.take(80).forEach { x ->
        val c = card()
        val why = when { x.w == "removed" -> "आपने हटाई"; x.w == "bad" -> "AI की 'मैं नहीं कर सकता' वाली बात"; x.w.startsWith("filtered:") -> x.w.removePrefix("filtered:"); else -> x.w }
        c.addView(label("वजह: " + why + " • " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(x.at)), 11f, MUTED))
        c.addView(label(MemFilter.body(x.e).take(400), 13f))
        c.addView(action("↩ वापस लाओ") { notebook.bringBack(x); toast("याद में वापस आ गई"); renderTakenMemory() })
        content.addView(c)
    }
    if (list.size > 80) content.addView(label("और " + (list.size - 80) + " पुरानी हैं (बैकअप में भी)।", 11f, MUTED))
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

// ---------------- projects / policies / app report ----------------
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

internal fun AppCore.renderJournal() {
    base("BOT KING: जर्नल", "BOT KING का काम-लॉग (GitHub) पढ़ें • सारांश याद में • अपना नोट जर्नल में लिखें", "journal")
    bkTabs("journal")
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
        c.addView(row(action("📋 कॉपी") { copyText("जर्नल सारांश", sum) }))   // 2.47.0
        content.addView(c)
    }
    content.addView(label("✍ अपना नोट (जर्नल में लिखें)", 14f, GOLD, true))
    val tok = secrets.has(tokenKey)
    content.addView(label("GitHub चाबी: " + (if (tok) "सेव है ✓" else "नहीं है • सेटिंग → चाबियाँ में डालें"), 11f, if (tok) GREEN else RED))
    val note = field("आज का नोट / फ़ैसला", 4)
    content.addView(note)
    val out = label("", 12f, MUTED)
    content.addView(row(action("📝 जर्नल में लिखें", true) {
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
}
