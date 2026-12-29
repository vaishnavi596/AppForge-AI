package ai.appforge.mobile.core

import org.json.JSONObject
import org.junit.Test
import java.io.File

/**
 * TRIAL ONLY (branch trial/bkjob, never merged): the shape of a BOT KING job that runs wholly on GitHub.
 * In: only a job id (the job's text would sit in the private memory repo; here a file stands in for it).
 * Out: one result file the app would read when it opens. The owner's words are never printed in the log.
 * Writes to BOT KING are faked (the bench has no write key); BOT KING's own check runs on the changed copy.
 */
class BkJob {
    @Test fun run() {
        val id = System.getenv("JOB_ID") ?: return
        val rj = RealJob(); rj.t0 = System.currentTimeMillis()
        val job = JSONObject(File(System.getenv("TOOLS")!!, "jobs/$id.json").readText())
        val req = job.getString("request")
        val out = JSONObject().put("id", id)
        fun log(m: String) { val s = (System.currentTimeMillis() - rj.t0) / 1000; println("BK  [${s}s] " + m.replace(req, "‹आपकी बात›").replace(Plain.MORE, " ⟦और⟧ ").replace("\n", " ⏎ ").take(400)) }
        log("काम मिला: $id (बात निजी जगह से पढ़ी, लॉग में नहीं)")
        // the lock again on GitHub's side, whatever the phone sent
        if (SelfEdit.ruleAsk(req) || !BkGuide.allowed(job.optString("file"), BkGuide.ALLOW).let { it || job.optString("file").isBlank() }) {
            out.put("state", "locked").put("say", "🔒 यह सौदे के नियम जैसा बदलाव है, GitHub पर भी नहीं होता। कुछ नहीं बदला।")
            log("🔒 GitHub पर भी रोका"); File(System.getenv("OUT")!!).writeText(out.toString(1)); return
        }
        SelfEdit.callHook = { m, u, b, a -> rj.fake(m, u, b, a) }
        SelfEdit.filesHook = { t -> rj.files(t) }
        val prefs = RealJob.MemPrefs(); SelfEdit.restore(prefs)
        SelfEdit.hintFile = job.optString("file")
        val says = ArrayList<String>()
        SelfEdit.auto("fake", System.getenv("NVIDIA_API_KEY") ?: "", req, SelfEdit.BK) { m -> says.add(m); log("📱 " + m) }
        val ch = SelfEdit.pending?.let { rj.branches[it.branch] } ?: emptyMap()
        // only the allowed files, only a self/ branch, never a merge
        val bad = ch.keys.filter { !BkGuide.allowed(it, BkGuide.ALLOW) }
        out.put("state", if (ch.isEmpty()) "failed" else if (bad.isNotEmpty()) "refused" else "ready")
            .put("branch", SelfEdit.pending?.branch ?: "").put("say", says.lastOrNull() ?: "").put("files", ch.keys.joinToString())
            .put("judge", if (ch.isEmpty()) "-" else rj.judge(ch, "test_4gai_vix_none.py"))
            .put("secs", (System.currentTimeMillis() - rj.t0) / 1000)
        log("नतीजा: " + out.optString("state") + " • जज " + out.optString("judge") + " • " + out.optLong("secs") + "s")
        File(System.getenv("OUT")!!).writeText(out.toString(1))
    }
}
