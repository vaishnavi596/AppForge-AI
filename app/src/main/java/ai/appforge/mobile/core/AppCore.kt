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

/**
 * AppForge AI 1.3 — dark compact UI + a 4-layer answer chain:
 * 1 हल-किताब (own rules) → 2 याद (saved answers) → 3 नेट (free web look-up) → 4 AI (Gemini; Claude later).
 */
class AppCore(internal val act: Activity) : ContextWrapper(act), CoreApi {
    companion object {
        const val VERSION = "2.79.0"
        const val BG = 0xFF0B1622.toInt()
        const val PANEL = 0xFF13293A.toInt()
        const val PANEL2 = 0xFF1B3A4F.toInt()
        const val GOLD = 0xFFE9B949.toInt()
        const val TEXT = 0xFFEAF1F6.toInt()
        const val MUTED = 0xFFA9BBC5.toInt()
        const val GREEN = 0xFF16C784.toInt()
        const val RED = 0xFFFF7890.toInt()
    }

    internal val prefs by lazy { getSharedPreferences("appforge_owner", Context.MODE_PRIVATE) }
    internal val secrets by lazy { SecretBox(prefs) }
    internal val review by lazy { SelfReview(prefs) }
    internal fun topicOf(q: String): String = when {
        Regex("बॉट|बोट|\\bbot|किंग|king|वर्किंग|\\bv3\\b|सिम|सर्वर", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "BOT KING"
        Regex("टीवी|\\btv\\b|हब|\\bhub\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "TV ऐप"
        Regex("4g|ऐप|app|ओटा|ota|कोड|ci\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "4G AI"
        else -> "आम"
    }
    internal val notebook by lazy { Notebook(prefs, java.io.File(filesDir, "memory/notebook-archive.jsonl")).also { nb -> nb.onChange = { MemorySync.schedule({ secrets.get("github") ?: "" }, nb) } } }
    internal lateinit var content: LinearLayout

    /** One chat line: role user/model, src = rules/memory/web/ai/info, q = the question it answers. */
    // 2.41.0: the app's own thinking (Brain), files, workflows and the "📦 क्या भेजा" packet
    @Volatile internal var lastPacket = ""
    @Volatile internal var brainPlan: Brain.Plan? = null
    @Volatile internal var pendingDoc: Pair<String, String>? = null
    @Volatile internal var pendingPdf: List<String>? = null
    @Volatile internal var pendingWf: Pair<String, String>? = null
    @Volatile internal var askAllNext = false   // 2.46.2: "चारों से:" came empty; the next message goes to all four models
    internal var askSeq = 0L   // 2.73.2: each question with buttons gets its own number; only the newest one's buttons work
    internal var askLive = 0L
    internal val askViews = mutableListOf<Pair<Long, View>>()
    @Volatile internal var voiceGuesses: List<String> = emptyList()   // 2.73.1: the phone's other guesses for the last voice entry
    @Volatile internal var sendVoice: List<String>? = null   // set by send(): the message was dictated and not changed by hand
    @Volatile internal var voiceBox: String? = null   // 2.73.1: the box text right after a voice entry; a fix by hand before sending is learned
    @Volatile internal var pendingIntent: Triple<String, Samjho.Got, String>? = null   // 2.73.0: (owner's words, what was understood, card|no|ask)
    @Volatile internal var pendingWork: Pair<String, String>? = null   // 2.45.0: (APP|BK|TV, request) waiting for the owner's yes
    @Volatile internal var heardUnsure: List<String> = emptyList()   // 2.79.0: words Gemini was not sure it heard (the understanding step asks once)
    @Volatile internal var pendingClarify: Pair<String, String>? = null   // 2.79.0: (the owner's words, the word asked about) waiting for the answer to one short question
    internal var recorder: android.media.MediaRecorder? = null   // 2.79.0: the 🎤 window's own recording
    internal var recFile: java.io.File? = null
    internal var recDialog: android.app.AlertDialog? = null
    @Volatile internal var parakh: Int = -1   // 2.79.0: hearing test, which sentence (-1 = off)
    internal val parakhRows = ArrayList<Triple<String, String, String>>()
    @Volatile internal var parakhNew: String = ""
    internal val micRequest = 48   // 2.79.0: the microphone question
    @Volatile internal var pendingMeta = ""   // 2.45.0: file / photo details that go with the next question
    @Volatile internal var journalCache: Pair<Long, String>? = null
    data class Msg(val role: String, val text: String, val src: String = "", val q: String = "", val opts: String = "")   // 2.73.2: opts = "id\u0001label\u0002cmd…" (buttons)

    internal val chat = mutableListOf<Msg>()
    internal var chatBox: LinearLayout? = null
    internal var chatScroll: ScrollView? = null
    internal var chatInput: EditText? = null
    internal var busy = false
    internal val voiceRequest = 41
    internal val imgRequest = 42
    internal val camRequest = 43   // 2.40.0: photo from the phone's own camera app
    internal val vidRequest = 44   // 2.40.0: video from the phone's own camera app
    internal val modelRequest = 46   // 2.46.0: the phone AI's model file
    internal val keyFileRequest = 47   // 2.72.3: the sealed keys file
    @Volatile internal var examLast: Exam.Result? = null
    @Volatile internal var pendingImgSmall: String = ""   // 2.28.0: the same picture, small enough for NVIDIA's inline limit
    @Volatile internal var pendingImg: String? = null   // 2.27.0: a picked picture (JPEG, base64) waiting for the question
    internal val ui = Handler(Looper.getMainLooper())
    internal var bkTimer: Runnable? = null
    internal var bkBusy = false

    internal fun projects(): MutableSet<String> =
        prefs.getStringSet("projects", setOf("Global TV Hub", "BOT KING V3"))!!.toMutableSet()

    internal fun selectedProject(): String =
        prefs.getString("selected_project", projects().firstOrNull() ?: "Global TV Hub")!!

    internal fun saveProjects(items: Set<String>) = prefs.edit().putStringSet("projects", items).apply()

    // ---- the Activity the shell owns: thin delegates so the screens below stay as they were ----
    internal val window get() = act.window
    internal fun setContentView(v: View) = act.setContentView(v)
    internal fun runOnUiThread(r: () -> Unit) = act.runOnUiThread { r() }
    @Suppress("DEPRECATION")
    internal fun startActivityForResult(i: Intent, code: Int) = act.startActivityForResult(i, code)

    override fun start() {
        window.statusBarColor = BG
        window.navigationBarColor = BG
        try {   // 2.21.0: the old mis-named default project becomes BOT KING V3
            val ps = prefs.getStringSet("projects", null)
            if (ps != null && ps.contains("Voting King V3")) saveProjects(ps.map { if (it == "Voting King V3") "BOT KING V3" else it }.toSet())
            if (prefs.getString("selected_project", "") == "Voting King V3") prefs.edit().putString("selected_project", "BOT KING V3").apply()
        } catch (e: Exception) { }
        if (!prefs.contains("projects")) saveProjects(setOf("Global TV Hub", "BOT KING V3"))
        if (!prefs.contains("selected_project")) prefs.edit().putString("selected_project", "BOT KING V3").apply()
        AiClient.nvModel = (prefs.getString("nv_model", AiClient.NVIDIA_MODEL) ?: AiClient.NVIDIA_MODEL).let { if (it in AiClient.NV_CHOICES) it else AiClient.NVIDIA_MODEL }   // 2.72.0: a saved model NVIDIA retired falls back to the main one
        AiClient.nvFallbackOn = prefs.getBoolean("nv_fallback", true)
        try {   // 2.18.0: the tool loop waits while the app is in the background
            act.application.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(a: Activity) {
                    Agent.inForeground = true
                    try { ui.post { ghOnResume() } } catch (e: Exception) { }   // 2.75.0: the GitHub strip is read afresh on every return
                }
                override fun onActivityPaused(a: Activity) { Agent.inForeground = false }
                override fun onActivityCreated(a: Activity, s: android.os.Bundle?) {}
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, s: android.os.Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
        } catch (e: Exception) { }
        Thread { try { AiClient.nvidiaCheckAvailable(secrets.get("nvidia") ?: "") } catch (e: Exception) { } }.start()
        RepoTools.extra = RepoTools.parseExtra(prefs.getString("extra_repos", "") ?: "")
        try { val j = org.json.JSONObject(prefs.getString("nv_speed", "{}") ?: "{}"); AiClient.nvSpeed = j.keys().asSequence().associateWith { j.getDouble(it) } } catch (e: Exception) { }
        loadChat()
        try { Knowledge.init(filesDir); Thread { try { if (Knowledge.refresh()) runOnUiThread { try { renderHome() } catch (e: Exception) { } } } catch (e: Exception) { } }.start() } catch (e: Exception) { }   // 2.37.0: own knowledge packs
        try { seedMemory() } catch (e: Exception) { }
        Thread {   // 2.40.0: a self-made change is examined once its new code runs; marks lower -> it is undone
            try {
                var n = 0
                while (Knowledge.count() == 0 && n < 30) { Thread.sleep(2000L); n++ }
                val before = Guard.lastLine
                Guard.checkAfterUpdate(prefs, secrets.get("github") ?: "", VERSION)
                if (Guard.lastLine.isNotBlank() && Guard.lastLine != before) journalNote("बदलाव-जाँच: " + Guard.lastLine.take(200))   // 2.41.0
            } catch (e: Throwable) { }
        }.start()
        Thread { try { MemorySync.restore(secrets.get("github") ?: "", notebook) } catch (e: Exception) { }
            try {   // 2.76.0: the archive and the taught words come back / go up; then, once a day, the memory filter (only after a full backup)
                val tk = secrets.get("github") ?: ""
                MemorySync.archiveSync(tk, notebook); MemorySync.learnedSync(tk, prefs)
                val line = MemorySync.filterIfDue(tk, notebook, prefs)
                if (line.startsWith("🧹")) journalNote(line)
            } catch (e: Exception) { }
            try {   // 2.72.0: saved lists and settings: back after a reinstall, and backed up every 6 hours
                val tk = secrets.get("github") ?: ""
                MemorySync.settingsRestore(tk, prefs)
                if (System.currentTimeMillis() - prefs.getLong("set_bk_at", 0L) > 6L * 3600_000L) MemorySync.settingsBackup(tk, prefs)
            } catch (e: Exception) { }
            try {   // 2.20.0: empty chat after a reinstall -> bring the backed-up conversation back
                if (chat.isEmpty()) { val js = MemorySync.chatRestore(secrets.get("github") ?: ""); if (js.length > 2) runOnUiThread { try { prefs.edit().putString("chat_v2", js).apply(); loadChat(); renderHome() } catch (e: Exception) { } } }
            } catch (e: Exception) { }
            try { val last = prefs.getLong("compact_at", 0L); if (System.currentTimeMillis() - last > 7L * 86400000) { notebook.compactWeekly(); prefs.edit().putLong("compact_at", System.currentTimeMillis()).apply() } } catch (e: Exception) { }
            try { notebook.purgeBad() } catch (e: Exception) { }
            try { review.daily(secrets.get("nvidia") ?: "", notebook) } catch (e: Exception) { } }.start()
        renderHome()
        try { screenDemo() } catch (e: Exception) { }   // 2.75.0: debug builds only (pictures of the screens on the test phone)
        // 2.72.1: the shell trusts downloaded code only 6 s after start; a second start sooner blocked a good build for good
        // (25 Dec: core 247 came at 09:35:27 and was cancelled at 09:35:32, so the phone fell back to the APK's own 2.46.0).
        // Once the home screen has been drawn and lived 2 s, the code is trusted now.
        try { window.decorView.postDelayed({ try { java.io.File(filesDir, "ota/trying.txt").delete() } catch (e: Exception) { } }, 2000L) } catch (e: Exception) { }
    }

    /** shell v2 calls this by name for "Share → 4G AI" (an older shell never calls it). */
    /** 2.79.0: the answer to the microphone question (shell 3 calls this by name; an older shell never asks). */
    fun onPermission(requestCode: Int, grants: IntArray) { try { micAnswer(requestCode, grants) } catch (t: Throwable) { ShellInfo.note("⚠ माइक: " + t.javaClass.simpleName) } }

    fun onIntent(i: Intent) { try { handleShare(i) } catch (t: Throwable) { ShellInfo.note("⚠ शेयर: " + t.javaClass.simpleName) } }

    override fun onBack(): Boolean {
        if (prefs.getString("screen", "home") != "home") { renderHome(); return true }
        return false
    }

    // ---- 2.10.0/2.11.0: live work status INSIDE the chat (under the question, above the answer): spinner, who is being asked (net / Gemini / NVIDIA + model), seconds per step, stall warning ----
    @Volatile internal var gen = 0
    internal var selfResumed = false
    @Volatile internal var stageText = ""
    @Volatile internal var stageSince = 0L
    @Volatile internal var workStart = 0L
    @Volatile internal var usedSource = ""
    internal val steps = java.util.Collections.synchronizedList(ArrayList<Pair<String, Long>>())
    internal var statusRow: LinearLayout? = null
    internal var statusLine: TextView? = null
    internal var stepsLine: TextView? = null
    internal var statusSpin: ProgressBar? = null
    internal var statusRetry: Button? = null
    internal var statusStop: Button? = null
    internal var chatSpacer: View? = null
    internal var lastUserView: View? = null
    internal var tickOn = false
    internal var pendingQuestion = ""

    internal val tick: Runnable = object : Runnable {
        override fun run() {
            if (!tickOn) return
            val now = System.currentTimeMillis()
            val total = (now - workStart) / 1000
            val stuck = (now - stageSince) / 1000
            val warn = stuck >= 300
            statusLine?.setTextColor(if (warn) RED else GOLD)
            statusLine?.text = (if (warn) "⚠ बहुत देर से कोई जवाब नहीं: " else "") + stageText + " • " + stuck + " से • कुल " + total + " से"
            stepsLine?.text = stepsText()
            statusRetry?.visibility = if (warn) View.VISIBLE else View.GONE
            ui.postDelayed(this, 1000)
        }
    }

    override fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == imgRequest && resultCode == Activity.RESULT_OK) { if (!loadDoc(data)) loadPicked(data); return }
        if (requestCode == modelRequest && resultCode == Activity.RESULT_OK) { loadPhoneModel(data); return }
        if (requestCode == keyFileRequest && resultCode == Activity.RESULT_OK) { keyImportFile(data); return }
        if (requestCode == camRequest || requestCode == vidRequest) { onCaptured(requestCode == vidRequest, resultCode, data); return }
        if (requestCode == voiceRequest && parakh >= 0) { parakhOld(if (resultCode == Activity.RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: "" else ""); return }   // 2.79.0: hearing test, the old way's turn
        if (requestCode == voiceRequest && resultCode == Activity.RESULT_OK) {
            val all = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return
            Samjho.load(prefs)
            val out = Awaaz.best(all, Samjho.learned)   // 2.73.1: names fixed (BOT KING V3, VIX, …); the text stays in the box for the owner to read
            if (out.text.isEmpty()) return
            val f = chatInput ?: return
            f.setText((f.text.toString() + " " + out.text).trim())
            f.setSelection(f.text.length)
            voiceBox = f.text.toString()
            voiceGuesses = if (f.text.toString() == out.text) all.map { Awaaz.fix(it, Samjho.learned).text }.distinct() else emptyList()   // only a box filled by voice alone
            if (out.changes.isNotEmpty()) toast("🎤 नाम ठीक किए: " + out.changes.take(3).joinToString(", ") { it.first + " → " + it.second })
        }
    }

    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
