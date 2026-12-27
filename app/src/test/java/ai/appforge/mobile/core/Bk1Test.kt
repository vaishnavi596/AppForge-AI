package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Bk1Test {
    private val paste = """
        BOT KING में डेटा कितना पुराना है?
        BK1 d=1214-1458 tr=23/5 pnl=-575 ws=1:0.0 F=294/594 O=881/5466 C=16/21 q=2 live=12 sw=3 rs=200 av=331 arm=0 qt=0 cy=54 sf=32 so=13 e=429 on=53 ox=TMCV:-
        BK1 d=1214-1529 tr=23/5 pnl=-575 ws=1:0.0 F=1869/2229 O=900/5000 C=16/21 qt=0 sf=1686 e=429
        BK1 d=1214-1610 tr=23/5 F=4000/5000 qt=1 e=502
        कोड: tr=सौदे/जीत pnl=आज का P&L
    """.trimIndent()

    @Test fun parsesRowsAndMarket() {
        val rows = Bk1.parse(paste)
        assertEquals(3, rows.size)
        assertEquals(1458, rows[0].hhmm)
        assertTrue(rows[0].market)
        assertFalse(rows[2].market)
        assertEquals(Pair(294, 594), rows[0].pair("F"))
        assertEquals("429", rows[0].err)
        assertTrue(Bk1.pasted(paste))
        assertEquals("14/12 16:10", Bk1.baseTime(paste))
    }

    @Test fun summaryCountsErrors() {
        val s = Bk1.summary(Bk1.parse(paste))
        assertTrue(s, s.contains("बाज़ार के समय 2"))
        assertTrue(s, s.contains("429 (बहुत ज़्यादा माँग) 2"))
        assertTrue(s, s.contains("31 मिनट"))
    }

    @Test fun flagsAFreshClaim() {
        val rows = Bk1.parse(paste)
        val w = Bk1.check("डेटा 1–3 मिनट पुराना है, सब ठीक है।", rows)
        assertTrue(w.toString(), w.any { it.contains("3 मिनट") })
        assertTrue(w.toString(), w.any { it.contains("429") })
        assertTrue(Bk1.check("डेटा 31 मिनट पुराना है, 429 गड़बड़ी आई।", rows).isEmpty())
    }

    @Test fun newestPartPicksHigherB() {
        val old = (1..200).joinToString("\n") { "## B" + (300 + it) + " पुराना काम" }
        val new = (1..200).joinToString("\n") { "## B" + (550 + it) + " नया काम" }
        val part = Bk1.newestPart(old + "\n" + new, 3000)
        assertTrue(part.contains("B750"))
        assertFalse(part.contains("B310"))
        assertEquals(750, Bk1.maxB(old + new))
    }

    @Test fun commandsNeedEvidence() {
        val a = "सुधार चाहिए।\n```\nबॉट बदलो: 429 पर रुकना बढ़ाओ\n```\nबस।"
        val g = Evidence.gateCommands(a, false)
        assertFalse(g.contains("बॉट बदलो"))
        assertTrue(g.contains(Evidence.ASK))
        val b = "auto_bot.py:1220 में रुकना 2s है।\nबॉट बदलो: 429 पर रुकना बढ़ाओ"
        assertEquals(b, Evidence.gateCommands(b, true))
    }

    @Test fun confidenceFromEvidence() {
        val hi = Evidence.finish("Bk1.kt:10 जवाब\nभरोसा: ऊँचा\n(✔ कोड से दो बार जाँचा)", true, true, true, true, false, emptyList())
        assertTrue(hi.endsWith("भरोसा: ऊँचा — चिपकाई रिपोर्ट और ताज़ा काम-लॉग पढ़े, आँकड़े मेल खाए (✔ कोड से दो बार जाँचा)"))
        assertEquals(1, hi.split("भरोसा").size - 1)
        val mid = Evidence.finish("जवाब\nभरोसा: ऊँचा", false, true, true, false, false, emptyList())
        assertTrue(mid, mid.contains("भरोसा: मध्यम") && !mid.contains("दो बार"))
        val low = Evidence.finish("जवाब", true, true, true, true, false, listOf("डेटा ताज़ा बताया"))
        assertTrue(low, low.contains("भरोसा: कम") && low.contains("⚠ ऐप की अपनी गिनती"))
    }

    // 2.47.5
    private val preOpen = """
        छोटी रिपोर्ट: BK1 d=1215-0905 tr=0/0 ws=1:0.0 F=61733/61913 O=32606/35410 C=1201/1218 qt=1 ox=TMCV:502
        छोटी रिपोर्ट: BK1 d=1215-0912 tr=0/0 ws=1:0.1 F=61809/62289 O=32982/35786 C=38/48 qt=0
    """.trimIndent()

    @Test fun preOpenIsNotClosedNorMarket() {
        val rows = Bk1.parse(preOpen)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.preOpen } && rows.none { it.market })
        val sm = Bk1.summary(rows)
        assertTrue(sm, sm.contains("pre-open") && sm.contains("09:12"))
        val mm = Bk1.check("बाज़ार बंद है इसलिए सब सामान्य है", rows)
        assertTrue(mm.toString(), mm.any { it.contains("pre-open") })
        assertTrue(Bk1.check("बाज़ार खुलने से पहले (pre-open) की लाइन है", rows).isEmpty())
    }

    @Test fun followUpAndKeyLines() {
        assertTrue(Bk1.FOLLOW.containsMatchIn("BOT KING V3 रिपोर्ट की जाँच"))
        assertFalse(Bk1.FOLLOW.containsMatchIn("आज मौसम कैसा है"))
        val big = "BOT KING V3 • पूरी रिपोर्ट\n" + (1..300).joinToString("\n") { "पंक्ति $it" } + "\n" + preOpen
        val k = Bk1.keyLines(big)
        assertTrue(k.startsWith("BOT KING V3") && k.contains("d=1215-0912") && !k.contains("पंक्ति 200"))
    }

    @Test fun agentMarksUnreadNames() {
        val t = Agent.markUnread("देखें `refresh_all()` और server.py", listOf("refresh_all"))
        assertTrue(t, t.contains("`refresh_all()` (⚠ अनपढ़ा)") && t.contains("⚠ अनजाँचे नाम") && !t.contains("server.py (⚠"))
    }

    @Test fun scanPutsCodeFirst() {
        val o = RepoTools.scanOrder(listOf("docs/LOG.md", "a/__pycache__/x.py", "conf.json", "ops/report.sh", "server.py", "img.png"))
        assertEquals(listOf("ops/report.sh", "server.py", "conf.json", "docs/LOG.md"), o)
    }
}
