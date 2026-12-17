package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainTest {
    private val solvers = listOf<Pair<String, (String) -> String?>>("कैलकुलेटर" to { t -> Calc.answer(t) })

    @Test fun splitsNumberedAndSentences() {
        assertEquals(3, Brain.split("1. दीवार में कितनी ईंट लगेंगी?\n2. सीमेंट कितना?\n3. काम कितने दिन चलेगा?").size)
        assertEquals(2, Brain.split("12 x 15 कितना होगा? और कमरे की छत के लिए कौन-सी सरिया ठीक रहेगी?").size)
        assertEquals(1, Brain.split("स्टॉप-लॉस क्या है?").size)
    }

    @Test fun solvesOwnPartsAndListsTheRest() {
        val p = Brain.plan("12 x 15 कितना होगा? और कमरे की छत के लिए कौन-सी सरिया ठीक रहेगी?", solvers)
        assertEquals(1, p.solved.size)
        assertEquals(1, p.open.size)
        assertTrue(p.note().contains("नहीं सुलझा"))
        val all = Brain.plan("2500 का 18%", solvers)
        assertTrue(all.allSolved())
    }

    @Test fun packetHasEverySection() {
        val p = Brain.plan("12 x 15 कितना होगा? और कमरे की छत के लिए कौन-सी सरिया ठीक रहेगी?", solvers)
        val pk = Brain.packet(p, listOf("ज्ञान-पन्ना: छत की सरिया 10-12 मिमी"), "")
        listOf("ऐप ने ख़ुद पक्का", "सबूत", "आपको क्या बताना है", "क्या जाँचना है", "जवाब का ढाँचा").forEach { assertTrue(it, pk.contains(it)) }
        assertTrue(pk.length < 26000)
        assertEquals(Brain.BUILD, p.kind)
    }

    @Test fun findsMissingAnswerParts() {
        val p = Brain.plan("1. सरिया कौन-सी?\n2. नींव कितनी गहरी?\n3. छत कितनी मोटी?", solvers)
        val miss = Brain.missingParts("1. 12 मिमी\n3. 5 इंच", p)
        assertEquals(listOf(2), miss.map { it.n })
        assertEquals(1, Brain.jsBlocks("हिसाब:\n```js\nconsole.log(12*15)\n```").size)
    }

    @Test fun oldTalkKeepsRecentTurns() {
        val turns = (1..14).map { ChatTurn(if (it % 2 == 1) "user" else "model", "बात $it") }
        val (sum, keep) = Brain.oldTalk(turns)
        assertEquals(8, keep.size)   // 2.50.0: 4 -> 8
        assertTrue(sum.contains("बात 1"))
    }

    @Test fun plainGoAheadWords() {   // 2.50.0
        assertTrue(Cmd.confirmDo("ठीक है, लगा दें"))
        assertTrue(Cmd.confirmDo("इसको लागू करें"))
        assertTrue(Cmd.confirmDo("हाँ"))
        assertFalse(Cmd.confirmDo("ठीक है, पहले यह समझाओ कि क्यों लगाना है"))
        assertTrue(Cmd.confirmCheck("ठीक है, चेक कर लें"))
        assertFalse(Cmd.confirmCheck("चेक कर लें कि बाज़ार खुला है या नहीं और बताएँ"))
    }

    @Test fun proposalAndFalseClaim() {   // 2.50.0
        assertEquals("BK", Brain.proposalOf("429 घटाने के लिए कहें \"बॉट बदलो: 429 एरर घटाओ\"")?.first)
        assertTrue(Brain.proposalOf("बॉट बदलो: रिपोर्ट में डिस्क जोड़ो")!!.third)
        assertNull(Brain.proposalOf("आज का नुकसान 3570 रुपये है।"))
        assertTrue(Brain.falseDoneClaim("मैंने कोड में सभी सुधार लागू कर दिए हैं।"))
        assertTrue(Brain.falseDoneClaim("मैं वर्कफ़्लो शुरू कर रहा हूँ।"))
        assertFalse(Brain.falseDoneClaim("आपने सुधार लगा दिया था।"))
    }

    @Test fun madeUpCommandsAreCaught() {
        val a = "1. ऐप ने यह अभी नहीं पढ़ा — मालिक **CI देखो** या **नोटबुक पढ़ो: BOT_KING_Monday_Stats** कहें ताकि आँकड़े मिलें। नहीं पता"
        assertEquals(listOf("नोटबुक पढ़ो: BOT_KING_Monday_Stats"), Brain.fakeCommands(a))
        assertTrue(Brain.fakeCommands("चैट में `workflow suchi` लिखें, फिर `ci dobara chalao` लिखें।").isEmpty())
        assertTrue(Brain.fakeCommands("आदेश दें: 'ऐप बदलो: बटन छोटे करो'").isEmpty())
        assertTrue(Brain.fakeCommands("**Coroutines** हल्के होते हैं, यह मेरी राय है।").isEmpty())
        assertTrue(Brain.isAppCommand("ऐप बदलो: …"))
        assertTrue(Brain.isAppCommand("चारों से: <सवाल>"))
    }

    @Test fun latexBecomesPlain() {
        val t = Brain.plainMath("\\[ \\text{दशमलव} = \\frac{3}{4} \\times 100 \\]")
        assertFalse(t.contains("\\"))
        assertTrue(t.contains("(3)/(4)") && t.contains("×") && t.contains("दशमलव"))
        assertEquals("सादा 3/4", Brain.plainMath("सादा 3/4"))
    }
}
