package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 1.5 — the work journal. READ: the newest part of the BOT KING work log (GitHub) and a rule-based summary of it.
 * WRITE: the owner's own notes are appended to JOURNAL.md on the separate branch "journal" of this app's repo
 * (that branch never starts a build or touches the server). The GitHub token lives only in the phone's Keystore.
 */
object Journal {
    const val LOG_REPO = "vaishnavi596/volume-king"
    const val LOG_BRANCH = "pilot/v1-pure-original-clone-phone-20261120"
    const val MY_REPO = "vaishnavi596/AppForge-AI"
    const val MY_BRANCH = "journal"
    const val MY_FILE = "JOURNAL.md"

    data class Item(val title: String, val gist: String)

    private fun http(url: String, method: String = "GET", body: String? = null, token: String? = null,
                     headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 40000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "AppForgeAI/1.5")
            if (!token.isNullOrBlank()) c.setRequestProperty("Authorization", "Bearer " + token.trim())
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            code to ((if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            -1 to e.javaClass.simpleName
        } finally {
            c.disconnect()
        }
    }

    /** Why the last [recentLog] failed (HTTP codes), shown to the owner. */
    @Volatile var lastWhy: String = ""

    /** The newest ~90 KB of the BOT KING work log (the file is large; only its end is fetched). Raw file first, GitHub API as the second way. */
    fun recentLog(): String {
        val (code, text) = http("https://raw.githubusercontent.com/$LOG_REPO/$LOG_BRANCH/docs/BOT_KING_WORK_LOG.md",
            headers = mapOf("Range" to "bytes=-90000", "Accept" to "text/plain"))
        var body = if (code in 200..299) text else ""
        var why = "raw " + code
        if (body.isBlank()) {
            val (c2, t2) = http("https://api.github.com/repos/$LOG_REPO/contents/docs/BOT_KING_WORK_LOG.md?ref=$LOG_BRANCH",
                headers = mapOf("Accept" to "application/vnd.github.raw"))
            why += " • api " + c2
            if (c2 in 200..299) body = t2.takeLast(90000)
        }
        lastWhy = if (body.isBlank()) why else ""
        if (body.isBlank()) return ""
        val i = body.indexOf("\n## ")
        return if (i >= 0) body.substring(i + 1) else body
    }

    /** Rule-based summary: the newest [n] entries, each as heading + first useful line. */
    fun summarize(log: String, n: Int = 12): List<Item> {
        val parts = log.split(Regex("(?m)^## ")).filter { it.isNotBlank() }
        return parts.takeLast(n).reversed().map { p ->
            val lines = p.lines()
            val title = lines.first().trim().take(110)
            val gist = lines.drop(1).map { it.trim().trimStart('-', '*', ' ') }.firstOrNull { it.length > 20 }?.take(170) ?: ""
            Item(title, gist)
        }
    }

    fun summaryText(items: List<Item>): String =
        items.joinToString("\n") { "• " + it.title + (if (it.gist.isNotEmpty()) "\n   → " + it.gist else "") }

    private fun api(path: String) = "https://api.github.com/repos/$MY_REPO/$path"

    /** The owner's own journal (JOURNAL.md on branch journal): text or null + reason. */
    fun readMine(token: String): Pair<String?, String> {
        val (code, text) = http(api("contents/$MY_FILE?ref=$MY_BRANCH"), token = token)
        return when (code) {
            200 -> try {
                String(Base64.decode(JSONObject(text).optString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8) to "ok"
            } catch (e: Exception) { null to "जर्नल पढ़ी नहीं गई" }
            404 -> "" to "ok"
            401, 403 -> null to "GitHub चाबी नहीं चली (हक़ जाँचें)"
            -1 -> null to "नेटवर्क की गड़बड़ी"
            else -> null to "GitHub गड़बड़ी $code"
        }
    }

    private fun ensureBranch(token: String): String? {
        val (c1, _) = http(api("git/ref/heads/$MY_BRANCH"), token = token)
        if (c1 == 200) return null
        val (c2, t2) = http(api("git/ref/heads/main"), token = token)
        if (c2 != 200) return "main शाखा नहीं मिली ($c2)"
        val sha = try { JSONObject(t2).getJSONObject("object").getString("sha") } catch (e: Exception) { return "शाखा का sha नहीं मिला" }
        val (c3, _) = http(api("git/refs"), "POST", JSONObject().put("ref", "refs/heads/$MY_BRANCH").put("sha", sha).toString(), token)
        return if (c3 in 200..299) null else "जर्नल शाखा नहीं बनी ($c3)"
    }

    /** Append a dated note; null = done, otherwise the reason it failed. */
    fun append(token: String, whenText: String, note: String): String? {
        ensureBranch(token)?.let { return it }
        val (code, text) = http(api("contents/$MY_FILE?ref=$MY_BRANCH"), token = token)
        var old = ""
        var sha: String? = null
        if (code == 200) {
            try {
                val o = JSONObject(text)
                sha = o.optString("sha")
                old = String(Base64.decode(o.optString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)
            } catch (e: Exception) { return "जर्नल पढ़ी नहीं गई" }
        } else if (code != 404) return "GitHub गड़बड़ी $code"
        val fresh = (if (old.isEmpty()) "# 4G AI जर्नल\n" else old.trimEnd() + "\n") + "\n## " + whenText + "\n" + note.trim() + "\n"
        val body = JSONObject().put("message", "journal: " + whenText).put("branch", MY_BRANCH)
            .put("content", Base64.encodeToString(fresh.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        if (sha != null) body.put("sha", sha)
        val (c, _) = http(api("contents/$MY_FILE"), "PUT", body.toString(), token)
        return when (c) {
            200, 201 -> null
            401, 403 -> "लिखने का हक़ नहीं: चाबी में Contents → Read and write चाहिए"
            409, 422 -> "टकराव: एक बार फिर कोशिश करें"
            -1 -> "नेटवर्क की गड़बड़ी"
            else -> "GitHub गड़बड़ी $c"
        }
    }
}
