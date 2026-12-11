package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExamTest {
    private fun loadKb() {
        val dir = listOf(File("../kb"), File("kb")).first { it.isDirectory }
        Knowledge.use(dir.listFiles { f -> f.name.endsWith(".txt") }!!.sortedBy { it.name }.flatMap { Knowledge.parse(it.name.removeSuffix(".txt"), it.readText(Charsets.UTF_8)) })
    }

    @Test fun tenQuestionsPerSection() {
        Exam.SECTIONS.forEach { s -> assertEquals(10, Exam.QUESTIONS.count { it.section == s }) }
    }

    /** The app's own understanding must not fall below these marks: a change that breaks the knowledge search or the sure-fix book turns CI red. */
    @Test fun marksDoNotDrop() {
        loadKb()
        val r = Exam.run()
        val failed = r.marks.filter { !it.pass }.joinToString("\n") { "✗ " + it.q.q.take(70) }
        assertTrue("पढ़ाई " + r.score("study") + "/10\n" + failed, r.score("study") >= 8)
        assertTrue("बिल्डिंग " + r.score("build") + "/10\n" + failed, r.score("build") >= 8)
        assertTrue("कोड " + r.score("code") + "/10\n" + failed, r.score("code") >= 9)
        assertEquals("हिसाब-समझ\n" + failed, 10, r.score("brain"))
    }

    @Test fun noKnowledgeMeansLowMarksNotCrash() {
        Knowledge.use(emptyList())
        val r = Exam.run()
        assertEquals(0, r.score("study"))
        assertTrue(r.score("code") >= 5)   // the self-fix half needs no knowledge pack
    }
}
