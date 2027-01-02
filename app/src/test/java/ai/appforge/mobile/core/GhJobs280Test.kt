package ai.appforge.mobile.core

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 2.80.0: all three apps' changes on GitHub, several jobs at once, the same guard for each app, nothing merged by itself. */
class GhJobs280Test {
    private val now = System.currentTimeMillis()

    @Test fun oldSingleJobIsReadIntoTheList() {
        val p = RealPrefs()
        p.edit().putString(GhJob.KEY, GhJob.toJson(GhJob.Job("20270102-100000", "VIX ठीक करो", "", "sent", now))).apply()
        val l = GhJob.jobs(p)
        assertEquals(1, l.size); assertEquals("BK", l[0].t)
        assertEquals("20270102-100000", GhJob.current(p)?.id)
    }

    @Test fun jobKeepsItsAppAndRetry() {
        val j = GhJob.fromJson(GhJob.toJson(GhJob.Job("20270102-100001", "याद 2000", "", "handing", now, t = "APP", retry = 1)))!!
        assertEquals("APP", j.t); assertEquals(1, j.retry)
        assertEquals("APP", GhJob.jobBody(j).optString("target"))
        assertEquals("4G AI", GhJob.appName("APP")); assertEquals("TV ऐप", GhJob.appName("TV")); assertEquals("BOT KING", GhJob.appName("BK"))
    }

    @Test fun readyResultKeepsTheTarget() {
        val r = JSONObject().put("id", "20270102-100002").put("state", "ready").put("target", "APP").put("branch", "self/20270102-100500").put("summary", "याद 2000")
            .put("files", org.json.JSONArray().put("app/src/main/java/ai/appforge/mobile/core/Notebook.kt"))
        val (msg, p) = GhJob.outcome(r.toString())
        assertSame(SelfEdit.APP, p!!.target)
        assertTrue(msg.contains("लगाओ"))
    }

    @Test fun guardForEachApp() {
        val app = "https://api.github.com/repos/vaishnavi596/AppForge-AI/"
        val b = JSONObject().put("branch", "self/20270102-101010").toString()
        assertTrue(SelfEdit.jobMayWrite("PUT", app + "contents/app/src/main/java/ai/appforge/mobile/core/Notebook.kt", b, SelfEdit.APP))
        assertFalse(SelfEdit.jobMayWrite("PUT", app + "contents/.github/workflows/android-build.yml", b, SelfEdit.APP))
        assertFalse(SelfEdit.jobMayWrite("PUT", app + "contents/tools/bkjob/test/BkJobRun.kt", b, SelfEdit.APP))   // outside the app's code folder
        assertFalse(SelfEdit.jobMayWrite("PUT", app + "contents/app/src/main/java/ai/appforge/mobile/core/Notebook.kt", JSONObject().put("branch", "main").toString(), SelfEdit.APP))
        assertFalse(SelfEdit.jobMayWrite("POST", app + "merges", "{}", SelfEdit.APP))
        assertFalse(SelfEdit.jobMayWrite("POST", app + "pulls", "{}", SelfEdit.APP))
        assertTrue(SelfEdit.jobMayWrite("POST", app + "git/refs", JSONObject().put("ref", "refs/heads/self/20270102-101010").toString(), SelfEdit.APP))
        // a 4G AI job cannot write BOT KING, and the other way round
        assertFalse(SelfEdit.jobMayWrite("POST", "https://api.github.com/repos/vaishnavi596/volume-king/git/refs", JSONObject().put("ref", "refs/heads/self/20270102-101010").toString(), SelfEdit.APP))
        assertFalse(SelfEdit.jobMayWrite("POST", app + "git/refs", JSONObject().put("ref", "refs/heads/self/20270102-101010").toString(), SelfEdit.BK))
        // the old BOT KING guard is unchanged
        assertTrue(SelfEdit.bkJobMayWrite("PUT", "https://api.github.com/repos/vaishnavi596/volume-king/contents/backend/server_report.py", b))
        assertFalse(SelfEdit.bkJobMayWrite("PUT", "https://api.github.com/repos/vaishnavi596/volume-king/contents/.github/x.yml", b))
    }

    @Test fun githubFirstByDefaultAndSwitchable() {
        val p = RealPrefs()
        assertTrue(GhJob.on(p))
        GhJob.setOn(p, false); assertFalse(GhJob.on(p))
    }

    @Test fun listShowsTheWaitingJobAndTheSwitch() {
        val p = RealPrefs()
        p.edit().putString(GhJob.LIST, org.json.JSONArray().put(JSONObject(GhJob.toJson(GhJob.Job("20270102-100003", "होम पर कार्ड", "", "handing", now - 120_000, t = "BK")))).toString()).apply()
        val t = GhJob.listText("", p)
        assertTrue(t.contains("नेट मिलते ही जाएगा")); assertTrue(t.contains("फ़ोन पर चलाओ"))
    }
}
