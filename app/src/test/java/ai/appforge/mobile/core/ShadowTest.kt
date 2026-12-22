package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadowTest {
    private val rep = """
        TR|गिरता:1/7 ₹-3118 चढ़ता:0/1 ₹-874 रेंज:4/5 ₹+1145
        L|हार n8 -5906|C1 पुराना-डेटा n3 -2364|C4 बीच-ज़ोन n6 -4253|C5 बॉक्स-असहमत n7 -4982|C6 अनुपात n8 -5906
        SH|नेट -2847|C1 रोकता n5 -1409→नेट -1437|C3 रोकता n0 +0→नेट -2847|C4 रोकता n7 -3487→नेट +640|C5 रोकता n12 -1923→नेट -923|C6 रोकता n13 -2847→नेट +0
        Q4|429 मिनट 1 (1 बार)|उन मिनटों में फ़ैसले 4
    """.trimIndent()

    @Test fun parsesDay() {
        val d = Shadow.parse(rep)!!
        assertEquals(-2847, d.net); assertEquals(13, d.trades); assertEquals(8, d.losers)
        val c6 = d.blocks.first { it.c == 6 }
        assertEquals(13, c6.n); assertEquals(8, c6.losers); assertEquals("अनुपात", c6.name)
        assertTrue(Shadow.nearlyAll(c6, d))
        assertTrue(!Shadow.nearlyAll(d.blocks.first { it.c == 4 }, d))
        assertEquals(0, d.blocks.first { it.c == 3 }.losers)
    }

    @Test fun mathWarnsAndCounts() {
        val m = Shadow.math(rep)
        assertTrue(m, m.contains("C6 (अनुपात): 13 / 13 सौदे रोकती; हारे रोके 8 (बचत 5906), जीते भी रोके 5 (छूटा 3059)"))
        assertTrue(m, m.contains("लगभग सारे सौदे"))
        assertTrue(m, m.contains("सबसे ज़्यादा फ़र्क़: C4"))
    }

    @Test fun praiseOfNearlyAllIsFlagged() {
        assertEquals(1, Shadow.slips("C6 सबसे असरदार रोक है, नेट +0 कर देती है।", rep).size)
        assertTrue(Shadow.slips("C4 सबसे असरदार रोक है।", rep).isEmpty())
        assertTrue(Shadow.slips("C6 सबसे असरदार", "कोई रिपोर्ट नहीं").isEmpty())
    }

    @Test fun err429FromQ4() {
        assertEquals(1, Err429.q4Minutes(rep))
        assertTrue(Err429.note(rep).contains("Q4 लाइन में 1 मिनट"))
        assertEquals(1, Err429.check("आज कोई 429 नहीं आया।", rep).size)
        assertEquals(1, Err429.check("429 नहीं आया, सब ठीक।", rep).size)
        assertEquals(1, Err429.check("सब ठीक रहा।", rep).size)
        assertTrue(Err429.check("एक मिनट 429 आया (Q4)।", rep).isEmpty())
        assertTrue(Err429.check("कोई 429 नहीं", "SH|नेट 0").isEmpty())
    }
}
