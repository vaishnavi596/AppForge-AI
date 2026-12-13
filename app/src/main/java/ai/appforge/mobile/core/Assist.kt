package ai.appforge.mobile.core

import android.net.Uri
import java.io.File
import java.time.LocalDateTime

// 2.45.0: the phone side of the tool box (Toolbox.kt), saved lists (Lists.kt), file details and the last attached file.

internal fun AppCore.savedLists(): List<Lists.Saved> = Lists.fromJson(prefs.getString("lists_v1", "[]"))

internal fun AppCore.rememberList(text: String) {
    if (text.length < 20) return
    val l = try { Lists.extract(text, System.currentTimeMillis()) } catch (e: Exception) { null } ?: return
    prefs.edit().putString("lists_v1", Lists.toJson(Lists.remember(savedLists(), l))).apply()
}

internal fun AppCore.phoneFacts(): Map<String, String> {
    val f = LinkedHashMap<String, String>()
    try {
        val bm = getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
        val pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct in 0..100) f["battery"] = "$pct%"
        f["charging"] = if (bm.isCharging) "हाँ" else "नहीं"
    } catch (e: Exception) { }
    try {
        val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        f["net"] = when {
            caps == null -> "नहीं जुड़ा"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "मोबाइल डेटा"
            else -> "जुड़ा"
        } + (if (caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) " (इंटरनेट चल रहा)" else if (caps != null) " (इंटरनेट पक्का नहीं)" else "")
    } catch (e: Exception) { }
    try { val st = android.os.StatFs(filesDir.path); f["free"] = String.format(java.util.Locale.US, "%.1f GB", st.availableBytes / 1_073_741_824.0) } catch (e: Exception) { }
    f["app"] = AppCore.VERSION
    f["android"] = android.os.Build.VERSION.RELEASE + " (" + android.os.Build.MODEL + ")"
    f["zone"] = java.util.TimeZone.getDefault().id
    return f
}

internal fun AppCore.lastDocFile() = File(filesDir, "last_doc.txt")

internal fun AppCore.keepLastDoc(name: String, text: String, meta: String) {
    try { lastDocFile().writeText(name + "\n" + meta.replace("\n", " ") + "\n" + text, Charsets.UTF_8) } catch (e: Exception) { }
}

internal fun AppCore.lastDoc(): Triple<String, String, String>? = try {
    val f = lastDocFile()
    if (!f.exists()) null else { val all = f.readText(Charsets.UTF_8); val l = all.split("\n", limit = 3); Triple(l[0], l.getOrElse(2) { "" }, l.getOrElse(1) { "" }) }
} catch (e: Exception) { null }

/** Runs one tool the AI asked for. Never starts or changes anything: a workflow is only proposed. */
internal fun AppCore.toolRun(name: String, arg: String): String = try {
    when (name) {
        "clock" -> Toolbox.clock(LocalDateTime.now())
        "phone" -> Toolbox.phoneText(phoneFacts())
        "list" -> Lists.resolveText(arg, savedLists()) ?: Lists.summary(savedLists())
        "memory" -> (notebook.relevant(arg.ifBlank { "याद" }, 4).joinToString("\n\n") { "सवाल: " + it.q.take(200) + "\nजवाब: " + it.a.take(700) }.ifBlank { "याद में इससे जुड़ा कुछ नहीं मिला।" } +
            savedLists().let { l -> if (l.isEmpty()) "" else "\n\nसहेजी सूचियाँ:\n" + (Lists.resolveText(arg, l) ?: Lists.summary(l)) })   // 2.46.0: lists are memory too
        "file" -> lastDoc()?.let { Toolbox.fileSearch(it.first, it.second, arg, it.third) } ?: "अभी कोई फ़ाइल जुड़ी नहीं है।"
        "workflow" -> Toolbox.workflowText(arg)
        else -> "ऐसा टूल नहीं: $name"
    }
} catch (e: Exception) { "टूल में गड़बड़ी: " + e.javaClass.simpleName }

/** Name, type, size, date of a picked file; for a photo also when it was taken, the camera, pixels and GPS (if the photo has it). */
internal fun AppCore.fileMeta(uri: Uri, mime: String?, image: Boolean): String {
    val m = HashMap<String, String>()
    try {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                fun col(n: String) = c.getColumnIndex(n).takeIf { it >= 0 }?.let { c.getString(it) }
                col(android.provider.OpenableColumns.DISPLAY_NAME)?.let { m["name"] = it }
                col(android.provider.OpenableColumns.SIZE)?.let { m["size"] = it }
                (col(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: col("date_modified"))?.toLongOrNull()?.let { t ->
                    val ms = if (t < 100_000_000_000L) t * 1000 else t
                    m["modified"] = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(ms))
                }
            }
        }
    } catch (e: Exception) { }
    if (!mime.isNullOrBlank()) m["mime"] = mime
    if (image) try {
        contentResolver.openInputStream(uri)?.use { s ->
            val ex = android.media.ExifInterface(s)
            ex.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL)?.let { m["taken"] = it }
            listOfNotNull(ex.getAttribute(android.media.ExifInterface.TAG_MAKE), ex.getAttribute(android.media.ExifInterface.TAG_MODEL)).joinToString(" ").takeIf { it.isNotBlank() }?.let { m["camera"] = it }
            val w = ex.getAttributeInt(android.media.ExifInterface.TAG_IMAGE_WIDTH, 0); val h = ex.getAttributeInt(android.media.ExifInterface.TAG_IMAGE_LENGTH, 0)
            if (w > 0 && h > 0) m["pixels"] = "$w × $h"
            val ll = FloatArray(2)
            if (ex.getLatLong(ll)) m["gps"] = String.format(java.util.Locale.US, "%.5f, %.5f", ll[0], ll[1])
        }
    } catch (e: Exception) { }
    return DocRead.metaText(m)
}
