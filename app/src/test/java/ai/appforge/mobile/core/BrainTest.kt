package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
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
        val turns = (1..10).map { ChatTurn(if (it % 2 == 1) "user" else "model", "बात $it") }
        val (sum, keep) = Brain.oldTalk(turns)
        assertEquals(4, keep.size)
        assertTrue(sum.contains("बात 1"))
    }
}
