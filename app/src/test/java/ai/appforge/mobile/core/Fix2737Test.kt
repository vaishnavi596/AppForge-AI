package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.73.7: faults found by the 29 Dec bench run of the phone's real BOT KING path. */
class Fix2737Test {
    private val file = "def x():\n    vx = s.get('vix') or {}\n" +
        "    lines.append(\"India VIX: %s\" % ((\"%s (बदलाव %s%%) • %s सेकंड पुराना\" % (vx.get(\"ltp\"), vx.get(\"chg\"), int(now - vx[\"at\"]))) if vx.get(\"at\") else \"डेटा नहीं (Dhan आईडी/सत्र जाँचें)\"))\n" +
        "    a = 1\n    b = 2\n    c = 3\n    d = 4\n    e = 5\n" +
        "    lines.append(\"1-मिनट कैंडल: %s नाम\" % len(bars))\n"
    private val ask = "रिपोर्ट की India VIX लाइन में 'बदलाव None%' छपता है। बदलाव न मिले तो 'बदलाव -' दिखे।"

    @Test fun theRightLineCountsEvenWhenNotLetterForLetter() {
        val exact = "lines.append(\"India VIX: %s\" % ((\"%s (बदलाव %s%%) • %s सेकंड पुराना\" % (vx.get(\"ltp\"), vx.get(\"chg\"), int(now - vx[\"at\"]))) if vx.get(\"at\") else \"डेटा नहीं (Dhan आईडी/सत्र जाँचें)\"))"
        assertEquals(2, SelfEdit.lineAt(file, exact))
        assertEquals(2, SelfEdit.lineAt(file, exact.replace("\"", "\\\"")))          // escaped quotes, as in JSON
        assertEquals(2, SelfEdit.lineAt(file, exact.replace(" % ", "%")))              // dropped spaces
        assertEquals(2, SelfEdit.lineAt(file, exact.replace("डेटा नहीं", "डेटा नही")))   // one word slightly off
        assertTrue(SelfEdit.anchored(file, exact.replace("\"", "\\\""), ask))
        assertEquals(-1, SelfEdit.lineAt(file, "print('something else entirely here and there')"))
        assertFalse(SelfEdit.anchored(file, "lines.append(\"1-मिनट कैंडल: %s नाम\" % len(bars))", ask))   // a real wrong place is still stopped
    }

    @Test fun aKeyThatDoesNotWorkIsNamed() {
        val m = SelfEdit.keyTrouble("NVIDIA: चाबी नहीं चली: सेटिंग में चाबी जाँचें ({\"status\":403; NVIDIA-2: चाबी नहीं चली: सेटिंग में चाबी जाँचें")!!
        assertTrue(m, m.contains("NVIDIA") && m.contains("सेटिंग → चाबियाँ"))
        assertNull(SelfEdit.keyTrouble("NVIDIA: चाबी नहीं चली; Gemini: AI सेवा की गड़बड़ी 503"))   // one AI was only busy: not a key problem
    }

    @Test fun theCardStaysHindi() {
        val g = Samjho.Got("BK", "change", "backend/server_report.py", "India VIX line showing None%", "Show '-' instead of None", ask, "", "", "none")
        val c = Samjho.card(g)
        assertTrue(c, c.contains("काम: " + ask.take(30)))
        assertFalse(c, c.contains("showing"))
        assertTrue(Samjho.card(g.copy(seen = "VIX में None% दिखता है", want = "- दिखे")).contains("अभी: VIX में"))
    }

    @Test fun whoWroteItIsNotInTheSummary() {
        val src = java.io.File("src/main/java/ai/appforge/mobile/core/SelfEdit.kt").let { if (it.exists()) it else java.io.File("../app/src/main/java/ai/appforge/mobile/core/SelfEdit.kt") }
        if (!src.exists()) return
        assertFalse(src.readText().contains("+ (if (proof) \" (लिखा: \$writer)\" else \"\")"))
    }
}
