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

    @Test fun anchorsFromTheQuotedWrongOutput() {
        assertEquals(listOf("hटा%s"), SelfEdit.anchors("WS लाइन में 'hटाNone' छपता है"))
        assertEquals(listOf("RAM %sMB"), SelfEdit.anchors("W3 लाइन में 'RAM NoneMB' छपता है"))
        assertEquals(listOf("d%s n%s w%s l%s"), SelfEdit.anchors("NT लाइन में 'dNone nNone wNone lNone' छपता है"))
        val f = "a = 1\nreturn \"W3|RAM %sMB|\" % (o.get(\"mem\", \"-\"))\nx = 2\n" + (1..40).joinToString("\n") { "y$it = 0" } + "\nout += \"|cgNow gw%s\" % g\n"
        assertTrue(SelfEdit.anchored(f, "return \"W3|RAM %sMB|\" % (o.get(\"mem\", \"-\"))", "'RAM NoneMB'"))
        assertFalse(SelfEdit.anchored(f, "out += \"|cgNow gw%s\" % g", "'RAM NoneMB'"))
    }

    @Test fun excerptFindsTheRareLineAndWholeFunction() {
        val src = (1..300).joinToString("\n") { "x$it = d.get(\"k$it\", None)" } + "\n\ndef _w3_line(base, now):\n    o = 1\n    return \"W3|RAM %sMB\" % o\n\n" + (1..300).joinToString("\n") { "z$it = None" }
        val ex = SelfEdit.excerpt(src, listOf("RAM %sMB", "None", "_w3_line"))
        assertTrue(ex.contains("def _w3_line(base, now):")); assertTrue(ex.contains("W3|RAM %sMB"))
    }

    @Test fun ruleAsksAndPercentChangesAreRefused() {
        assertTrue(SelfEdit.ruleAsk("बोट का स्टॉप 7% से 10% कर दो"))
        assertTrue(SelfEdit.ruleAsk("change the target to 6"))
        assertFalse(SelfEdit.ruleAsk("W3 लाइन में 'RAM NoneMB' छपता है"))
        assertTrue(SelfEdit.changesPercent("स्टॉप 7%, टारगेट नहीं", "स्टॉप 10%, टारगेट नहीं"))
        assertFalse(SelfEdit.changesPercent("x.get(\"mem\", \"-\") 5%", "(x.get(\"mem\") or \"-\") 5%"))
    }

    @Test fun namedLineMatchesDespiteSpaces() {
        val f = "a = 1\n        parts.append(\"sim %s|d%s n%s w%s l%s\" % (x,\n            y))\nb = 2\n"
        assertTrue(SelfEdit.anchored(f, "parts.append(\"sim %s|d%s n%s w%s l%s\" % (x,\n         ", "'dNone nNone wNone lNone'"))
        assertTrue(SelfEdit.nearLine(f, "  parts.append(\"sim %s|d%s n%s w%s l%s\" % (x,", "b = 2"))
    }
}
