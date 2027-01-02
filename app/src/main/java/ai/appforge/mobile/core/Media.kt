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

internal fun AppCore.startVoice() = startVoicePrompt("बोलिए… (रुकें तो 5 सेकंड तक सुनता रहेगा)")

/** the phone's own speech service (the old way; 2.79.0 keeps it as the spare and for the hearing test). */
internal fun AppCore.startVoicePrompt(prompt: String) {
    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
    i.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    i.putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 5000L)   // 2.4.1: it used to stop at the first short pause
    i.putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 5000L)
    i.putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", 15000L)
    i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)   // 2.73.1: several guesses; the one with the owner's names wins (Awaaz.best)
    i.putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", Awaaz.HINTS)   // Android 13+: the names as hints (older phones ignore it)
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(i, voiceRequest)
    } catch (e: Exception) {
        toast("इस फ़ोन में बोलकर लिखना उपलब्ध नहीं")
        if (parakh >= 0) parakhOld("")
    }
}

// ---- 2.27.0: pictures. A screenshot is read by Gemini (text, errors, what is shown); that text then goes to the normal strict pipeline (NVIDIA etc.) together with the question. "तस्वीर बनाओ: …" draws with Gemini. ----
internal fun AppCore.pickImage() {
    try {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent.createChooser(i, "तस्वीर चुनें"), imgRequest)
    } catch (e: Exception) { toast("तस्वीर चुनने की सुविधा नहीं मिली") }
}

internal fun AppCore.loadPicked(data: Intent?) {
    val uri = data?.data ?: return
    Thread {
        try {
            val bmp0 = contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw RuntimeException("खुली नहीं")
            val k = 1600f / maxOf(bmp0.width, bmp0.height)
            val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp0, (bmp0.width * k).toInt(), (bmp0.height * k).toInt(), true) else bmp0
            val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bo)
            pendingImg = android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
            var side = 1500f; var q = 60; var small = ""
            for (tries in 0 until 6) {   // NVIDIA takes an inline picture only up to about 180 KB of text: shrink until it fits
                val ks = side / maxOf(bmp0.width, bmp0.height)
                val b2 = if (ks < 1f) android.graphics.Bitmap.createScaledBitmap(bmp0, (bmp0.width * ks).toInt(), (bmp0.height * ks).toInt(), true) else bmp0
                val o2 = java.io.ByteArrayOutputStream(); b2.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, o2)
                small = android.util.Base64.encodeToString(o2.toByteArray(), android.util.Base64.NO_WRAP)
                if (small.length < 175000) break
                side *= 0.8f; q = maxOf(40, q - 5)
            }
            pendingImgSmall = if (small.length < 180000) small else ""
            pendingMeta = fileMeta(uri, try { contentResolver.getType(uri) } catch (e: Exception) { null }, true)
            runOnUiThread { chatInput?.hint = "📎 तस्वीर जुड़ी है — सवाल लिखकर भेजो दबाएँ (खाली छोड़ें तो बस पढ़कर बताऊँगा)"; toast("तस्वीर जुड़ गई") }
        } catch (e: Throwable) { runOnUiThread { toast("तस्वीर पढ़ नहीं सका: " + e.javaClass.simpleName) } }
    }.start()
}

internal fun AppCore.runImageJob(text: String, img: String) {
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "तस्वीर पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
    val small = pendingImgSmall
    busy = true
    startWork("🖼 तस्वीर: " + text.take(60))
    val myGen = gen
    val readPrompt = "यह एक स्क्रीनशॉट/तस्वीर है। (1) इसमें जो भी लिखा है (एरर, संदेश, कोड, आँकड़े) ज्यों का त्यों उतारो। (2) फिर 3-4 पंक्तियों में सरल हिंदी में बताओ कि तस्वीर में क्या दिख रहा है और कुछ गड़बड़ दिखे तो क्या।"
    Thread {
        var txt: String? = null; var who = ""; var err = ""
        if (nvKey.isNotBlank() && small.isNotBlank()) {   // 2.28.0: NVIDIA first (no daily limit), Gemini only when NVIDIA cannot
            runOnUiThread { stage("NVIDIA तस्वीर पढ़ रहा") }
            val (t, m) = try { AiClient.nvidiaVision(nvKey, small, readPrompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
            if (t != null) { txt = t; who = "NVIDIA " + m } else err = "NVIDIA: " + m
        }
        if (txt == null && key.isNotBlank()) {
            runOnUiThread { stage("Gemini तस्वीर पढ़ रहा" + (if (err.isNotEmpty()) " (" + err.take(50) + ")" else "")) }
            val r = try { AiClient.geminiVision(key, img, readPrompt) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            if (r.error == null && r.text.isNotBlank()) { txt = r.text; who = "Gemini" } else err += " • Gemini: " + (r.error ?: "ख़ाली")
        }
        val out = txt; val by = who; val why = err
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            if (out == null) { add(Msg("model", "⚠ तस्वीर नहीं पढ़ी जा सकी: $why", "info")); finishWork(false); return@runOnUiThread }
            usedSource = "तस्वीर: $by"
            add(Msg("model", "🖼 तस्वीर से पढ़ा ($by):\n" + out.trim(), "info"))
            finishWork(true)
            if (text.isNotBlank()) askAi(text + "\n\n[ऐप ने तस्वीर/स्क्रीनशॉट से यह पाठ पढ़ा, इसी के आधार पर जवाब दें]\n" + out.trim().take(3500))
        }
    }.start()
}

// ---------------- 2.40.0: camera (the phone's own camera app: no new permission, so it comes by OTA) ----------------
internal fun AppCore.stamp(): String = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

/** A new gallery entry for the camera app to write into (Android 10+; older phones get null). */
internal fun AppCore.newMediaUri(video: Boolean): Uri? {
    if (Build.VERSION.SDK_INT < 29) return null
    return try {
        val cv = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "4gai_" + stamp() + if (video) ".mp4" else ".jpg")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) Camera.VIDEO_DIR else Camera.PHOTO_DIR)
        }
        contentResolver.insert(if (video) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
    } catch (e: Exception) { null }
}

internal fun AppCore.dropUri(u: String?) { if (!u.isNullOrBlank()) try { contentResolver.delete(Uri.parse(u), null, null) } catch (e: Exception) { } }

internal fun AppCore.capturePhoto() = startCapture(false)

internal fun AppCore.captureVideo() = startCapture(true)

internal fun AppCore.startCapture(video: Boolean) {
    if (busy) { toast("पहले चल रहा काम पूरा होने दें"); return }
    val uri = newMediaUri(video)
    val i = Intent(if (video) android.provider.MediaStore.ACTION_VIDEO_CAPTURE else android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
    if (uri != null) {
        i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
        i.clipData = ClipData.newRawUri("", uri)
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (video) i.putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, 60)
    prefs.edit().putString("cam_uri", uri?.toString() ?: "").apply()   // survives the screen being rebuilt while the camera is open
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(i, if (video) vidRequest else camRequest)
    } catch (e: Exception) {
        dropUri(uri?.toString())
        toast("इस फ़ोन में कैमरा-ऐप नहीं खुला: " + e.javaClass.simpleName)
    }
}

/** Opens a picture from the gallery entry without loading all its pixels (a 12 MP photo would not fit in memory). */
internal fun AppCore.decodeSampled(uri: Uri, maxSide: Int): android.graphics.Bitmap? {
    val b = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, b) }
    if (b.outWidth <= 0) return null
    var ss = 1
    while (maxOf(b.outWidth, b.outHeight) / (ss * 2) >= maxSide) ss *= 2
    val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = ss }
    return contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
}

internal fun AppCore.scaled(bmp: android.graphics.Bitmap, side: Float): android.graphics.Bitmap {
    val k = side / maxOf(bmp.width, bmp.height)
    return if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true) else bmp
}

internal fun AppCore.jpegB64(bmp: android.graphics.Bitmap, q: Int): String {
    val o = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, o)
    return android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP)
}

/** Small enough for NVIDIA's inline picture limit (~180 KB of text). */
internal fun AppCore.nvSmall(bmp: android.graphics.Bitmap, start: Float = 1500f): String {
    var side = start; var q = 60; var small = ""
    for (tries in 0 until 7) {
        small = jpegB64(scaled(bmp, side), q)
        if (small.length < 175000) return small
        side *= 0.8f; q = maxOf(40, q - 5)
    }
    return if (small.length < 180000) small else ""
}

internal fun AppCore.keepThumb(bmp: android.graphics.Bitmap, caption: String) {
    try {
        val f = java.io.File(filesDir, "cam_" + System.currentTimeMillis() + ".jpg")
        java.io.FileOutputStream(f).use { scaled(bmp, 1024f).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
        add(Msg("model", f.absolutePath, "cam", caption))
    } catch (e: Exception) { }
}

internal fun AppCore.gallName(u: Uri?): String = try {
    if (u == null) "" else contentResolver.query(u, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "" } ?: ""
} catch (e: Exception) { "" }

internal fun AppCore.onCaptured(video: Boolean, resultCode: Int, data: Intent?) {
    val saved = prefs.getString("cam_uri", "") ?: ""
    prefs.edit().remove("cam_uri").apply()
    if (resultCode != Activity.RESULT_OK) { dropUri(saved); toast(if (video) "वीडियो नहीं लिया" else "फ़ोटो नहीं ली"); return }
    if (prefs.getString("screen", "") != "chat") renderChat()
    if (video) {
        // some camera apps ignore the given place and return their own; an empty given entry is then removed
        val back = data?.data
        val use = if (back != null && back.toString() != saved) { try { val sz = if (saved.isNotBlank()) contentResolver.openFileDescriptor(Uri.parse(saved), "r")?.use { it.statSize } ?: 0L else 0L; if (sz <= 0L) dropUri(saved) } catch (e: Exception) { dropUri(saved) }; back } else if (saved.isNotBlank()) Uri.parse(saved) else back
        if (use == null) { toast("वीडियो की फ़ाइल नहीं मिली"); return }
        runVideoRead(use)
        return
    }
    Thread {
        try {
            var bmp: android.graphics.Bitmap? = null
            var name = ""
            if (saved.isNotBlank()) { val u = Uri.parse(saved); bmp = decodeSampled(u, 1600); name = gallName(u) }
            if (bmp == null) {   // older Android: the camera app returns only a small picture
                @Suppress("DEPRECATION")
                bmp = data?.extras?.get("data") as? android.graphics.Bitmap
                data?.data?.let { u -> if (bmp == null) { bmp = decodeSampled(u, 1600); name = gallName(u) } }
            }
            val b = bmp ?: throw RuntimeException("फ़ोटो खुली नहीं")
            val big = jpegB64(scaled(b, 1600f), 82)
            val small = nvSmall(b)
            runOnUiThread {
                keepThumb(b, if (name.isNotEmpty()) "गैलरी: " + Camera.PHOTO_DIR + "/" + name else "गैलरी में सेव नहीं (पुराना Android)")
                runPhotoRead(big, small, name)
            }
        } catch (e: Throwable) { runOnUiThread { toast("फ़ोटो पढ़ नहीं सका: " + e.javaClass.simpleName) } }
    }.start()
}

internal fun AppCore.whenText(): String = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())

internal fun AppCore.runPhotoRead(big: String, small: String, name: String) {
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "फ़ोटो गैलरी में सेव है। पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
    busy = true
    startWork("📷 फ़ोटो पढ़ना")
    val myGen = gen
    Thread {
        var txt: String? = null; var who = ""; var err = ""
        if (nvKey.isNotBlank() && small.isNotBlank()) {
            runOnUiThread { stage("NVIDIA फ़ोटो पढ़ रहा") }
            val (t, m) = try { AiClient.nvidiaVision(nvKey, small, Camera.PHOTO_PROMPT) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
            if (t != null) { txt = t; who = "NVIDIA " + m } else err = "NVIDIA: " + m
        }
        if (txt == null && key.isNotBlank()) {
            runOnUiThread { stage("Gemini फ़ोटो पढ़ रहा" + (if (err.isNotEmpty()) " (" + err.take(50) + ")" else "")) }
            val r = try { AiClient.geminiVision(key, big, Camera.PHOTO_PROMPT) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            if (r.error == null && r.text.isNotBlank()) { txt = r.text; who = "Gemini" } else err += " • Gemini: " + (r.error ?: "ख़ाली")
        }
        val out = txt; val by = who; val why = err
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            if (out == null) { add(Msg("model", "⚠ फ़ोटो गैलरी में है, पर पढ़ी नहीं जा सकी: $why", "info")); finishWork(false); return@runOnUiThread }
            usedSource = "कैमरा फ़ोटो: $by"
            val title = Camera.noteTitle(false, whenText(), name)
            try { notebook.add(title, out.trim()) } catch (e: Exception) { }
            add(Msg("model", "📷 फ़ोटो से पढ़ा ($by) • याद में सेव:\n" + out.trim(), "info"))
            finishWork(true)
        }
    }.start()
}

internal fun AppCore.runVideoRead(uri: Uri) {
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "वीडियो गैलरी में सेव है। पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
    busy = true
    startWork("🎥 वीडियो पढ़ना")
    val myGen = gen
    Thread {
        val frames = ArrayList<String>()
        var who = ""; var err = ""; var name = ""
        try {
            name = gallName(uri)
            runOnUiThread { stage("🎥 वीडियो से फ़्रेम निकाल रहा") }
            val mr = android.media.MediaMetadataRetriever()
            val pics = ArrayList<Pair<Long, android.graphics.Bitmap>>()
            try {
                mr.setDataSource(act, uri)
                val dur = mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                for (t in Camera.frameTimesMs(dur)) {
                    val bmp = if (Build.VERSION.SDK_INT >= 27) mr.getScaledFrameAtTime(t * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 960)
                        else mr.getFrameAtTime(t * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) pics.add(Pair(t, scaled(bmp, 960f)))
                }
            } finally { try { mr.release() } catch (e: Exception) { } }
            if (pics.isEmpty()) throw RuntimeException("कोई फ़्रेम नहीं निकला")
            runOnUiThread { keepThumb(pics[0].second, (if (name.isNotEmpty()) "गैलरी: " + Camera.VIDEO_DIR + "/" + name + " • " else "") + pics.size + " फ़्रेम पढ़े जा रहे") }
            pics.forEachIndexed { i, (t, bmp) ->
                if (myGen != gen) return@Thread
                runOnUiThread { stage("🎥 फ़्रेम " + (i + 1) + "/" + pics.size + " पढ़ रहा") }
                val prompt = Camera.framePrompt(i, pics.size, t / 1000.0)
                var got: String? = null
                if (nvKey.isNotBlank()) {
                    val small = nvSmall(bmp, 960f)
                    val (tx, m) = try { AiClient.nvidiaVision(nvKey, small, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
                    if (tx != null) { got = tx; who = "NVIDIA " + m } else err = "NVIDIA: " + m
                }
                if (got == null && key.isNotBlank()) {
                    val r = try { AiClient.geminiVision(key, jpegB64(bmp, 80), prompt) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                    if (r.error == null && r.text.isNotBlank()) { got = r.text; who = "Gemini" } else err = "Gemini: " + (r.error ?: "ख़ाली")
                }
                frames.add(got?.trim() ?: "(यह फ़्रेम पढ़ा नहीं गया)")
            }
        } catch (e: Throwable) { err = (if (err.isNotEmpty()) "$err • " else "") + (e.message ?: e.javaClass.simpleName) }
        var summary = ""
        if (frames.any { !it.startsWith("(यह फ़्रेम") } && nvKey.isNotBlank()) {
            runOnUiThread { stage("🎥 पूरे वीडियो का सार लिख रहा") }
            val r = try { AiClient.nvidiaChain(nvKey, listOf(ChatTurn("user", Camera.summaryPrompt(frames))), Camera.SUM_SYS, false) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            if (r.error == null) summary = r.text.trim()
        }
        val ok = frames.any { !it.startsWith("(यह फ़्रेम") }
        val body = (if (summary.isNotEmpty()) summary + "\n\n" else "") + "फ़्रेम-दर-फ़्रेम:\n" + frames.mapIndexed { i, f -> (i + 1).toString() + ". " + f }.joinToString("\n")
        val by = who; val why = err; val nm = name
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            if (!ok) { add(Msg("model", "⚠ वीडियो गैलरी में है, पर पढ़ा नहीं जा सका: $why", "info")); finishWork(false); return@runOnUiThread }
            usedSource = "कैमरा वीडियो: $by"
            try { notebook.add(Camera.noteTitle(true, whenText(), nm), body) } catch (e: Exception) { }
            add(Msg("model", "🎥 वीडियो से पढ़ा ($by, आवाज़ नहीं पढ़ी) • याद में सेव:\n" + body, "info"))
            finishWork(true)
        }
    }.start()
}

internal fun AppCore.runGenJob(prompt: String) {
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "चित्र बनाने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
    busy = true
    startWork("🎨 चित्र: " + prompt.take(60))
    stage("NVIDIA चित्र बना रहा")
    val myGen = gen
    Thread {
        var res: Pair<ByteArray?, String> = Pair(null, "")
        if (nvKey.isNotBlank()) res = try { AiClient.nvidiaImage(nvKey, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }   // 2.29.0: NVIDIA first, Gemini only as backup
        if (res.first == null && key.isNotBlank()) {
            runOnUiThread { stage("Gemini चित्र बना रहा" + (if (res.second.isNotEmpty()) " (NVIDIA: " + res.second.take(300) + ")" else "")) }
            res = try { AiClient.geminiImage(key, prompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
        }
        if (res.first == null) {
            runOnUiThread { stage("मुफ़्त चित्र-सेवा आज़मा रहा") }
            val enPrompt = if (nvKey.isNotBlank() && Regex("[\\u0900-\\u097F]").containsMatchIn(prompt)) AiClient.imagePromptEnglish(nvKey, prompt) else prompt
            runOnUiThread { stage("मुफ़्त चित्र-सेवा: " + enPrompt.take(70)) }
            val r2 = if (enPrompt.isBlank()) Pair<ByteArray?, String>(null, "अंग्रेज़ी में नहीं बदल पाया — अंग्रेज़ी में लिखकर देखें") else try { AiClient.freeImage(enPrompt) } catch (e: Throwable) { Pair(null, e.javaClass.simpleName) }
            res = if (r2.first != null) r2 else Pair(null, res.second + " | " + r2.second)
        }
        val (bytes, info) = res
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            if (bytes == null) { add(Msg("model", "⚠ चित्र नहीं बना: $info", "info")); finishWork(false); return@runOnUiThread }
            try {
                val f = java.io.File(filesDir, "gen_" + System.currentTimeMillis() + "." + info)
                f.writeBytes(bytes)
                add(Msg("model", f.absolutePath, "img", prompt))
                finishWork(true)
            } catch (e: Exception) { add(Msg("model", "⚠ चित्र सेव नहीं हुआ: " + e.javaClass.simpleName, "info")); finishWork(false) }
        }
    }.start()
}

internal fun AppCore.saveToGallery(path: String) {
    try {
        val f = java.io.File(path)
        val cv = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, f.name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, if (f.name.endsWith("jpg")) "image/jpeg" else "image/png")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AppForgeAI")
        }
        val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw RuntimeException("जगह नहीं मिली")
        contentResolver.openOutputStream(uri)!!.use { it.write(f.readBytes()) }
        toast("गैलरी में सेव हुआ (Pictures/AppForgeAI)")
    } catch (e: Exception) { toast("सेव नहीं हुआ: " + e.javaClass.simpleName) }
}

// ---------------- 2.41.0: 📎 files: PDF pages are read like pictures (page by page), text / code / CSV are read as text ----------------
internal fun AppCore.pickFile() {
    try {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "application/pdf", "text/*", "application/json", "application/xml", "application/octet-stream"))
        @Suppress("DEPRECATION")
        startActivityForResult(Intent.createChooser(i, "तस्वीर, PDF या फ़ाइल चुनें"), imgRequest)
    } catch (e: Exception) { toast("फ़ाइल चुनने की सुविधा नहीं मिली") }
}

internal fun AppCore.fileName(uri: Uri): String = try {
    contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "फ़ाइल"
} catch (e: Exception) { uri.lastPathSegment ?: "फ़ाइल" }

/** true = handled here (PDF or text); false = a picture, read the old way. */
internal fun AppCore.loadDoc(data: Intent?): Boolean {
    val uri = data?.data ?: return false
    val mime = try { contentResolver.getType(uri) } catch (e: Exception) { null }
    val name = fileName(uri)
    if (DocRead.isImage(mime, name)) return false
    Thread {
        try {
            if (DocRead.isPdf(mime, name)) {
                val pages = ArrayList<String>()
                contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
                    android.graphics.pdf.PdfRenderer(fd).use { r ->
                        pendingMeta = fileMeta(uri, mime, false).let { if (it.isBlank()) "" else it + " • पन्ने: " + r.pageCount }
                        for (i in 0 until minOf(PDF_PAGES, r.pageCount)) r.openPage(i).use { pg ->
                            val k = 1400f / maxOf(pg.width, pg.height)
                            val bmp = android.graphics.Bitmap.createBitmap((pg.width * k).toInt(), (pg.height * k).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            pg.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            pages.add(nvSmall(bmp, 1400f))
                        }
                        if (r.pageCount > PDF_PAGES) runOnUiThread { toast("PDF के पहले " + PDF_PAGES + " पन्ने पढ़ूँगा (कुल " + r.pageCount + ")") }
                    }
                }
                pendingPdf = pages
                runOnUiThread { chatInput?.hint = "📄 PDF जुड़ा (" + pages.size + " पन्ने) — सवाल लिखकर भेजो दबाएँ"; toast("PDF जुड़ गया") }
            } else {
                val bytes = contentResolver.openInputStream(uri)!!.use { s -> val b = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); var n: Int; var tot = 0; while (s.read(buf).also { n = it } > 0 && tot < DocRead.MAX_BYTES) { b.write(buf, 0, n); tot += n }; b.toByteArray() }
                var text = String(bytes, Charsets.UTF_8)
                if (text.count { it == '�' || it.code == 0 } > text.length / 20) throw RuntimeException("यह पाठ वाली फ़ाइल नहीं")
                if (bytes.size >= DocRead.MAX_BYTES) text += "\n…(फ़ाइल 300 KB से बड़ी: आगे का हिस्सा नहीं पढ़ा)"
                if (DocRead.isCsv(mime, name)) { val sm = DocRead.csvSummary(text); if (sm.isNotEmpty()) text = sm + "\n\n" + text }
                pendingMeta = fileMeta(uri, mime, false)
                pendingDoc = Pair(name, text)
                runOnUiThread { chatInput?.hint = "📎 " + name + " जुड़ी (" + text.length + " अक्षर) — सवाल लिखकर भेजो दबाएँ"; toast("फ़ाइल जुड़ गई") }
            }
        } catch (e: Throwable) { runOnUiThread { toast("फ़ाइल पढ़ नहीं सका: " + (e.message ?: e.javaClass.simpleName).take(60)) } }
    }.start()
    return true
}

internal const val PDF_PAGES = 20   // 2.45.0: was 8; each page is read in turn

internal fun AppCore.runPdfJob(text: String, pages: List<String>) {
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) { add(Msg("model", "PDF पढ़ने के लिए NVIDIA या Gemini चाबी चाहिए (AI सेटिंग में डालें)।", "info")); return }
    busy = true
    startWork("📄 PDF: " + text.take(60))
    val myGen = gen
    val prompt = "यह PDF का एक पन्ना है। इसमें जो भी लिखा है (शीर्षक, पैराग्राफ़, तालिका, आँकड़े) ज्यों का त्यों उतारो। तालिका को पंक्ति-दर-पंक्ति लिखो। अपनी राय मत जोड़ो।"
    Thread {
        val sb = StringBuilder()
        pages.forEachIndexed { i, pg ->
            runOnUiThread { if (myGen == gen) stage("PDF पन्ना " + (i + 1) + "/" + pages.size + " पढ़ रहा") }
            var t: String? = null
            if (nvKey.isNotBlank()) t = try { AiClient.nvidiaVision(nvKey, pg, prompt).first } catch (e: Throwable) { null }
            if (t == null && key.isNotBlank()) t = try { AiClient.geminiVision(key, pg, prompt).let { if (it.error == null) it.text else null } } catch (e: Throwable) { null }
            sb.append("--- पन्ना ").append(i + 1).append(" ---\n").append(t?.trim() ?: "(यह पन्ना नहीं पढ़ा जा सका)").append("\n\n")
        }
        val all = sb.toString().trim()
        val meta = pendingMeta; pendingMeta = ""
        keepLastDoc("PDF (" + pages.size + " पन्ने)", all, meta)   // 2.45.0: later questions can search it (tool "file")
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            finishWork(true)
            add(Msg("model", "📄 PDF से पढ़ा (" + pages.size + " पन्ने, " + all.length + " अक्षर):\n" + all.take(1500) + (if (all.length > 1500) "\n…" else ""), "info"))
            askAi(text.ifBlank { "इस PDF का सार बताइए: मुख्य बातें, आँकड़े, और मुझे क्या करना है" } + "\n\n[ऐप ने PDF से यह पाठ पढ़ा]\n" + (if (meta.isNotBlank()) meta + "\n\n" else "") + all)
        }
    }.start()
}

// ---------------- 2.41.0 + shell v2: "Share → 4G AI" from any app ----------------
internal fun AppCore.handleShare(i: Intent) {
    val text = i.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    val subject = i.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
    @Suppress("DEPRECATION")
    val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)
    renderChat()
    if (uri != null) {
        val data = Intent().setDataAndType(uri, i.type)
        if (!loadDoc(data)) loadPicked(data)
        if (text.isNotEmpty()) chatInput?.setText(text)
        toast("शेयर की गई फ़ाइल जुड़ रही है — सवाल लिखकर भेजो दबाएँ")
        return
    }
    if (text.isEmpty()) return
    val full = (if (subject.isNotEmpty() && !text.startsWith(subject)) subject + "\n\n" else "") + text
    if (full.length > 1500) {   // long forwarded text: attached like a file, so the box stays usable for the question
        pendingDoc = Pair("शेयर किया पाठ", full)
        chatInput?.hint = "📎 शेयर किया पाठ जुड़ा (" + full.length + " अक्षर) — सवाल लिखकर भेजो दबाएँ (ख़ाली छोड़ें तो सार बताऊँगा)"
        toast("शेयर किया पाठ जुड़ गया")
    } else {
        chatInput?.setText(full)
        chatInput?.setSelection(full.length)
        toast("शेयर किया पाठ लिख दिया — चाहें तो सवाल जोड़कर भेजो दबाएँ")
    }
}
