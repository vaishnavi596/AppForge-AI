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

    /** 2.60.0: the run of this job in GitHub's run list (created after the request was sent), or null. */
    internal fun matchRun(json: String, t0: Long, runId: Long): JSONObject? {
        val o = try { JSONObject(json) } catch (e: Exception) { return null }
        val runs = o.optJSONArray("workflow_runs") ?: o.optJSONArray("runs") ?: return null
        var best: JSONObject? = null
        for (i in 0 until runs.length()) {
            val r = runs.getJSONObject(i)
            if (runId != 0L) { if (r.optLong("id") == runId) return r else continue }
            val created = try { java.time.Instant.parse(r.optString("created_at")).toEpochMilli() } catch (e: Exception) { 0L }
            if (created >= t0 - 90_000L && (best == null || created < java.time.Instant.parse(best.optString("created_at")).toEpochMilli())) best = r
        }
        return best
    }

    // 2.60.0: a fix GitHub built but was not sure of waits here for the owner's "लगाओ"
    private const val HELD = "fixheld_v1"
    fun held(): JSONObject? = try { prefs()?.getString(HELD, "")?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } } catch (e: Exception) { null }
    fun dropHeld() { prefs()?.edit()?.remove(HELD)?.apply() }

    /** "… | HELD: why" in the agent's note -> branch, summary, why. */
    internal fun heldParts(note: String): Triple<String, String, String>? {
        if (!note.contains("| HELD:")) return null
        val parts = note.split(" | ")
        return Triple(parts.firstOrNull()?.trim() ?: "", parts.getOrNull(1)?.trim() ?: "", note.substringAfter("| HELD:").trim())
    }

    fun applyHeld(gh: String): String {
        val h = held() ?: return "कोई रुका हुआ सुधार नहीं है"
        val branch = h.optString("branch"); val summary = h.optString("summary")
        val (rc, rt) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/git/ref/heads/main", gh)
        val prev = if (rc == 200) try { JSONObject(rt).getJSONObject("object").getString("sha") } catch (e: Exception) { "" } else ""
        val (c, t) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/merges", gh,
            JSONObject().put("base", "main").put("head", branch).put("commit_message", "ai-fix: " + summary.take(80)).toString())
        if (c == 404) { dropHeld(); return Plain.more("⚠ रुका हुआ सुधार GitHub पर नहीं मिला, उसे सूची से हटा दिया।", "शाखा $branch 404") }
        if (c != 201 && c != 204) return Plain.ask(Plain.more("⚠ रुका हुआ सुधार जोड़ नहीं पाया; वह बचा है।", "merge HTTP $c ${t.take(80)} • शाखा $branch"), "🔁 फिर लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
        SelfEdit.call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/$branch", gh)
        dropHeld()
        try { val sha = JSONObject(t).optString("sha"); if (prev.isNotEmpty() && sha.isNotEmpty()) Guard.record(SelfEdit.storeOrNull(), REPO, prev, sha, summary) } catch (e: Throwable) { }
        return Plain.more("✅ आपके कहने पर लगाया: " + summary + "\nजाँच के बाद यह फ़ोन पर अपने आप आएगा (करीब 5-10 मिनट); ऐप खुला छोड़ दें।", "मर्ज $branch → main")
    }

    private const val KEY = "fixjob_v1"
    private fun prefs() = SelfEdit.storeOrNull()
    private fun load(): JSONObject? = try { prefs()?.getString(KEY, "")?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } } catch (e: Exception) { null }
    private fun save(j: JSONObject) { prefs()?.edit()?.putString(KEY, j.toString())?.apply() }
    private fun clear() { prefs()?.edit()?.remove(KEY)?.apply() }
    fun hasJob(): Boolean = load() != null

    /** 2.52.0: the job (what was sent to GitHub + the parts still to send) is kept on the phone, so a closed/killed app
     *  carries on at the next opening: it looks at the GitHub run, reports it, and sends the next part. GitHub itself never waits for the phone. */
    fun runAll(gh: String, reqs: List<String>, say: (String) -> Unit): Pair<String, List<String>> {
        if (reqs.isEmpty()) return "" to emptyList()
        return loop(gh, start(gh, reqs.first(), reqs.drop(1), say), say)
    }

    fun resume(gh: String, say: (String) -> Unit): Pair<String, List<String>>? {
        if (load() == null) return null
        say("⏱ GitHub पर पहले भेजा काम देख रहा हूँ…")
        return loop(gh, waitJob(gh, say), say)
    }

    private fun loop(gh: String, first: Pair<String, List<String>>, say: (String) -> Unit): Pair<String, List<String>> {
        var (res, rest) = first
        var n = 1
        while (res.startsWith("✅") && rest.isNotEmpty()) {
            say("हिस्सा $n: $res")
            n++
            val nx = start(gh, rest.first(), rest.drop(1), say)
            res = nx.first; rest = nx.second
        }
        if (!res.startsWith("✅") && !res.startsWith("↪") && rest.isNotEmpty()) { res += "\nबाक़ी " + rest.size + " हिस्से रुके हैं।"; rest = emptyList() }
        return res to rest
    }

    /** Sends one part to GitHub; "↪ …" (with the part back in the list) when the workflow cannot be used. */
    private fun start(gh: String, request: String, rest: List<String>, say: (String) -> Unit): Pair<String, List<String>> {
        val tag = tagNow()
        val t0 = System.currentTimeMillis()
        val body = JSONObject().put("ref", "main").put("inputs", JSONObject().put("request", request.take(12000)).put("tag", tag).put("queue", org.json.JSONArray(rest.map { it.take(4000) }).toString().take(30000))).toString()   // 2.55.0: the rest of the parts runs on GitHub itself
        val (dc, dt) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/actions/workflows/$WF/dispatches", gh, body)
        val bad = when {
            dc == 204 -> ""
            dc == 404 -> "↪ GitHub पर ai-fix वर्कफ़्लो नहीं मिला"
            Actions.permError(dc, dt) -> "↪ GitHub चाबी को Actions चलाने की अनुमति नहीं है"
            else -> Plain.more("↪ GitHub पर सुधार का काम शुरू नहीं हो पाया।", "HTTP $dc ${dt.take(100)}")
        }
        if (bad.isNotEmpty()) return bad to (listOf(request) + rest)
        save(JSONObject().put("tag", tag).put("t0", t0).put("req", request.take(300)).put("rest", org.json.JSONArray()).put("queued", rest.size))   // phone keeps no parts: GitHub chains them (tools/ai_fix/queue.py)
        if (rest.isNotEmpty()) say("➕ बाक़ी " + rest.size + " हिस्से GitHub ख़ुद एक-एक करके चलाएगा — फ़ोन बंद हो तो भी।")
        say("▶ GitHub पर AI सुधार बना रहा है (पूरा कोड देखकर, असली जाँच के साथ)। 10-40 मिनट लगते हैं। फ़ोन बंद हो तो भी GitHub पर चलता रहेगा; ऐप दोबारा खुलने पर नतीजा यहीं बताएगा।")
        return waitJob(gh, say)
    }

    private fun waitJob(gh: String, say: (String) -> Unit): Pair<String, List<String>> {
        val j = load() ?: return "" to emptyList()
        val t0 = j.optLong("t0"); val tag = j.optString("tag")
        val rest = (0 until (j.optJSONArray("rest")?.length() ?: 0)).map { j.optJSONArray("rest")!!.getString(it) }
        var runId = 0L
        var lastNote = System.currentTimeMillis()
        while (true) {
            if (SelfEdit.cancel) return "⏹ ऐप ने देखना रोक दिया — GitHub पर रन चलता रहेगा; ऐप दोबारा खोलने पर फिर देखूँगा" to emptyList()
            val c0 = System.currentTimeMillis()
            if (c0 - t0 > MAX_WAIT_MS) { clear(); return "⏳ 80 मिनट हो गए, नतीजा नहीं मिला। GitHub → Actions → 'AI सुधार' देखें; नया 'सुधार कर दो' कह सकते हैं" to emptyList() }
            val (c, t) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=10", gh)
            if (c == 200) {
                val m = matchRun(t, t0, runId)   // 2.60.0: GitHub's list is "workflow_runs" (it was read as "runs", so no run was ever found)
                val found = m != null
                if (m != null) {
                    runId = m.optLong("id")
                    if (m.optString("status") == "completed") { clear(); return finish(gh, runId, m.optString("conclusion"), tag, say) to rest }
                }
                if (!found && c0 - t0 > 15 * 60_000L) { clear(); return "❌ GitHub पर वह रन नहीं मिला (शायद शुरू ही नहीं हुआ)। दोबारा 'सुधार कर दो' कहें" to emptyList() }
            }
            if (c0 - lastNote > 8 * 60_000L) { lastNote = c0; say("⏳ GitHub पर काम चल रहा है…") }
            try { Thread.sleep(25_000) } catch (e: InterruptedException) { }
        }
    }

    private fun finish(gh: String, runId: Long, conclusion: String, tag: String, say: (String) -> Unit): String {
        val note = annotation(gh, runId)
        if (conclusion != "success") {
            if (note.contains("Secrets") || note.contains("API_KEY")) return "↪ GitHub में AI की चाबी (Secret) नहीं है: " + note.take(200)
            return Plain.more("❌ GitHub पर सुधार नहीं बन पाया। असली ऐप सुरक्षित है, कुछ नहीं बदला।", (note.ifBlank { "रन $conclusion" }).take(300))
        }
        val branch = "self/$tag"
        heldParts(note)?.let { (b, sm, why) ->   // 2.60.0: built and green, but not sure: never merged without the owner
            prefs()?.edit()?.putString(HELD, JSONObject().put("branch", b.ifBlank { branch }).put("summary", sm.take(160)).put("why", why.take(200)).toString())?.apply()
            return "❓ सुधार बना (बिल्ड+टेस्ट हरे) पर पक्का नहीं: " + why.take(200) + "\nसुधार: " + sm.take(160) + "\nलगाऊँ? 'लगाओ' लिखें; न लगाना हो तो कुछ न करें।"
        }
        if (note.contains("| MERGED")) {   // 2.51.2: the runner already put it on main and started the build; the phone is not needed
            val sm = note.substringAfter("| ", note).substringBefore(" | ").take(160)
            return "✅ 4G AI: सुधार जाँच में पास होकर लग गया: " + sm + "\nनया संस्करण बन रहा है; ऐप खुला रहने दें, कुछ मिनट में अपने आप आ जाएगा।"
        }
        if (note.contains("अपने-आप नहीं जुड़ी") || note.contains("push नहीं हुआ") || note.contains("मिलाना नहीं हुआ"))   // 2.52.1: the runner said why it did not merge: never merge behind its back
            return Plain.more("⚠ सुधार बन गया और जाँच में पास है, पर GitHub उसे असली ऐप में जोड़ नहीं पाया। सुधार सँभालकर रखा है।", "शाखा $branch\nकारण: " + note.substringAfterLast(" | ").take(220))
        val (rc, rt) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/git/ref/heads/main", gh)
        val prev = if (rc == 200) try { JSONObject(rt).getJSONObject("object").getString("sha") } catch (e: Exception) { "" } else ""
        val summary = note.substringAfter("| ", note).substringBefore(" | ").take(160)
        val (c, t) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/merges", gh,
            JSONObject().put("base", "main").put("head", branch).put("commit_message", "ai-fix: " + summary.take(80)).toString())
        if (c != 201 && c != 204) return Plain.more("⚠ सुधार बन गया, पर असली ऐप में जोड़ा नहीं जा सका। सुधार सँभालकर रखा है।", "HTTP $c ${t.take(80)} • शाखा $branch")
        SelfEdit.call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/$branch", gh)
        try {
            val sha = JSONObject(t).optString("sha")
            if (prev.isNotEmpty() && sha.isNotEmpty()) Guard.record(SelfEdit.storeOrNull(), REPO, prev, sha, summary)
        } catch (e: Throwable) { }
        return "✅ 4G AI: सुधार जाँच में पास होकर लग गया: " + summary + "\nनया संस्करण बन रहा है; ऐप खुला रहने दें, कुछ मिनट में अपने आप आ जाएगा।"
    }

    /** 2.53.0: undo the newest ai-fix commit on main through the `ai-revert` workflow (GitHub does it; the phone need not stay open). */
    fun revertLast(gh: String): String {
        val (c, t) = SelfEdit.call("GET", "https://api.github.com/repos/$REPO/commits?sha=main&per_page=20", gh)
        if (c != 200) return Plain.more("⚠ GitHub से पिछले बदलावों की सूची नहीं मिली।", "HTTP $c")
        val arr = org.json.JSONArray(t)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val msg = o.getJSONObject("commit").optString("message")
            if (msg.startsWith("ai-fix:")) {
                val sha = o.optString("sha")
                val (dc, dt) = SelfEdit.call("POST", "https://api.github.com/repos/$REPO/actions/workflows/ai-revert.yml/dispatches", gh,
                    JSONObject().put("ref", "main").put("inputs", JSONObject().put("sha", sha)).toString())
                return if (dc == 204) "↩ वापस लेना शुरू: \"" + msg.lines().first().take(90) + "\"\nGitHub ख़ुद पलटेगा, बिल्ड/OTA चलाएगा और जर्नल में लिखेगा (~6 मिनट)।"
                else if (Actions.permError(dc, dt)) "⛔ " + Actions.PERM else Plain.more("⚠ पिछला बदलाव वापस लेना शुरू नहीं हो पाया।", "HTTP $dc ${dt.take(100)}")
            }
        }
        return "पिछले 20 कमिट में कोई ai-fix बदलाव नहीं मिला, वापस लेने को कुछ नहीं।"
    }
}
