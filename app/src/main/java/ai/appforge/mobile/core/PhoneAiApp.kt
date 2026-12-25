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
    @Volatile var downloading = false
    @Volatile var stopDownload = false
    var statusView: TextView? = null

    fun has(): Boolean = try { Class.forName(CLS); true } catch (t: Throwable) { false }

    fun ask(ctx: android.content.Context, path: String, prompt: String): String =
        Class.forName(CLS).getMethod("ask", android.content.Context::class.java, String::class.java, String::class.java).invoke(null, ctx, path, prompt) as String

    fun close() { try { Class.forName(CLS).getMethod("close").invoke(null) } catch (t: Throwable) { }; GgufEngine.stop() }
}

internal fun AppCore.phoneModelDir(): File = File(filesDir, "phone_ai").apply { mkdirs() }
internal fun AppCore.phoneModel(): File? = phoneModelDir().listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") && it.length() > 1_000_000L }
/** 2.72.0: a .gguf model runs on llama.cpp's server from the APK (2.3.0+), a .task/.bin one on MediaPipe (2.2.0+). */
internal fun AppCore.engineFor(f: File?): Boolean = if (GgufEngine.isGguf(f)) GgufEngine.has(this) else PhoneEngine.has()
internal fun AppCore.phoneAiReady(): Boolean = prefs.getBoolean("local_ai", true) && phoneModel().let { it != null && engineFor(it) }

/** Ask the phone's model; null when busy, too slow, or it failed. Runs on the calling (background) thread. */
internal fun AppCore.phoneAsk(prompt: String, timeoutMs: Long): String? {
    val f = phoneModel() ?: return null
    if (PhoneEngine.busy) return null
    PhoneEngine.busy = true
    var out: String? = null
    val t = Thread {
        try {
            out = if (GgufEngine.isGguf(f)) PhoneAi.clean(GgufEngine.ask(this, f.absolutePath, prompt))
                  else PhoneAi.clean(PhoneEngine.ask(this, f.absolutePath, PhoneAi.wrap(prompt, f.name)))
            PhoneEngine.lastError = ""
        }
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
internal fun AppCore.phoneAnswer(question: String): String? = if (!phoneAiReady()) null else phoneAsk(PhoneAi.answerPrompt(question), 90_000L)?.takeIf { PhoneAi.usable(it) }   // 2.59.0: garbled/looping output is dropped

internal fun AppCore.phoneAiStatus(): String {
    val f = phoneModel()
    return (if (engineFor(f ?: File(PhoneAi.DL_FILE))) "इंजन: है ✓" else "इंजन: नहीं — नया APK (2.3.0) चाहिए") + " • " +
        (if (f == null) "मॉडल: नहीं चुना" else "मॉडल: " + f.name + " (" + (f.length() / 1_048_576L) + " MB)") +
        (if (PhoneEngine.copying.isNotEmpty()) " • " + PhoneEngine.copying else "") +
        (if (GgufEngine.lastSpeed > 0) "\nआख़िरी रफ़्तार: " + String.format(java.util.Locale.US, "%.1f", GgufEngine.lastSpeed) + " टुकड़े/सेकंड लिखना, " + String.format(java.util.Locale.US, "%.0f", GgufEngine.lastRead) + " पढ़ना" else "") +
        (if (prefs.getString("phone_ai_check", "").orEmpty().isNotEmpty()) "\nजाँच: " + prefs.getString("phone_ai_check", "") else "") +
        (if (PhoneEngine.lastError.isNotEmpty()) "\nआख़िरी ग़लती: " + PhoneEngine.lastError else "")
}

/** 2.46.2: one line on the phone AI's real state, for the "what can you do" list and the AI's own prompt. */
internal fun AppCore.phoneAiLine(): String = when {
    !engineFor(phoneModel() ?: File(PhoneAi.DL_FILE)) -> "इंजन नहीं है — नया APK (2.3.0) चाहिए"
    PhoneEngine.downloading -> "मॉडल अभी डाउनलोड हो रहा, जुड़ा नहीं"
    phoneModel() == null -> "मॉडल अभी नहीं जुड़ा (सेटिंग → AI → ⬇ मॉडल डाउनलोड करें)"
    !prefs.getBoolean("local_ai", true) -> "मॉडल जुड़ा है, पर सेटिंग में बंद है"
    else -> "चालू ✓ — सवाल समझकर सही औज़ार चुनता है, नेट न हो तो छोटा जवाब देता है"
}

internal fun AppCore.notePhoneState() {
    val l = phoneAiLine()
    AiClient.phoneNow = " अभी का हाल: फ़ोन का AI — " + l + "।" + (if (l.startsWith("चालू")) "" else " इसे तैयार न बताएँ।")
}

/** Settings → AI: the phone AI part. */
internal fun AppCore.phoneAiSection() {
    val c = card(GOLD)
    c.addView(label("📱 फ़ोन का AI (बिना नेट, सुझाया: Bonsai 4B, 0.9 GB)", 13f, GOLD, true))
    val st = label(phoneAiStatus(), 11f, if (phoneModel() != null && engineFor(phoneModel())) GREEN else MUTED)
    PhoneEngine.statusView = st
    c.addView(st)
    c.addView(check("local_ai", "सवाल पहले फ़ोन पर समझे (सही टूल/स्रोत चुने); नेट न हो तो छोटा जवाब दे", true).apply { textSize = 13f })
    c.addView(label("'⬇ मॉडल डाउनलोड करें' दबाएँ (सिर्फ़ Wi-Fi पर): Bonsai 4B मॉडल (लगभग 0.9 GB) सीधे ऐप में आकर अपने-आप जुड़ जाएगा। Wi-Fi पर करें, और पूरा होने तक ऐप खुला रखें। रुक जाए तो फिर दबाएँ, वहीं से आगे चलेगा।", 11f, MUTED))
    content.addView(c)
    val dl = action(if (PhoneEngine.downloading) "डाउनलोड रोकें" else if (phoneModel() == null) "⬇ मॉडल डाउनलोड करें" else "⬇ मॉडल फिर डाउनलोड", true) { }
    dl.setOnClickListener { if (PhoneEngine.downloading) { PhoneEngine.stopDownload = true; toast("डाउनलोड रोक रहा…") } else askDownloadPhoneModel() }
    content.addView(row(dl, action("मॉडल फ़ाइल चुनें") { pickPhoneModel() }))
    content.addView(row(action("मॉडल पेज") { openPage("https://huggingface.co/prism-ml/Ternary-Bonsai-2-4B-gguf") },
        action("पुराना छोटा मॉडल") { openPage("https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct") }))
    content.addView(row(action("हटाएँ") {
            if (phoneModel() == null) { toast("कोई मॉडल नहीं है"); return@action }
            AlertDialog.Builder(this).setTitle("फ़ोन का मॉडल हटाएँ?").setNegativeButton("नहीं", null).setPositiveButton("हटाएँ") { _, _ ->
                PhoneEngine.close(); phoneModelDir().listFiles()?.forEach { it.delete() }; toast("मॉडल हटा दिया"); renderSettings("ai")
            }.show()
        }))
}

/** 2.46.2: the phone's network right now: "wifi", "mobile", "none" or "" (unknown). */
internal fun AppCore.netKind(): String = try {
    val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps == null -> "none"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
        else -> ""
    }
} catch (e: Exception) { "" }

/** 2.46.2: one button: a Wi-Fi warning first, then the download. */
internal fun AppCore.askDownloadPhoneModel() {
    if (!GgufEngine.has(this)) { toast("इंजन नहीं है — पहले नया APK (2.3.0) चाहिए"); return }
    if (PhoneEngine.copying.isNotEmpty()) { toast("मॉडल अभी जुड़ रहा है…"); return }
    val free = try { android.os.StatFs(filesDir.path).availableBytes } catch (e: Exception) { Long.MAX_VALUE }
    val have = File(phoneModelDir(), PhoneAi.DL_FILE + ".part").length()
    if (free < PhoneAi.DL_SIZE - have + 300L * 1_048_576L) { toast("फ़ोन में जगह कम है: लगभग 1.3 GB ख़ाली चाहिए"); return }
    val net = netKind()
    val netLine = when (net) {
        "wifi" -> "अभी फ़ोन Wi-Fi पर है ✓"
        "mobile" -> "⚠ अभी फ़ोन मोबाइल डेटा पर है। डाउनलोड सिर्फ़ Wi-Fi पर होगा: Wi-Fi जोड़कर फिर दबाएँ।"
        "none" -> "⚠ अभी नेट नहीं जुड़ा।"
        else -> "नेट किस तरह का है, पता नहीं चला। Wi-Fi पर ही करें।"
    }
    val left = (PhoneAi.DL_SIZE - have) / 1_048_576L
    AlertDialog.Builder(this).setTitle("फ़ोन-AI मॉडल डाउनलोड करें?")
        .setView(textBox("Ternary Bonsai 4B (PrismML, Apache-2.0 लाइसेंस), " + (if (have > 0) "बचा हिस्सा लगभग $left MB" else "लगभग 0.9 GB") + "। पूरा होते ही ऐप फ़ोन पर इसकी रफ़्तार जाँचेगा; धीमा निकला तो इसे बंद रखेगा।\n\n" + netLine + "\n\nपूरा होने तक ऐप खुला रखें। बीच में रुके तो फिर दबाएँ, वहीं से आगे चलेगा।"))
        .setNegativeButton("नहीं", null)
        .setPositiveButton("डाउनलोड करें") { _, _ -> if (net == "wifi" || net == "") downloadPhoneModel() else toast("डाउनलोड सिर्फ़ Wi-Fi पर होगा") }
        .show()
}

/** Downloads the model into the app's own storage with progress (resumes a stopped download), checks the size, then connects it. */
internal fun AppCore.downloadPhoneModel() {
    if (PhoneEngine.downloading) return
    PhoneEngine.downloading = true; PhoneEngine.stopDownload = false; PhoneEngine.lastError = ""
    PhoneEngine.copying = "डाउनलोड शुरू हो रहा…"
    keepAlive(true, "फ़ोन-AI मॉडल डाउनलोड हो रहा")
    renderSettings("ai")
    Thread {
        val dir = phoneModelDir()
        val part = File(dir, PhoneAi.DL_FILE + ".part")
        var msg: String
        try {
            // 2.46.3: the server's own size is the truth (2.46.2 had a wrong fixed size, so a full file was called "अधूरी" and the next
            // press asked for bytes past the end -> 416). 416 now means: compare with the real size, keep a complete file, else start again from 0.
            var total = -1L
            var tries = 0
            while (true) {
                tries++
                var have = part.length()
                val con = java.net.URL(PhoneAi.DL_URL).openConnection() as java.net.HttpURLConnection
                con.instanceFollowRedirects = true; con.connectTimeout = 20_000; con.readTimeout = 60_000
                con.setRequestProperty("User-Agent", "4G-AI-app")
                if (have > 0) con.setRequestProperty("Range", "bytes=$have-")
                val code = con.responseCode
                if (code == 401 || code == 403) throw RuntimeException("मॉडल-पेज ने डाउनलोड नहीं दिया (कोड $code)। 'मॉडल पेज' से ख़ुद डाउनलोड करके 'मॉडल फ़ाइल चुनें' करें")
                if (code == 416) {
                    val real = PhoneAi.rangeTotal(con.getHeaderField("Content-Range"))
                    con.disconnect()
                    if ((real > 0 && have == real) || (real <= 0 && have == PhoneAi.DL_SIZE)) { total = have; break }   // the file was already whole
                    if (tries >= 3) throw RuntimeException("सर्वर ने कोड 416 दिया")
                    part.delete(); continue   // a broken leftover: start again from 0
                }
                if (code != 200 && code != 206) { con.disconnect(); throw RuntimeException("सर्वर ने कोड $code दिया") }
                if (code == 200) have = 0L   // the server did not resume: start again
                total = if (code == 206) PhoneAi.rangeTotal(con.getHeaderField("Content-Range")).takeIf { it > 0 } ?: (have + con.contentLengthLong) else con.contentLengthLong
                java.io.FileOutputStream(part, code == 206).use { out ->
                    con.inputStream.use { inp ->
                        val buf = ByteArray(1 shl 16); var n: Int; var got = have
                        var lastT = System.currentTimeMillis(); var lastB = got
                        while (inp.read(buf).also { n = it } > 0) {
                            if (PhoneEngine.stopDownload) throw InterruptedException()
                            out.write(buf, 0, n); got += n
                            val now = System.currentTimeMillis()
                            if (now - lastT >= 1000L) {
                                val speed = (got - lastB) * 1000.0 / (now - lastT) / 1_048_576.0
                                lastT = now; lastB = got
                                PhoneEngine.copying = PhoneAi.progressLine(got, if (total > 0) total else PhoneAi.DL_SIZE, speed)
                                runOnUiThread { PhoneEngine.statusView?.text = phoneAiStatus() }
                            }
                        }
                    }
                }
                con.disconnect()
                break
            }
            val len = part.length()
            val want = if (total > 0) total else PhoneAi.DL_SIZE
            if (len != want) throw RuntimeException("फ़ाइल अधूरी: " + (len / 1_048_576L) + " / " + (want / 1_048_576L) + " MB। फिर दबाएँ, आगे से चलेगा")
            if (!PhoneAi.looksLikeModel(len, part.inputStream().use { val h = ByteArray(4); val k = it.read(h); h.copyOf(maxOf(k, 0)) })) {
                part.delete(); throw RuntimeException("आई फ़ाइल मॉडल नहीं लगती (" + (len / 1_048_576L) + " MB), हटा दी। फिर दबाएँ")
            }
            PhoneEngine.close()
            dir.listFiles()?.filter { it != part }?.forEach { it.delete() }
            if (!part.renameTo(File(dir, PhoneAi.DL_FILE))) throw RuntimeException("फ़ाइल का नाम नहीं बदला")
            PhoneEngine.copying = "मॉडल जुड़ा ✓ अब फ़ोन पर इसकी रफ़्तार जाँच रहा (10 सवाल)…"
            runOnUiThread { PhoneEngine.statusView?.text = phoneAiStatus() + "\n" + PhoneEngine.copying }
            val chk = try { phoneCheck { } } catch (e: Exception) { prefs.edit().putBoolean("local_ai", false).apply(); "जाँच नहीं चली: " + (e.message ?: "") }   // 2.72.0
            msg = "मॉडल डाउनलोड होकर जुड़ गया ✓ " + chk.lines().first()
        } catch (e: InterruptedException) {
            msg = "डाउनलोड रोका। फिर दबाएँ तो वहीं से आगे चलेगा"
        } catch (e: Exception) {
            PhoneEngine.lastError = (e.message ?: e.javaClass.simpleName).take(200)
            msg = "डाउनलोड रुका: " + PhoneEngine.lastError
        }
        PhoneEngine.copying = ""; PhoneEngine.downloading = false; PhoneEngine.stopDownload = false
        keepAlive(false)
        runOnUiThread { toast(msg); try { if (PhoneEngine.statusView?.isAttachedToWindow == true) renderSettings("ai") } catch (e: Exception) { } }
    }.start()
}

private fun AppCore.openPage(u: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { toast("ब्राउज़र नहीं खुला") } }

internal fun AppCore.pickPhoneModel() {
    if (PhoneEngine.copying.isNotEmpty() || PhoneEngine.downloading) { toast("मॉडल अभी जुड़ रहा है…"); return }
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
    if (!Regex("\\.(task|bin|gguf)$", RegexOption.IGNORE_CASE).containsMatchIn(name)) { toast("यह मॉडल फ़ाइल नहीं लगती (.gguf या .task चाहिए): " + name); return }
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

/** 2.72.0: the 10 fixed questions on the phone, then the gate: the phone AI stays on only if it is right and quick enough
 *  (7 of 10 and 20 seconds or less on average); otherwise it is switched off and the app works as before. */
internal fun AppCore.phoneCheck(progress: (List<String>) -> Unit): String {
    val lines = ArrayList<String>(); var ok = 0; var ms = 0L; var n = 0
    for ((q, want) in PhoneAi.CHECKS) {
        val t0 = System.currentTimeMillis()
        val raw = phoneAsk(PhoneAi.routePrompt(q), 60_000L)
        val dt = System.currentTimeMillis() - t0
        val got = raw?.let { PhoneAi.parseRoute(it) } ?: "—"
        if (raw != null) { n++; ms += dt }
        if (got == want) ok++
        lines.add((if (got == want) "✓ " else "✗ ") + q + " → " + PhoneAi.hindi(got) + (if (got != want) " (चाहिए: " + PhoneAi.hindi(want) + ")" else "") + " • " + String.format("%.1f", dt / 1000.0) + " से")
        progress(lines)
    }
    val avg = if (n == 0) 999.0 else ms / 1000.0 / n
    val pass = PhoneAi.gate(ok, n, avg)
    prefs.edit().putBoolean("local_ai", pass).apply()
    val head = "नतीजा: " + ok + "/10 सही • औसत समय " + (if (n == 0) "—" else String.format("%.1f", avg) + " से") +
        (if (pass) " • ✓ चालू रखा" else " • ✗ धीमा या कमज़ोर, फ़ोन का AI बंद रखा (ऐप पहले की तरह ऑनलाइन AI से चलेगा)")
    prefs.edit().putString("phone_ai_check", head).apply()
    return head + (if (PhoneEngine.lastError.isNotEmpty()) "\nग़लती: " + PhoneEngine.lastError else "") + "\n\n" + lines.joinToString("\n")
}

/** Settings → health: the 10 fixed questions; score and time. */
internal fun AppCore.phoneAiCheckRow() {
    val out = label("फ़ोन-AI जाँच अभी नहीं चली", 11f, MUTED)
    content.addView(row(action("📱 फ़ोन-AI जाँच") {
        if (!engineFor(phoneModel() ?: File(PhoneAi.DL_FILE))) { out.text = "इंजन नहीं है — नया APK (2.3.0) चाहिए"; out.setTextColor(RED); return@action }
        if (phoneModel() == null) { out.text = "मॉडल नहीं जुड़ा — सेटिंग → AI → मॉडल फ़ाइल चुनें"; out.setTextColor(RED); return@action }
        out.text = "10 सवाल फ़ोन के AI से पूछ रहा… (पहली बार मॉडल खुलने में कुछ सेकंड)"; out.setTextColor(MUTED)
        Thread {
            val sum = phoneCheck { lines -> runOnUiThread { out.text = lines.joinToString("\n") } }
            runOnUiThread { out.text = sum; out.setTextColor(if (sum.contains("✓ चालू")) GREEN else RED) }
        }.start()
    }))
    content.addView(out)
}
