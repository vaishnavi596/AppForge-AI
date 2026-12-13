package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAiTest {
    @Test fun parsesTheToolName() {
        assertEquals("clock", PhoneAi.parseRoute("clock"))
        assertEquals("github", PhoneAi.parseRoute("  GitHub\n"))
        assertEquals("list", PhoneAi.parseRoute("Tool: list (numbered)"))
        assertEquals("none", PhoneAi.parseRoute("मुझे नहीं पता"))
        assertEquals("phone", PhoneAi.parseRoute("phone, maybe clock"))
        assertEquals("file", PhoneAi.parseRoute("Message(contents=[Text(text=file)])"))
    }

    @Test fun promptAndChecks() {
        val p = PhoneAi.routePrompt("अभी कितने बजे हैं?")
        PhoneAi.TOOLS.forEach { assertTrue(it, p.contains(it)) }
        assertTrue(p.endsWith("अभी कितने बजे हैं?"))
        assertEquals(10, PhoneAi.CHECKS.size)
        assertTrue(PhoneAi.CHECKS.all { it.second in PhoneAi.TOOLS })
        assertEquals(PhoneAi.TOOLS.toSet(), PhoneAi.CHECKS.map { it.second }.toSet())
        assertTrue(PhoneAi.answerPrompt("x").contains("पक्का नहीं"))
    }

    @Test fun chatFormatByModelName() {
        assertTrue(PhoneAi.wrap("x", "Gemma3-1B-IT_q4.task").startsWith("<start_of_turn>user"))
        assertTrue(PhoneAi.wrap("x", "Qwen2.5-1.5B-Instruct_q8.task").endsWith("<|im_start|>assistant\n"))
        assertEquals("x", PhoneAi.wrap("x", "other.task"))
    }

    @Test fun noUnderstoodOpeningAndNoMalik() {
        assertEquals("1. CI देखना", Brain.tidyOpening("मैंने समझा: मालिक मेरी क्षमताओं की सूची चाहते हैं\n\n1. CI देखना"))
        assertEquals("1. CI", Brain.tidyOpening("**मैंने समझा:** सूची चाहिए\n1. CI"))
        assertEquals("आपको 'CI देखो' लिखना है", Brain.tidyOpening("मालिक को 'CI देखो' लिखना है"))
        assertEquals("सीधा जवाब", Brain.tidyOpening("सीधा जवाब"))
        assertTrue(AiClient.ABILITIES.contains("नेट-खोज") && AiClient.ABILITIES.contains("घड़ी") && AiClient.ABILITIES.contains("फ़ोन का अपना छोटा AI"))
    }
    @Test fun askAllEmptyAndNoBareSabse() {
        assertTrue(Cmd.askAllEmpty("चारों से:"))
        assertTrue(Cmd.askAllEmpty("  चारों से  "))
        assertTrue(Cmd.askAllEmpty("charon se:"))
        assertTrue(!Cmd.askAllEmpty("चारों से: आज सोने का भाव"))
        assertEquals(0, Cmd.askAllPrefix("चारों से:"))
        assertEquals(0, Cmd.askAllPrefix("सबसे अच्छा फ़ोन कौन सा है"))
        assertTrue(Cmd.askAllPrefix("सबसे: अच्छा फ़ोन कौन सा है") > 0)
        assertTrue(Cmd.askAllPrefix("चारों से:\nBOT KING में सोमवार को क्या करें") > 0)
    }
    @Test fun chatTalkHasNoWebAndCapabilityIsLocal() {
        assertTrue(Brain.chatTalk("हेलो आप क्या-क्या कर सकते हैं"))
        assertTrue(Brain.chatTalk("नमस्ते"))
        assertTrue(Brain.chatTalk("आप कैसे हो?"))
        assertTrue(!Brain.chatTalk("आज दिल्ली का मौसम कैसा है"))
        assertTrue(Brain.capabilityAsk("हेलो आप क्या-क्या कर सकते हैं"))
        assertTrue(Brain.capabilityAsk("what can you do"))
        assertTrue(!Brain.capabilityAsk("BOT KING क्या कर सकता है अगर टोकन टूट जाए तो"))
        val t = Brain.capabilityText("मॉडल अभी नहीं जुड़ा")
        assertTrue(t.contains("फ़ोन का अपना AI (बिना नेट): मॉडल अभी नहीं जुड़ा") && !t.contains("पक्का") && t.contains("चारों से"))
    }
    @Test fun dropsSureOnEveryLineOnly() {
        assertEquals("1. CI देखना\n2. याद रखना", Brain.dropSurePerLine("1. CI देखना — पक्का  \n2. याद रखना — पक्का"))
        assertEquals("1. यह — पक्का नहीं\n2. वह\n3. और", Brain.dropSurePerLine("1. यह — पक्का नहीं\n2. वह — पक्का\n3. और — पक्का"))
        assertEquals("सिर्फ़ एक लाइन — पक्का", Brain.dropSurePerLine("सिर्फ़ एक लाइन — पक्का"))
    }
    @Test fun oneQuestionPacketDoesNotAskForSureOnEachLine() {
        val one = Brain.packet(Brain.plan("हेलो आप क्या-क्या कर सकते हैं", emptyList()), emptyList(), "")
        assertTrue(!one.contains("पक्का / अंदाज़ा / नहीं पता"))
        val two = Brain.packet(Brain.plan("1. CI क्या है\n2. टोकन क्यों टूटता है", emptyList()), emptyList(), "")
        assertTrue(two.contains("पक्का / अंदाज़ा / नहीं पता"))
    }
    @Test fun downloadLine() {
        assertTrue(PhoneAi.DL_URL.endsWith(PhoneAi.DL_FILE) && PhoneAi.DL_URL.startsWith("https://huggingface.co/litert-community/"))
        val l = PhoneAi.progressLine(512L * 1_048_576L, PhoneAi.DL_SIZE, 4.0)
        assertTrue(l.contains("512 / 1523 MB (33%)") && l.contains("मिनट बाक़ी"))
    }
    @Test fun rangeAndModelCheck() {
        assertEquals(1597913616L, PhoneAi.rangeTotal("bytes */1597913616"))
        assertEquals(1597913616L, PhoneAi.rangeTotal("bytes 100-1597913615/1597913616"))
        assertEquals(-1L, PhoneAi.rangeTotal(null))
        assertEquals(-1L, PhoneAi.rangeTotal("bytes 0-9/*"))
        assertTrue(PhoneAi.looksLikeModel(PhoneAi.DL_SIZE, byteArrayOf(0x50, 0x4B, 3, 4)))
        assertTrue(!PhoneAi.looksLikeModel(PhoneAi.DL_SIZE, "<html".toByteArray()))
        assertTrue(!PhoneAi.looksLikeModel(5_000_000L, byteArrayOf(0x50, 0x4B)))
    }
}
