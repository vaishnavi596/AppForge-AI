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

    /** t = BK | APP | TV (2.80.0: all three apps' changes run on GitHub); retry = how many times GitHub stopped it and it went again by itself. */
    data class Job(val id: String, val req: String, val file: String, val stage: String, val at: Long, val seen: String = "", val want: String = "", val t: String = "BK", val retry: Int = 0)

    fun on(p: android.content.SharedPreferences?) = p?.getBoolean(ON, true) == true   // 2.80.0: GitHub first (the owner's wish); "GitHub पर काम बंद" = on the phone
    fun setOn(p: android.content.SharedPreferences, v: Boolean) { p.edit().putBoolean(ON, v).apply() }

    fun toJson(j: Job) = JSONObject().put("id", j.id).put("req", j.req).put("file", j.file).put("stage", j.stage).put("at", j.at).put("seen", j.seen).put("want", j.want).put("t", j.t).put("retry", j.retry).toString()
    fun fromJson(s: String?): Job? = try { if (s.isNullOrBlank()) null else JSONObject(s).let { Job(it.getString("id"), it.optString("req"), it.optString("file"), it.optString("stage"), it.optLong("at"), it.optString("seen"), it.optString("want"), it.optString("t", "BK").ifBlank { "BK" }, it.optInt("retry", 0)) } } catch (e: Exception) { null }

    // 2.80.0: several jobs at once (oldest first); the one job of 2.74-2.79 (KEY) is read into the list once
    const val LIST = "ghjob_list"
    const val MAX = 3
    fun jobs(p: android.content.SharedPreferences?): List<Job> {
        if (p == null) return emptyList()
        val raw = p.getString(LIST, null)
        val out = ArrayList<Job>()
        if (raw != null) try { val a = JSONArray(raw); for (i in 0 until a.length()) fromJson(a.getJSONObject(i).toString())?.let { out.add(it) } } catch (e: Exception) { }
        fromJson(p.getString(KEY, null))?.let { old -> if (out.none { it.id == old.id }) out.add(0, old) }
        return out
    }
    private fun saveAll(p: android.content.SharedPreferences?, l: List<Job>) {
        p?.edit()?.apply { remove(KEY); putString(LIST, JSONArray().apply { l.forEach { put(JSONObject(toJson(it))) } }.toString()) }?.commit()
    }
    /** the newest job (the strip, "रोक दो" and the key check go by it). */
    fun current(p: android.content.SharedPreferences?): Job? = jobs(p).lastOrNull()
    private fun save(p: android.content.SharedPreferences?, j: Job) { val l = jobs(p).toMutableList(); val i = l.indexOfFirst { it.id == j.id }; if (i >= 0) l[i] = j else l.add(j); saveAll(p, l) }
    private fun drop(p: android.content.SharedPreferences?, id: String) = saveAll(p, jobs(p).filter { it.id != id })
    fun appName(t: String) = when (t) { "APP" -> "4G AI"; "TV" -> "TV ऐप"; else -> "BOT KING" }

    fun newId(now: Long = System.currentTimeMillis()): String = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date(now))
    fun jobPath(id: String) = "jobs/$id.json"
    fun resultPath(id: String) = "jobs/$id.result.json"
    fun statusPath(id: String) = "jobs/$id.status.json"   // 2.75.0: the runner's stage, written at each step

    /** what goes into the private repo: the job, never a key. */
    fun jobBody(j: Job): JSONObject = JSONObject().put("id", j.id).put("target", j.t).put("file", j.file).put("request", j.req).put("at", j.at)

    /** The run of this job among the workflow's runs: GitHub shows the run name "BOT KING काम <id>". */
    fun runOf(runsJson: String, id: String): JSONObject? = try {
        val a = JSONObject(runsJson).optJSONArray("workflow_runs") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("display_title").endsWith(id) || it.optString("name").endsWith(id) }
    } catch (e: Exception) { null }

    /** The owner's line for a finished job (the runner wrote it); a ready change becomes the waiting change, as if made on the phone. */
    fun outcome(resultJson: String, job: Job? = null): Pair<String, SelfEdit.Pending?> {
        val o = try { JSONObject(resultJson) } catch (e: Exception) { return "⚠ GitHub पर हुए काम का नतीजा पढ़ा नहीं जा सका। कुछ नहीं बदला।" to null }
        val say = o.optString("say")
        val secs = o.optLong("secs")
        val head = "☁ GitHub पर काम पूरा हुआ (नंबर " + o.optString("id").takeLast(6) + (if (secs > 0) ", " + ((secs + 59) / 60) + " मिनट" else "") + "):\n"
        return when (o.optString("state")) {
            "ready" -> {
                val files = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                val tg = when (o.optString("target", job?.t ?: "BK")) { "APP" -> SelfEdit.APP; "TV" -> SelfEdit.TV; else -> SelfEdit.BK }
                val p = SelfEdit.Pending(o.optString("branch"), o.optString("summary"), files, tg)
                (head + Plain.noAsk(say).ifBlank { "✅ " + Plain.name(tg) + " का बदलाव जाँच में पास: " + p.summary } + (if (tg === SelfEdit.BK) beforeAfter(job) else "\n'लगाओ' दबाएँ तभी यह " + Plain.name(tg) + " में लगेगा।")).let {
                    Plain.ask(if (it.contains(Plain.MORE)) it else Plain.more(it, "शाखा " + p.branch + " • लिखा: " + o.optString("writer")), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
                } to p
            }
            "locked" -> (head + "🔒 यह सौदे के नियम जैसा बदलाव है, GitHub पर भी नहीं होता। कुछ नहीं बदला।") to null
            "limit" -> (head + "⚠ आज NVIDIA और Gemini दोनों की सीमा ख़त्म या चाबी नहीं चली। कुछ नहीं बदला; कल वही बात फिर कहें।") to null
            "cancelled" -> (head + "⏹ रोक दिया। बना हुआ बदलाव हटा दिया, असली BOT KING वैसा ही है।") to null
            else -> (head + Plain.noAsk(say).ifBlank { "❌ बदलाव नहीं बन पाया। असली BOT KING वैसा ही है, कुछ नहीं बदला।" }) to null
        }
    }

    /** 2.75.0: before 'लगाओ', in plain words: what the report printed and what it will print (the understood "अभी"/"चाहिए"). */
    fun beforeAfter(j: Job?): String {
        if (j == null || (j.seen.isBlank() && j.want.isBlank())) return ""
        val dev = Regex("[\\u0900-\\u097F]")
        if (!dev.containsMatchIn(j.seen + j.want)) return ""
        return "\n\nपहले: " + j.seen.ifBlank { "—" }.take(140) + "\nअब: " + j.want.ifBlank { "—" }.take(140) + "\n(BOT KING की अपनी जाँच पास; 'लगाओ' सिर्फ़ मसौदा बनाता है, असली बोट तभी बदलेगा जब Claude उसे मिलाएगा।)"
    }

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    private fun call(m: String, url: String, gh: String, body: String? = null) = SelfEdit.call(m, url, gh, body)

    /** 'हाँ' on the card: note locally first, then the private job file, then the workflow. */
    fun handOver(gh: String, req: String, file: String, p: android.content.SharedPreferences?, seen: String = "", want: String = "", t: String = "BK"): String {
        if (gh.isBlank()) return "यह काम करने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।"
        val open = jobs(p)
        if (open.size >= MAX) return Plain.ask("⏳ GitHub पर अभी $MAX काम चल रहे हैं। उनमें से एक पूरा होने पर नया काम दें।", "📋 काम-सूची" to "काम-सूची")
        var id = newId(); while (open.any { it.id == id }) id = newId(System.currentTimeMillis() + 1000)
        val j = Job(id, req, file, "handing", System.currentTimeMillis(), seen, want, t)
        save(p, j)   // a lost connection after this is sent again when the app opens
        return send(gh, j, p)
    }

    private fun send(gh: String, j: Job, p: android.content.SharedPreferences?): String {
        val url = "https://api.github.com/repos/$MEM/contents/" + jobPath(j.id)
        val (g, gt) = call("GET", url, gh)
        val put = JSONObject().put("message", "job " + j.id).put("content", b64(jobBody(j).toString()))
        if (g == 200) put.put("sha", JSONObject(gt).optString("sha"))
        val (c, _) = call("PUT", url, gh, put.toString())
        if (c !in 200..201) return Plain.more("⚠ अभी नेट या GitHub नहीं मिला: काम (नंबर " + j.id.takeLast(6) + ") ऐप में सुरक्षित है, नेट मिलते ही अपने आप भेज दूँगा।", "HTTP $c ($MEM)")
        val body = JSONObject().put("ref", "main").put("inputs", JSONObject().put("job", j.id)).toString()
        val (dc, dt) = call("POST", "https://api.github.com/repos/$REPO/actions/workflows/$WF/dispatches", gh, body)
        if (dc != 204) return Plain.more(if (dc == 404) "⚠ GitHub पर BOT KING वाला काम-रास्ता (bk-job) नहीं मिला। कुछ नहीं बदला।" else "⚠ GitHub पर काम शुरू नहीं हो पाया। ऐप खोलने पर फिर कोशिश करूँगा।", "HTTP $dc ${dt.take(100)}")
        save(p, j.copy(stage = "sent"))
        return Plain.ask(Plain.more("☁ " + appName(j.t) + " का काम GitHub को सौंप दिया (नंबर " + j.id.takeLast(6) + ")।\nअब आप फ़ोन बंद कर सकते हैं; काम वहीं चलता रहेगा। आम तौर पर 8-15 मिनट। ऐप खोलेंगे तो नतीजा यहीं होगा।", "AI: NVIDIA बड़ा (न चले तो Gemini) • उस ऐप की अपनी जाँच • 3 कोशिश तक • नंबर " + j.id), "⏹ रोक दो" to "रोक दो", "📋 काम-सूची" to "काम-सूची")
    }

    /** 2.80.0: every job in the list, oldest first; one line for each job that has news. */
    fun lookAll(gh: String, p: android.content.SharedPreferences?): List<String> = jobs(p).mapNotNull { j -> try { lookOne(gh, j, p) } catch (e: Exception) { null } }

    /** the first news only (the older callers show one message). */
    fun look(gh: String, p: android.content.SharedPreferences?): String? = lookAll(gh, p).firstOrNull()

    /** On opening the app or every 30 s: the result, or where the run stands. null = still running, nothing new to say. */
    fun lookOne(gh: String, j: Job, p: android.content.SharedPreferences?): String? {
        if (j.stage == "handing") { val r = send(gh, j, p); return if (r.startsWith("☁")) r else null }   // no net yet: it stays, quietly, until the net is back
        val (c, t) = call("GET", "https://api.github.com/repos/$MEM/contents/" + resultPath(j.id), gh)
        if (c == 200) {
            val raw = String(Base64.decode(JSONObject(t).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)
            val (msg, pend) = outcome(raw, j)
            drop(p, j.id); keepLast(p, j, JSONObject(raw).optString("state"), "")
            if (pend != null) { SelfEdit.restore(p ?: return msg); SelfEdit.pending = pend }
            return msg
        }
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=30", gh)
        if (rc != 200) return null
        val run = runOf(rt, j.id)
        if (run != null && run.optString("status") == "completed") {
            if (run.optString("conclusion") == "cancelled") { drop(p, j.id); keepLast(p, j, "cancelled", ""); return "⏹ GitHub पर " + appName(j.t) + " का काम (नंबर " + j.id.takeLast(6) + ") रोक दिया गया। असली ऐप वैसा ही है।" }
            val (jc, jt) = call("GET", "https://api.github.com/repos/$REPO/actions/runs/" + run.optLong("id") + "/jobs", gh)
            val why = (if (jc == 200) stopReason(jt) else null) ?: "वजह GitHub से नहीं मिल पाई"
            if (j.retry < 1) {   // 2.80.0: stuck once: the same words go again by themselves, under a new number
                drop(p, j.id)
                val n = j.copy(id = newId(), stage = "handing", at = System.currentTimeMillis(), retry = j.retry + 1)
                save(p, n)
                val r = send(gh, n, p)
                return "↻ GitHub पर " + appName(j.t) + " का काम (नंबर " + j.id.takeLast(6) + ") रुक गया (" + why + "), इसलिए एक बार अपने आप दोबारा भेजा" + (if (r.startsWith("☁")) " (नया नंबर " + n.id.takeLast(6) + ")।" else "; नेट मिलते ही जाएगा।")
            }
            drop(p, j.id); keepLast(p, j, "stopped", why)
            return Plain.ask("✕ GitHub पर " + appName(j.t) + " का काम (नंबर " + j.id.takeLast(6) + ") दोबारा चलाने पर भी रुका: " + why + "। असली ऐप वैसा ही है, कुछ नहीं बदला।", "🔑 चाबी जाँचो" to "GitHub चाबी जाँचो", "↻ फिर करो" to "GitHub काम फिर करो")
        }
        if (run == null && System.currentTimeMillis() - j.at > 10 * 60_000L) {   // GitHub never started it: send once more
            val n = j.copy(stage = "handing", at = System.currentTimeMillis())
            save(p, n)
            send(gh, n, p); return null
        }
        return null
    }

    /** 2.80.0: "काम-सूची": the jobs on their way, then the last 10 finished ones. */
    fun listText(gh: String, p: android.content.SharedPreferences?): String {
        val now = System.currentTimeMillis()
        val open = jobs(p)
        val sb = StringBuilder(if (open.isEmpty()) "📋 अभी GitHub पर कोई काम नहीं चल रहा।\n" else "📋 GitHub पर चल रहे काम (" + open.size + "):\n")
        open.forEach { j -> sb.append(if (j.stage == "handing") "⏸ " else "↻ ").append(appName(j.t)).append(" • ").append(shortName(j)).append(" • ").append(((now - j.at) / 60000L).coerceAtLeast(0)).append(" मिनट")
            .append(if (j.stage == "handing") " • नेट मिलते ही जाएगा" else "").append(if (j.retry > 0) " • दूसरी बार" else "").append("\n") }
        sb.append("\n").append(if (gh.isBlank()) "" else history(gh))
        val mode = if (on(p)) "अभी बदलाव GitHub पर चलते हैं (फ़ोन बंद हो तब भी)।" else "अभी बदलाव फ़ोन पर चलते हैं।"
        return Plain.ask(sb.toString().trim() + "\n\n" + mode, *(if (on(p)) arrayOf("📱 फ़ोन पर चलाओ" to "GitHub पर काम बंद") else arrayOf("☁ GitHub पर चलाओ" to "GitHub पर काम चालू")))
    }

    /** "रोक दो": the run is cancelled; the runner's last step removes the branch it made and writes "cancelled". */
    fun cancel(gh: String, p: android.content.SharedPreferences?): String {
        val j = current(p) ?: return "GitHub पर कोई काम नहीं चल रहा।"
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=15", gh)
        if (rc != 200) return Plain.more("⚠ GitHub से काम का हाल नहीं मिला, रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $rc")
        val run = runOf(rt, j.id)
        if (run == null) {   // not started yet (or not listed yet): a "cancelled" result makes a late start do nothing
            val url = "https://api.github.com/repos/$MEM/contents/" + resultPath(j.id)
            val (pc, _) = call("PUT", url, gh, JSONObject().put("message", "job cancelled " + j.id).put("content", b64(JSONObject().put("id", j.id).put("state", "cancelled").toString())).toString())
            if (pc !in 200..201 && pc != 422) return Plain.more("⚠ GitHub पर काम रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $pc")
            drop(p, j.id); return "⏹ काम (नंबर " + j.id.takeLast(6) + ") GitHub पर शुरू होने से पहले ही रोक दिया। कुछ नहीं बदला।"
        }
        if (run.optString("status") == "completed") return lookOne(gh, j, p) ?: "काम पहले ही पूरा हो चुका है।"
        val (cc, _) = call("POST", "https://api.github.com/repos/$REPO/actions/runs/" + run.optLong("id") + "/cancel", gh)
        if (cc !in 200..202) return Plain.more("⚠ GitHub पर काम रोक नहीं पाया। थोड़ी देर बाद फिर 'रोक दो' कहें।", "HTTP $cc")
        save(p, j.copy(stage = "cancelling"))
        return "⏹ GitHub पर काम रोक रहा हूँ (नंबर " + j.id.takeLast(6) + ")। बना हुआ बदलाव हट जाएगा, असली BOT KING वैसा ही रहेगा।"
    }

    // ---------------- 2.75.0: the strip, the true reason, the key check, the last 10, the key's end date ----------------

    val STAGES = listOf("GitHub ने काम लिया", "ताले जाँचे", "बदलाव लिखा", "BOT KING की जाँच", "नतीजा")
    const val LAST = "ghjob_last"
    const val KEY_EXP = "ghjob_key_exp"
    const val KCHK = "ghjob_keycheck"

    /** The finished job's last state, so the strip can still say how it ended and "फिर करो" knows the words. */
    fun keepLast(p: android.content.SharedPreferences?, j: Job, state: String, why: String) {
        p?.edit()?.putString(LAST, JSONObject(toJson(j)).put("end", state).put("why", why).put("endAt", System.currentTimeMillis()).toString())?.apply()
    }
    fun last(p: android.content.SharedPreferences?): JSONObject? = try { p?.getString(LAST, null)?.let { JSONObject(it) } } catch (e: Exception) { null }

    /** A first failed step of the run in plain words (the workflow's key-check steps are named for what they test). */
    fun stopReason(jobsJson: String): String? = try {
        val jobs = JSONObject(jobsJson).optJSONArray("jobs") ?: JSONArray()
        val steps = (0 until jobs.length()).flatMap { i -> jobs.getJSONObject(i).optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList() }
        val bad = steps.firstOrNull { it.optString("conclusion") == "failure" }?.optString("name") ?: ""
        if (bad.isBlank()) null else why(bad)
    } catch (e: Exception) { null }

    /** 2.76.0: one plain reason per failed step (shared by the stop line and the key check). */
    fun why(bad: String): String =
        when {
            bad.contains("volume-king में लिखने") -> "चाबी volume-king में अपनी शाखा नहीं बना सकती: चाबी के Permissions में Workflows को Read and write करें (Contents भी Read and write रहे, और volume-king चुना हो)"
            bad.contains("चाबी: है") -> "GitHub में BK_JOB_TOKEN नाम की चाबी नहीं मिली"
            bad.contains("4g-ai-memory पढ़ना") -> "चाबी को निजी रेपो 4g-ai-memory नहीं दिखता"
            bad.contains("4g-ai-memory में लिखना") -> "चाबी 4g-ai-memory में लिख नहीं सकती (Contents: Read and write चाहिए)"
            bad.contains("volume-king पढ़ना") -> "चाबी को volume-king नहीं दिखता"
            bad.contains("BOT KING की जाँच पढ़ना") -> "चाबी BOT KING की जाँच नहीं पढ़ सकती (Actions: Read-only चाहिए)"
            bad.contains("नतीजा") -> "काम का नतीजा लिखा नहीं जा सका"
            else -> "'" + bad.take(60) + "' वाले क़दम पर रुका"
        }

    /** The strip's text: pure, so it is tested. status = jobs/<id>.status.json (may be null), run = the workflow run (may be null). */
    data class Strip(val state: String, val head: String, val lines: List<String>)
    fun strip(j: Job, status: JSONObject?, run: JSONObject?, now: Long, readOk: Boolean): Strip {
        val name = shortName(j)
        val started = run?.optString("run_started_at")?.let { parseIso(it) } ?: j.at
        val mins = ((now - started) / 60000L).coerceAtLeast(0)
        val done = status?.optInt("done", 0) ?: 0
        val tryN = status?.optInt("try", 0) ?: 0
        val lines = STAGES.mapIndexed { i, st ->
            val label = if (i == 2 && tryN > 0) "$st (कोशिश $tryN/3)" else st
            when {
                i < done -> "✔ $label"
                i == done -> "↻ $label…"
                else -> "○ $label"
            }
        }
        return when {
            !readOk -> Strip("nonet", "⚠ $name • $mins मिनट से (आख़िरी जानकारी)", listOf("GitHub से अभी जवाब नहीं; अपने आप फिर पढ़ेगा।"))
            run == null && j.stage == "handing" -> Strip("run", "↻ $name • GitHub को सौंप रहा…", lines.take(1).map { "○ " + it.drop(2) })
            else -> Strip("run", "↻ $name • $mins मिनट से चल रहा है • 5 में से $done पूरे", lines)
        }
    }
    fun shortName(j: Job): String = (j.seen.takeIf { Regex("[\\u0900-\\u097F]").containsMatchIn(it) } ?: j.req).replace(Regex("\\s+"), " ").trim().let { if (it.length > 42) it.take(40) + "…" else it }
    fun parseIso(s: String): Long? = try { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(s)?.time } catch (e: Exception) { null }

    /** Reads the job's stage and run afresh (on opening, on return, every 30 s). Two GETs. */
    fun stripNow(gh: String, p: android.content.SharedPreferences?): Strip? {
        val j = current(p) ?: return null
        val (sc, st) = call("GET", "https://api.github.com/repos/$MEM/contents/" + statusPath(j.id), gh)
        val status = if (sc == 200) try { JSONObject(String(Base64.decode(JSONObject(st).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)) } catch (e: Exception) { null } else null
        status?.optString("expiry")?.takeIf { it.length >= 10 }?.let { p?.edit()?.putString(KEY_EXP, it.take(10))?.apply() }
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=15", gh)
        val run = if (rc == 200) runOf(rt, j.id) else null
        val s0 = strip(j, status, run, System.currentTimeMillis(), rc == 200 || sc == 200)
        val more = jobs(p).size - 1   // 2.80.0: the others are in "काम-सूची"
        return if (more > 0) s0.copy(head = s0.head + " • +$more और (काम-सूची)") else s0
    }

    /** The strip after the job ended (kept for 2 hours): ✔ / ✕ with the reason. */
    fun endedStrip(p: android.content.SharedPreferences?, now: Long = System.currentTimeMillis()): Strip? {
        val l = last(p) ?: return null
        if (now - l.optLong("endAt") > 2 * 3600_000L) return null
        if (p != null && p.getString(HIDE, "") == l.optString("id") + "@" + l.optLong("endAt")) return null   // 2.77.0: the owner closed it (✕), or a fully passed key check cleared a stop
        val j = fromJson(l.toString()) ?: return null
        val mins = ((l.optLong("endAt") - j.at) / 60000L).coerceAtLeast(0)
        return when (l.optString("end")) {
            "ready" -> Strip("done", "✔ " + shortName(j) + " • $mins मिनट में पूरा", listOf("5 में से 5 पूरे: जाँच में पास। नीचे 'लगाओ' या 'हटाओ'।"))
            "cancelled" -> Strip("stop", "⏹ " + shortName(j) + " • रोक दिया", listOf("असली BOT KING वैसा ही है।"))
            "stopped" -> Strip("stop", "✕ " + shortName(j) + " • $mins मिनट बाद रुका", listOf("वजह: " + l.optString("why") + "। कुछ नहीं बदला।"))
            else -> Strip("stop", "✕ " + shortName(j) + " • $mins मिनट बाद पूरा, बदलाव नहीं बना", listOf("असली BOT KING वैसा ही है।"))
        }
    }

    /** "फिर करो": the same words as the last job, handed over again. */
    fun again(gh: String, p: android.content.SharedPreferences?): String {
        val l = last(p) ?: return "दोबारा करने के लिए पिछला काम नहीं मिला; बात फिर से लिखें।"
        val j = fromJson(l.toString()) ?: return "दोबारा करने के लिए पिछला काम नहीं मिला; बात फिर से लिखें।"
        return handOver(gh, j.req, j.file, p, j.seen, j.want, j.t)
    }

    /** The key check: a short run of the same workflow in "check" mode, started only by the owner's press. It tests what the key
     *  can read and whether it can write to the private repo; the phone reads only the steps' ✓/✕ and the key's end date. */
    fun keyCheck(gh: String, p: android.content.SharedPreferences?): String {
        if (gh.isBlank()) return "जाँच के लिए फ़ोन में GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।"
        current(p)?.let { return "⏳ GitHub पर अभी एक काम चल रहा है; चाबी की जाँच उसके बाद।" }
        val id = newId()
        val body = JSONObject().put("ref", "main").put("inputs", JSONObject().put("job", id).put("mode", "check")).toString()
        val (dc, _) = call("POST", "https://api.github.com/repos/$REPO/actions/workflows/$WF/dispatches", gh, body)
        if (dc != 204) return Plain.more("⚠ चाबी की जाँच GitHub पर शुरू नहीं हो पाई।", "HTTP $dc")
        p?.edit()?.putString(KCHK, id)?.apply()
        return "🔑 GitHub चाबी की जाँच शुरू (आधा मिनट)। नतीजा यहीं आएगा।"
    }

    /** The key check's answer when its run has ended, else null. */
    fun keyCheckLook(gh: String, p: android.content.SharedPreferences?): String? {
        val id = p?.getString(KCHK, null) ?: return null
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/actions/workflows/$WF/runs?event=workflow_dispatch&per_page=15", gh)
        val run = (if (rc == 200) runOf(rt, id) else null) ?: return null
        if (run.optString("status") != "completed") return null
        p.edit().remove(KCHK).apply()
        val (jc, jt) = call("GET", "https://api.github.com/repos/$REPO/actions/runs/" + run.optLong("id") + "/jobs", gh)
        if (jc != 200) return "⚠ चाबी की जाँच ख़त्म हुई, पर उसका नतीजा पढ़ा नहीं जा सका।"
        val (sc, st) = call("GET", "https://api.github.com/repos/$MEM/contents/" + statusPath(id), gh)
        val exp = if (sc == 200) try { JSONObject(String(Base64.decode(JSONObject(st).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)).optString("expiry").take(10) } catch (e: Exception) { "" } else ""
        if (exp.length == 10) p.edit().putString(KEY_EXP, exp).apply()
        return keyCheckText(jt, exp).also { clearStopAfterCheck(p, it) }
    }

    /** 2.77.0: hides the finished strip of the last job (it stays in "पिछले काम"). */
    const val HIDE = "ghjob_strip_hidden"
    fun hideEnded(p: android.content.SharedPreferences?) { val l = last(p) ?: return; p?.edit()?.putString(HIDE, l.optString("id") + "@" + l.optLong("endAt"))?.apply() }

    /** 2.77.0: after a key check with no ✕, a stopped or failed strip is old news; a finished (✔) one stays until closed. */
    fun clearStopAfterCheck(p: android.content.SharedPreferences?, checkText: String) {
        if (!checkText.startsWith("✔")) return
        val l = last(p) ?: return
        if (l.optString("end") != "ready") hideEnded(p)
    }

    fun keyCheckText(jobsJson: String, expiry: String): String {
        val jobs = try { JSONObject(jobsJson).optJSONArray("jobs") ?: JSONArray() } catch (e: Exception) { JSONArray() }
        val steps = (0 until jobs.length()).flatMap { i -> jobs.getJSONObject(i).optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList() }
            .filter { it.optString("name").startsWith("चाबी:") }
        if (steps.isEmpty()) return "⚠ चाबी की जाँच के क़दम नहीं मिले।"
        val bad = steps.any { it.optString("conclusion") == "failure" }
        val lines = steps.map { (if (it.optString("conclusion") == "success") "✔ " else if (it.optString("conclusion") == "failure") "✕ " else "○ ") + it.optString("name").removePrefix("चाबी:").trim() +
            (if (it.optString("conclusion") == "failure") " → " + why(it.optString("name")) else "") }
        return (if (bad) "✕ GitHub काम-चाबी में कमी है:" else "✔ GitHub काम-चाबी ठीक है:") + "\n" + lines.joinToString("\n") +
            (if (expiry.length == 10) "\nचाबी ख़त्म होने की तारीख़: $expiry" else "") +
            (if (bad) "\nGitHub → Settings → Developer settings → Fine-grained tokens → BK_JOB_TOKEN में ✕ वाली चीज़ ठीक करें। BOT KING में कुछ नहीं बदला।" else "")
    }

    /** The last 10 jobs: ✔/✕, number, minutes (read only when asked). */
    fun history(gh: String): String {
        val (c, t) = call("GET", "https://api.github.com/repos/$MEM/contents/jobs", gh)
        if (c != 200) return "पिछले GitHub काम पढ़े नहीं जा सके।"
        val names = try { JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("name") } } } catch (e: Exception) { emptyList() }
        val ids = names.mapNotNull { Regex("^(\\d{8}-\\d{6})\\.json$").find(it)?.groupValues?.get(1) }.sortedDescending().take(10)
        if (ids.isEmpty()) return "अभी तक GitHub पर कोई काम नहीं हुआ।"
        val have = names.toSet()
        val rows = ids.map { id ->
            if (resultPath(id).removePrefix("jobs/") !in have) return@map "✕ $id • नतीजा नहीं लिखा गया (रुका)"
            val (rc, rt) = call("GET", "https://api.github.com/repos/$MEM/contents/" + resultPath(id), gh)
            val o = if (rc == 200) try { JSONObject(String(Base64.decode(JSONObject(rt).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)) } catch (e: Exception) { null } else null
            historyRow(id, o)
        }
        return "पिछले GitHub काम (नए पहले):\n" + rows.joinToString("\n")
    }
    fun historyRow(id: String, o: JSONObject?): String {
        if (o == null) return "? $id • पढ़ा नहीं गया"
        val m = ((o.optLong("secs") + 59) / 60)
        val word = when (o.optString("state")) { "ready" -> "✔ पास"; "locked" -> "🔒 ताले ने रोका"; "limit" -> "✕ AI की सीमा"; "cancelled" -> "⏹ रोका"; "refused" -> "✕ मना"; else -> "✕ बदलाव नहीं बना" }
        val what = o.optString("summary").take(40)
        return "$word • " + id.takeLast(6) + (if (what.isNotBlank()) " • $what" else "") + (if (m > 0) " • $m मिनट" else "")
    }

    /** A line 7 days (or less) before the key ends; once a day. */
    fun expiryNote(p: android.content.SharedPreferences?, today: java.util.Date = java.util.Date()): String? {
        val e = p?.getString(KEY_EXP, null) ?: return null
        val d = try { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(e.take(10)) } catch (x: Exception) { null } ?: return null
        val days = ((d.time - today.time) / 86_400_000L).toInt()
        if (days > 7) return null
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(today)
        if (p.getString("ghjob_exp_told", "") == day) return null
        p.edit().putString("ghjob_exp_told", day).apply()
        return if (days < 0) "⚠ GitHub काम-चाबी (BK_JOB_TOKEN) की तारीख़ $e निकल चुकी है; GitHub वाले काम नहीं चलेंगे। नई चाबी बनाकर AppForge-AI में BK_JOB_TOKEN बदलें।"
        else "⚠ GitHub काम-चाबी (BK_JOB_TOKEN) $days दिन में ($e) ख़त्म होगी। उससे पहले नई चाबी बनाकर AppForge-AI में BK_JOB_TOKEN बदलें।"
    }
}
