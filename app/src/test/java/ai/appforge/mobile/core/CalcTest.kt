package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class CalcTest {
    private fun v(s: String) = Calc.fmt(Calc.eval(s), 6)

    @Test fun exactArithmetic() {
        assertEquals("0.3", v("0.1 + 0.2"))
        assertEquals("180", v("12 × 15"))
        assertEquals("14", v("2 + 3 * 4"))
        assertEquals("20", v("(2 + 3) * 4"))
        assertEquals("1024", v("2^10"))
        assertEquals("12", v("sqrt 144"))
        assertEquals("125000", v("1,25,000"))
        assertEquals("42", v("६ गुणा ७"))
        assertEquals("-3", v("-5 + 2"))
    }

    @Test fun expressionAnswerOffline() {
        assertEquals("🧮 12 * 15 = 180", Calc.answer("12 x 15"))
        assertTrue(Calc.answer("हिसाब: 1500 / 4")!!.contains("= 375"))
        assertNull(Calc.answer("शेयर बाज़ार में स्टॉप-लॉस क्या होता है?"))
        assertTrue(Calc.answer("10 / 0")!!.contains("शून्य"))
    }

    @Test fun percent() {
        assertTrue(Calc.answer("2500 का 18%")!!.contains("= 450"))
        assertTrue(Calc.answer("200 से 250 कितना प्रतिशत")!!.contains("25%"))
    }

    @Test fun units() {
        assertTrue(Calc.answer("10 फुट को मीटर में")!!.contains("3.048 मीटर"))
        assertTrue(Calc.answer("10 फुट कितने मीटर")!!.contains("3.048"))
        assertTrue(Calc.answer("2.5 करोड़ कितने लाख")!!.contains("250"))
        assertTrue(Calc.answer("1 ब्रास को घन फुट में")!!.contains("100 घन फुट"))
        assertTrue(Calc.answer("2.5 करोड़ को लाख में")!!.contains("250 लाख"))
    }

    @Test fun material() {
        val s = Calc.answer("सरिया 12 मिमी")!!
        assertTrue(s, s.contains("0.889"))
        val b = Calc.answer("ईंट की दीवार 10 फुट × 10 फुट × 9 इंच")!!
        assertTrue(b, b.contains("ईंटें लगभग 1062"))
        val c = Calc.answer("कंक्रीट 1:2:4 1 घन मीटर")!!
        assertTrue(c, c.contains("सीमेंट 6.3 बोरी"))
        val t = Calc.answer("टाइल 12 फुट × 10 फुट कमरा, टाइल 2 फुट × 2 फुट")!!
        assertTrue(t, t.contains("= 30 टाइल"))
    }

    @Test fun dates() {
        val today = LocalDate.of(2026, 12, 11)
        assertTrue(Calc.answer("15 जनवरी 2026 से 10 मार्च 2026 तक कितने दिन", today)!!.contains("54 दिन"))
        assertTrue(Calc.answer("आज से 45 दिन बाद क्या तारीख होगी", today)!!.contains("25 जनवरी 2027"))
    }

    @Test fun listsAndTrades() {
        assertTrue(Calc.answer("औसत 10, 20, 30, 40")!!.contains("औसत 25"))
        val tr = Calc.trades(listOf("100", "-50", "200", "-300", "50").map { BigDecimal(it) })
        assertEquals(2, tr.losses)
        assertEquals("60", Calc.fmt(tr.winRate()))
        assertEquals("-300", Calc.fmt(tr.maxDrawdown))
        assertEquals(listOf("1200", "-450"), Calc.pnlFromReport("सौदा 1 P&L: +1,200\nसौदा 2 P&L: -450\nस्कैनर ठीक").map { Calc.fmt(it) })
    }

    @Test fun catchesWrongSumsInAnswers() {
        val bad = Calc.checkText("कुल = 12 × 15 = 170 और 2 + 2 = 4")
        assertEquals(1, bad.size)
        assertTrue(bad[0].contains("180"))
        assertNotNull(Calc.indian(BigDecimal("1234567")))
        assertEquals("12,34,567", Calc.indian(BigDecimal("1234567")))
    }
}
