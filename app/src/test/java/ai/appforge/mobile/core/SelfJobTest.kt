package ai.appforge.mobile.core

import ai.appforge.mobile.core.SelfJob.Act
import org.junit.Assert.*
import org.junit.Test

/** 2.72.6: what happens when the phone goes off at each stage of a "बदलो:" job. */
class SelfJobTest {
    private val now = 1_800_000_000_000L
    private fun job(stage: String, branch: String = "", attempt: Int = 1) = SelfJob.Job("बॉट बदलो: NT लाइन में 'dNone' छपता है", "same", 2, attempt, stage, branch, listOf("backend/server_report.py"), "old->new", 6, now - 60_000)

    @Test fun roundTripKeepsEverything() {
        val j = job("ci", "self/20261225-213400", 2)
        assertEquals(j, SelfJob.fromJson(SelfJob.toJson(j)))
        assertNull(SelfJob.fromJson("not json")); assertNull(SelfJob.fromJson(null))
    }

    @Test fun a_whileTheAiWritesNoBranchYet_writesAgainOnce() {
        assertEquals(Act.REWRITE, SelfJob.plan(job("writing"), null, false, now))
    }

    @Test fun a2_branchNotedButHalfMade_isRemovedSoThereIsNeverASecondOne() {
        assertEquals(Act.REWRITE_DROP_BRANCH, SelfJob.plan(job("writing", "self/x"), null, true, now))
        assertEquals(Act.REWRITE, SelfJob.plan(job("writing", "self/x"), null, false, now))   // named but never made
    }

    @Test fun a3_pushedThenOffBeforeTheStageWasNoted_waitsForTheCheckInsteadOfWritingAgain() {
        assertEquals(Act.WAIT_CI, SelfJob.plan(job("writing", "self/x"), "self/x", true, now))
    }

    @Test fun b_afterThePushWhileTheCheckRuns_onlyWaits() {
        assertEquals(Act.WAIT_CI, SelfJob.plan(job("ci", "self/x"), "self/x", true, now))
        assertTrue(SelfJob.line(job("ci", "self/x"), Act.WAIT_CI, "self/x").contains("कोड लिखा ✓"))
        assertTrue(SelfJob.line(job("ci", "self/x"), Act.WAIT_CI, "self/x").contains("जाँच 6/45"))
    }

    @Test fun b2_redBranchRemovedThenOff_nextTryIsWritten() {
        assertEquals(Act.REWRITE, SelfJob.plan(job("ci", "self/x", 2), null, false, now))
    }

    @Test fun c_greenWaitingForLagao_onlyTellsTheOwner() {
        assertEquals(Act.READY, SelfJob.plan(job("green", "self/x"), "self/x", true, now))
        assertTrue(SelfJob.line(job("green", "self/x"), Act.READY, "self/x").contains("'लगाओ'"))
    }

    @Test fun d_draftMadeJobGone_nothingHappens() {
        assertEquals(Act.NONE, SelfJob.plan(null, null, false, now))
        assertEquals(Act.WAIT_CI, SelfJob.plan(null, "self/old", false, now))   // an older version's waiting change still carries on
    }

    @Test fun aDayOldJobIsNotRunAgain() {
        val old = job("writing").copy(at = now - SelfJob.MAX_AGE_MS - 1)
        assertEquals(Act.NONE, SelfJob.plan(old, null, false, now))
    }
}
