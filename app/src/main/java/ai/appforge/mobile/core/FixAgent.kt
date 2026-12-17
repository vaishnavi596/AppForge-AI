package ai.appforge.mobile.core

import org.json.JSONObject

/** 2.51.0: the strong way to change the app. The phone only SENDS the request: the repo's `ai-fix` workflow (tools/ai_fix/agent.py) runs a
 *  model on a GitHub runner with the whole code, the real build + tests and up to 4 test rounds, and pushes branch self/<tag> only when green.
 *  Here that green branch is merged into main (the normal CI + OTA then start). Result lines: "✅ …" done, "❌ …" failed, "↪ …" workflow not usable
 *  (caller falls back to the old phone-side SelfEdit). Only the 4G AI repo has the workflow; BOT KING / TV keep the older path. */
object FixAgent {
    const val REPO = "vaishnavi596/AppForge-AI"
    private const val WF = "ai-fix.yml"
    private const val MAX_WAIT_MS = 80L * 60_000L

    fun tagNow(): String = "fix-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())

    /** The one-line failure/ok message the agent wrote as an annotation (title AIFIX_FAIL / AIFIX_OK). */
    internal fun annotation(gh: String, runId: Long): String {
        return try {
            val (c, t) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/actions/runs/$runId/jobs", gh)
            if (c != 200) return ""
            val jobs = JSONObject(t).optJSONArray("jobs") ?: return ""
            for (i in 0 until jobs.length()) {
                val id = jobs.getJSONObject(i).optLong("id")
                val (ac, at) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/check-runs/$id/annotations", gh)
                if (ac != 200) continue
                val arr = org.json.JSONArray(at)
                for (k in 0 until arr.length()) {
                    val a = arr.getJSONObject(k)
                    if (a.optString("title").startsWith("AIFIX_")) return a.optString("message")
                }
            }
            ""
        } catch (e: Exception) { "" }
    }

    fun run(gh: String, request: String, say: (String) -> Unit): String {
        val tag = tagNow()
        val t0 = System.currentTimeMillis()
        val body = JSONObject().put("ref", "main").put("inputs", JSONObject().put("request", request.take(12000)).put("tag", tag)).toString()
        val (dc, dt) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/actions/workflows/$WF/dispatches", gh, body)
        when {
            dc == 204 -> {}
            dc == 404 -> return "↪ GitHub पर ai-fix वर्कफ़्लो नहीं मिला"
            Actions.permError(dc, dt) -> return "↪ GitHub चाबी को Actions चलाने की अनुमति नहीं है"
            else -> return "↪ वर्कफ़्लो शुरू नहीं हुआ (HTTP $dc ${dt.take(100)})"
        }
        say("▶ GitHub पर AI-सुधार चालू (पूरा कोड + असली बिल्ड/टेस्ट)। 10-40 मिनट लग सकते हैं, फ़ोन बंद रखकर भी चलेगा।")
        var runId = 0L
        var lastNote = t0
        while (System.currentTimeMillis() - t0 < MAX_WAIT_MS) {
            if (SelfEdit.cancel) return "⏹ ऐप ने देखना रोक दिया — GitHub पर रन चलता रह सकता है (Actions में देखें); अपने आप कुछ नहीं जुड़ेगा"
            try { Thread.sleep(25_000) } catch (e: InterruptedException) { }
            val (c, t) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=5", gh)
            if (c != 200) continue
            val runs = JSONObject(t).optJSONArray("runs") ?: continue
            for (i in 0 until runs.length()) {
                val r = runs.getJSONObject(i)
                val created = try { java.time.Instant.parse(r.optString("created_at")).toEpochMilli() } catch (e: Exception) { 0L }
                if (created >= t0 - 90_000L && (runId == 0L || r.optLong("id") == runId)) {
                    runId = r.optLong("id")
                    if (r.optString("status") == "completed") return finish(gh, runId, r.optString("conclusion"), tag, say)
                    break
                }
            }
            if (System.currentTimeMillis() - lastNote > 8 * 60_000L) { lastNote = System.currentTimeMillis(); say("⏳ GitHub पर काम चल रहा है…") }
        }
        return "⏳ GitHub पर अभी भी चल रहा है (80 मिनट)। Actions में 'AI सुधार' देखें; पूरा होने पर 'लगाओ' नहीं — नया 'सुधार कर दो' कहें"
    }

    private fun finish(gh: String, runId: Long, conclusion: String, tag: String, say: (String) -> Unit): String {
        val note = annotation(gh, runId)
        if (conclusion != "success") {
            if (note.contains("Secrets") || note.contains("API_KEY")) return "↪ GitHub में AI की चाबी (Secret) नहीं है: " + note.take(200)
            return "❌ GitHub पर सुधार नहीं बन पाया: " + (note.ifBlank { "रन $conclusion" }).take(300) + "\nmain सुरक्षित है, कुछ नहीं बदला।"
        }
        val branch = "self/$tag"
        if (note.contains("| MERGED")) {   // 2.51.2: the runner already put it on main and started the build; the phone is not needed
            val sm = note.substringAfter("| ", note).substringBefore(" | ").take(160)
            return "✅ 4G AI: सुधार (बिल्ड+टेस्ट हरे) main में पहुँच गया: " + sm + "\nबिल्ड/OTA चल रहा है; ~6 मिनट बाद ऐप दोबारा खोलें।"
        }
        val (rc, rt) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/git/ref/heads/main", gh)
        val prev = if (rc == 200) try { JSONObject(rt).getJSONObject("object").getString("sha") } catch (e: Exception) { "" } else ""
        val summary = note.substringAfter("| ", note).substringBefore(" | ").take(160)
        val (c, t) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/merges", gh,
            JSONObject().put("base", "main").put("head", branch).put("commit_message", "ai-fix: " + summary.take(80)).toString())
        if (c != 201 && c != 204) return "⚠ सुधार बन गया पर main में मिलाना नहीं हुआ (HTTP $c ${t.take(80)}) — शाखा $branch बची है"
        SelfEdit.call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/$branch", gh)
        try {
            val sha = JSONObject(t).optString("sha")
            if (prev.isNotEmpty() && sha.isNotEmpty()) Guard.record(SelfEdit.storeOrNull(), REPO, prev, sha, summary)
        } catch (e: Throwable) { }
        return "✅ 4G AI: सुधार (बिल्ड+टेस्ट हरे) main में गया: " + summary + "\nCI/OTA अपने आप चलेंगे; ~5 मिनट बाद ऐप दोबारा खोलें।"
    }
}
