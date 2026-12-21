package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FixAgentTest {
    private val list = """{"total_count":2,"workflow_runs":[
        {"id":22,"created_at":"2026-12-21T10:25:10Z","status":"completed","conclusion":"success"},
        {"id":11,"created_at":"2026-12-17T10:40:53Z","status":"completed","conclusion":"success"}]}"""

    @Test fun findsTheRunInGithubsRealList() {
        val t0 = java.time.Instant.parse("2026-12-21T10:25:09Z").toEpochMilli()
        val r = FixAgent.matchRun(list, t0, 0L)
        assertNotNull(r)
        assertEquals(22L, r!!.optLong("id"))
        assertEquals(11L, FixAgent.matchRun(list, 0L, 11L)!!.optLong("id"))
        assertNull(FixAgent.matchRun(list, java.time.Instant.parse("2026-12-22T00:00:00Z").toEpochMilli(), 0L))
    }

    @Test fun readsAHeldNote() {
        val h = FixAgent.heldParts("self/fix-1 | याददाश्त बदली | A.kt | HELD: कोड बदला पर नया टेस्ट नहीं जुड़ा")
        assertEquals("self/fix-1", h!!.first)
        assertEquals("याददाश्त बदली", h.second)
        assertEquals("कोड बदला पर नया टेस्ट नहीं जुड़ा", h.third)
        assertNull(FixAgent.heldParts("self/fix-1 | x | A.kt | MERGED"))
    }
}
