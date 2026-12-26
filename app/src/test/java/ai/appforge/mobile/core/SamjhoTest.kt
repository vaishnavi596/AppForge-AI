package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamjhoTest {
    private fun got(app: String, kind: String, file: String, req: String = "रिपोर्ट की लाइन में 'x None' छपता है। '-' आए। सिर्फ़ यही ठीक करो।") =
        Samjho.Got(app, kind, file, "None छपता है", "'-' दिखे", req, "", "", "none")

    @Test fun spokenChangeGoesToTheIntentStep() {
        assertTrue(Samjho.workish("रिपोर्ट में कैंडल वाली लाइन में फाइल None सेकंड लिखा आ रहा है वो सही करना है"))
        assertTrue(Samjho.workish("4G में जो कॉपी वाला बटन है वो थोड़ा बड़ा कर दो"))
        assertTrue(Samjho.workish("यूट्यूब पर जो अपडेट डाला था वो लगा कि नहीं देख लो"))
        assertFalse(Samjho.workish("बोट आज कितना कमाया"))
        assertFalse(Samjho.workish("हाँ"))
    }

    @Test fun tradeRulesAreLockedBeforeAnyAi() {
        assertTrue(Samjho.ruleFirst("स्टॉप लॉस को 7 से 10 कर दो"))
        assertFalse(Samjho.ruleFirst("रिपोर्ट में None आता है ठीक कर दो"))
    }

    @Test fun theAppChecksWhatTheAiSays() {
        assertEquals("locked", Samjho.check(got("BK", "change", "src/main.py"), "होम पेज ठीक करो", setOf("src/main.py")).kind)
        assertEquals("locked", Samjho.check(got("BK", "change", "backend/server_report.py", "स्टॉप 7 से 10 करो"), "x", emptySet()).kind)
        assertEquals("change", Samjho.check(got("BK", "change", "backend/server_report.py"), "रिपोर्ट ठीक करो", setOf("backend/server_report.py")).kind)
        assertEquals("ask", Samjho.check(got("BK", "change", ""), "कुछ ठीक करो", emptySet()).kind)
        assertEquals("ask", Samjho.check(got("BK", "change", "backend/server_report.py", ""), "x", emptySet()).kind)
        assertEquals("question", Samjho.check(got("BK", "question", ""), "x", emptySet()).kind)   // a question never becomes a change
    }

    @Test fun searchWordsTurnSpokenNoneIntoWhatTheCodePrints() {
        val w = Samjho.searchWords("रिपोर्ट में RAM None MB आता है और ऊपर hटा None भी आता है")
        assertTrue(w.toString(), "hटा%s" in w)
        assertTrue(w.toString(), "%sMB" in w)
        assertFalse(w.toString(), "भाई" in Samjho.searchWords("भाई वो रिपोर्ट"))
    }

    @Test fun codeSearchFindsThePrintingLine() {
        val files = mapOf(
            "backend/server_report.py" to "x = 1\n    lines.append(\"India VIX: %s\" % ((\"%s (बदलाव %s%%) • %s सेकंड पुराना\" % (a, b, c))))\n    lines.append(\"भाव: %s नाम\" % n)\n",
            "backend/other.py" to "# VIX बदलाव note\nprint('nothing')\n",
            "tests/test_x.py" to "assert 'VIX बदलाव None' in line\n")
        val h = Samjho.codeHits(files, "रिपोर्ट में VIX वाला लाइन में बदलाव None परसेंट लिखा आता है")
        assertEquals("backend/server_report.py", h.first().file)
        assertEquals(2, h.first().line)
        assertTrue(h.none { it.file.startsWith("tests/") })
    }

    @Test fun wordMemoryLearnsShowsAndForgets() {
        Samjho.learned.clear()
        Samjho.learn("ऊपर वाला पैसा वाला हिस्सा", "क्रिप्टो पेज का कुल फ़ंड वाला कार्ड")
        assertTrue(Samjho.hints("ऊपर वाला पैसा वाला हिस्सा बड़ा करो").first().contains("क्रिप्टो पेज का कुल फ़ंड"))
        assertTrue(Samjho.memText().contains("1. 'ऊपर वाला पैसा वाला हिस्सा'"))
        assertEquals(true to 1, Samjho.memAsk("शब्द-याद हटाओ 1"))
        assertEquals(true to null, Samjho.memAsk("शब्द याद"))
        assertNull(Samjho.memAsk("शब्द याद करो कि कल मीटिंग है"))
        assertTrue(Samjho.forget(1)); assertFalse(Samjho.forget(1))
        assertTrue(Samjho.learned.isEmpty())
    }

    @Test fun aMisheardWordIsAHintNotARule() {
        val h = Samjho.hints("यूट्यूब पर अपडेट लगा कि नहीं")
        assertTrue(h.any { it.contains("GitHub") && it.contains("YouTube भी हो सकता") })
    }

    @Test fun theCardAsksBeforeAnyCode() {
        val c = Samjho.card(got("BK", "change", "backend/server_report.py"))
        assertTrue(c, c.startsWith("🧭 मैंने यह समझा: BOT KING • सर्वर की पूरी रिपोर्ट"))
        assertTrue(c.contains("शुरू करूँ?"))
    }

    @Test fun parseNeedsAKnownKind() {
        assertNull(Samjho.parse("{\"kind\":\"maybe\"}"))
        assertEquals("ask", Samjho.parse("ok {\"app\":\"bk\",\"kind\":\"ask\",\"question\":\"कौन सी लाइन?\"} done")!!.kind)
    }
}

class SamjhoQuoteTest {
    @Test fun quotedCodeTextBecomesWhatTheOwnerSees() {
        assertEquals("India VIX लाइन में 'बदलाव None%' छपता है।", Samjho.cleanQuote("India VIX लाइन में 'बदलाव %s%%' छपता है।"))
        assertEquals("'dNone nNone' छपता है", Samjho.cleanQuote("'d%s n%s' छपता है"))
        assertEquals("'कुल None बार'", Samjho.cleanQuote("'कुल %d बार'"))
    }
}

class SamjhoFindTest {
    @Test fun spokenSpacesAroundNoneStillFindTheFile() {
        val r = SelfEdit.rankByPhrases(mapOf("backend/server_report.py" to "x = \"RAM %sMB\" % m"), SelfEdit.phrases("लाइन में 'RAM None MB' छपता है"))
        assertEquals("backend/server_report.py", r.firstOrNull()?.first)
    }
}
