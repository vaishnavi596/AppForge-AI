package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TradesTest {
    private val vals = listOf(412, -924, -438, 615, -707, 388, -512, 290, -655, 844, -301, 505, -866, 233, -410, 672, -389, 440)
    private val rep = "BK1 d=1222-1530 qt=0\n" + vals.mapIndexed { i, v ->
        "T|" + listOf("NIFTY", "BANKNIFTY", "SENSEX", "BSE")[i % 4] + "|CE ${24000 + i}.0|0930-0940|pk+0.6 lo-6.1|" + (if (v >= 0) "TARGET" else "STOP_LOSS") + "|" + (if (v >= 0) "+" else "") + v + "|L1|pr62.5"
    }.joinToString("\n")

    @Test fun addsUp() {
        val s = Trades.sum(rep)!!
        assertEquals(18, s.n); assertEquals(-803, s.net); assertEquals(9, s.wins); assertEquals(9, s.losses)
        assertEquals(9, s.byReason["TARGET"])
        assertTrue(Trades.note(rep).contains("कुल 18 सौदे, जीते 9, हारे 9, कुल नेट -803"))
    }

    @Test fun realLineShape() {
        val t = Trades.parse("T|BSE|PE 4250.0|1422-1429|pk+0.6 lo-6.1|STOP_LOSS|-924|L1|pr62.5|vs7.6% -99")
        assertEquals(1, t.size); assertEquals(-924, t[0].pnl); assertEquals("BSE", t[0].name)
    }

    @Test fun flagsWrongTotals() {
        assertEquals(2, Trades.check("कुल 16 सौदे हुए और कुल नेट +1106 है।", rep).size)
        assertTrue(Trades.check("कुल 18 सौदे हुए, कुल नेट -803।", rep).isEmpty())
        assertEquals(1, Trades.check("कुल नेट 803 रहा।", rep).size)
        assertTrue(Trades.check("कुल 16 सौदे", "कोई रिपोर्ट नहीं").isEmpty())
    }

    @Test fun groqFitKeepsQuestion() {
        val h = (1..10).map { ChatTurn("user", "x".repeat(2000)) } + ChatTurn("user", "सवाल")
        val f = Groq.fit(h)
        assertEquals("सवाल", f.last().text)
        assertTrue(f.sumOf { it.text.length } <= Groq.MAX_CHARS)
    }

    @Test fun phoneGate() {
        assertTrue(PhoneAi.gate(8, 10, 12.0))
        assertTrue(!PhoneAi.gate(9, 10, 25.0))
        assertTrue(!PhoneAi.gate(6, 10, 5.0))
        assertTrue(!PhoneAi.gate(7, 5, 5.0))
    }

    @Test fun reportTotalLineWins() {
        val r = "T|A|CE 1|0933-0934|TARGET|+602\nT|A|CE 1|0935-0936|STOP_LOSS|-921\nT=|n2|w1|-317\n"
        val s = Trades.sum(r)!!
        assertEquals(2, s.n); assertEquals(1, s.wins); assertEquals(-317, s.net); assertTrue(s.fromTotal)
        assertTrue(Trades.check("कुल 2 सौदे, कुल नेट -319", r).isNotEmpty())
        assertTrue(Trades.check("कुल 2 सौदे, कुल नेट -317", r).isEmpty())
    }

    @Test fun totalLineWithOtherCountIsIgnored() {
        val s = Trades.sum("T|A|CE 1|0933-0934|TARGET|+602\nT=|n5|w3|+900\n")!!
        assertEquals(602, s.net); assertFalse(s.fromTotal)
    }
}
