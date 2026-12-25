package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test

class SelfEditLockTest {
    @Test fun allowListOnly() {
        assertTrue(BkGuide.allowed("backend/server_report.py"))
        assertTrue(BkGuide.allowed("src/v3_morning_page.py"))
        assertFalse(BkGuide.allowed("backend/auto_bot.py"))                 // trade rules
        assertFalse(BkGuide.allowed("src/main.py"))
        assertFalse(BkGuide.allowed("backend/new_file.py"))                 // a new file is locked by default
        assertFalse(BkGuide.allowed("ops/botking_autoupdate.sh"))
    }

    @Test fun pathTricksAreLocked() {
        assertFalse(BkGuide.allowed("backend/../backend/auto_bot.py"))
        assertFalse(BkGuide.allowed("./backend/server_report.py"))
        assertFalse(BkGuide.allowed("/backend/server_report.py"))
        assertFalse(BkGuide.allowed("backend//server_report.py"))
        assertFalse(BkGuide.allowed("backend\\server_report.py"))
        assertFalse(BkGuide.allowed("Backend/server_report.py"))
        assertFalse(BkGuide.allowed("backend/server_report.py "))
        assertFalse(BkGuide.allowed("backend/server_report.py\n"))
        assertFalse(BkGuide.allowed("backend/server_report.py.bak"))       // a rename is another file
    }

    @Test fun hindiWordsStayWhole() {
        val w = SelfEdit.words("रिपोर्ट की WS लाइन में 'hटाNone' छपता है")
        assertTrue(w.toString(), w.contains("रिपोर्ट"))
        assertTrue(w.toString(), w.contains("लाइन"))
        assertTrue(w.toString(), w.contains("None"))
        assertTrue(w.toString(), w.any { it.contains("hटा") })
    }

    @Test fun proofNearTheLine() {
        val f = (1..60).joinToString("\n") { "x$it = $it" } + "\nreturn \"hटा%s\" % x.get(\"unsubs\", 0)\n" + (1..60).joinToString("\n") { "y$it = $it" }
        assertTrue(SelfEdit.nearLine(f, "return \"hटा%s\" % x.get(\"unsubs\", 0)", "x.get(\"unsubs\", 0)"))
        assertFalse(SelfEdit.nearLine(f, "return \"hटा%s\" % x.get(\"unsubs\", 0)", "x5 = 5"))
        assertFalse(SelfEdit.nearLine(f, "this line is not in the file", "x60 = 60"))
    }
}
