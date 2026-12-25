package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test

class OpenRouterTest {
    @Test fun onlyZeroPriceTextModelsAreKept() {
        val j = """{"data":[
          {"id":"vendor/paid-coder","pricing":{"prompt":"0.000001","completion":"0.000002"}},
          {"id":"z-ai/glm-5.3:free","pricing":{"prompt":"0","completion":"0","request":"0","image":"0"},"architecture":{"output_modalities":["text"]}},
          {"id":"x/picture:free","pricing":{"prompt":"0","completion":"0"},"architecture":{"output_modalities":["image"]}},
          {"id":"y/chat-small:free","pricing":{"prompt":"0","completion":"0"}},
          {"id":"w/odd","pricing":{"prompt":"0","completion":"0","request":"0.01"}},
          {"id":"v/noprice"}]}"""
        assertEquals(listOf("z-ai/glm-5.3:free", "y/chat-small:free"), OpenRouter.pickFree(j))
    }

    @Test fun keysAreScrubbedBeforeSending() {
        val s = OpenRouter.scrub("मेरी चाबी gsk_abcdef123 और sk-or-v1-xyz और nvapi-QQ है, रिपोर्ट T=|n40|w26|+647")
        assertFalse(s.contains("gsk_abc")); assertFalse(s.contains("sk-or-v1")); assertFalse(s.contains("nvapi-QQ"))
        assertTrue(s.contains("T=|n40|w26|+647"))
    }

    @Test fun oldKeyFilesStillOpenAndNameTheNewSlot() {
        assertEquals("OpenRouter", KeyCarry.NAMES["openrouter"])
        assertEquals("Groq", KeyCarry.NAMES["groq"])
    }
}
