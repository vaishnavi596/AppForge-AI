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
}
