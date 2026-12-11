package ai.appforge.mobile.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 2.6: shows the GitHub Actions state of both repos (public, so no token is needed; a token is used when present). */
object CiStatus {
    private val REPOS = listOf("vaishnavi596/AppForge-AI" to "4G AI", "vaishnavi596/volume-king" to "BOT KING")

    private fun get(url: String, token: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "AppForgeAI")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            val code = c.responseCode
            Pair(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            Pair(-1, e.javaClass.simpleName)
        } finally {
            c.disconnect()
        }
    }

    private fun ago(iso: String): String {
        return try {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            f.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val m = (System.currentTimeMillis() - f.parse(iso)!!.time) / 60000
            if (m < 60) "$m मिनट पहले" else if (m < 1440) "${m / 60} घंटे पहले" else "${m / 1440} दिन पहले"
        } catch (e: Exception) { "" }
    }


    /** 2.44.0: one short line for the home screen: is CI green (latest run of each workflow, both repos) and did the test bench pass. Blocking. */
    @Volatile var dashAt = 0L
    @Volatile var dashText = ""
    fun summary(token: String): String {
        if (dashText.isNotEmpty() && System.currentTimeMillis() - dashAt < 120_000L) return dashText
        var bad = 0; var running = 0; var bench = ""; var ok = true
        for ((repo, _) in REPOS) {
            val (c, t) = get("https://api.github.com/repos/$repo/actions/runs?per_page=12", token)
            if (c != 200) { ok = false; continue }
            val runs = JSONObject(t).optJSONArray("workflow_runs") ?: continue
            val seen = HashSet<String>()
            for (i in 0 until runs.length()) {
                val r = runs.getJSONObject(i)
                val name = r.optString("name")
                if (!seen.add(name)) continue
                val st = r.optString("status"); val cc = r.optString("conclusion")
                if (st != "completed") running++ else if (cc != "success" && cc != "cancelled" && cc != "skipped") bad++
                if (name.contains("जाँच-बेंच") && bench.isEmpty()) bench = if (st != "completed") "बेंच चल रही" else if (cc == "success") "बेंच हरी" else "बेंच लाल"
            }
        }
        if (!ok && bad == 0 && running == 0) return "CI: पता नहीं (नेट)"
        val ci = if (bad > 0) "CI: $bad लाल" else if (running > 0) "CI: $running चल रहे" else "CI: हरा"
        dashText = ci + (if (bench.isNotEmpty()) "  |  $bench" else ""); dashAt = System.currentTimeMillis()
        return dashText
    }

    /** Blocking; run in a thread. */
    @Volatile private var lastAt = 0L
    @Volatile private var lastText = ""

    /** 2.12.0: asked again within 45 s -> same answer, no new GitHub calls. */
    fun report(token: String): String {
        if (lastText.isNotEmpty() && System.currentTimeMillis() - lastAt < 45_000L) return lastText
        val r = reportRaw(token)
        if (!r.startsWith("⚠")) { lastText = r; lastAt = System.currentTimeMillis() }
        return r
    }

    private fun reportRaw(token: String): String {
        val sb = StringBuilder()
        for ((repo, name) in REPOS) {
            val (c, t) = get("https://api.github.com/repos/$repo/actions/runs?per_page=4", token)
            sb.append("◆ ").append(name).append("\n")
            if (c != 200) { sb.append("  ⚠ नहीं मिला (HTTP $c)\n"); continue }
            val runs = JSONObject(t).optJSONArray("workflow_runs")
            if (runs == null || runs.length() == 0) { sb.append("  कोई दौड़ नहीं\n"); continue }
            for (i in 0 until runs.length()) {
                val r = runs.getJSONObject(i)
                val st = r.optString("status"); val cc = r.optString("conclusion")
                val icon = if (st != "completed") "⏳" else if (cc == "success") "✅" else if (cc == "cancelled" || cc == "skipped") "⏹" else "❌"
                sb.append("  ").append(icon).append(" ").append(r.optString("name").take(28)).append(" • ").append(r.optString("head_branch").take(26))
                    .append(" • ").append(ago(r.optString("created_at"))).append("\n")
                if (i == 0 && icon == "❌") {
                    val (c2, t2) = get("https://api.github.com/repos/$repo/actions/runs/${r.optLong("id")}/jobs", token)
                    if (c2 == 200) {
                        val jobs = JSONObject(t2).optJSONArray("jobs")
                        val bad = ArrayList<String>()
                        if (jobs != null) for (a in 0 until jobs.length()) {
                            val steps = jobs.getJSONObject(a).optJSONArray("steps") ?: continue
                            for (b in 0 until steps.length()) steps.getJSONObject(b).takeIf { it.optString("conclusion") == "failure" }?.let { bad.add(it.optString("name")) }
                        }
                        if (bad.isNotEmpty()) sb.append("     फेल स्टेप: ").append(bad.joinToString(", ")).append("\n")
                    }
                }
            }
        }
        val own = SelfEdit.pending
        if (own != null) sb.append("\n🛠 ऐप का अपना बदलाव बाक़ी: ").append(own.branch).append(" — ").append(own.summary.take(80)).append("\n")
        return sb.toString().trim()
    }
}
