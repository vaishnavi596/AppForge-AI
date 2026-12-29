package ai.appforge.mobile.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.74.0: a BOT KING job handed to GitHub. */
class GhJobTest {
    @Test fun numberAndPrivateFile() {
        val id = GhJob.newId(1767000000000L)
        assertTrue(id, Regex("^\\d{8}-\\d{6}$").matches(id))
        assertEquals("jobs/$id.json", GhJob.jobPath(id))
        val j = GhJob.Job(id, "VIX लाइन में None", "backend/server_report.py", "handing", 5L)
        val b = GhJob.jobBody(j)
        assertEquals("BK", b.getString("target")); assertEquals("VIX लाइन में None", b.getString("request"))
        assertFalse(b.toString().contains("nvapi") || b.toString().contains("ghp_") || b.has("token"))
        assertEquals(j, GhJob.fromJson(GhJob.toJson(j)))
        assertNull(GhJob.fromJson("not json"))
    }

    @Test fun findsItsOwnRun() {
        val runs = """{"workflow_runs":[{"id":7,"display_title":"BOT KING काम 20261229-101010","status":"in_progress"},{"id":9,"display_title":"BOT KING काम 20261229-111111","status":"completed","conclusion":"cancelled"}]}"""
        assertEquals(9L, GhJob.runOf(runs, "20261229-111111")!!.getLong("id"))
        assertNull(GhJob.runOf(runs, "20261229-000000"))
    }

    @Test fun readyBecomesTheWaitingChangeWithButtons() {
        val r = JSONObject().put("id", "20261229-111111").put("state", "ready").put("secs", 480).put("branch", "self/20261229-111500")
            .put("summary", "VIX लाइन में None की जगह -").put("files", org.json.JSONArray().put("backend/server_report.py")).put("writer", "NVIDIA बड़ा")
            .put("say", Plain.ask(Plain.more("✅ BOT KING का बदलाव जाँच में पास: VIX लाइन…", "शाखा self/20261229-111500"), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द"))
        val (msg, p) = GhJob.outcome(r.toString())
        assertNotNull(p); assertEquals("self/20261229-111500", p!!.branch); assertTrue(p.target === SelfEdit.BK)
        val s = Plain.split(msg)
        assertTrue(s.shown, s.shown.startsWith("☁ GitHub पर काम पूरा हुआ (नंबर 111111, 8 मिनट)"))
        assertEquals(listOf("✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द"), s.choices)
        assertFalse(s.shown, Plain.TECH.containsMatchIn(s.shown))
    }

    @Test fun otherEndsSayWhatHappened() {
        assertNull(GhJob.outcome("""{"id":"20261229-111111","state":"locked"}""").second)
        assertTrue(GhJob.outcome("""{"id":"20261229-111111","state":"locked"}""").first.contains("🔒"))
        assertTrue(GhJob.outcome("""{"id":"20261229-111111","state":"cancelled"}""").first.contains("⏹"))
        assertTrue(GhJob.outcome("""{"id":"20261229-111111","state":"limit"}""").first.contains("सीमा"))
        assertTrue(GhJob.outcome("""{"id":"20261229-111111","state":"failed","say":""}""").first.contains("कुछ नहीं बदला"))
        assertTrue(GhJob.outcome("garbage").first.startsWith("⚠"))
    }

    @Test fun jobMayWriteOnlyItsOwnBranchAndResult() {
        val bk = "https://api.github.com/repos/vaishnavi596/volume-king/"
        val mem = "https://api.github.com/repos/vaishnavi596/4g-ai-memory/contents/"
        fun w(m: String, u: String, b: String? = null) = SelfEdit.bkJobMayWrite(m, u, b)
        assertTrue(w("GET", bk + "git/ref/heads/pilot/v1-pure-original-clone-phone-20261120"))
        assertTrue(w("POST", bk + "git/refs", """{"ref":"refs/heads/self/20261229-174100","sha":"a"}"""))
        assertTrue(w("PUT", bk + "contents/backend/server_report.py", """{"branch":"self/20261229-174100","content":"x"}"""))
        assertTrue(w("DELETE", bk + "git/refs/heads/self/20261229-174100"))
        assertTrue(w("PUT", mem + "jobs/20261229-174059.result.json", """{"content":"x"}"""))
        assertTrue(w("PUT", mem + "memory/selfedit-log.md", """{"content":"x"}"""))
        // the release branch, other branches, workflows, pull requests, merges, other repos: all refused
        assertFalse(w("PUT", bk + "contents/backend/server_report.py", """{"branch":"pilot/v1-pure-original-clone-phone-20261120","content":"x"}"""))
        assertFalse(w("PUT", bk + "contents/backend/server_report.py", """{"content":"x"}"""))
        assertFalse(w("POST", bk + "git/refs", """{"ref":"refs/heads/pilot/v1-pure-original-clone-phone-20261120","sha":"a"}"""))
        assertFalse(w("PATCH", bk + "git/refs/heads/pilot/v1-pure-original-clone-phone-20261120", """{"sha":"a","force":true}"""))
        assertFalse(w("PATCH", bk + "git/refs/heads/self/20261229-174100", """{"sha":"a"}"""))
        assertFalse(w("DELETE", bk + "git/refs/heads/pilot/v1-pure-original-clone-phone-20261120"))
        assertFalse(w("DELETE", bk + "git/refs/heads/self/../pilot"))
        assertFalse(w("PUT", bk + "contents/.github/workflows/x.yml", """{"branch":"self/20261229-174100","content":"x"}"""))
        assertFalse(w("POST", bk + "pulls", """{"head":"self/20261229-174100","base":"pilot/v1-pure-original-clone-phone-20261120"}"""))
        assertFalse(w("POST", bk + "merges", """{"head":"self/20261229-174100","base":"pilot/v1-pure-original-clone-phone-20261120"}"""))
        assertFalse(w("PUT", "https://api.github.com/repos/vaishnavi596/AppForge-AI/contents/x", """{"branch":"self/20261229-174100"}"""))
        assertFalse(w("PUT", mem + "jobs/20261229-174059.json", """{"content":"x"}"""))
        assertFalse(w("PUT", bk + "contents/backend/x.py", "not json"))
        // and the guard really stops the call before it leaves
        SelfEdit.writeGuard = { m, u, b -> SelfEdit.bkJobMayWrite(m, u, b) }
        try { assertEquals(403, SelfEdit.call("PATCH", bk + "git/refs/heads/pilot/v1-pure-original-clone-phone-20261120", "t", "{}").first) }
        finally { SelfEdit.writeGuard = null }
    }
}
