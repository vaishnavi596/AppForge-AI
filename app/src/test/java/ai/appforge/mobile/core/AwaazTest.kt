package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AwaazTest {
    private fun f(s: String) = Awaaz.fix(s).text

    @Test fun theOwnersPhoneLine() {   // 26 Dec, written by the phone when the owner said "बोट किंग वर्जन 3"
        assertEquals("BOT KING V3", f("हॉट किंग वर्जन 3"))
        assertEquals("BOT KING V3 की रिपोर्ट में VIX वाली लाइन", f("बोट किंग वर्जन 3 की रिपोर्ट में विक्स वाली लाइन"))
        assertEquals("BOT KING V3", f("बोटकिंग वर्ज़न थ्री"))
        assertEquals("BOT KING में सौदे", f("वोट किंग में सौदे"))
        assertEquals("BOT KING V3", f("bot king version 3"))
    }

    @Test fun otherNames() {
        assertEquals("4G AI में बटन", f("फोर जी एआई में बटन"))
        assertEquals("BANKNIFTY और NIFTY और SENSEX", f("बैंक निफ्टी और निफ्टी और सेंसेक्स"))
        assertEquals("India VIX 14", f("इंडिया विक्स 14"))
        assertEquals("Dhan का टोकन", f("धन का टोकन"))
        assertEquals("OpenRouter की चाबी GitHub पर नहीं", f("ओपन राउटर की चाबी गिटहब पर नहीं"))
        assertEquals("Delta डेमो में", f("डेल्टा डेमो में"))
    }

    @Test fun ordinarySentencesStayAsTheyAre() {
        for (s in listOf("वोट गिनती में बॉक्स का वोट सही है", "किंग साइज बेड चाहिए", "धन की कमी नहीं है", "विक्स लगाकर सो गया",
                "फोर जी नेटवर्क धीमा है", "मोटा कोट पहन लो", "आज वोट डालने जाना है", "वी तीन लोग आए"))
            assertEquals(s, f(s))
        assertTrue(Awaaz.fix("वोट गिनती सही है").changes.isEmpty())
    }

    @Test fun theBestGuessWinsOnlyWithMoreNames() {
        assertEquals("BOT KING V3 ठीक करो", Awaaz.best(listOf("हॉट किंग वर्जन 3 ठीक करो", "होटल किंग ठीक करो")).text)
        assertEquals("आज मौसम अच्छा है", Awaaz.best(listOf("आज मौसम अच्छा है", "आज मौसम अच्छा है")).text)
        assertEquals("रिपोर्ट की VIX लाइन", Awaaz.best(listOf("रिपोर्ट की विक लाइन", "रिपोर्ट की विक्स लाइन")).text)
    }

    @Test fun aFixByHandIsLearnedAndUsed() {
        assertEquals("सोल" to "SOL", Awaaz.edit("सोल का हेज देखो", "SOL का हेज देखो"))
        assertNull(Awaaz.edit("सोल का हेज देखो", "सोल का हेज देखो और जल्दी"))   // only added words: nothing to learn
        assertNull(Awaaz.edit("एक दो तीन", "एक दो तीन"))
        val l = listOf(Samjho.Learned("सोल", "SOL", 1L, "v"), Samjho.Learned("सोल", "कुछ और", 1L, "m"))
        assertEquals("SOL का हेज देखो", Awaaz.fix("सोल का हेज देखो", l).text)
    }

    @Test fun voicePairsAreInTheSameMemoryAndCanBeRemoved() {
        Samjho.learned.clear()
        Samjho.learn("सोल", "SOL", kind = "v")
        assertTrue(Samjho.memText().contains("🎤 सुना 'सोल' → 'SOL'"))
        assertTrue(Samjho.hints("सोल का हेज").none { it.contains("SOL") })   // a voice pair is not a meaning hint
        assertTrue(Samjho.forget(1)); assertTrue(Samjho.learned.isEmpty())
    }
}

class VoiceReadTest {
    @Test fun ordinaryWordsFromTheTrialStayAsTheyAre() {   // 26 Dec: "भूत की पहचान 3 में पिक वाला लाइन पर नाम आ रहा है" (the AI reads the whole; the name fixer leaves it)
        for (s in listOf("भूत की पहचान 3 में पिक वाला लाइन पर नाम आ रहा है", "उस भूत वाली फिल्म का नाम याद नहीं", "मेरी पहचान पक्की है", "पिक कर लो", "मेरा नाम लिखो"))
            assertEquals(s, Awaaz.fix(s).text)
    }

    @Test fun theReadingPromptHoldsEveryGuessAndTheProjectWords() {
        val p = Samjho.voicePrompt(listOf("भूत की पहचान 3 में पिक", "बूट की पहचान 3"), emptyList())
        assertTrue(p.contains("1. भूत की पहचान 3 में पिक") && p.contains("2. बूट की पहचान 3"))
        assertTrue(p.contains("BOT KING V3") && p.contains("India VIX") && p.contains("None"))
        assertTrue(p.contains("ordinary sentence about ordinary things stays exactly as it is"))
    }

    @Test fun parseHeardNeedsASentence() {
        assertEquals("BOT KING V3 में VIX", Samjho.parseHeard("x {\"heard\":\"BOT KING V3 में VIX\",\"sure\":true} y")!!.text)
        assertEquals(null, Samjho.parseHeard("{\"heard\":\"\"}"))
        assertEquals(false, Samjho.parseHeard("{\"heard\":\"a b\"}")!!.sure)
    }

    @Test fun theCardShowsHowTheVoiceWasRead() {
        val g = Samjho.Got("BK", "change", "backend/server_report.py", "None", "-", "x", "", "", "none", "BOT KING V3 में VIX लाइन पर None")
        val c = Samjho.card(g)
        assertTrue(c.startsWith("🎤 आपकी बोली मैंने ऐसे पढ़ी: BOT KING V3 में VIX लाइन पर None\n🧭 मैंने यह समझा: BOT KING"))
        assertTrue(c.contains("शुरू करूँ?"))
    }
}
