package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainTest {
    private fun shown(t: String) = Plain.split(t).shown

    @Test fun buttonsAndDetailTravelInTheText() {
        val t = Plain.ask(Plain.more("✅ पास", "शाखा self/1"), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
        val p = Plain.split(t)
        assertEquals("✅ पास", p.shown); assertEquals("शाखा self/1", p.detail)
        assertEquals(listOf("✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द"), p.choices)
        assertEquals("✅ पास" + Plain.MORE + "शाखा self/1", Plain.noAsk(t))
        assertEquals(Plain.Parts("सादा", "", emptyList()), Plain.split("सादा"))
    }

    @Test fun waitingStatesSpeakPlainAndOfferButtons() {
        val p = SelfEdit.Pending("self/20261225-220010", "NT लाइन में None की जगह '-'", listOf("backend/server_report.py"), SelfEdit.BK)
        for ((t, n) in listOf(SelfEdit.stopped(p) to 3, SelfEdit.slow(p) to 2, SelfEdit.red(p) to 1)) {
            val s = Plain.split(t)
            assertFalse(s.shown, Plain.TECH.containsMatchIn(s.shown))
            assertTrue(s.shown, s.shown.contains("NT लाइन"))   // says which change it is
            assertEquals(n, s.choices.size)
            assertTrue(s.detail.contains("self/20261225-220010"))   // the fault can still be found
        }
        assertTrue(Plain.split(SelfEdit.red(p)).choices.any { it.second == "रद्द" })
    }

    @Test fun resumeLinesHaveNoBranchWord() {
        val j = SelfJob.Job("VIX ठीक करो", "VIX ठीक करो", 2, 1, "ci", "self/x", emptyList(), "", 3, System.currentTimeMillis())
        for (a in listOf(SelfJob.Act.REWRITE, SelfJob.Act.REWRITE_DROP_BRANCH, SelfJob.Act.WAIT_CI, SelfJob.Act.READY))
            assertFalse(SelfJob.line(j, a, "self/x"), Plain.TECH.containsMatchIn(SelfJob.line(j, a, "self/x")))
    }

    @Test fun cardNamesThePlaceInWords() {
        assertEquals("सर्वर की पूरी रिपोर्ट", Samjho.place("backend/server_report.py"))
        assertEquals("4G AI की चैट", Samjho.place("app/src/main/java/ai/appforge/mobile/core/ChatView.kt"))
    }
}
