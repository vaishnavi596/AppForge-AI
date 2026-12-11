package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.42.0: every command in Hindi, Roman Hindi and English, plural and spelling variants. */
class CommandTest {
    @Test fun workflowList() {
        for (s in listOf("workflow सूची", "Workflows list", "Workflows suchi", "workflow suchi", "वर्कफ़्लो सूची", "वर्कफ्लो लिस्ट",
                "list workflows", "show workflows", "workflow dikhao", "work flow list", "bot workflow suchi", "Workflows list.", "कौन कौन से workflow हैं", "tv workflows batao"))
            assertEquals(s, "list", Cmd.wf(s))
    }

    @Test fun workflowRun() {
        for (s in listOf("workflow चलाओ android build", "workflow chalao android build", "run workflow android build", "Workflows run test", "bot workflow chala do code-map", "start workflow build", "वर्कफ़्लो चला दो"))
            assertEquals(s, "run", Cmd.wf(s))
        assertEquals("android build", Cmd.stripWf("workflow chalao android build"))
    }

    @Test fun workflowRerun() {
        for (s in listOf("CI दोबारा चलाओ", "ci dobara chalao", "CI dubara chala do", "rerun ci", "re-run failed build", "ci phir se chalao", "workflow fir se chalao", "retry build", "बिल्ड फिर से चलाओ"))
            assertEquals(s, "rerun", Cmd.wf(s))
    }

    @Test fun notCommands() {
        for (s in listOf("CI क्या होता है?", "workflow kaise banate hain", "how to list workflows in github", "workflow list ka matlab samjhao", "आज का मौसम", "mujhe list chahiye sabzi ki"))
            assertNull(s, Cmd.wf(s))
    }

    @Test fun ciViewAndHelp() {
        for (s in listOf("CI देखो", "ci dekho", "CI status", "check ci", "build status", "workflow देखो", "सीआई देखो", "ci ka status", "ci स्थिति")) assertTrue(s, Cmd.ciView(s))
        assertFalse(Cmd.ciView("ci dekho aur batao kyon fail hua aur kya karna hai"))
        for (s in listOf("मदद पैकेज", "मदद-पैकेज", "madad package", "help pack", "Help Package")) assertTrue(s, Cmd.helpPack(s))
    }

    @Test fun yesWords() {
        for (s in listOf("हाँ चलाओ", "हां", "haan chalao", "ha chalao", "yes", "ok", "Ok", "ओके", "yes run", "chalao", "theek hai")) assertTrue(s, Cmd.yes(s))
        for (s in listOf("nahi", "नहीं", "ruko", "")) assertFalse(s, Cmd.yes(s))
    }

    @Test fun selfEdit() {
        assertEquals("APP" to "चैट के अक्षर बड़े करो", Cmd.selfEdit("ऐप बदलो: चैट के अक्षर बड़े करो"))
        assertEquals("APP" to "chat ke akshar bade karo", Cmd.selfEdit("app badlo chat ke akshar bade karo"))
        assertEquals("BK", Cmd.selfEdit("bot sudharo: stop ki seema badlo")?.first)
        assertEquals("BK", Cmd.selfEdit("बॉट किंग बदलो स्टॉप की सीमा")?.first)
        assertEquals("TV", Cmd.selfEdit("tv badlo: channel list chhoti karo")?.first)
        assertEquals("APP", Cmd.selfEdit("fix app: button chhota karo")?.first)
        assertNull(Cmd.selfEdit("app change karne ka tarika kya hai"))
        assertEquals("check", Cmd.selfFollow("jancho"))
        assertEquals("apply", Cmd.selfFollow("Lagao"))
        assertEquals("apply", Cmd.selfFollow("लगाओ"))
        assertEquals("discard", Cmd.selfFollow("cancel"))
        assertNull(Cmd.selfFollow("lagao aur batao"))
        assertTrue(Cmd.selfHint("khud se sudhar sakte ho kya"))
    }

    @Test fun askAllAndDraw() {
        assertEquals("चारों से ".length, Cmd.askAllPrefix("चारों से आज का भाव क्या है"))
        assertTrue(Cmd.askAllPrefix("charon se aaj ka bhav kya hai") > 0)
        assertTrue(Cmd.askAllPrefix("ask all: best phone under 20000") > 0)
        assertEquals(0, Cmd.askAllPrefix("sabse accha phone kaun sa hai"))
        assertTrue(Cmd.drawAsk("ek car ki photo banao"))
        assertTrue(Cmd.drawAsk("draw a cat picture"))
        assertTrue(Cmd.drawAsk("एक car का चित्र बनाओ तो"))
        assertFalse(Cmd.drawAsk("code ki photo banao"))
    }
}
