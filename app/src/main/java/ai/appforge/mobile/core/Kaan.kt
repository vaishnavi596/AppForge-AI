package ai.appforge.mobile.core

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.widget.LinearLayout
import android.widget.TextView
import ai.appforge.mobile.core.AppCore.Msg

// 2.79.0: the new hearing. 🎤 opens a small window that records the owner's voice; "✅ हो गया" sends the sound to Gemini (Sun),
// the words come into the box as before (never sent by themselves). The old way (the phone's speech service) stays as the spare.

/** the shell (APK) has the microphone permission: only the 2.4.0 APK and newer. */
internal fun AppCore.micDeclared(): Boolean = try {
    @Suppress("DEPRECATION")
    packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(Manifest.permission.RECORD_AUDIO) == true
} catch (e: Exception) { false }

internal fun AppCore.micGranted(): Boolean = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** why the new hearing cannot be used right now, or "" when it can. */
internal fun AppCore.newHearingWhy(): String = when {
    !prefs.getBoolean("hear_gemini", true) -> "नया सुनना बंद है"
    (secrets.get("gemini") ?: "").isBlank() -> "Gemini चाबी नहीं है"
    !micDeclared() -> "नई APK (2.4.0) अभी नहीं लगी"
    else -> ""
}

/** 🎤 pressed: the new way when it can, else the old one (with one line why, once a day). */
internal fun AppCore.micPress() {
    val why = newHearingWhy()
    if (why.isNotEmpty()) {
        val day = System.currentTimeMillis() / 86_400_000L
        if (prefs.getLong("hear_why_day", 0L) != day && why != "नया सुनना बंद है") { prefs.edit().putLong("hear_why_day", day).apply(); toast("🎤 फ़ोन वाला पुराना सुनना ($why)") }
        startVoice(); return
    }
    if (!micGranted()) { act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest); return }
    recStart()
}

internal fun AppCore.micAnswer(requestCode: Int, grants: IntArray) {
    if (requestCode != micRequest) return
    if (grants.isNotEmpty() && grants[0] == PackageManager.PERMISSION_GRANTED) { runOnUiThread { recStart() }; return }
    runOnUiThread { toast("माइक की इजाज़त नहीं मिली: फ़ोन वाला पुराना सुनना चलेगा"); if (parakh >= 0) parakhStop() else startVoice() }
}

internal fun AppCore.recStart(expect: String = "") {
    if (recorder != null) return
    val f = java.io.File(cacheDir, "voice.aac"); f.delete()
    val r = try {
        @Suppress("DEPRECATION") val m = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        m.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        m.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
        m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        m.setAudioSamplingRate(16000); m.setAudioChannels(1); m.setAudioEncodingBitRate(32000)
        m.setMaxDuration(120_000)
        m.setOutputFile(f.absolutePath)
        m.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) runOnUiThread { recStop(true, expect) } }
        m.prepare(); m.start(); m
    } catch (e: Exception) { toast("रिकॉर्डिंग शुरू नहीं हुई (" + e.javaClass.simpleName + "): फ़ोन वाला सुनना"); if (parakh >= 0) parakhStop() else startVoice(); return }
    recorder = r; recFile = f
    val t0 = System.currentTimeMillis()
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 30, 40, 10) }
    val head = TextView(this).apply { text = if (expect.isNotBlank()) "🎤 यह वाक्य बोलिए:\n«$expect»" else "🎤 सुन रहा हूँ… बोलिए।\nबात पूरी हो तो '✅ हो गया' दबाएँ (ज़्यादा से ज़्यादा 2 मिनट)"; textSize = 16f }
    val clock = TextView(this).apply { text = "0 सेकंड"; textSize = 13f }
    box.addView(head); box.addView(clock)
    val tick = object : Runnable { override fun run() { if (recorder == null) return; clock.text = ((System.currentTimeMillis() - t0) / 1000).toString() + " सेकंड"; ui.postDelayed(this, 500) } }
    ui.post(tick)
    recDialog = android.app.AlertDialog.Builder(act).setView(box).setCancelable(false)
        .setPositiveButton("✅ हो गया") { _, _ -> recStop(true, expect) }
        .setNegativeButton("✕ रद्द") { _, _ -> recStop(false, expect) }
        .show()
}

internal fun AppCore.recStop(use: Boolean, expect: String = "") {
    val r = recorder ?: return
    recorder = null
    try { recDialog?.dismiss() } catch (e: Exception) { }; recDialog = null
    val ok = try { r.stop(); true } catch (e: Exception) { false }   // stop() throws when nothing was recorded
    try { r.release() } catch (e: Exception) { }
    val f = recFile
    if (!use) { if (parakh >= 0) parakhStop(); return }
    if (!ok || f == null || !f.exists() || f.length() < 800) { toast("कुछ रिकॉर्ड नहीं हुआ, फिर से 🎤 दबाएँ"); if (parakh >= 0) parakhNewDone(""); return }
    val key = secrets.get("gemini") ?: ""
    Samjho.load(prefs)
    val recent = chat.takeLast(6).filter { it.role == "user" || it.src == "ai" }.map { (if (it.role == "user") "मालिक: " else "AI: ") + it.text }
    val prompt = Sun.prompt(Awaaz.HINTS, Samjho.learned, if (expect.isBlank()) recent else emptyList(), expect)
    chatInput?.hint = "🎤 Gemini सुन रहा है…"
    Thread {
        val b64 = android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
        var heard: Sun.Heard? = null; var err = ""
        for (m in listOf(AiClient.DEFAULT_MODEL, "gemini-flash-lite-latest")) {
            val a = AiClient.geminiMedia(key, "audio/aac", b64, prompt, Sun.SYS, m, 45000)
            heard = if (a.error == null) Sun.parse(a.text) else null
            if (heard != null) break
            err = a.error ?: "जवाब पढ़ा नहीं गया"
        }
        runOnUiThread {
            chatInput?.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"
            if (parakh >= 0) { if (heard == null && parakhRows.isEmpty()) { parakhFail(err); return@runOnUiThread }; parakhNewDone(heard?.text ?: ("⚠ " + err.take(80))); return@runOnUiThread }
            if (heard == null) { toast("Gemini नहीं सुन पाया (" + err.take(60) + "): फ़ोन वाला सुनना"); startVoice(); return@runOnUiThread }
            val out = Awaaz.fix(heard.text, Samjho.learned)   // the owner's own fixes still apply
            val fld = chatInput ?: return@runOnUiThread
            fld.setText((fld.text.toString() + " " + out.text).trim()); fld.setSelection(fld.text.length)
            voiceBox = fld.text.toString(); voiceGuesses = listOf(out.text)
            heardUnsure = heard.unsure
            if (heard.unsure.isNotEmpty()) toast("🎤 पक्का नहीं सुना: " + heard.unsure.joinToString(", ") + " (ठीक करके भेजें, मैं याद रखूँगा)")
        }
    }.start()
}

// ---------------- hearing test: 10 sentences, each spoken twice (new way, then the old way), scored side by side ----------------
internal fun AppCore.parakhStart() {
    val why = newHearingWhy()
    if (why.isNotEmpty()) { add(Msg("model", "सुनने की परख अभी नहीं हो सकती: $why। नई APK लगाकर और Gemini चाबी के साथ फिर लिखें: सुनने की परख", "info")); return }
    parakhRows.clear(); parakh = 0
    add(Msg("model", "🎤 सुनने की परख: 10 छोटे वाक्य। हर वाक्य दो बार बोलना है: पहले नए तरीक़े की खिड़की में ('✅ हो गया' दबाएँ), फिर फ़ोन वाली पुरानी खिड़की में। आख़िर में दोनों का मिलान दिखेगा। बीच में रोकना हो तो '✕ रद्द' दबाएँ।", "info"))
    parakhNext()
}

internal fun AppCore.parakhNext() {
    val i = parakh
    if (i < 0) return
    if (i >= Sun.TEST10.size) { val t = Sun.table(parakhRows); parakh = -1; add(Msg("model", t, "info")); journalNote(t.lines().last().take(200)); return }
    if (!micGranted()) { act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest); return }
    recStart(Sun.TEST10[i])
}

internal fun AppCore.parakhNewDone(text: String) { parakhNew = text; startVoicePrompt("वही वाक्य फिर बोलिए (पुराना तरीक़ा): " + Sun.TEST10.getOrElse(parakh) { "" }) }

internal fun AppCore.parakhOld(text: String) {
    val i = parakh
    if (i < 0) return
    parakhRows.add(Triple(Sun.TEST10[i], parakhNew, text)); parakhNew = ""
    parakh = i + 1
    parakhNext()
}

/** 2.79.1: Gemini did not hear the very first sentence: stop at once with its own reason (no 10 sentences spoken for nothing). */
internal fun AppCore.parakhFail(err: String) {
    parakh = -1; parakhRows.clear(); parakhNew = ""
    add(Msg("model", "🎤 सुनने की परख रोकी: Gemini ने पहला वाक्य नहीं सुना।\nवजह (Gemini का संदेश): " + err.take(200) + "\nयह संदेश मुझे भेज दें; तब तक 🎤 फ़ोन वाले पुराने तरीक़े से चलेगा।", "info"))
}

internal fun AppCore.parakhStop() {
    val had = parakhRows.toList(); parakh = -1
    add(Msg("model", if (had.isEmpty()) "सुनने की परख रोक दी।" else "सुनने की परख रोकी (" + had.size + " वाक्य हुए):\n" + Sun.table(had), "info"))
}
