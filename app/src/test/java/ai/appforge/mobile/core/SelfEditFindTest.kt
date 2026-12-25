package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test

class SelfEditFindTest {
    @Test fun phrasesFromComplaintAndRedCheck() {
        val p = SelfEdit.phrases("Demo पेज पर \"हेज 8 औसत\" और \"4 घंटे की चाल\" '—' दिखाते हैं। E   AssertionError: … the rule said: 'सोने का असली भाव पुराना: नया सौदा नहीं'")
        assertTrue(p.contains("हेज 8 औसत")); assertTrue(p.contains("4 घंटे की चाल")); assertTrue(p.contains("सोने का असली भाव पुराना: नया सौदा नहीं"))
        assertFalse(p.contains("—"))
    }

    @Test fun rankSkipsTestsAndPutsMostMatchesFirst() {
        val files = mapOf(
            "tests/test_x.py" to "'सोने का असली भाव पुराना' हेज 8 औसत",
            "src/page.py" to "label('हेज 8 औसत')",
            "backend/rules.py" to "note = 'सोने का असली भाव पुराना: नया सौदा नहीं'  # हेज 8 औसत")
        val r = SelfEdit.rankByPhrases(files, listOf("हेज 8 औसत", "सोने का असली भाव पुराना: नया सौदा नहीं"))
        assertEquals(listOf("backend/rules.py", "src/page.py"), r.map { it.first })
    }

    @Test fun quotedNoneOutputFindsTheFormatString() {
        val r = SelfEdit.rankByPhrases(mapOf("backend/server_report.py" to "\"W3|RAM %sMB|\" % x"), SelfEdit.phrases("W3 लाइन में 'RAM NoneMB' छपता है"))
        assertEquals("backend/server_report.py", r.single().first)
    }
}
