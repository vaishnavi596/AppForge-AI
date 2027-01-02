package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test

/** 2.79.0: hearing (Gemini hears the voice) and understanding (the message is read with the talk and the open work). */
class Hear279Test {
    @Test fun heardParse() {
        val h = Sun.parse("```json\n{\"text\":\"BOT KING की पूरी रिपोर्ट भेजो\",\"unsure\":[\"पूरी\",\"xyz\"]}\n```")!!
        assertEquals("BOT KING की पूरी रिपोर्ट भेजो", h.text)
        assertEquals(listOf("पूरी"), h.unsure)   // a word not in the text is dropped
        assertNull(Sun.parse("{\"text\":\"\"}"))
        assertNull(Sun.parse("not json"))
    }

    @Test fun heardPromptCarriesNamesWordsAndTalk() {
        val p = Sun.prompt(Awaaz.HINTS, listOf(Samjho.Learned("वोडकिंग", "BOT KING", 1L, "v")), listOf("मालिक: होम पेज की बात", "AI: ठीक है"))
        assertTrue(p.contains("BOT KING")); assertTrue(p.contains("'वोडकिंग' = 'BOT KING'")); assertTrue(p.contains("होम पेज की बात"))
        assertTrue(p.length < 2500)
    }

    @Test fun scoreWords() {
        assertEquals(100, Sun.score("BOT KING की पूरी रिपोर्ट भेजो", "bot king की पूरी रिपोर्ट भेजो।"))
        assertEquals(60, Sun.score("BOT KING की पूरी रिपोर्ट", "अच्छा सिंग की पूरी रिपोर्ट"))
        assertEquals(0, Sun.score("NIFTY", ""))
        assertTrue(Sun.table(listOf(Triple("a b", "a b", "a"))).contains("औसत: नया 100% • पुराना 50%"))
        assertEquals(10, Sun.TEST10.size)
    }

    @Test fun readParse() {
        val r = Samajh.parse("{\"kind\":\"yes_with\",\"clean\":\"हाँ, चेतावनी जोड़ दो\",\"extra\":\"छोटा रखना\",\"ask\":\"\",\"word\":\"\",\"sure\":true}")!!
        assertEquals("yes_with", r.kind); assertEquals("छोटा रखना", r.extra); assertTrue(r.sure)
        assertNull(Samajh.parse("{\"kind\":\"maybe\"}"))
        assertNull(Samajh.parse("{}"))
    }

    @Test fun whatGetsARead() {
        assertFalse(Samajh.worth("हाँ")); assertFalse(Samajh.worth("नहीं।")); assertFalse(Samajh.worth("CI देखो"))
        assertFalse(Samajh.worth("x".repeat(2000)))   // a long paste goes the old way (the report path)
        assertTrue(Samajh.worth("ठीक है, पर छोटा रखना")); assertTrue(Samajh.worth("वो जो कल वाला था, उसको थोड़ा नीचे कर दो"))
    }

    @Test fun readPromptHasTalkAndOpenWork() {
        val p = Samajh.prompt("नहीं, दूसरी वाली", listOf("AI: पहली चेतावनी नीचे कर दूँ?"), "कार्ड इंतज़ार में: चेतावनी", listOf("x → y"), listOf("याद: z"), listOf("दूसरी"))
        assertTrue(p.contains("पहली चेतावनी")); assertTrue(p.contains("कार्ड इंतज़ार में")); assertTrue(p.contains("पक्के नहीं सुने गए: दूसरी"))
        assertTrue(p.endsWith("मालिक का नया संदेश: नहीं, दूसरी वाली"))
    }

    /** The old fixed-word sorting on the owner's 20 real sentences: this is the "before" column of the side-by-side test. */
    @Test fun oldWayOn20() {
        assertEquals(20, Samajh.TEST20.size)
        val rows = Samajh.TEST20.map { Triple(it, Samajh.oldKind(it.said, it.open), it.want) }   // "new" column filled with the wanted kind only to print the table layout
        val ok = rows.count { Samajh.same(it.first.want, it.second) }
        println("OLDWAY " + ok + "/20")
        rows.forEach { println("OLDROW " + it.first.want + " <- " + it.second + " : " + it.first.said.take(50)) }
        assertTrue(ok < 20)
    }
}

/** 2.79.1: fixes after the owner's first tests on the phone (understanding 15/20, new hearing always empty). */
class Hear2791Test {
    @Test fun scriptsCountTheSame() {
        assertEquals(100, Sun.score("Dhan का टोकन कब ख़त्म होगा", "धन का टोकन कब खत्म होगा"))
        assertEquals(100, Sun.score("BANKNIFTY का CALL वाला घाटा बताओ", "बैंक निफ्टी का कॉल वाला घाटा बताओ"))
        assertEquals(100, Sun.score("क्रिप्टो पेज पर SOL का हेज देखो", "क्रिप्टो पेज पर सोल का हेज देखो"))
        assertEquals(100, Sun.score("BOT KING की पूरी रिपोर्ट भेजो", "बोट किंग की पूरी रिपोर्ट भेजो"))
        assertTrue(Sun.score("India VIX कितना है अभी", "इंडिया सिक्स कितना है अभी") in 70..90)   // "सिक्स" is still wrong
    }

    @Test fun case20AcceptsAYesWithACondition() {
        val c = Samajh.TEST20.last()
        assertTrue(Samajh.same(c.want, "yes_with", c.also)); assertTrue(Samajh.same(c.want, "answer", c.also)); assertFalse(Samajh.same(c.want, "work", c.also))
    }

    @Test fun promptHoldsNoTestSentence() {
        for (c in Samajh.TEST20) assertFalse(c.said, Samajh.SYS.contains(c.said.trim('।', ' ')))
        for (x in listOf("ठीक है, पर छोटा रखना", "दोनों में रखो", "वो जो कल वाला था", "वोडकिंग")) assertFalse(x, Samajh.SYS.contains(x))
    }
}
