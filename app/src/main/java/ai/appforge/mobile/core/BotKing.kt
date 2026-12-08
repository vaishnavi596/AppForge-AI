package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 1.4.0 — BOT KING watch: the server report (mobile + PIN session, read-only), GitHub CI runs, recent fixes (commits)
 * and the tail of the work log. Read-only: this never places an order and never runs a server action.
 */
object BotKing {
    const val DEFAULT_SERVER = "https://botkingrajesh.duckdns.org"
    const val REPO = "vaishnavi596/volume-king"
    const val BRANCH = "pilot/v1-pure-original-clone-phone-20261120"

    data class Fix(val sha: String, val title: String, val body: String, val date: String)
    data class Run(val name: String, val sha: String, val status: String, val conclusion: String, val at: String)

    private fun http(url: String, method: String = "GET", body: String? = null, headers: Map<String, String> = emptyMap(),
                     timeoutMs: Int = 30000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = timeoutMs
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "AppForgeAI/1.4")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } catch (e: Exception) {
            -1 to e.javaClass.simpleName
        } finally {
            c.disconnect()
        }
    }

    /** mobile + PIN (the same as the BOT KING app) -> a revocable session key; null + reason on failure. */
    /** Only digits, always written 0-9 (a Hindi/Arabic keyboard can type other digit shapes that the server does not match). */
    fun asciiDigits(text: String): String = buildString {
        for (ch in text) { if (Character.isDigit(ch)) append(Character.digit(ch, 10).toString()) }
    }

    fun login(server: String, mobile: String, pin: String): Pair<String?, String> {
        val m = asciiDigits(mobile)
        val p = asciiDigits(pin)
        val body = JSONObject().put("mobile", m).put("pin", p).put("name", "AppForge").toString()
        val (code, text) = http(server.trimEnd('/') + "/clone-v2/pin/login", "POST", body)
        if (code == 200) {
            val key = try { JSONObject(text).optString("key") } catch (e: Exception) { "" }
            return if (key.isNotEmpty()) key to "ok" else null to "जवाब में चाबी नहीं"
        }
        return null to when (code) {
            403 -> "मोबाइल या PIN ग़लत (भेजा: मोबाइल ${m.length} अंक, PIN ${p.length} अंक; ज़रूरी 10 और 6)"
            429 -> "बहुत बार ग़लत PIN: कुछ देर रुकें"
            -1 -> "सर्वर तक नहीं पहुँचे ($text)"
            else -> "सर्वर गड़बड़ी $code"
        }
    }

    /** The plain-text server report (kind = health / market / orders) or null + reason. */
    fun report(server: String, key: String, kind: String = "market"): Pair<String?, String> {
        val (code, text) = http(server.trimEnd('/') + "/clone-v2/server-report?kind=$kind", headers = mapOf("X-BotKing-Key" to key), timeoutMs = 45000)
        if (code == 200) {
            val t = try { JSONObject(text).optString("text") } catch (e: Exception) { "" }
            return if (t.isNotEmpty()) t to "ok" else null to "रिपोर्ट ख़ाली"
        }
        return null to when (code) {
            403 -> "सत्र ख़त्म: फिर से मोबाइल + PIN से जुड़ें"
            -1 -> "सर्वर तक नहीं पहुँचे ($text)"
            else -> "सर्वर गड़बड़ी $code"
        }
    }

    fun fixes(n: Int = 15): List<Fix> {
        val (code, text) = http("https://api.github.com/repos/$REPO/commits?sha=$BRANCH&per_page=$n")
        if (code != 200) return emptyList()
        val out = mutableListOf<Fix>()
        try {
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val msg = o.getJSONObject("commit").optString("message")
                val lines = msg.lines().filter { !it.startsWith("Co-Authored-By") && !it.startsWith("Claude-Session") }
                out.add(Fix(o.optString("sha").take(7), lines.firstOrNull() ?: "", lines.drop(1).joinToString("\n").trim(),
                    o.getJSONObject("commit").optJSONObject("committer")?.optString("date") ?: ""))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun runs(n: Int = 6): List<Run> {
        val (code, text) = http("https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=$n")
        if (code != 200) return emptyList()
        val out = mutableListOf<Run>()
        try {
            val arr = JSONObject(text).getJSONArray("workflow_runs")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Run(o.optString("name").replace("BOT KING CLONE ", ""), o.optString("head_sha").take(7),
                    o.optString("status"), o.optString("conclusion"), o.optString("created_at")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** The newest ~6 KB of the work log (what was fixed and why). */
    fun workLogTail(): String {
        val (code, text) = http("https://raw.githubusercontent.com/$REPO/$BRANCH/docs/BOT_KING_WORK_LOG.md",
            headers = mapOf("Range" to "bytes=-6000", "Accept" to "text/plain"))
        if (code !in 200..299) return ""
        val i = text.indexOf("\n## ")
        return if (i >= 0) text.substring(i + 1) else text
    }

    /** The lines of a server report that matter at a glance. */
    fun keyLines(report: String): List<String> {
        val keys = listOf("BOT KING सर्वर रिपोर्ट", "अपडेट:", "अपडेट क्यों रुका", "लाइव टिक फ़ीड", "सिम्युलेटर", "Dhan टोकन", "ऑटो-बोट:",
            "टोली-चक्र", "कैंडल-सर्वे", "रिपोर्ट 20", "पेपर इंजन", "जाँच:")
        val out = mutableListOf<String>()
        var pnl = 0
        for (raw in report.lines()) {
            val l = raw.trim()
            if (keys.any { l.startsWith(it) } || l.startsWith("सिम ")) {
                if (l.startsWith("रिपोर्ट 20")) { if (pnl++ >= 2) continue }
                out.add(l)
            }
        }
        return out
    }

    /** Context for the AI when the owner asks how to improve BOT KING. */
    fun aiContext(reportKeys: List<String>, findings: List<Playbook.Finding>, fixes: List<Fix>, workLog: String): String {
        val sb = StringBuilder("BOT KING V3 (paper-only options bot on an Oracle server, Dhan data) का ताज़ा हाल:\n")
        if (reportKeys.isNotEmpty()) sb.append("सर्वर रिपोर्ट:\n").append(reportKeys.joinToString("\n").take(2500)).append("\n")
        if (findings.isNotEmpty()) sb.append("हल-किताब की जाँच:\n").append(findings.joinToString("\n") { "${it.level} ${it.title}" }).append("\n")
        if (fixes.isNotEmpty()) sb.append("हाल के सुधार (GitHub):\n").append(fixes.take(15).joinToString("\n") { "• ${it.title}" }).append("\n")
        if (workLog.isNotBlank()) sb.append("काम का लॉग (नया हिस्सा):\n").append(workLog.takeLast(3500)).append("\n")
        sb.append("इस संदर्भ में मालिक के सवाल का जवाब सरल हिंदी में दें; सुधार सुझाएँ तो क्रम से, छोटे और साफ़।")
        return sb.toString()
    }
}
