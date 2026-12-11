package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {
    @Test fun longTextIsCutIntoPiecesWithoutLoss() {
        val text = (1..400).joinToString("\n\n") { "पैराग्राफ़ $it: BOT KING ने आज सौदा $it किया और ₹${it * 10} का लाभ हुआ।" }
        val parts = LongRead.chunk(text)
        assertTrue(parts.size > 3)
        assertTrue(parts.all { it.length <= LongRead.PIECE })
        assertTrue(parts.joinToString("\n").contains("पैराग्राफ़ 400"))
        assertTrue(LongRead.relevant(parts, "सौदा 400 का लाभ").contains(parts.lastIndex))
    }

    @Test fun csvNumbersAreSummed() {
        val s = DocRead.csvSummary("तारीख़,लाभ,सौदे\n1 दिसंबर,1200,3\n2 दिसंबर,-450,2\n3 दिसंबर,300,1")
        assertTrue(s, s.contains("3 पंक्तियाँ"))
        assertTrue(s, s.contains("लाभ: जोड़ 1050"))
        assertTrue(DocRead.isText(null, "auto_bot.py"))
        assertTrue(DocRead.isPdf(null, "report.PDF"))
    }

    @Test fun workflowCommandsAreRecognised() {
        assertEquals("list", Actions.command("workflow सूची"))
        assertEquals("run", Actions.command("workflow चलाओ android build"))
        assertEquals("rerun", Actions.command("CI दोबारा चलाओ"))
        assertEquals(null, Actions.command("CI क्या होता है?"))
        assertEquals("BOT KING", Actions.repoOf("बॉट का workflow चलाओ").first)
        val l = listOf(Actions.Wf(1, "Android build", "android-build.yml", true), Actions.Wf(2, "Publish OTA", "ota.yml", true))
        assertEquals(2L, Actions.pick(l, "ota चलाओ")!!.id)
    }

    @Test fun claudeMessagesAlternate() {
        val m = AiClient.claudeMessages(listOf(ChatTurn("model", "x"), ChatTurn("user", "a"), ChatTurn("user", "b"), ChatTurn("model", "c"), ChatTurn("user", "d")))
        assertEquals(3, m.length())
        assertEquals("user", m.getJSONObject(0).getString("role"))
        assertTrue(m.getJSONObject(0).getString("content").contains("b"))
    }

    @Test fun calcToolForTheAi() {
        assertTrue(Calc.tool("(1200-450)*12/100").contains("90"))
    }
}
