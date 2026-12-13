package ai.appforge.mobile.core

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.LinearLayout
import android.widget.TextView
import ai.appforge.mobile.ShellInfo
import ai.appforge.mobile.core.AppCore.Companion.GOLD
import ai.appforge.mobile.core.AppCore.Companion.GREEN
import ai.appforge.mobile.core.AppCore.Companion.MUTED
import ai.appforge.mobile.core.AppCore.Companion.RED
import java.io.File

/** 2.46.0: the engine lives in the shell APK (2.2.0+). The core reaches it by name, so an old APK just says "नया APK चाहिए". */
internal object PhoneEngine {
    private const val CLS = "ai.appforge.mobile.LocalLlm"
    @Volatile var busy = false
    @Volatile var copying = ""
    @Volatile var lastError = ""
    var statusView: TextView? = null

    fun has(): Boolean = try { Class.forName(CLS); true } catch (t: Throwable) { false }

    fun ask(ctx: android.content.Context, path: String, prompt: String): String =
        Class.forName(CLS).getMethod("ask", android.content.Context::class.java, String::class.java, String::class.java).invoke(null, ctx, path, prompt) as String

    fun close() { try { Class.forName(CLS).getMethod("close").invoke(null) } catch (t: Throwable) { } }
}

internal fun AppCore.phoneModelDir(): File = File(filesDir, "phone_ai").apply { mkdirs() }
internal fun AppCore.phoneModel(): File? = phoneModelDir().listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") && it.length() > 1_000_000L }
internal fun AppCore.phoneAiReady(): Boolean = prefs.getBoolean("local_ai", true) && phoneModel() != null && PhoneEngine.has()

/** Ask the phone's model; null when busy, too slow, or it failed. Runs on the calling (background) thread. */
internal fun AppCore.phoneAsk(prompt: String, timeoutMs: Long): String? {
    val f = phoneModel() ?: return null
    if (PhoneEngine.busy) return null
    PhoneEngine.busy = true
    var out: String? = null
    val t = Thread {
        try { out = PhoneAi.clean(PhoneEngine.ask(this, f.absolutePath, PhoneAi.wrap(prompt, f.name))); PhoneEngine.lastError = "" }
        catch (e: Throwable) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
            PhoneEngine.lastError = c.javaClass.simpleName + ": " + (c.message ?: "").take(120)
            ShellInfo.note("फ़ोन-AI: " + PhoneEngine.lastError)
        } finally { PhoneEngine.busy = false }
    }
    t.start()
    try { t.join(timeoutMs) } catch (e: Exception) { }
    return out?.takeIf { it.isNotBlank() }
}

/** The phone's model picks one tool/source for the question. Null when it is off or did not answer in time. */
internal fun AppCore.phoneRoute(question: String, timeoutMs: Long = 15_000L): Pair<String, Long>? {
    if (!phoneAiReady()) return null
    val t0 = System.currentTimeMillis()
    val out = phoneAsk(PhoneAi.routePrompt(question), timeoutMs) ?: return null
    return PhoneAi.parseRoute(out) to (System.currentTimeMillis() - t0)
}

/** Short answer from the phone when no online AI answered. */
internal fun AppCore.phoneAnswer(question: String): String? = if (!phoneAiReady()) null else phoneAsk(PhoneAi.answerPrompt(question), 90_000L)

internal fun AppCore.phoneAiStatus(): String {
    val f = phoneModel()
    return (if (PhoneEngine.has()) "इंजन: है ✓" else "इंजन: नहीं — नया APK (2.2.0) चाहिए") + " • " +
        (if (f == null) "मॉडल: नहीं चुना" else "मॉडल: " + f.name + " (" + (f.length() / 1_048_576L) + " MB)") +
        (if (PhoneEngine.copying.isNotEmpty()) " • " + PhoneEngine.copying else "") +
        (if (PhoneEngine.lastError.isNotEmpty()) "\nआख़िरी ग़लती: " + PhoneEngine.lastError else "")
}

/** Settings → AI: the phone AI part. */
internal fun AppCore.phoneAiSection() {
    val c = card(GOLD)
    c.addView(label("📱 फ़ोन का AI (बिना नेट, सुझाया: Qwen2.5 1.5B)", 13f, GOLD, true))
    val st = label(phoneAiStatus(), 11f, if (phoneModel() != null && PhoneEngine.has()) GREEN else MUTED)
    PhoneEngine.statusView = st
    c.addView(st)
    c.addView(check("local_ai", "सवाल पहले फ़ोन पर समझे (सही टूल/स्रोत चुने); नेट न हो तो छोटा जवाब दे", true).apply { textSize = 13f })
    c.addView(label("मॉडल लेने का तरीका: 'मॉडल पेज' खोलें, Files में से .task फ़ाइल (लगभग 1.6 GB) डाउनलोड करें और 'मॉडल फ़ाइल चुनें' से जोड़ें। हल्का विकल्प: 'छोटा मॉडल' (Gemma 3 1B, ~0.5 GB; इसके पेज पर Gemma की शर्तें आप ख़ुद मानें)।", 11f, MUTED))
    content.addView(c)
    content.addView(row(action("मॉडल फ़ाइल चुनें", true) { pickPhoneModel() },
        action("मॉडल पेज") { openPage("https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct") }))
    content.addView(row(action("छोटा मॉडल") { openPage("https://huggingface.co/litert-community/Gemma3-1B-IT") },
        action("हटाएँ") {
            if (phoneModel() == null) { toast("कोई मॉडल नहीं है"); return@action }
            AlertDialog.Builder(this).setTitle("फ़ोन का मॉडल हटाएँ?").setNegativeButton("नहीं", null).setPositiveButton("हटाएँ") { _, _ ->
                PhoneEngine.close(); phoneModelDir().listFiles()?.forEach { it.delete() }; toast("मॉडल हटा दिया"); renderSettings("ai")
            }.show()
        }))
}

private fun AppCore.openPage(u: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { toast("ब्राउज़र नहीं खुला") } }

internal fun AppCore.pickPhoneModel() {
    if (PhoneEngine.copying.isNotEmpty()) { toast("मॉडल अभी जुड़ रहा है…"); return }
    try {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(i, modelRequest)
    } catch (e: Exception) { toast("फ़ाइल चुनने की सुविधा नहीं मिली") }
}

/** Copies the picked model into the app's own storage (so it stays usable), with progress in Settings. */
internal fun AppCore.loadPhoneModel(data: Intent?) {
    val uri = data?.data ?: return
    val name = fileName(uri).replace(Regex("[^A-Za-z0-9._-]"), "_")
    if (!Regex("\\.(task|bin)$", RegexOption.IGNORE_CASE).containsMatchIn(name)) { toast("यह मॉडल फ़ाइल नहीं लगती (.task चाहिए): " + name); return }
    PhoneEngine.copying = "जोड़ रहा: 0 MB"
    toast("मॉडल फ़ोन के AI में जोड़ रहा… (सेटिंग → AI में प्रगति)")
    Thread {
        val dir = phoneModelDir()
        val part = File(dir, "$name.part")
        try {
            contentResolver.openInputStream(uri)!!.use { inp ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20); var n: Int; var tot = 0L; var shown = 0L
                    while (inp.read(buf).also { n = it } > 0) {
                        out.write(buf, 0, n); tot += n
                        if (tot - shown > 25L * 1_048_576L) { shown = tot; PhoneEngine.copying = "जोड़ रहा: " + (tot / 1_048_576L) + " MB"; runOnUiThread { PhoneEngine.statusView?.text = phoneAiStatus() } }
                    }
                }
            }
            if (part.length() < 50_000_000L) throw RuntimeException("फ़ाइल बहुत छोटी (" + (part.length() / 1_048_576L) + " MB)")
            PhoneEngine.close()
            dir.listFiles()?.filter { it != part }?.forEach { it.delete() }
            part.renameTo(File(dir, name))
            PhoneEngine.copying = ""
            runOnUiThread { PhoneEngine.statusView?.text = phoneAiStatus(); PhoneEngine.statusView?.setTextColor(GREEN); toast("मॉडल जुड़ गया ✓ अब सेटिंग → सेहत → फ़ोन-AI जाँच चलाएँ") }
        } catch (e: Exception) {
            part.delete(); PhoneEngine.copying = ""
            runOnUiThread { toast("मॉडल नहीं जुड़ा: " + (e.message ?: e.javaClass.simpleName)); PhoneEngine.statusView?.text = phoneAiStatus() }
        }
    }.start()
}

/** Settings → health: the 10 fixed questions; score and time. */
internal fun AppCore.phoneAiCheckRow() {
    val out = label("फ़ोन-AI जाँच अभी नहीं चली", 11f, MUTED)
    content.addView(row(action("📱 फ़ोन-AI जाँच") {
        if (!PhoneEngine.has()) { out.text = "इंजन नहीं है — नया APK (2.2.0) चाहिए"; out.setTextColor(RED); return@action }
        if (phoneModel() == null) { out.text = "मॉडल नहीं जुड़ा — सेटिंग → AI → मॉडल फ़ाइल चुनें"; out.setTextColor(RED); return@action }
        out.text = "10 सवाल फ़ोन के AI से पूछ रहा… (पहली बार मॉडल खुलने में कुछ सेकंड)"; out.setTextColor(MUTED)
        Thread {
            val lines = ArrayList<String>(); var ok = 0; var ms = 0L; var n = 0
            for ((q, want) in PhoneAi.CHECKS) {
                val t0 = System.currentTimeMillis()
                val raw = phoneAsk(PhoneAi.routePrompt(q), 60_000L)
                val dt = System.currentTimeMillis() - t0
                val got = raw?.let { PhoneAi.parseRoute(it) } ?: "—"
                if (raw != null) { n++; ms += dt }
                if (got == want) ok++
                lines.add((if (got == want) "✓ " else "✗ ") + q + " → " + PhoneAi.hindi(got) + (if (got != want) " (चाहिए: " + PhoneAi.hindi(want) + ")" else "") + " • " + String.format("%.1f", dt / 1000.0) + " से")
                runOnUiThread { out.text = lines.joinToString("\n") }
            }
            val sum = "नतीजा: " + ok + "/10 सही • औसत समय " + (if (n == 0) "—" else String.format("%.1f", ms / 1000.0 / n) + " से") + (if (PhoneEngine.lastError.isNotEmpty()) "\nग़लती: " + PhoneEngine.lastError else "")
            prefs.edit().putString("phone_ai_check", sum.lines().first()).apply()
            runOnUiThread { out.text = sum + "\n\n" + lines.joinToString("\n"); out.setTextColor(if (ok >= 8) GREEN else if (ok >= 5) GOLD else RED) }
        }.start()
    }))
    content.addView(out)
}
