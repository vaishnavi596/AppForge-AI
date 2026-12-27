package ai.appforge.mobile.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuessGuardTest {
    @Test fun numberChangeWithoutProofIsGuess() {
        assertTrue(Evidence.guessedChange("सर्वर टाइमआउट 90 से 45 सेकंड कर दो", false))
        assertTrue(Evidence.guessedChange("सर्वर timeout 90 → 45", true))
    }
    @Test fun withFileLineAndCodeReadIsNotGuess() {
        assertFalse(Evidence.guessedChange("AiClient.kt:120 में timeout 90 से 45 करना है", true))
    }
    @Test fun plainTextIsNotGuess() {
        assertFalse(Evidence.guessedChange("आज बाज़ार बंद है, सब ठीक है", false))
    }
    @Test fun finishLowersConfidenceAndWarns() {
        val out = Evidence.finish("टाइमआउट 90 से 45 सेकंड करो\nभरोसा: ऊँचा", true, true, true, false, false, emptyList())
        assertTrue(out.contains("अंदाज़ा"))
        assertTrue(out.contains("भरोसा: कम"))
    }
}

class HardLockTest {
    @Test fun changeAnswerWithoutCodeIsLocked() {
        val r = Evidence.lockedAnswer("B651 का मतलब क्या है", "B651 संकेत मिलते ही ट्रेड लगाता है", false)
        assertTrue(r != null && r.startsWith("🔒"))
    }
    @Test fun codeReadWithFileLineIsShown() {
        assertTrue(Evidence.lockedAnswer("B651 का मतलब क्या है", "ops/x.py:12 में ₹2 इंतज़ार है", true) == null)
    }
    @Test fun codeReadWithoutFileLineIsLocked() {
        assertTrue(Evidence.lockedAnswer("B651 क्या करता है", "यह ₹2 इंतज़ार करता है", true) != null)
    }
    @Test fun plainReportQuestionIsNotLocked() {
        assertTrue(Evidence.lockedAnswer("सब ठीक है क्या", "26 में से 26 ठीक", false) == null)
    }
}

class HardLockPastedTest {
    @Test fun pastedLogIsNeverLocked() {
        val q = "📋 काम का लॉग (कॉपी करके भेजें)\nऐप 2.58.0\nसवाल: कुछ सुधार कारण कोड\n" + "x\n".repeat(10)
        assertTrue(Evidence.lockedAnswer(q, "B651 कुछ", true) == null)
    }
}

class PhoneByteDecodeTest {
    @Test fun rawByteCharsAreDecoded() {
        val hi = "नमस्ते"
        val raw = hi.toByteArray(Charsets.UTF_8).map { b -> val v = b.toInt() and 0xFF; val keep = (33..126) + (161..172) + (174..255); if (v in keep) v.toChar() else (256 + listOf(0..32, 127..160, listOf(173)).flatten().indexOf(v)).toChar() }.joinToString("")
        assertTrue(PhoneAi.unbyte("Ġ" + raw).contains(hi))
    }
    @Test fun loopingTextIsNotUsable() {
        assertTrue(!PhoneAi.usable("हहहहहहहहहहहहहहहह"))
        assertTrue(PhoneAi.usable("आज बाज़ार बंद है और सब ठीक है।"))
    }
}

class AiListTest {
    @Test fun openRouterQuestionIsAnsweredByTheApp() {
        assertTrue(AiList.isAsk("क्या OpenRouter ऐप में जुड़ा है"))
        assertFalse(AiList.isAsk("ऐप बदलो: OpenRouter हटाओ"))
        assertFalse(AiList.isAsk("Gemini की गड़बड़ क्या है"))
        val a = AiList.answer { it == "openrouter" }
        assertTrue(a.contains("OpenRouter: चाबी सेव है"))
        assertTrue(a.contains("Gemini: चाबी नहीं"))
    }
    @Test fun longPastedTextNamingAnAiIsNoticed() {
        assertTrue(AiList.mentions(listOf("x".repeat(900) + " OpenRouter का प्लगइन नहीं")))
        assertFalse(AiList.mentions(listOf("SOL हेज की रिपोर्ट")))
    }
    @Test fun falseClaimsAreCutFromTheAnswer() {
        val bad = "चूंकि कोई फ़ाइल जुड़ी नहीं है, मैं कोड में कोई बदलाव नहीं कर सकता।\n1. SOL कुल +$9.84\n3. **OpenRouter**: चाबी तो है, लेकिन प्लगइन नहीं है।\n* अगर कोड ठीक करवाना है तो **ऐप में फ़ाइल जोड़ें**।\n* बिना फ़ाइल के बदलाव नहीं कर सकता।\n* OpenRouter के मॉडल्स की जानकारी के लिए नेट-खोज करनी होगी।"
        val out = AiList.clean(bad, true, true)
        assertTrue(out.contains("SOL कुल +$9.84"))
        assertFalse(out.contains("प्लगइन नहीं"))
        assertFalse(out.contains("नेट-खोज"))
        assertFalse(out.contains("ऐप में फ़ाइल जोड़ें"))
        assertFalse(out.contains("चूंकि"))
        assertTrue(out.contains("✂"))
        val fine = "SOL ठीक है। OpenRouter के आज के सवाल पूरे हो गए।"
        assertTrue(AiList.clean(fine, true, true) == fine)
    }
    @Test fun highConfidenceNeedsFileLine() {
        assertTrue(Evidence.finish("सब मेल खाता है", true, true, true, false, false, emptyList()).contains("भरोसा: मध्यम"))
        assertTrue(Evidence.finish("Bk1.kt:10 में है", true, true, true, false, false, emptyList()).contains("भरोसा: ऊँचा"))
    }
}
