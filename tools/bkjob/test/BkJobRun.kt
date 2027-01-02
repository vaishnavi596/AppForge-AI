package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File

/**
 * 2.74.0: the GitHub side of a BOT KING job (workflow .github/workflows/bk-job.yml). Started only by the owner's app with a job
 * number; the owner's words are read from the PRIVATE memory repo and never printed. Runs the same SelfEdit code as the phone:
 * the locks, the proof checks, its own self/ branch, BOT KING's own check, 3 tries. It never opens a PR and never merges:
 * the result file tells the phone, and 'लगाओ' there makes the draft as before.
 */
class BkJobRun {
    private val mem = MemorySync.REPO
    private var out0Target = "BK"
    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /** 2.75.0: the stage for the phone's strip (jobs/<id>.status.json): how many of the 5 stages are done, which try. Kept small. */
    private var lastStage = ""
    private fun stage(gh: String, id: String, done: Int, tryN: Int = 0, why: String = "") {
        val key = "$done/$tryN/$why"
        if (key == lastStage) return
        lastStage = key
        val url = "https://api.github.com/repos/$mem/contents/" + GhJob.statusPath(id)
        val (c, t) = SelfEdit.call("GET", url, gh)
        val old = if (c == 200) try { JSONObject(String(Base64.decode(JSONObject(t).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)) } catch (e: Exception) { JSONObject() } else JSONObject()
        val body = old.put("id", id).put("done", done).put("try", tryN).put("why", why).put("at", System.currentTimeMillis())
        val put = JSONObject().put("message", "job stage $id").put("content", b64(body.toString()))
        if (c == 200) put.put("sha", JSONObject(t).optString("sha"))
        SelfEdit.call("PUT", url, gh, put.toString())
    }

    /** Writes the result file once (a file already there is kept: a second start of the same number changes nothing). */
    private var repoOf = "vaishnavi596/volume-king"
    private fun writeResult(gh: String, id: String, o: JSONObject) {
        val url = "https://api.github.com/repos/$mem/contents/" + GhJob.resultPath(id)
        val (c, _) = SelfEdit.call("GET", url, gh)
        if (c == 200) {   // e.g. 'रोक दो' came first: keep that, and leave BOT KING as it was
            o.optString("branch").takeIf { it.startsWith("self/") }?.let { SelfEdit.call("DELETE", "https://api.github.com/repos/$repoOf/git/refs/heads/$it", gh) }
            println("BK  नतीजा पहले से लिखा है (शायद रोका गया), नया नहीं लिखा; बनी शाखा हटाई"); return
        }
        val (pc, _) = SelfEdit.call("PUT", url, gh, JSONObject().put("message", "job result $id").put("content", b64(o.toString())).toString())
        println("BK  नतीजा लिखा: " + o.optString("state") + " (HTTP $pc)")
        if (pc in 200..201) { File(System.getenv("RESULT_COPY") ?: "/tmp/bkjob-result.json").writeText(o.toString(1)); stage(gh, id, 5) }   // 2.75.0: no copy = the step fails, the run shows red
    }

    @Test fun run() {
        val id = System.getenv("JOB_ID") ?: return
        go(id, System.getenv("BK_JOB_TOKEN") ?: "", System.getenv("NVIDIA_API_KEY") ?: "", System.getenv("GEMINI_API_KEY") ?: "")
    }

    fun go(id: String, gh: String, nv: String, gem: String) {
        val t0 = System.currentTimeMillis()
        SelfEdit.writeGuard = { m, u, b -> SelfEdit.bkJobMayWrite(m, u, b) }
        if (!Regex("^\\d{8}-\\d{6}$").matches(id)) { println("BK  ग़लत नंबर, रुका"); return }
        if (gh.isBlank()) { println("BK  BK_JOB_TOKEN नहीं है: मालिक को GitHub में यह चाबी डालनी है। कुछ नहीं बदला।"); return }
        val (rc, _) = SelfEdit.call("GET", "https://api.github.com/repos/$mem/contents/" + GhJob.resultPath(id), gh)
        if (rc == 200) { println("BK  इस नंबर का नतीजा पहले से है, कुछ नहीं किया"); return }
        val (jc, jt) = SelfEdit.call("GET", "https://api.github.com/repos/$mem/contents/" + GhJob.jobPath(id), gh)
        val out = JSONObject().put("id", id)
        if (jc != 200) { println("BK  काम की फ़ाइल नहीं मिली (HTTP $jc)"); writeResult(gh, id, out.put("state", "failed").put("say", "❌ GitHub को काम की बात नहीं मिली। कुछ नहीं बदला।")); return }
        val job = JSONObject(String(Base64.decode(JSONObject(jt).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8))
        val req = job.optString("request"); val file = job.optString("file")
        // 2.80.0: all three apps; each with its own repo, its own check and the same write guard. On GitHub nothing is merged by itself.
        val tgt = when (job.optString("target", "BK")) { "APP" -> SelfEdit.APP; "TV" -> SelfEdit.TV; else -> SelfEdit.BK }
        repoOf = tgt.repo
        out0Target = job.optString("target", "BK")
        fun log(m: String) { val s = (System.currentTimeMillis() - t0) / 1000; println("BK  [${s}s] " + m.replace(req, "‹बात›").replace(Plain.MORE, " ⟦और⟧ ").replace("\n", " ⏎ ").take(300)) }
        log("काम $id मिला (बात निजी रेपो से, लॉग में नहीं)")
        stage(gh, id, 1)
        // the locks again on GitHub's side, whatever the phone sent
        val fileOk = file.isBlank() || (if (tgt === SelfEdit.BK) BkGuide.allowed(file, BkGuide.ALLOW) else tgt.prefixes.any { file.startsWith(it) })
        if (job.optString("target", "BK") !in setOf("BK", "APP", "TV") || (tgt === SelfEdit.BK && SelfEdit.ruleAsk(req)) || !fileOk) {
            log("🔒 रोका"); writeResult(gh, id, out.put("state", "locked").put("secs", 0)); return
        }
        SelfEdit.writeGuard = { m, u, b -> SelfEdit.jobMayWrite(m, u, b, tgt).also { ok -> if (!ok) println("BK  ⛔ रोका गया लिखना: $m " + u.substringAfter("api.github.com/repos/").substringBefore("?").take(120)) } }
        SelfEdit.noApply = true
        stage(gh, id, 2)
        AiClient.gemKey = gem
        SelfEdit.groqKey = ""; SelfEdit.orKey = ""
        SelfEdit.hintFile = file
        val branchFile = File(System.getenv("BRANCH_FILE") ?: "/tmp/bkjob-branch")
        val watch = Thread { try { while (true) { SelfEdit.pending?.branch?.let { branchFile.writeText(tgt.repo + " " + it) }; Thread.sleep(2000) } } catch (_: InterruptedException) {} }.apply { isDaemon = true; start() }
        val says = ArrayList<String>()
        SelfEdit.auto(gh, nv, req, tgt) { m ->
            says.add(m); log(m)
            Regex("कोशिश (\\d)/3").find(m)?.takeIf { m.startsWith("⏱") }?.let { stage(gh, id, 2, it.groupValues[1].toInt()) }
            if (m.startsWith("⏱ GitHub पर जाँच")) stage(gh, id, 3, Regex("कोशिश (\\d)").find(says.lastOrNull { it.contains("बनवा रहा") } ?: "")?.groupValues?.get(1)?.toInt() ?: 1)
        }
        watch.interrupt()
        val p = SelfEdit.pending
        val last = says.lastOrNull().orEmpty()
        val bad = p?.files?.filter { f -> if (tgt === SelfEdit.BK) !BkGuide.allowed(f, BkGuide.ALLOW) else tgt.prefixes.none { f.startsWith(it) } || f.startsWith(".github") }.orEmpty()
        val state = when {
            p != null && bad.isNotEmpty() -> "refused"
            p != null && last.startsWith("✅") -> "ready"
            says.any { SelfEdit.keyTrouble(Plain.split(it).detail) != null || it.contains("चाबी नहीं चली") } -> "limit"
            else -> "failed"
        }
        if (p != null && state != "ready") {   // only a green change stays; anything else leaves BOT KING as it was
            SelfEdit.call("DELETE", "https://api.github.com/repos/${p.target.repo}/git/refs/heads/" + p.branch, gh)
            log("शाखा हटाई")
        }
        out.put("target", out0Target).put("state", state).put("say", last).put("summary", p?.summary ?: "").put("branch", if (state == "ready") p?.branch ?: "" else "")
            .put("files", JSONArray(p?.files ?: emptyList<String>())).put("writer", Regex("लिखा: ([^•\\n]+)").find(says.joinToString("\n"))?.groupValues?.get(1)?.trim() ?: "")
            .put("secs", (System.currentTimeMillis() - t0) / 1000)
        writeResult(gh, id, out)
    }
}
