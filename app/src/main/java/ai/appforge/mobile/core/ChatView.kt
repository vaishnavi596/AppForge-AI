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
            chat.add(Msg(o.getString("r"), o.getString("t"), o.optString("s"), o.optString("q")))
        }
    } catch (e: Exception) {
        chat.clear()
    }
}

internal fun AppCore.saveChat() {
    val arr = JSONArray()
    chat.takeLast(60).forEach { arr.put(JSONObject().put("r", it.role).put("t", it.text).put("s", it.src).put("q", it.q)) }
    prefs.edit().putString("chat_v2", arr.toString()).apply()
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
    box.addView(label(m.text, 14f, if (m.src == "info") MUTED else TEXT))
    if (!mine) box.addView(action("📋 कॉपी") { copyText("AppForge", m.text) })
    if (!mine && m.q.isNotEmpty()) {
        val btns = row()
        if (m.src == "ai" || m.src == "web") btns.addView(action("📌 याद रखो") {
            notebook.add(m.q, m.text)
            toast("याद में सेव हुआ")
        })
        if (m.src == "ai") btns.addView(action("👍 सही") {   // 2.41.0: a sure answer is used by the app itself next time (no AI)
            notebook.add(m.q, m.text); notebook.mark(m.q.trim(), 2)
            toast("पक्का जवाब: अगली बार ऐप ख़ुद देगा")
        })
        if (m.src == "ai" && lastPacket.isNotEmpty()) btns.addView(action("📦 क्या भेजा") {
            val pk = lastPacket
            AlertDialog.Builder(act).setTitle("AI को भेजा गया सवाल-पैकेट").setMessage(pk.take(20000))
                .setPositiveButton("कॉपी") { _, _ -> copyText("पैकेट", pk) }.setNegativeButton("बंद", null).show()
        })
        if (m.src != "ai") btns.addView(action("🤖 AI से पूछें") { askAi(m.q) })
        
        box.addView(btns)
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
    if (stageText.isNotEmpty() && stageText != t) steps.add(Pair(stageText, now - stageSince))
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
    sb.append("गिनती: फ़ाइल/हिस्से पढ़े ").append(cnt("पढ़ रहा:")).append(" • AI को भेजे चरण ").append(list.size).append(" • नेट टूटा/फिर कोशिश ").append(cnt("नेट टूटा") + cnt("फिर कोशिश")).append(" • टाइमआउट ").append(cnt("टाइमआउट")).append(" • मॉडल बदले ").append(cnt("अगला मॉडल")).append(" • जाँच-दोबारा ").append(cnt("🔍")).append("\n")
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
            try { add(Msg("model", workLog("⏹ आपने रोका"), "info")) } catch (e: Exception) { }
        }
    }
    r.addView(sp); r.addView(tv)
    val r2 = LinearLayout(this)   // 2.17.1: the buttons sit on their own row, so the status text keeps the full width
    r2.orientation = LinearLayout.HORIZONTAL
    r2.addView(rb); r2.addView(stopBtn)
    statusStop = stopBtn
    val st = label("", 11f, MUTED)
    col.addView(r); col.addView(r2); col.addView(st)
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
    try { add(Msg("model", workLog(if (ok) "✔ पूरा" else "⚠ रुका"), "info")) } catch (e: Exception) { }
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
    val top = header("AI चैट", "पहले हल-किताब → याद → नेट; ज़रूरत पर AI")
    top.addView(row(action("← होम") { renderHome() }, action("⚙") { renderAiSettings() },
        action("🧹 नई बात") {
            chat.clear()
            saveChat()
            renderChat()
        }))
    root.addView(top)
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
    val input = field("यहाँ लिखें या 🎤 दबाकर बोलें…")
    input.maxLines = 5
    input.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    val btns = row(action("📎") { pickFile() }, action("📷") { capturePhoto() }, action("🎥") { captureVideo() }, action("🎤") { startVoice() }, action("➤", true) { send() })
    for (i in 0 until btns.childCount) btns.getChildAt(i).layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(4), dp(3), 0) }
    val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(input); addView(btns) }   // 2.30.0: input full width, buttons in one row below
    bottom.setPadding(dp(8), dp(6), dp(8), dp(8))
    bottom.setBackgroundColor(PANEL)
    root.addView(bottom)
    chatBox = box
    chatScroll = scroll
    chatInput = input
    fitInsets(root)
    setContentView(root)
    if (busy && tickOn) { insertInChat(makeStatusStrip()); ui.post(tick) }   // work still running: show the strip again
    else if (!busy && !selfResumed && SelfEdit.let { it.restore(prefs); it.pending != null }) {   // 2.15: app reopened with a change waiting: carry on
        selfResumed = true
        runSelfJob("बदलाव जारी") { say -> SelfEdit.resume(secrets.get("github") ?: "", say) }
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
    scrollQuestionToTop()
}

internal fun AppCore.add(m: Msg) {
    chat.add(m)
    saveChat()
    val v = bubble(m)
    if (m.role == "user") lastUserView = v
    insertInChat(v)
    if (m.role == "user") scrollQuestionToTop()
}
