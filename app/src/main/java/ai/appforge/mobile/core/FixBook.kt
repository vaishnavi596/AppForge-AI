package ai.appforge.mobile.core

/**
 * 2.40.0: the book of sure fixes. A known kind of CI error is fixed by a fixed rule, without asking the AI:
 *  1. a missing import of a well-known class (JSONObject, File, URL, Uri, Intent, ...),
 *  2. a one-letter typo of a name that exists in the same file (only when exactly one such name exists).
 * Every fix the AI makes that turns a red CI green is learned as a hint (error kind -> what fixed it) and given to the AI next time.
 * The rules are pure (unit-tested); the learned hints are kept as plain lines in the app's settings.
 */
object FixBook {
    data class Edit(val file: String, val old: String, val new: String, val why: String)

    val KNOWN_IMPORTS: Map<String, String> = mapOf(
        "JSONObject" to "org.json.JSONObject", "JSONArray" to "org.json.JSONArray", "JSONException" to "org.json.JSONException",
        "File" to "java.io.File", "IOException" to "java.io.IOException", "ByteArrayOutputStream" to "java.io.ByteArrayOutputStream",
        "URL" to "java.net.URL", "HttpURLConnection" to "java.net.HttpURLConnection", "URLEncoder" to "java.net.URLEncoder",
        "MessageDigest" to "java.security.MessageDigest", "SimpleDateFormat" to "java.text.SimpleDateFormat", "Locale" to "java.util.Locale",
        "Date" to "java.util.Date", "Base64" to "android.util.Base64", "Log" to "android.util.Log", "Intent" to "android.content.Intent",
        "Context" to "android.content.Context", "ContentValues" to "android.content.ContentValues", "Uri" to "android.net.Uri",
        "Bitmap" to "android.graphics.Bitmap", "BitmapFactory" to "android.graphics.BitmapFactory", "MediaStore" to "android.provider.MediaStore",
        "MediaMetadataRetriever" to "android.media.MediaMetadataRetriever", "Activity" to "android.app.Activity", "Toast" to "android.widget.Toast",
        "TextView" to "android.widget.TextView", "LinearLayout" to "android.widget.LinearLayout", "Button" to "android.widget.Button",
        "EditText" to "android.widget.EditText", "View" to "android.view.View", "Build" to "android.os.Build"
    )

    private val unresolved = Regex("Unresolved reference[: ]+'?([A-Za-z_][A-Za-z0-9_]*)'?")

    /** The name a compiler message says it could not find, or null. */
    fun missingName(msg: String): String? = unresolved.find(msg)?.groupValues?.get(1)

    /** "Unresolved reference 'fooBar'." and "Unresolved reference: bazQux" are the same KIND of error: names become *. */
    fun signature(msg: String): String =
        msg.replace(Regex("'[^']*'"), "*").replace(Regex("\"[^\"]*\""), "*").replace(Regex(":\\s*[A-Za-z_][A-Za-z0-9_.]*"), ": *").replace(Regex("\\d+"), "#").trim().trimEnd('.').take(120)

    /** One sure fix for this error in this file's text, or null (then the AI tries, with the real error lines). */
    fun tryFix(err: CiErrors.CiError, src: String): Edit? {
        if (!err.file.endsWith(".kt")) return null
        val name = missingName(err.msg) ?: return null
        importFix(err.file, name, src)?.let { return it }
        return typoFix(err, name, src)
    }

    fun importFix(file: String, name: String, src: String): Edit? {
        val fq = KNOWN_IMPORTS[name] ?: return null
        if (Regex("(?m)^import\\s+" + Regex.escape(fq) + "\\s*$").containsMatchIn(src)) return null      // already imported: not this
        if (Regex("(?m)^import\\s+\\S+\\." + Regex.escape(name) + "\\s*$").containsMatchIn(src)) return null   // another class of that name imported
        val lines = src.lines()
        val anchor = lines.lastOrNull { it.startsWith("import ") } ?: lines.firstOrNull { it.startsWith("package ") } ?: return null
        if (src.split(anchor + "\n").size - 1 != 1) return null
        return Edit(file, anchor + "\n", anchor + "\nimport " + fq + "\n", "import जोड़ा: $fq")
    }

    private fun distance1(a: String, b: String): Boolean {
        if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
        if (a.length == b.length) {
            val d = a.indices.filter { a[it] != b[it] }
            return d.size == 1 || (d.size == 2 && d[1] == d[0] + 1 && a[d[0]] == b[d[1]] && a[d[1]] == b[d[0]])   // one changed letter or two swapped
        }
        val (s, l) = if (a.length < b.length) Pair(a, b) else Pair(b, a)
        var i = 0
        while (i < s.length && s[i] == l[i]) i++
        return s.substring(i) == l.substring(i + 1)
    }

    fun typoFix(err: CiErrors.CiError, name: String, src: String): Edit? {
        if (name.length < 4 || err.line <= 0) return null
        val lines = src.lines()
        if (err.line > lines.size) return null
        val words = Regex("\\b[A-Za-z_][A-Za-z0-9_]{3,}\\b").findAll(src).map { it.value }.groupingBy { it }.eachCount()
        val cands = words.filter { (w, _) -> w != name && distance1(w, name) }.keys
        if (cands.size != 1) return null
        val good = cands.first()
        val line = lines[err.line - 1]
        val wordRe = Regex("\\b" + Regex.escape(name) + "\\b")
        if (!wordRe.containsMatchIn(line)) return null
        if (src.split(line).size - 1 != 1) return null   // the line must be unique to be replaced safely
        return Edit(err.file, line, line.replace(wordRe, good), "नाम की वर्तनी ठीक की: $name → $good")
    }

    // ---- learned hints (error kind -> what fixed it), kept as lines "signature<TAB>fix" ----
    private const val KEY = "fixbook_learned"
    private const val MAX = 80

    fun parseLearned(raw: String): List<Pair<String, String>> =
        raw.lines().mapNotNull { l -> val i = l.indexOf('\t'); if (i <= 0) null else Pair(l.substring(0, i), l.substring(i + 1)) }

    fun learnedText(old: String, sig: String, fix: String): String {
        val items = parseLearned(old).filter { it.first != sig } + Pair(sig, fix.replace('\n', ' ').replace('\t', ' ').take(240))
        return items.takeLast(MAX).joinToString("\n") { it.first + "\t" + it.second }
    }

    fun learn(p: android.content.SharedPreferences?, errs: List<CiErrors.CiError>, fix: String) {
        p ?: return
        var raw = p.getString(KEY, "") ?: ""
        errs.take(3).forEach { raw = learnedText(raw, signature(it.msg), fix) }
        p.edit().putString(KEY, raw).apply()
    }

    fun hints(p: android.content.SharedPreferences?, errs: List<CiErrors.CiError>): String {
        p ?: return ""
        val book = parseLearned(p.getString(KEY, "") ?: "").toMap()
        val found = errs.mapNotNull { e -> book[signature(e.msg)]?.let { "• पहले यही ग़लती (" + signature(e.msg).take(60) + ") ऐसे ठीक हुई थी: " + it } }.distinct()
        return found.take(4).joinToString("\n")
    }

    fun count(p: android.content.SharedPreferences?): Int = p?.let { parseLearned(it.getString(KEY, "") ?: "").size } ?: 0
}
