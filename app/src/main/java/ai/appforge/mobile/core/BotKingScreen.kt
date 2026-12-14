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

// ---------------- 1.4.0: BOT KING watch (read-only) ----------------
internal fun AppCore.stopBkTimer() {
    bkTimer?.let { ui.removeCallbacks(it) }
    bkTimer = null
}

internal fun AppCore.bkServer(): String = prefs.getString("bk_server", BotKing.DEFAULT_SERVER) ?: BotKing.DEFAULT_SERVER

internal fun AppCore.botKingContext(): String {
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

internal fun AppCore.dayKey(back: Int = 0): String {
    val c = java.util.Calendar.getInstance(); c.add(java.util.Calendar.DAY_OF_YEAR, -back)
    return java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(c.time)
}

internal fun AppCore.bump(name: String) {
    val k = "u_" + dayKey() + "_" + name
    prefs.edit().putInt(k, prefs.getInt(k, 0) + 1).apply()
}

internal fun AppCore.usageLine(back: Int): String {
    val d = dayKey(back)
    fun n(x: String) = prefs.getInt("u_" + d + "_" + x, 0)
    return (if (back == 0) "आज" else "कल") + ": Gemini ✓" + n("gemini_ok") + " ✗" + n("gemini_err") + " • Nemotron (Gemini रुकने पर) ✓" + n("nv_ok") + " ✗" + n("nv_err")
}

/** One short "today's state" line-set per day in the memory (the same day is replaced, only the last 7 days stay). */
internal fun AppCore.saveDailyDigest(report: String) {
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

internal fun AppCore.renderBotKing() {
    base("BOT KING निगरानी", "सिर्फ़ देखना: सर्वर रिपोर्ट, CI और सुधार • कोई ऑर्डर या सर्वर-काम नहीं", "botking")
    bkTabs("watch")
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
        c.addView(row(action("📋 पूरी रिपोर्ट कॉपी") { copyText("BOT KING रिपोर्ट", report) }))   // 2.47.0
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

internal fun AppCore.refreshBotKing(manual: Boolean) {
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

/** 2.44.0: BOT KING's three pages (watch, report check, journal) behind one tile, with tabs. */
internal fun AppCore.bkTabs(cur: String) {
    content.addView(tabBar(listOf("watch" to "निगरानी", "report" to "रिपोर्ट जाँच", "journal" to "जर्नल"), cur) {
        when (it) { "report" -> renderReportCheck(); "journal" -> renderJournal(); else -> renderBotKing() }
    })
}
