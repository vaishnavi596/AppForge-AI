package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CiErrorsTest {
    @Test fun kotlinErrorWithTimestampAndFileUrl() {
        val log = "2026-12-11T10:00:00.1234567Z > Task :app:compileDebugKotlin FAILED\n" +
            "2026-12-11T10:00:00.2234567Z e: file:///home/runner/work/AppForge-AI/AppForge-AI/app/src/main/java/ai/appforge/mobile/core/AppCore.kt:120:17 Unresolved reference 'foo'.\n"
        val e = CiErrors.parse(log)
        assertEquals(1, e.size)
        assertEquals("app/src/main/java/ai/appforge/mobile/core/AppCore.kt", e[0].file)
        assertEquals(120, e[0].line)
        assertEquals(17, e[0].col)
        assertTrue(e[0].msg.startsWith("Unresolved reference"))
    }

    @Test fun junitAndPytestFailures() {
        val e = CiErrors.parse("ai.appforge.mobile.core.ExamTest > studyPasses FAILED\nFAILED tests/test_bot.py::test_entry - AssertionError: 3 != 4\n")
        assertEquals("test:ExamTest", e[0].file)
        assertEquals("tests/test_bot.py", e[1].file)
        assertTrue(e[1].msg.contains("AssertionError"))
    }

    @Test fun pythonTraceback() {
        val e = CiErrors.parse("Traceback (most recent call last):\n  File \"/home/runner/work/v/v/backend/auto_bot.py\", line 88, in run\n    x = y\nNameError: name 'y' is not defined\n")
        assertEquals("backend/auto_bot.py", e[0].file)
        assertEquals(88, e[0].line)
        assertTrue(e[0].msg.startsWith("NameError"))
    }

    @Test fun briefIsShortAndEmptyForNothing() {
        assertEquals("", CiErrors.brief(emptyList()))
        assertTrue(CiErrors.brief(listOf(CiErrors.CiError("a.kt", 3, 1, "x"))).contains("a.kt:3"))
    }
}
