package ai.appforge.mobile.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 2.41.0: the app can START a GitHub workflow (workflow_dispatch) and RE-RUN the failed jobs of a run, besides reading CI.
 *  Needs the token's "Actions: Read and write" permission; without it GitHub answers 403/404 and the app says exactly what to set. */
object Actions {
    data class Wf(val id: Long, val name: String, val file: String, val dispatch: Boolean)
    data class Run(val id: Long, val name: String, val branch: String, val status: String, val conclusion: String)

    val REPOS = linkedMapOf("4G AI" to "vaishnavi596/AppForge-AI", "BOT KING" to "vaishnavi596/volume-king", "TV" to RepoReader.TV)

    const val PERM = "GitHub चाबी को Actions चलाने की अनुमति नहीं है। github.com पर: Settings → Developer settings → Personal access tokens → Fine-grained tokens → अपनी चाबी → Repository permissions → Actions → \"Read and write\" चुनकर सेव करें (रेपो की सूची में यह रेपो भी चुना हो)। चाबी वही रहती है, ऐप में दोबारा डालनी नहीं पड़ेगी।"

    private fun http(url: String, method: String, body: String?, token: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "AppForgeAI")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            Pair(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) { Pair(-1, e.javaClass.simpleName) } finally { c.disconnect() }
    }

    /** Which repo a command means: BOT KING / TV words, else the app's own repo. */
    fun repoOf(text: String): Pair<String, String> = when {
        Regex("बॉट|बोट|\\bbot\\b|किंग|king|volume", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "BOT KING" to REPOS["BOT KING"]!!
        Regex("टीवी|\\btv\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "TV" to REPOS["TV"]!!
        else -> "4G AI" to REPOS["4G AI"]!!
    }

    fun permError(code: Int, raw: String): Boolean = code == 403 || (code == 404 && raw.contains("Not Found")) || raw.contains("Resource not accessible")

    fun workflows(repo: String, token: String): List<Wf> {
        val (c, t) = http("https://api.github.com/repos/$repo/actions/workflows?per_page=50", "GET", null, token)
        if (c != 200) return emptyList()
        val a = JSONObject(t).optJSONArray("workflows") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("state") == "active" }.map { w ->
            val path = w.optString("path")
            val file = path.substringAfterLast('/')
            val src = http("https://api.github.com/repos/$repo/contents/$path", "GET", null, token)
            val disp = src.first == 200 && decodeB64(JSONObject(src.second).optString("content")).contains("workflow_dispatch")
            Wf(w.optLong("id"), w.optString("name"), file, disp)
        }
    }

    private fun decodeB64(s: String): String = try { String(java.util.Base64.getMimeDecoder().decode(s)) } catch (e: Exception) { "" }

    /** Best match of the owner's words to a workflow name/file; null when nothing fits. */
    fun pick(list: List<Wf>, words: String): Wf? {
        val w = words.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }
        if (list.size == 1) return list[0]
        return list.map { f -> f to w.count { k -> f.name.lowercase().contains(k) || f.file.lowercase().contains(k) } }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    fun defaultBranch(repo: String, token: String): String {
        val (c, t) = http("https://api.github.com/repos/$repo", "GET", null, token)
        return if (c == 200) JSONObject(t).optString("default_branch", "main") else "main"
    }

    /** Starts a workflow. Returns the text for the chat. */
    fun dispatch(repo: String, wf: Wf, branch: String, token: String): String {
        if (!wf.dispatch) return "⚠ '" + wf.name + "' को हाथ से चलाने का रास्ता (workflow_dispatch) उसकी फ़ाइल " + wf.file + " में नहीं है, इसलिए GitHub इसे बटन से नहीं चलाने देगा।"
        val (c, t) = http("https://api.github.com/repos/$repo/actions/workflows/${wf.id}/dispatches", "POST", JSONObject().put("ref", branch).toString(), token)
        return when {
            c == 204 -> "▶ चालू किया: " + wf.name + " (" + repo.substringAfter('/') + " @" + branch + ")। 1-2 मिनट में 'CI देखो' लिखकर नतीजा देखें।"
            permError(c, t) -> "⛔ " + PERM
            else -> "⚠ GitHub ने नहीं चलाया (HTTP $c): " + t.take(160)
        }
    }

    fun lastFailed(repo: String, token: String): Run? {
        val (c, t) = http("https://api.github.com/repos/$repo/actions/runs?per_page=10&status=completed", "GET", null, token)
        if (c != 200) return null
        val a = JSONObject(t).optJSONArray("workflow_runs") ?: return null
        for (i in 0 until a.length()) {
            val r = a.getJSONObject(i)
            if (r.optString("conclusion") in listOf("failure", "timed_out")) return Run(r.optLong("id"), r.optString("name"), r.optString("head_branch"), r.optString("status"), r.optString("conclusion"))
            if (r.optString("conclusion") == "success") return null   // the newest result is green: nothing to re-run
        }
        return null
    }

    fun rerunFailed(repo: String, run: Run, token: String): String {
        val (c, t) = http("https://api.github.com/repos/$repo/actions/runs/${run.id}/rerun-failed-jobs", "POST", "{}", token)
        return when {
            c == 201 -> "🔁 दोबारा चलाया: " + run.name + " (" + run.branch + ") के फेल हिस्से। 'CI देखो' से नतीजा देखें।"
            permError(c, t) -> "⛔ " + PERM
            else -> "⚠ GitHub ने दोबारा नहीं चलाया (HTTP $c): " + t.take(160)
        }
    }

    /** Owner command text -> what kind: "list", "run", "rerun" or null. */
    fun command(t: String): String? {
        val s = t.trim().trimEnd('।', '.', '?', '!')
        return when {
            Regex("^(वर्कफ़्लो|वर्कफ्लो|workflow)\\s*(सूची|लिस्ट|list|दिखाओ)", RegexOption.IGNORE_CASE).containsMatchIn(s) -> "list"
            Regex("(ci|सीआई|बिल्ड|build|वर्कफ़्लो|वर्कफ्लो|workflow).{0,30}(दोबारा|फिर से|रीरन|rerun|re-run)\\s*(चलाओ|चला दो|करो)", RegexOption.IGNORE_CASE).containsMatchIn(s) -> "rerun"
            Regex("^(वर्कफ़्लो|वर्कफ्लो|workflow)\\s*(चलाओ|चला दो|run)", RegexOption.IGNORE_CASE).containsMatchIn(s) || Regex("(वर्कफ़्लो|वर्कफ्लो|workflow)\\s*(चलाओ|चला दो)$", RegexOption.IGNORE_CASE).containsMatchIn(s) -> "run"
            else -> null
        }
    }
}
