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

// ---------------- chat: the 4-layer answer chain ----------------
/** 2.20.0: starter knowledge so the AI starts useful (added once; the owner can delete any of it in the Notebook). */
internal fun AppCore.seedMemory() {
    if (prefs.getInt("seed_v", 0) >= 1) return
    val s = listOf(
        "मालिक कौन/भाषा" to "मालिक हिंदी में काम करते हैं; जवाब छोटे, सरल हिंदी में, मुख्य बात पहले। कमांड और कोड कॉपी-बटन वाले कोड-ब्लॉक में दें।",
        "ऐप-बदलाव का नियम" to "छोटे-छोटे बिल्ड नहीं: सारे सुधार जमा करके एक बार। कोड सुधार OTA से फ़ोन तक जाते हैं; पूरा APK सिर्फ़ तब जब OTA से न हो सके। पहले CI जाँचें, फिर अगला क़दम।",
        "रेपो और जगहें" to "4G AI = vaishnavi596/AppForge-AI (OTA सिर्फ़ main से), BOT KING = vaishnavi596/volume-king (शाखा pilot/v1-pure-original-clone-phone-20261120), TV = vaishnavi596/tv-app, याद का निजी बैकअप = vaishnavi596/4g-ai-memory।",
        "BOT KING सर्वर" to "Oracle VM (945 MB RAM), पेपर-ट्रेडिंग, लाइव ऑर्डर बंद। सर्वर ख़ुद CI-पास कोड से अपडेट होता है। निजी डेटा-फ़ोल्डर /home/opc/botking-clone-v2-private; Dhan टोकन /etc/bot-king/dhan-token।",
        "कोड/कमांड देने का तरीक़ा" to "ज़रूरत हो तो पूरा चलने-लायक़ कोड लिखें (फ़ाइल का नाम और कहाँ रखना है बताकर)। Windows पर PowerShell/CMD कमांड और सर्वर पर bash कमांड अलग-अलग कोड-ब्लॉक में, एक-एक स्टेप, और साथ में एक पंक्ति कि कमांड क्या करती है। कोई कमांड डेटा हटाने वाली हो तो साफ़ चेतावनी दें और बिना मंज़ूरी न चलवाएँ।",
        "जवाब का अनुशासन" to "पहले असली फ़ाइल/CI पढ़ें, फिर बोलें; जो नहीं पढ़ा वह साफ़ कहें। फ़ाइल:लाइन का हवाला दें। अंदाज़े को पक्की बात न बताएँ।")
    s.forEach { (q, a) -> if (notebook.all().none { it.q == q }) notebook.add(q, a) }
    prefs.edit().putInt("seed_v", 1).apply()
}

internal fun AppCore.loadChat() {
    chat.clear()
    try {
        val arr = JSONArray(prefs.getString("chat_v2", "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            chat.add(Msg(o.getString("r"), o.getString("t"), o.optString("s"), o.optString("q"), o.optString("o")))
        }
    } catch (e: Exception) {
        chat.clear()
    }
}

internal fun AppCore.saveChat(now: Boolean = false) {
    val arr = JSONArray()
    chat.takeLast(60).forEach { arr.put(JSONObject().put("r", it.role).put("t", it.text).put("s", it.src).put("q", it.q).put("o", it.opts)) }
    prefs.edit().putString("chat_v2", arr.toString()).let { if (now) it.commit() else it.apply() }   // 2.72.6: the owner's own message is on disk before any network call
    try { val js = arr.toString(); MemorySync.chatSchedule({ secrets.get("github") ?: "" }, { prefs.getString("chat_v2", js) ?: js }) } catch (e: Exception) { }
}

internal fun AppCore.srcLabel(src: String): String = when (src) {
    "rules" -> "📘 हल-किताब"
    "memory" -> "📒 याद"
    "web" -> "🌐 नेट"
    "ai" -> "🤖 AI"
    "img" -> "🎨 चित्र"
    "cam" -> "📷 कैमरा"
    "calc" -> "🧮 ऐप का अपना हिसाब"
    "intent" -> "🧭 मैंने यह समझा"
    else -> "ℹ"
}

internal fun AppCore.bubble(m: Msg): View {
    val mine = m.role == "user"
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.background = rounded(if (mine) PANEL2 else PANEL, if (mine) GOLD else null, 12)
    box.setPadding(dp(10), dp(8), dp(10), dp(8))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(if (mine) dp(36) else 0, dp(4), if (mine) 0 else dp(24), dp(4))
    box.layoutParams = lp
    if (!mine) box.addView(label(srcLabel(m.src), 11f, GOLD, true))
    if (m.src == "img" || m.src == "cam") {   // 2.27.0: a drawn picture; 2.40.0: a camera photo / video frame
        try {
            val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = android.graphics.BitmapFactory.decodeFile(m.text, o)
            if (bmp != null) { val iv = ImageView(this); iv.setImageBitmap(bmp); iv.adjustViewBounds = true; iv.maxHeight = dp(380); box.addView(iv) } else box.addView(label("(चित्र की फ़ाइल नहीं मिली — फ़ोन बदलने/ऐप हटाने पर यह जाती है)", 12f, MUTED))
        } catch (e: Throwable) { box.addView(label("(चित्र खुल नहीं सका)", 12f, MUTED)) }
        val br = row()
        if (m.src == "img") br.addView(action("💾 गैलरी में सेव") { saveToGallery(m.text) })
        if (m.src == "img" && m.q.isNotEmpty()) br.addView(action("↻ दोबारा बनाओ") { if (!busy) runGenJob(m.q) })
        if (m.src == "cam" && m.q.isNotEmpty()) br.addView(label(m.q, 11f, MUTED))
        box.addView(br)
        return box
    }
    if (mine && Bubble.isLongPaste(m.text)) {   // 2.64.0: a long pasted text is a small strip; the AI still gets all of it
        box.addView(label(Bubble.pasteTitle(m.text), 13f, GOLD, true))
        box.addView(label(Bubble.preview(m.text), 12f, MUTED))
        val br = row()
        br.addView(mini("खोलो") { AlertDialog.Builder(act).setTitle(Bubble.pasteTitle(m.text)).setView(textBox(m.text.take(200000))).setPositiveButton("कॉपी") { _, _ -> copyText("पाठ", m.text) }.setNegativeButton("बंद", null).show() })
        br.addView(mini("कॉपी") { copyText("पाठ", m.text) })
        box.addView(br)
        return box
    }
    val pp = Plain.split(m.text)   // 2.73.2: the technical part waits behind "और जानकारी"
    box.addView(label(pp.shown, 14f, if (m.src == "info") MUTED else TEXT))
    if (!mine && m.opts.isNotEmpty()) {   // 2.73.2: the answers to this question, one press each; dead once anything newer is sent
        val id = m.opts.substringBefore('\u0001').toLongOrNull() ?: 0L
        val live = id != 0L && id == askLive
        val br = row()
        m.opts.split('\u0001').drop(1).mapNotNull { c -> c.split('\u0002').takeIf { it.size == 2 } }.forEach { (lab, cmd) ->
            val b = action(lab) { if (!busy && id == askLive) { killAsks(); quickSend(cmd) } }
            if (!live) { b.isEnabled = false; b.alpha = 0.35f } else askViews.add(id to b)
            br.addView(b)
        }
        box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(br) })
    }
    if (!mine) {   // 2.44.0: all actions small, in one row (sideways scroll if needed)
        val btns = row()
        if (pp.detail.isNotEmpty()) btns.addView(mini("और जानकारी") { AlertDialog.Builder(act).setTitle("और जानकारी").setView(textBox(pp.detail.take(20000))).setPositiveButton("कॉपी") { _, _ -> copyText("जानकारी", pp.detail) }.setNegativeButton("बंद", null).show() })
        btns.addView(mini(if (m.text.startsWith("📋")) "📋 लॉग कॉपी" else "कॉपी") { copyText("AppForge", m.text.replace(Plain.MORE, "\n\n")) })
        if (m.src != "info") try {   // 2.51.0: a numbered fix list gets one green button: apply them all
            val fl = Lists.extract(m.text, System.currentTimeMillis())
            if (fl != null && fl.items.isNotEmpty() && !Bubble.guessFlagged(m.text)) {   // 2.70.0: a list from an answer the app flagged as unsure gets no apply button
                btns.addView(mini("✅ सुधार लगाओ") { applyFixes(fl, emptyList()) })
            }
        } catch (e: Exception) { }
        if (m.q.isNotEmpty()) {
            if (m.src == "ai" || m.src == "web") btns.addView(mini("याद") { notebook.add(m.q, m.text); toast("याद में सेव हुआ") })
            if (m.src == "ai") btns.addView(mini("सही") {   // 2.41.0: a sure answer is used by the app itself next time (no AI)
                notebook.add(m.q, m.text); notebook.mark(m.q.trim(), 2)
                toast("पक्का जवाब: अगली बार ऐप ख़ुद देगा")
            })
            if (m.src == "ai" && lastPacket.isNotEmpty()) btns.addView(mini("पैकेट") {
                val pk = lastPacket
                AlertDialog.Builder(act).setTitle("AI को भेजा गया सवाल-पैकेट").setView(textBox(pk.take(20000)))
                    .setPositiveButton("कॉपी") { _, _ -> copyText("पैकेट", pk) }.setNegativeButton("बंद", null).show()
            })
            if (m.src != "ai") btns.addView(mini("AI से") { askAi(m.q, forceAi = true) })   // 2.47.3: always the AI, never the app's own shortcut again
        }
        box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(btns) })
    }
    return box
}

internal fun AppCore.copyText(label: String, text: String) {
    val cb = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText(label, text))
    toast("कॉपी हो गया")
}

/** What a bigger AI needs when this app is stuck: the last question, the last answer, the CI state. */
internal fun AppCore.copyHelpPack() {
    val q = chat.lastOrNull { it.role == "user" }?.text ?: ""
    val a = chat.lastOrNull { it.role != "user" }?.text ?: ""
    Thread {
        val ci = try { CiStatus.report(secrets.get("github") ?: "") } catch (e: Exception) { "CI नहीं मिला" }
        val pack = "AppForge AI v$VERSION — मदद चाहिए\nसवाल/काम: $q\n\nऐप का जवाब या अटकन:\n$a\n\nCI स्थिति:\n$ci\n\nकोड: github.com/vaishnavi596/AppForge-AI (core फ़ोल्डर), github.com/vaishnavi596/volume-king (backend)"
        runOnUiThread { copyText("help", pack); add(Msg("model", "🆘 मदद-पैकेज कॉपी हो गया — किसी बड़े AI में चिपकाएँ", "info")) }
    }.start()
}

internal fun AppCore.stage(t: String) {
    val now = System.currentTimeMillis()
    if (t.startsWith("✍") && stageText.startsWith("✍")) { stageText = t; return }   // 2.46.1: the streaming answer is one step, not one per piece
    if (stageText.isNotEmpty() && stageText != t) steps.add(Pair(if (stageText.startsWith("✍")) "✍ जवाब लिखा गया (शब्द-दर-शब्द)" else stageText, now - stageSince))
    stageText = t; stageSince = now
}

/** 2.26.0: the whole run as one copyable log (every step with its seconds, counts of reads / retries / timeouts / model switches), pasted into the chat after each job. */
internal fun AppCore.workLog(result: String): String {
    val list = synchronized(steps) { ArrayList(steps) }
    val total = (System.currentTimeMillis() - workStart) / 1000
    fun cnt(p: String) = list.count { it.first.contains(p) }
    val sb = StringBuilder("📋 काम का लॉग (कॉपी करके भेजें)\n")
    sb.append("ऐप ").append(VERSION).append(" • ").append(java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale("hi", "IN")).format(java.util.Date(workStart))).append(" • कुल ").append(total).append(" सेकंड • ").append(result).append("\n")
    sb.append("सवाल: ").append(pendingQuestion.take(120)).append("\n")
    if (usedSource.isNotEmpty()) sb.append("जवाब का स्रोत: ").append(usedSource).append("\n")
    sb.append("गिनती: फ़ाइल/हिस्से पढ़े ").append(maxOf(cnt("पढ़ रहा:"), RepoTools.readCount())).append(" • AI को भेजे चरण ").append(list.size).append(" • नेट टूटा/फिर कोशिश ").append(cnt("नेट टूटा") + cnt("फिर कोशिश")).append(" • टाइमआउट ").append(cnt("टाइमआउट")).append(" • मॉडल बदले ").append(cnt("अगला मॉडल")).append(" • जाँच-दोबारा ").append(cnt("🔍")).append("\n")
    sb.append("चरण:\n")
    list.forEachIndexed { i, s -> sb.append(i + 1).append(". ").append(s.first.take(220)).append(" — ").append((s.second / 100) / 10.0).append("s\n") }
    return sb.toString().take(7000)
}

internal fun AppCore.stepsText(): String = synchronized(steps) { steps.takeLast(5).joinToString("  ›  ") { "✓ " + it.first + " " + (it.second / 100) / 10.0 + "s" } }

internal fun AppCore.insertInChat(v: View) {
    val box = chatBox ?: return
    val sp = chatSpacer
    val idx = if (sp != null && sp.parent === box) box.indexOfChild(sp) else -1
    if (idx >= 0) box.addView(v, idx) else box.addView(v)
}

internal fun AppCore.scrollQuestionToTop() {
    val sc = chatScroll ?: return
    val v = lastUserView ?: return
    sc.postDelayed({ try { sc.smoothScrollTo(0, maxOf(0, v.top - dp(4))) } catch (e: Exception) { } }, 120)
}

internal fun AppCore.makeStatusStrip(): LinearLayout {
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.background = rounded(PANEL, GOLD, 10)
    col.setPadding(dp(10), dp(6), dp(10), dp(6))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(dp(0), dp(4), dp(24), dp(4))
    col.layoutParams = lp
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    val sp = ProgressBar(this)
    sp.layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
    val tv = label("", 12f, GOLD, true)
    tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    tv.setPadding(dp(8), 0, 0, 0)
    val rb = action("↻ फिर कोशिश") { if (pendingQuestion.isNotEmpty()) { busy = false; askAi(pendingQuestion) } }
    rb.visibility = View.GONE
    val stopBtn = action("⏹ रोकें") {
        gen++   // the running thread's result is ignored from now on
        keepAlive(false)
        SelfEdit.cancel = true
        prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
        busy = false
        if (tickOn) {
            tickOn = false
            stage("")
            statusSpin?.visibility = View.GONE; statusRetry?.visibility = View.GONE; statusStop?.visibility = View.GONE
            statusLine?.setTextColor(RED); statusLine?.setPadding(0, 0, 0, 0)
            statusLine?.text = "⏹ रोक दिया • " + ((System.currentTimeMillis() - workStart) / 1000) + " सेकंड"
            stepsLine?.text = stepsText()
            try { prefs.edit().putString("last_work_log", workLog("⏹ आपने रोका")).apply() } catch (e: Exception) { }   // 2.54.0: the long log stays behind the 📋 button
        }
    }
    val copyBtn = action("📋") { copyText("काम का लॉग", if (tickOn) workLog("⏳ अभी चल रहा") else (prefs.getString("last_work_log", "") ?: "").ifBlank { workLog("⏳ अभी चल रहा") }) }   // 2.47.0: the live step log can be copied while it runs
    r.addView(sp); r.addView(tv); r.addView(rb); r.addView(copyBtn); r.addView(stopBtn)   // 2.44.0: one row: spinner, what it is doing, retry, stop
    statusStop = stopBtn
    val st = label("", 11f, MUTED)
    col.addView(r); col.addView(st)
    statusRow = col; statusLine = tv; stepsLine = st; statusSpin = sp; statusRetry = rb
    return col
}

internal fun AppCore.runSelfJob(label: String, job: ((String) -> Unit) -> Unit) {
    if (busy) return
    busy = true
    val myGen = ++gen
    startWork(label)
    prefs.edit().remove("pending_q").apply()   // a restart resumes through SelfEdit.pending, never by asking again
    Thread {
        try {
            job { m ->
                runOnUiThread {
                    if (myGen != gen) return@runOnUiThread
                    if (m.startsWith("⏱")) stage(m.removePrefix("⏱").trim()) else add(Msg("model", m, "info"))
                }
            }
        } catch (e: Exception) { runOnUiThread { add(Msg("model", "⚠ गड़बड़ी: " + e.javaClass.simpleName, "info")) } }
        runOnUiThread { if (myGen == gen) { busy = false; finishWork(true) } }
    }.start()
}

/** 2.19.0: the shell's foreground service keeps the job alive with the screen off (older APK without it: silently nothing). */
internal fun AppCore.keepAlive(on: Boolean, text: String = "AI काम कर रहा है…") {
    try { if (on) ai.appforge.mobile.KeepAliveService.start(this, text) else ai.appforge.mobile.KeepAliveService.stop(this) } catch (t: Throwable) { }
}

internal fun AppCore.startWork(q: String) {
    keepAlive(true, "AI काम कर रहा है: " + q.take(40))
    pendingQuestion = q
    prefs.edit().putString("pending_q", q).putLong("pending_at", System.currentTimeMillis()).apply()
    if (!tickOn) {
        workStart = System.currentTimeMillis(); stageText = ""; stageSince = workStart; usedSource = ""; steps.clear()
        val strip = makeStatusStrip()
        insertInChat(strip)
        scrollQuestionToTop()
        tickOn = true; ui.post(tick)
    }
    stage("सवाल भेजा")
}

internal fun AppCore.finishWork(ok: Boolean) {
    keepAlive(false)
    prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
    if (!tickOn) return
    stage("")   // closes the last step
    tickOn = false
    val sec = (System.currentTimeMillis() - workStart) / 1000.0
    statusSpin?.visibility = View.GONE; statusRetry?.visibility = View.GONE; statusStop?.visibility = View.GONE
    statusLine?.setTextColor(if (ok) GREEN else RED)
    statusLine?.setPadding(0, 0, 0, 0)
    statusLine?.text = (if (ok) "✔ पूरा • " else "⚠ रुका • ") + (Math.round(sec * 10) / 10.0) + " सेकंड" + (if (usedSource.isNotEmpty()) " • " + usedSource else "")
    stepsLine?.text = stepsText()
    try { prefs.edit().putString("last_work_log", workLog(if (ok) "✔ पूरा" else "⚠ रुका")).apply() } catch (e: Exception) { }   // 2.54.0: not pasted into the chat any more
}

internal fun AppCore.isNetErr(e: String?): Boolean {
    val m = (e ?: "").lowercase()
    return listOf("unknownhost", "unable to resolve", "timeout", "timed out", "failed to connect", "network", "connect", "नेट", "ioexception", "socket").any { m.contains(it) }
}

internal fun AppCore.renderChat() {
    stopBkTimer()
    prefs.edit().putString("screen", "chat").apply()
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.setBackgroundColor(BG)
    val top = chatTopBar()   // 2.44.0: one slim row
    root.addView(top)
    Look.light = prefs.getString("home_look", "dark") == "light"
    root.addView(ghStripView())   // 2.75.0: the GitHub job strip, above the chat (not scrolled away)
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(10), dp(6), dp(10), dp(6))
    if (chat.isEmpty()) box.addView(label("कुछ भी पूछें, या BOT KING की रिपोर्ट चिपकाएँ — पहले ऐप खुद हल ढूँढेगा।", 13f, MUTED))
    lastUserView = null
    chat.forEach { val v = bubble(it); if (it.role == "user") lastUserView = v; box.addView(v) }
    val spacer = View(this)
    spacer.layoutParams = LinearLayout.LayoutParams(1, dp(460))
    box.addView(spacer)
    chatSpacer = spacer
    val scroll = ScrollView(this)
    scroll.addView(box)
    scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    root.addView(scroll)
    val bottom = chatInputBar()   // 2.44.0: quick commands, then [+] [box] [भेजो/🎤], then words • clear
    root.addView(bottom)
    chatBox = box
    chatScroll = scroll
    fitInsets(root)
    setContentView(root)
    if (busy && tickOn) { insertInChat(makeStatusStrip()); ui.post(tick) }   // work still running: show the strip again
    else if (!busy && !selfResumed && SelfEdit.let { it.restore(prefs); FixAgent.hasJob() } && (secrets.get("github") ?: "").isNotBlank()) {   // 2.52.0: a job was sent to GitHub before the app closed: look at it now
        selfResumed = true
        val gh0 = secrets.get("github") ?: ""
        runSelfJob("GitHub काम देखना") { say -> FixAgent.resume(gh0, say)?.let { fixOutcome(gh0, it, say) } }
    }
    else if (!busy && !selfResumed && GhJob.current(prefs) != null && (secrets.get("github") ?: "").isNotBlank()) {   // 2.74.0: a job handed to GitHub: its result, or where it stands
        selfResumed = true
        val gh0 = secrets.get("github") ?: ""
        Thread {
            val ms = try { GhJob.lookAll(gh0, prefs) } catch (e: Exception) { emptyList() }   // 2.80.0: every job's news
            runOnUiThread { if (ms.isEmpty()) add(Msg("model", "⏳ GitHub पर आपके " + GhJob.jobs(prefs).size + " काम चल रहे हैं। पूरा होते ही नतीजा यहीं आएगा। (काम-सूची)", "info")) else ms.forEach { add(Msg("model", it, "info")) } }
            if (GhJob.current(prefs) != null) ghJobWatch(gh0)
        }.start()
    }
    else if (!busy && !selfResumed && SelfEdit.let { it.restore(prefs); it.pending != null || it.hasJob() }) {   // 2.15 / 2.72.6: app reopened with an unfinished job: carry on from its stage
        selfResumed = true
        SelfEdit.groqKey = secrets.get("groq") ?: ""; SelfEdit.orKey = secrets.get("openrouter") ?: ""
        runSelfJob("अधूरा काम जारी") { say -> SelfEdit.resume(secrets.get("github") ?: "", secrets.get("nvidia") ?: "", say) }
    }
    else {   // 2.10.0: an unfinished question (app was closed / killed / net lost) is picked up again, at most twice
        val pq = prefs.getString("pending_q", "") ?: ""
        val pn = prefs.getInt("pending_n", 0)
        if (pq.isNotEmpty() && pn < 2) {
            prefs.edit().putInt("pending_n", pn + 1).apply()
            add(Msg("model", "↻ पिछला सवाल अधूरा रह गया था — वहीं से फिर शुरू कर रहा हूँ।", "info"))
            ui.postDelayed({ if (!busy) askAi(pq) }, 800)
        } else if (pq.isNotEmpty()) prefs.edit().remove("pending_q").putInt("pending_n", 0).apply()
    }
    ghStripRefresh()
    scrollQuestionToTop()
}

internal fun AppCore.add(m0: Msg) {
    // 2.73.2: buttons come in the text (Plain.ask); a new question kills the old buttons
    val parts = Plain.split(m0.text)
    val m = if (parts.choices.isEmpty() || m0.role == "user") m0 else {
        killAsks(); askLive = ++askSeq
        m0.copy(text = Plain.noAsk(m0.text), opts = askLive.toString() + parts.choices.joinToString("") { "\u0001" + it.first + "\u0002" + it.second })
    }
    chat.add(m)
    if (m.role == "model") rememberList(m.text)   // 2.45.0: a numbered list is kept whole for "N नंबर" later
    saveChat(now = m.role == "user")
    val v = bubble(m)
    if (m.role == "user") lastUserView = v
    insertInChat(v)
    if (m.role == "user") scrollQuestionToTop()
}

// ---------------- 2.44.0: the chat's top row and its input bar ----------------
internal fun AppCore.aiModeName(): String = when (prefs.getString("ai_mode", "auto")) { "app" -> "सिर्फ़ ऐप"; "all" -> "चारों से"; else -> "अपने-आप" }

internal fun AppCore.chatTopBar(): LinearLayout {
    val bar = LinearLayout(this)
    bar.orientation = LinearLayout.HORIZONTAL
    bar.gravity = Gravity.CENTER_VERTICAL
    bar.setBackgroundColor(PANEL)
    bar.setPadding(dp(8), dp(6), dp(8), dp(6))
    bar.addView(chip("← होम") { renderHome() })
    bar.addView(chip("AI: " + aiModeName() + " ▾") {
        val keys = arrayOf("auto", "app", "all")
        val names = arrayOf("अपने-आप: पहले ऐप, फिर मुख्य AI", "सिर्फ़ ऐप: AI से अपने-आप न पूछे", "चारों से: AI का हर सवाल चारों NVIDIA मॉडल से")
        AlertDialog.Builder(act).setTitle("जवाब कौन दे?").setItems(names) { _, w -> prefs.edit().putString("ai_mode", keys[w]).apply(); renderChat() }.show()
    })
    bar.addView(chip("🧹 चैट साफ़") {   // 2.47.0: clears the chat page only (memory, lists and keys stay)
        if (busy) { toast("पहले काम पूरा होने दें या ⏹ रोकें"); return@chip }
        AlertDialog.Builder(act).setTitle("चैट साफ़ करें?").setMessage("इस पन्ने की सारी बातचीत हट जाएगी। याद (नोटबुक), सूचियाँ और चाबियाँ वैसी ही रहेंगी।")
            .setPositiveButton("साफ़ करें") { _, _ -> chat.clear(); lastPacket = ""; prefs.edit().remove("pending_q").putInt("pending_n", 0).apply(); saveChat(); renderChat(); toast("चैट साफ़ हो गई") }
            .setNegativeButton("रहने दें", null).show()
    })
    val sp = View(this); sp.layoutParams = LinearLayout.LayoutParams(0, 1, 1f); bar.addView(sp)
    bar.addView(TextView(this).apply { text = "v" + VERSION; textSize = 10f; setTextColor(MUTED); setPadding(0, 0, dp(6), 0) })
    bar.addView(chip("सेटिंग") { renderSettings() })
    return bar
}

internal fun AppCore.chatInputBar(): LinearLayout {
    val input = field("यहाँ लिखें…")
    input.maxLines = 5
    input.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
    val plus = action("+") {
        AlertDialog.Builder(act).setTitle("जोड़ें").setItems(arrayOf("📎 फ़ाइल / तस्वीर", "📷 फ़ोटो खींचें", "🎥 वीडियो बनाएँ")) { _, w ->
            when (w) { 0 -> pickFile(); 1 -> capturePhoto(); else -> captureVideo() }
        }.show()
    }
    val go = action("🎤", true) { if (chatInput?.text.isNullOrBlank() && pendingImg == null && pendingDoc == null && pendingPdf == null) micPress() else send() }
    go.setOnLongClickListener { if (chatInput?.text.isNullOrBlank()) { startVoice(); true } else false }   // 2.79.0: long press = the phone's old way
    val count = TextView(this).apply { textSize = 10f; setTextColor(MUTED) }
    val clear = TextView(this).apply { text = "  × साफ़ करें"; textSize = 11f; setTextColor(GOLD); visibility = View.GONE; setOnClickListener { chatInput?.setText("") } }
    fun refresh(t: String) {
        val has = t.isNotBlank() || pendingImg != null || pendingDoc != null || pendingPdf != null
        go.text = if (has) "भेजो" else "🎤"
        val w = t.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        count.text = if (t.isBlank()) "आधा लिखा सवाल यहाँ बचा रहता है" else "$w शब्द • ${t.length} अक्षर"
        clear.visibility = if (t.isBlank()) View.GONE else View.VISIBLE
    }
    input.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        override fun afterTextChanged(e: android.text.Editable?) { val t = e?.toString() ?: ""; prefs.edit().putString("chat_draft", t).apply(); refresh(t) }
    })
    val draft = prefs.getString("chat_draft", "") ?: ""
    if (draft.isNotEmpty()) { input.setText(draft); input.setSelection(draft.length) }
    refresh(draft)
    chatInput = input
    val put = { t: String -> input.setText(t); input.setSelection(t.length); input.requestFocus() }
    val chips = chipRow(
        "CI देखो" to { quickSend("CI देखो") },
        "workflow सूची" to { quickSend("workflow सूची") },
        "मदद पैकेज" to { quickSend("मदद पैकेज") },
        "ऐप बदलो:" to { put("ऐप बदलो: ") },
        "चारों से:" to { put("चारों से: ") })
    val line = row(plus, input, go)
    plus.layoutParams = LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT)
    go.layoutParams = LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT)
    val foot = row(count, clear)
    val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(chips); addView(line); addView(foot) }
    bottom.setPadding(dp(8), dp(4), dp(8), dp(6))
    bottom.setBackgroundColor(PANEL)
    return bottom
}

/** a quick command is asked at once; a half-written question in the box stays as it was. */
internal fun AppCore.quickSend(cmd: String) {
    val f = chatInput ?: return
    val old = f.text.toString()
    f.setText(cmd); send()
    if (old.isNotBlank()) { f.setText(old); f.setSelection(old.length) }
}

/** 2.51.0: apply a saved fix list (all items, or only the numbers given). The strong way is the GitHub `ai-fix` workflow; if that is not
 *  usable (no workflow / no AI secret / BOT KING-TV not covered) the older phone-side SelfEdit does it. Parts of 6 run one after another. */
internal fun AppCore.applyFixes(list: Lists.Saved, nums: List<Int>) {
    val gh = secrets.get("github") ?: ""
    if (gh.isBlank()) { add(Msg("model", "सुधार लगाने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।", "info")); return }
    if (busy) { toast("पहले का काम चल रहा है"); return }
    val idx = if (nums.isEmpty()) list.items.indices.toList() else nums.map { it - 1 }.filter { it in list.items.indices }
    if (idx.isEmpty()) { add(Msg("model", "इन नंबरों का कोई सुधार सूची में नहीं है (सूची में " + list.items.size + " बातें हैं)।", "info")); return }
    SelfEdit.restore(prefs)   // the job is kept in the same prefs
    val parts = idx.chunked(6)
    add(Msg("model", "🛠 " + idx.size + " सुधार लगा रहा हूँ" + (if (list.title.isNotBlank()) " (" + list.title.take(50) + ")" else "") + " — " + parts.size + " हिस्से। हर एक का नतीजा यहीं लिखूँगा।", "info"))
    val reqs = parts.map { part -> "मालिक ने सूची '" + list.title + "' के ये सुधार लगाने को कहा (नंबर वही जो सूची में हैं):\n" + part.joinToString("\n") { (it + 1).toString() + ". " + list.items[it] } }
    runSelfJob("सुधार लगाना") { say ->
        SelfEdit.cancel = false
        fixOutcome(gh, FixAgent.runAll(gh, reqs, say), say)
    }
}

/** 2.52.0: report what GitHub did; if the GitHub way cannot be used, the older phone-side way does the remaining parts. */
internal fun AppCore.fixOutcome(gh: String, out: Pair<String, List<String>>, say: (String) -> Unit) {
    val (res, left) = out
    if (res.startsWith("↪")) {
        say(res + "\nफ़ोन वाले पुराने तरीके से कर रहा हूँ।")
        left.forEach { req -> SelfEdit.auto(gh, secrets.get("nvidia") ?: "", req, SelfEdit.APP) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(200)) } }
    } else if (res.isNotBlank()) {
        say(res)
        try { notebook.add("सुधार-इतिहास " + java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US).format(java.util.Date()), res.take(400)) } catch (e: Exception) { }   // 2.56.0: every job outcome goes into the app's own memory by itself
        if (res.startsWith("⚠") || res.startsWith("❌")) journalNote(res.lines().first().take(200))   // ✅ is written by the GitHub run itself
    }
}

/** 2.73.2: every waiting question's buttons go dead (the owner answered, or a newer question came). */
internal fun AppCore.killAsks() {
    askLive = 0L
    askViews.forEach { (_, v) -> v.isEnabled = false; v.alpha = 0.35f }
    askViews.clear()
}
