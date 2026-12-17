package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FixAskTest {
    @Test fun plainWordsApplyAll() {
        for (s in listOf("सुधार कर दो", "सब सुधार लगा दो", "सारे सुधार लागू करो", "ठीक है, सब सुधार लगा दें", "सब लगा दो", "सुधार लगाओ"))
            assertEquals(s, emptyList<Int>(), Cmd.fixAsk(s, ""))
    }
    @Test fun bareGoAheadIsNotThis() {
        assertNull(Cmd.fixAsk("कर दो", ""))
        assertNull(Cmd.fixAsk("ठीक है", ""))
        assertNull(Cmd.fixAsk("आज मौसम कैसा है", ""))
    }
    @Test fun ownerCode() {
        assertEquals(emptyList<Int>(), Cmd.fixAsk("1234", "1234"))
        assertEquals(listOf(3, 5), Cmd.fixAsk("कोड 1234 3 5", "1234"))
        assertEquals(listOf(2), Cmd.fixAsk("1234, 2", "1234"))
        assertNull(Cmd.fixAsk("9999", "1234"))
        assertNull(Cmd.fixAsk("1234", ""))   // no code set -> never a command
    }
    @Test fun codeShorterThan3Ignored() { assertNull(Cmd.fixAsk("12", "12")) }
}
