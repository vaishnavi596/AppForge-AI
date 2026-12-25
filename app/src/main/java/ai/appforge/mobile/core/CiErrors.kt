package ai.appforge.mobile.core

import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.40.0: the REAL errors of a failed CI run (file, line, message) instead of just the failed step's name.
 * parse() is pure (unit-tested); fetch() reads the failed job's log from GitHub.
 */
object CiErrors {
    data class CiError(val file: String, val line: Int, val col: Int, val msg: String)

    private val tsPrefix = Regex("^\\d{4}-\\d{2}-\\d{2}T\\S+Z\\s")
    // Kotlin:  e: file:///home/runner/work/R/R/app/src/main/java/.../X.kt:12:5 Unresolved reference 'foo'.
    private val kotlinErr = Regex("^e: (?:file://)?(\\S+?\\.kts?):(\\d+):(\\d+) (.+)$")
    // JUnit (Gradle):  ai.appforge.mobile.core.FixBookTest > importIsAdded FAILED
    private val junitFail = Regex("^(\\S+Test) > (\\S+) FAILED$")
    // pytest:  FAILED tests/test_x.py::test_name - AssertionError: ...
    private val pytestFail = Regex("^FAILED (\\S+\\.py)::(\\S+)(?: - (.+))?$")
    // Python traceback:  File "backend/auto_bot.py", line 120, in run
    private val pyFile = Regex("^\\s*File \"(\\S+\\.py)\", line (\\d+)")
    private val pyErr = Regex("^(\\w+(?:Error|Exception)): (.+)$")

    /** Repo-relative path: everything from app/, backend/, src/ or tests/ on. */
    fun relPath(p: String): String {
        for (k in listOf("/app/src/", "/backend/", "/src/", "/tests/")) {
            val i = p.indexOf(k)
            if (i >= 0) return p.substring(i + 1)
        }
        return p.trimStart('/')
    }

    fun parse(log: String): List<CiError> {
        val out = LinkedHashSet<CiError>()
        var lastPy: Pair<String, Int>? = null
        for (raw in log.lines()) {
            val l = raw.replace(tsPrefix, "").trimEnd()
            kotlinErr.find(l.trim())?.let { m ->
                out.add(CiError(relPath(m.groupValues[1]), m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[4].trim()))
                return@let
            }
            junitFail.find(l.trim())?.let { m -> out.add(CiError("test:" + m.groupValues[1].substringAfterLast('.'), 0, 0, "टेस्ट फेल: " + m.groupValues[2])) }
            pytestFail.find(l.trim())?.let { m -> out.add(CiError(relPath(m.groupValues[1]), 0, 0, "टेस्ट फेल: " + m.groupValues[2] + (if (m.groupValues[3].isNotEmpty()) " - " + m.groupValues[3] else ""))) }
            pyFile.find(l)?.let { m -> lastPy = Pair(relPath(m.groupValues[1]), m.groupValues[2].toInt()) }
            pyErr.find(l.trim())?.let { m -> lastPy?.let { p -> out.add(CiError(p.first, p.second, 0, m.groupValues[1] + ": " + m.groupValues[2])) }; lastPy = null }
            Regex("^E\\s{2,}(\\w*(Error|Exception)\\b.*)").find(l.trim().let { if (it.startsWith("E ")) it else "" })?.let { m -> out.add(CiError(lastPy?.first ?: "test", lastPy?.second ?: 0, 0, m.groupValues[1].take(300))) }   // 2.72.5: pytest's "E   AssertionError: …" line carries the quoted wrong output
        }
        return out.toList().take(25)
    }

    /** Short text for the AI prompt / the owner. */
    fun brief(errs: List<CiError>, max: Int = 8): String =
        if (errs.isEmpty()) "" else errs.take(max).joinToString("\n") { e -> "• " + e.file + (if (e.line > 0) ":" + e.line else "") + " — " + e.msg.take(220) }

    private fun http(url: String, token: String, limit: Int = 6_000_000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 20000; c.readTimeout = 60000
            c.instanceFollowRedirects = true
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "AppForgeAI")
            var code = c.responseCode
            var conn = c
            if (code in 301..308) {   // the log lives on another host: follow without the token
                val loc = c.getHeaderField("Location") ?: return Pair(code, "")
                conn = URL(loc).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000; conn.readTimeout = 60000
                code = conn.responseCode
            }
            val ins = (if (code in 200..299) conn.inputStream else conn.errorStream) ?: return Pair(code, "")
            val bytes = ins.use { s -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16384)
                while (true) { val n = s.read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > limit) break }; o.toByteArray() }
            Pair(code, String(bytes, Charsets.UTF_8))
        } catch (e: Exception) { Pair(-1, e.javaClass.simpleName) } finally { c.disconnect() }
    }

    @Volatile var lastWhy = ""

    /** Errors of the newest failed run of a branch (only the failed jobs' logs are read). Empty when nothing could be read. */
    fun fetch(token: String, repo: String, branch: String): List<CiError> {
        lastWhy = ""
        val (c, tx) = http("https://api.github.com/repos/$repo/actions/runs?branch=" + branch.replace("/", "%2F") + "&per_page=10", token)
        if (c != 200) { lastWhy = "रन-सूची HTTP $c"; return emptyList() }
        val runs = org.json.JSONObject(tx).optJSONArray("workflow_runs") ?: return emptyList()
        if (runs.length() == 0) { lastWhy = "कोई रन नहीं"; return emptyList() }
        val head = runs.getJSONObject(0).optString("head_sha")
        val out = ArrayList<CiError>()
        for (k in 0 until runs.length()) {
            val r = runs.getJSONObject(k)
            if (r.optString("head_sha") != head || r.optString("conclusion") != "failure") continue
            val (c2, t2) = http("https://api.github.com/repos/$repo/actions/runs/${r.optLong("id")}/jobs", token)
            if (c2 != 200) { lastWhy = "जॉब HTTP $c2"; continue }
            val jobs = org.json.JSONObject(t2).optJSONArray("jobs") ?: continue
            for (i in 0 until jobs.length()) {
                val j = jobs.getJSONObject(i)
                if (j.optString("conclusion") != "failure") continue
                val (c3, log) = http("https://api.github.com/repos/$repo/actions/jobs/${j.optLong("id")}/logs", token)
                if (c3 != 200) { lastWhy = "लॉग HTTP $c3"; continue }
                out.addAll(parse(log))
            }
            if (out.isNotEmpty()) break
        }
        if (out.isEmpty() && lastWhy.isEmpty()) lastWhy = "लॉग में फ़ाइल-लाइन वाली ग़लती नहीं मिली"
        return out.distinct()
    }
}
