package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.61.0 */
class ReportReadTest {
    @Test fun pastedDoctorReportGetsNoKeywordRule() {
        val doctor = "डॉक्टर रिपोर्ट 21 Dec 21:20\nसर्वर: चालू\nअपडेट: WAITING_FOR_CI\nफ़ीड: ठीक\nगलती: नहीं\nRAM: 180 MB"
        assertTrue(Playbook.pasted(doctor))
        assertNull(Playbook.answer(doctor))
        assertFalse(Playbook.pasted("सर्वर अपडेट नहीं लगा"))
    }

    @Test fun shrinkKeepsNewestReadsWhole() {
        val m = JSONArray()
        m.put(JSONObject().put("role", "user").put("content", "सवाल"))
        repeat(6) { i -> m.put(JSONObject().put("role", "tool").put("content", ("x$i").repeat(10000))) }
        assertTrue(Agent.fit(m, 90_000))
        var total = 0
        for (i in 0 until m.length()) total += m.getJSONObject(i).getString("content").length
        assertTrue("total $total", total <= 90_000)
        assertEquals(20000, m.getJSONObject(6).getString("content").length)
        assertTrue(m.getJSONObject(1).getString("content").contains("छोटा किया"))
        assertFalse(Agent.fit(JSONArray().put(JSONObject().put("role", "user").put("content", "छोटा")), 90_000))
    }

    @Test fun geminiTriesOtherModelsOnQuota() {
        val f = AiClient.gemQuotaFallback("gemini-flash-latest")
        assertEquals(3, f.size)   // 2.62.0 list has four, the used one is left out
        assertFalse(f.contains("gemini-flash-latest"))
    }

    @Test fun degradedNvidiaHasABackupAndGeminiSkipsClosedModels() {
        assertTrue(AiClient.nvQualityLane().contains(AiClient.NV_BACKUP))
        assertTrue(AiClient.gemTryOther("मॉडल नहीं मिला/आपकी चाबी पर चालू नहीं (gemini-2.5-flash is no longer available)"))
        assertTrue(AiClient.gemTryOther("AI सेवा की गड़बड़ी 503 (high demand)"))
        assertFalse(AiClient.gemTryOther("चाबी नहीं चली"))
        assertEquals("gemini-3.5-flash-lite", AiClient.gemQuotaFallback("gemini-flash-latest").first())
        assertFalse(AiClient.gemQuotaFallback("x").any { it.contains("2.5") })
    }

    @Test fun doctorCopyCountsAsAPastedReport() {
        val doctor = "डॉक्टर रिपोर्ट 21 Dec 23:10\nसर्वर: चालू\nअपडेट: UP_TO_DATE\nवॉचलिस्ट: 36 नाम\nटोकन: 13 घंटे बाक़ी"
        assertTrue(Bk1.pasted(doctor))
        assertFalse(Bk1.pasted("BOT KING सर्वर ठीक चल रहा है क्या? बताइए"))
    }

    @Test fun reportDigestKeepsWarningsAndStaysShort() {
        val sb = StringBuilder("BOT KING V3 • पूरी रिपोर्ट\n== हिसाब ==\n")
        repeat(3000) { sb.append("सामान्य पंक्ति $it बिना किसी बात के\n") }
        sb.append("⚠ फ़ीड 20 मिनट पुरानी\nछोटी रिपोर्ट: BK1 d=1221-1510 F=900/1200 qt=0 e=429\n")
        val d = LongRead.reportDigest(sb.toString())
        assertTrue(d.length < 16000)
        assertTrue(d.contains("⚠ फ़ीड 20 मिनट पुरानी") && d.contains("BK1 d=1221-1510") && d.contains("== हिसाब =="))
        assertFalse(d.contains("सामान्य पंक्ति 2000 "))
    }

    @Test fun longPasteIsAStrip() {
        val long = (1..60).joinToString("\n") { "लाइन $it: सर्वर ठीक" }
        assertTrue(Bubble.isLongPaste(long))
        assertFalse(Bubble.isLongPaste("छोटा सवाल"))
        assertTrue(Bubble.pasteTitle(long).contains("60 लाइनें"))
        assertEquals(2, Bubble.preview(long).lines().size)
    }

    @Test fun geminiLimitSaysWhichOne() {
        val day = """{"error":{"code":429,"details":[{"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}"""
        val min = """{"error":{"code":429,"details":[{"violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}]}]}}"""
        assertTrue(AiClient.quotaKind(day).contains("दिन"))
        assertTrue(AiClient.quotaKind(min).contains("मिनट"))
        assertTrue(AiClient.gemTryOther(AiClient.quotaKind(day)))
    }

    @Test fun cLinesAreShadowBlocksNotStrategies() {
        val rep = "SH|शैडो जाँच\nC6 17 सौदे -2858\nC7 4 सौदे +120"
        assertTrue(Bk1.cLegend(rep).contains("शैडो रोकें"))
        assertEquals("", Bk1.cLegend("सर्वर: चालू\nRAM: 180"))
        assertEquals(1, Bk1.cMisread("C6 स्ट्रैटजी ने सीमा घटाई").size)
        assertTrue(Bk1.cMisread("C6 असली होती तो 17 सौदे रुकते").isEmpty())
    }

    @Test fun decidedItemsAreNotSuggestedAgain() {
        assertEquals(3, Bk1.staleAdvice("1. 11:15-12:15 वाली रोक फिर चालू करें\n2. 429 पर रुककर दोबारा कोशिश बाक़ी है\n3. KC लाइन से साफ़ है कि कोई रोक असरदार नहीं").size)
        assertTrue(Bk1.staleAdvice("सिस्टम ठीक है, 429 एक बार आया").isEmpty())
        assertTrue(Bk1.C_LEGEND.contains("KC"))
    }

    @Test fun staleLinesLeaveTheAnswer() {
        val (t, why) = Bk1.dropStale("सिस्टम ठीक है।\n- 429 पर रुककर दोबारा कोशिश अभी बाक़ी है (मेमोरी से)\nस्टॉप 7% सही है।")
        assertEquals(1, why.size)
        assertFalse(t.contains("429"))
        assertTrue(t.contains("सिस्टम ठीक है") && t.contains("स्टॉप 7%"))
        assertTrue(Bk1.staleNote("याद: 429 backoff लंबित है"))
        assertFalse(Bk1.staleNote("याद: Dhan टोकन रोज़ बनता है"))
    }

    @Test fun twentyTwoDecSlipsAreCaught() {
        assertEquals(1, Bk1.dropStale("- dhan_ws.py में बैकऑफ और रिट्राई जोड़ें\nबाक़ी ठीक").second.size)
        assertTrue(Bk1.dropStale("429 का सुधार (रुककर दोबारा) 21 दिसंबर को लग चुका है").second.isEmpty())
        assertEquals(1, Bk1.dropStale("anmol_guard मोड बंद कर दें").second.size)
        val rep = "CT|anmol_guard|net -36.2|maxDD -45.11|eq 6463.8"
        assertTrue(Bk1.unitAndNameSlips("maxDD 45.11% बहुत ज़्यादा है", rep).isNotEmpty())
        assertTrue(Bk1.unitAndNameSlips("C5 (बीच-ज़ोन) सबसे असरदार", "").isNotEmpty())
        assertTrue(Bk1.unitAndNameSlips("C4 (बीच-ज़ोन) सबसे असरदार", "").isEmpty())
        assertTrue(Bk1.cryptoLegend(rep).contains("डॉलर"))
        assertTrue(Bk1.cLegend("SH|शैडो\nC4 9 सौदे +3500\nC7 4 सौदे +900\nKC|शैडो|नाम 4").contains("C4 9 सौदे +3500"))
    }

    @Test fun twentyTwoDecEveningSlips() {
        val a = "VOL वोट नहीं करता।\n- VOL का वज़न घटा दें\n- C6 को अभी लाइव कर दें\n- sudo systemctl restart botking\nC6 असली होती तो 17 सौदे रुकते"
        val (t, why) = Bk1.dropStale(a, "अपडेट: UP_TO_DATE\nसर्वर: चालू")
        assertEquals(3, why.size)
        assertTrue(t.contains("C6 असली होती तो"))
        assertFalse(t.contains("systemctl"))
        assertTrue(Bk1.unitAndNameSlips("anmol_guard maxDD -45% है", "").isNotEmpty())
        assertTrue(Bubble.guessFlagged("1. x\n2. y\n\nभरोसा: कम — कोड नहीं पढ़ा"))
        assertFalse(Bubble.guessFlagged("1. x\n2. y\n\nभरोसा: ऊँचा"))
    }
}
