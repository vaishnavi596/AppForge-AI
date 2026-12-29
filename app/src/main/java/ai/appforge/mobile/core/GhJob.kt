package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.74.0: a BOT KING job that runs wholly on GitHub, so it goes on with the phone off.
 * The phone writes the job (the owner's words) into the PRIVATE memory repo and starts AppForge-AI's `bk-job` workflow with
 * the job's number only, so the words never reach a public log. The workflow (tools/bkjob) runs the same SelfEdit code as the
 * phone (same locks, own self/ branch, BOT KING's own check, 3 tries) and writes jobs/<id>.result.json back. The phone reads it
 * when it opens (or every 30 s while open) and shows it with the usual [लगाओ][हटाओ]; 'लगाओ' still only makes a draft.
 * Only BOT KING (draft-only) goes this way; 4G AI's own changes keep the ai-fix workflow.
 */
object GhJob {
    const val WF = "bk-job.yml"
    const val REPO = FixAgent.REPO
    const val MEM = MemorySync.REPO
    const val KEY = "ghjob_current"
    const val ON = "ghjob_on"

    data class Job(val id: String, val req: String, val file: String, val stage: String, val at: Long)

    fun on(p: android.content.SharedPreferences?) = p?.getBoolean(ON, false) == true
    fun setOn(p: android.content.SharedPreferences, v: Boolean) { p.edit().putBoolean(ON, v).apply() }

    fun toJson(j: Job) = JSONObject().put("id", j.id).put("req", j.req).put("file", j.file).put("stage", j.stage).put("at", j.at).toString()
    fun fromJson(s: String?): Job? = try { if (s.isNullOrBlank()) null else JSONObject(s).let { Job(it.getString("id"), it.optString("req"), it.optString("file"), it.optString("stage"), it.optLong("at")) } } catch (e: Exception) { null }
    fun current(p: android.content.SharedPreferences?): Job? = fromJson(p?.getString(KEY, null))
    private fun save(p: android.content.SharedPreferences?, j: Job?) { p?.edit()?.apply { if (j == null) remove(KEY) else putString(KEY, toJson(j)) }?.commit() }

    fun newId(now: Long = System.currentTimeMillis()): String = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date(now))
    fun jobPath(id: String) = "jobs/$id.json"
    fun resultPath(id: String) = "jobs/$id.result.json"

    /** what goes into the private repo: the job, never a key. */
    fun jobBody(j: Job): JSONObject = JSONObject().put("id", j.id).put("target", "BK").put("file", j.file).put("request", j.req).put("at", j.at)

    /** The run of this job among the workflow's runs: GitHub shows the run name "BOT KING काम <id>". */
    fun runOf(runsJson: String, id: String): JSONObject? = try {
        val a = JSONObject(runsJson).optJSONArray("workflow_runs") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("display_title").endsWith(id) || it.optString("name").endsWith(id) }
    } catch (e: Exception) { null }

    /** The owner's line for a finished job (the runner wrote it); a ready change becomes the waiting change, as if made on the phone. */
    fun outcome(resultJson: String): Pair<String, SelfEdit.Pending?> {
        val o = try { JSONObject(resultJson) } catch (e: Exception) { return "⚠ GitHub पर हुए काम का नतीजा पढ़ा नहीं जा सका। कुछ नहीं बदला।" to null }
        val say = o.optString("say")
        val secs = o.optLong("secs")
        val head = "☁ GitHub पर काम पूरा हुआ (नंबर " + o.optString("id").takeLast(6) + (if (secs > 0) ", " + ((secs + 59) / 60) + " मिनट" else "") + "):\n"
        return when (o.optString("state")) {
            "ready" -> {
                val files = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                val p = SelfEdit.Pending(o.optString("branch"), o.optString("summary"), files, SelfEdit.BK)
                (head + Plain.noAsk(say).ifBlank { "✅ BOT KING का बदलाव जाँच में पास: " + p.summary }).let {
                    Plain.ask(if (it.contains(Plain.MORE)) it else Plain.more(it, "शाखा " + p.branch + " • लिखा: " + o.optString("writer")), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
                } to p
            }
            "locked" -> (head + "🔒 यह सौदे के नियम जैसा बदलाव है, GitHub पर भी नहीं होता। कुछ नहीं बदला।") to null
            "limit" -> (head + "⚠ आज NVIDIA और Gemini दोनों की सीमा ख़त्म या चाबी नहीं चली। कुछ नहीं बदला; कल वही बात फिर कहें।") to null
            "cancelled" -> (head + "⏹ रोक दिया। बना हुआ बदलाव हटा दिया, असली BOT KING वैसा ही है।") to null
            else -> (head + Plain.noAsk(say).ifBlank { "❌ बदलाव नहीं बन पाया। असली BOT KING वैसा ही है, कुछ नहीं बदला।" }) to null
        }
    }

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    private fun call(m: String, url: String, gh: String, body: String? = null) = SelfEdit.call(m, url, gh, body)

    /** 'हाँ' on the card: note locally first, then the private job file, then the workflow. */
    fun handOver(gh: String, req: String, file: String, p: android.content.SharedPreferences?): String {
        if (gh.isBlank()) return "यह काम करने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।"
        current(p)?.let { if (it.stage == "sent" || it.stage == "handing") return Plain.ask("⏳ GitHub पर पहले का एक काम (नंबर " + it.id.takeLast(6) + ") चल रहा है। उसके पूरा होने के बाद नया काम दें।", "⏹ उसे रोक दो" to "रोक दो") }
        val j = Job(newId(), req, file, "handing", System.currentTimeMillis())
        save(p, j)   // a lost connection after this is sent again when the app opens
        return send(gh, j, p)
    }

    private fun send(gh: String, j: Job, p: android.content.SharedPreferences?): String {
        val url = "https://api.github.com/repos/$MEM/contents/" + jobPath(j.id)
        val (g, gt) = call("GET", url, gh)
        val put = JSONObject().put("message", "job " + j.id).put("content", b64(jobBody(j).toString()))
        if (g == 200) put.put("sha", JSONObject(gt).optString("sha"))
        val (c, _) = call("PUT", url, gh, put.toString())
        if (c !in 200..201) return Plain.more("⚠ काम GitHub को नहीं सौंप पाया (निजी जगह में लिखा नहीं गया)। ऐप खोलने पर फिर कोशिश करूँगा।", "HTTP $c ($MEM)")
        val body = JSONObject().put("ref", "main").put("inputs", JSONObject().put("job", j.id)).toString()
        val (dc, dt) = call("POST", "https://api.github.com/repos/$REPO/actions/workflows/$WF/dispatches", gh, body)
        if (dc != 204) return Plain.more(if (dc == 404) "⚠ GitHub पर BOT KING वाला काम-रास्ता (bk-job) नहीं मिला। कुछ नहीं बदला।" else "⚠ GitHub पर काम शुरू नहीं हो पाया। ऐप खोलने पर फिर कोशिश करूँगा।", "HTTP $dc ${dt.take(100)}")
        save(p, j.copy(stage = "sent"))
        return Plain.ask(Plain.more("☁ काम GitHub को सौंप दिया (नंबर " + j.id.takeLast(6) + ")।\nअब आप फ़ोन बंद कर सकते हैं; काम वहीं चलता रहेगा। आम तौर पर 8-15 मिनट। ऐप खोलेंगे तो नतीजा यहीं होगा।", "AI: NVIDIA बड़ा (न चले तो Gemini) • BOT KING की अपनी जाँच • 3 कोशिश तक • नंबर " + j.id), "⏹ रोक दो" to "रोक दो")
    }

    /** On opening the app or every 30 s: the result, or where the run stands. null = still running, nothing new to say. */
    fun look(gh: String, p: android.content.SharedPreferences?): String? {
        val j = current(p) ?: return null
        if (j.stage == "handing") return send(gh, j, p)
        val (c, t) = call("GET", "https://api.github.com/repos/$MEM/contents/" + resultPath(j.id), gh)
        if (c == 200) {
            val raw = String(Base64.decode(JSONObject(t).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)
            val (msg, pend) = outcome(raw)
            save(p, null)
            if (pend != null) { SelfEdit.restore(p ?: return msg); SelfEdit.pending = pend }
            return msg
        }
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=15", gh)
        val run = if (rc == 200) runOf(rt, j.id) else null
        if (run != null && run.optString("status") == "completed") {
            save(p, null)
            return when (run.optString("conclusion")) {
                "cancelled" -> "⏹ GitHub पर काम (नंबर " + j.id.takeLast(6) + ") रोक दिया गया। असली BOT KING वैसा ही है।"
                else -> Plain.more("❌ GitHub पर काम (नंबर " + j.id.takeLast(6) + ") बीच में रुक गया, नतीजा नहीं लिखा गया। असली BOT KING वैसा ही है। फिर से कहें तो दोबारा करूँगा।", "रन " + run.optLong("id") + " • " + run.optString("conclusion"))
            }
        }
        if (run == null && System.currentTimeMillis() - j.at > 10 * 60_000L) {   // GitHub never started it: send once more
            save(p, j.copy(stage = "handing", at = System.currentTimeMillis()))
            return send(gh, j.copy(stage = "handing"), p)
        }
        return null
    }

    /** "रोक दो": the run is cancelled; the runner's last step removes the branch it made and writes "cancelled". */
    fun cancel(gh: String, p: android.content.SharedPreferences?): String {
        val j = current(p) ?: return "GitHub पर कोई काम नहीं चल रहा।"
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=15", gh)
<<<<<<< HEAD
        val run = if (rc == 200) runOf(rt, j.id) else null
        if (run == null) { save(p, null); return "⏹ काम (नंबर " + j.id.takeLast(6) + ") GitHub पर शुरू होने से पहले ही रोक दिया। कुछ नहीं बदला।" }
=======
        if (rc != 200) return Plain.more("⚠ GitHub से काम का हाल नहीं मिला, रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $rc")
        val run = runOf(rt, j.id)
        if (run == null) {   // not started yet (or not listed yet): a "cancelled" result makes a late start do nothing
            val url = "https://api.github.com/repos/$MEM/contents/" + resultPath(j.id)
            val (pc, _) = call("PUT", url, gh, JSONObject().put("message", "job cancelled " + j.id).put("content", b64(JSONObject().put("id", j.id).put("state", "cancelled").toString())).toString())
            if (pc !in 200..201 && pc != 422) return Plain.more("⚠ GitHub पर काम रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $pc")
            save(p, null); return "⏹ काम (नंबर " + j.id.takeLast(6) + ") GitHub पर शुरू होने से पहले ही रोक दिया। कुछ नहीं बदला।"
        }
>>>>>>> feature/2.74.0
        if (run.optString("status") == "completed") return look(gh, p) ?: "काम पहले ही पूरा हो चुका है।"
        val (cc, _) = call("POST", "https://api.github.com/repos/$REPO/actions/runs/" + run.optLong("id") + "/cancel", gh)
        if (cc !in 200..202) return Plain.more("⚠ GitHub पर काम रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $cc")
        save(p, j.copy(stage = "cancelling"))
        return "⏹ GitHub पर काम रोक रहा हूँ (नंबर " + j.id.takeLast(6) + ")। बना हुआ बदलाव हट जाएगा, असली BOT KING वैसा ही रहेगा।"
    }
}
