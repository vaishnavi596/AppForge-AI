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
