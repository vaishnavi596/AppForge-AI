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
}
