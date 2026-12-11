package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixBookTest {
    private val src = "package ai.appforge.mobile.core\n\nimport java.io.File\n\nobject Demo {\n    fun load(t: String) = JSONObject(t)\n    fun readCount(): Int = 1\n    fun go() = readCuont()\n}\n"

    @Test fun importIsAdded() {
        val ed = FixBook.tryFix(CiErrors.CiError("Demo.kt", 6, 28, "Unresolved reference 'JSONObject'."), src)
        assertNotNull(ed)
        val out = src.replace(ed!!.old, ed.new)
        assertTrue(out.contains("import java.io.File\nimport org.json.JSONObject\n"))
    }

    @Test fun oldCompilerWordingToo() {
        assertNotNull(FixBook.tryFix(CiErrors.CiError("Demo.kt", 6, 28, "Unresolved reference: JSONObject"), src))
    }

    @Test fun alreadyImportedIsNotTouched() {
        assertNull(FixBook.tryFix(CiErrors.CiError("Demo.kt", 3, 8, "Unresolved reference 'File'."), src))
    }

    @Test fun oneLetterTypoIsFixedOnThatLineOnly() {
        val ed = FixBook.tryFix(CiErrors.CiError("Demo.kt", 8, 15, "Unresolved reference 'readCuont'."), src)
        assertNotNull(ed)
        assertTrue(src.replace(ed!!.old, ed.new).contains("fun go() = readCount()"))
    }

    @Test fun unknownNameNoGuess() {
        assertNull(FixBook.tryFix(CiErrors.CiError("Demo.kt", 8, 15, "Unresolved reference 'somethingElse'."), src))
        assertNull(FixBook.tryFix(CiErrors.CiError("x.py", 8, 0, "Unresolved reference 'JSONObject'."), src))
    }

    @Test fun signatureIgnoresNames() {
        assertEquals(FixBook.signature("Unresolved reference 'abc'."), FixBook.signature("Unresolved reference 'xyz'."))
    }

    @Test fun learnedLinesKeepNewestAndReplaceSame() {
        var raw = FixBook.learnedText("", "sig1", "fix A")
        raw = FixBook.learnedText(raw, "sig1", "fix B")
        raw = FixBook.learnedText(raw, "sig2", "fix C")
        val items = FixBook.parseLearned(raw)
        assertEquals(2, items.size)
        assertEquals("fix B", items.first { it.first == "sig1" }.second)
    }
}
