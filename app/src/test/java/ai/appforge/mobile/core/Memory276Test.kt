package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Memory276Test {
    private fun nb(): Notebook { val f = File.createTempFile("arch", ".jsonl"); f.delete(); f.deleteOnExit(); return Notebook(RealPrefs(), f) }

    @Test fun nothingIsLostPastTheLimit() {
        val n = nb()
        repeat(Notebook.KEEP + 40) { i -> n.add("सवाल नंबर $i बॉट रिपोर्ट", "जवाब अनोखा" + i + "क") }
        assertEquals(Notebook.KEEP, n.all().size)
        assertEquals(40, n.archive().size)
        assertEquals(Notebook.KEEP + 40, n.total())
        assertTrue(n.archive().all { it.w == "old" })
        // an old one still helps as context
        assertEquals("सवाल नंबर 3 बॉट रिपोर्ट", n.relevant("बॉट रिपोर्ट अनोखा3क", 1).single().q)
    }

    @Test fun removedGoesToTakenAndComesBack() {
        val n = nb()
        n.add("BOT KING सर्वर कहाँ है", "Oracle पर")
        n.remove("BOT KING सर्वर कहाँ है")
        assertTrue(n.all().isEmpty())
        val t = n.taken(); assertEquals(1, t.size); assertEquals("removed", t[0].w)
        n.bringBack(t[0])
        assertEquals(listOf("BOT KING सर्वर कहाँ है"), n.all().map { it.q })
        assertTrue(n.taken().isEmpty())
    }

    @Test fun anOlderBackupDoesNotBringBackWhatWasTakenOut() {
        val n = nb()
        n.add("सीखा: मैं GitHub नहीं पढ़ सकता", "मैं GitHub नहीं पढ़ सकता, यहाँ पेस्ट करें")
        val backup = n.all()
        n.moveOut(mapOf(backup[0].q to "ग़लत"))
        n.mergeFrom(backup)
        assertTrue(n.all().isEmpty())
    }

    @Test fun replacedAnswerIsKept() {
        val n = nb()
        n.add("चाबी कहाँ डालें", "पुराना जवाब"); n.add("चाबी कहाँ डालें", "नया जवाब")
        assertEquals("नया जवाब", n.all().single().a)
        assertEquals("replaced", n.archive().single().w)
    }

    @Test fun filterSortsTheRightWay() {
        val now = 1767100000000L; val day = 86_400_000L
        val e = listOf(
            Notebook.Entry("सीखा: टाइमआउट 1", "[4G AI • 12 दिस॰] सर्वर टाइमआउट 90 से 45 सेकंड घटाया गया AiClient.kt", now - 5 * day),
            Notebook.Entry("सीखा: टाइमआउट 2", "[4G AI • 13 दिस॰] सर्वर टाइमआउट 90 से 45 सेकंड घटाया गया (AiClient.kt)", now - 4 * day),
            Notebook.Entry("सीखा: पहुँच", "सहायक GitHub खाता एक्सेस नहीं कर सकता", now - 9 * day),
            Notebook.Entry("सीखा: घाटा", "[BOT KING • 17 दिस॰] बोट किंग V3 में आज ₹2,510 का नेट नुकसान हुआ है।", now - 13 * day),
            Notebook.Entry("सीखा: चारों", "[4G AI • 12 दिस॰] \"चारों से:\" कमांड Commands.kt में नहीं — जोड़ना होगा", now - 18 * day),
            Notebook.Entry("सीखा: छूना", "TV और BOT KING को नहीं छूना।", now - 18 * day),
            Notebook.Entry("मालिक कौन/भाषा", "मालिक हिंदी में काम करते हैं; जवाब छोटे।", now - 20 * day),
            Notebook.Entry("BOT KING आज का हाल 08 Dec 2026", "रिपोर्ट 2026-12-08: 32 ट्रेड", now - 22 * day),
            Notebook.Entry("BOT KING सुधार: x", "docs: journal back-test 2 (no code change) (2026-12-09, 83ea313)", now - 21 * day),
            Notebook.Entry("BOT KING सुधार: y", "B688: the five a day come from every share (2026-12-24, f999560)", now - 6 * day),
            Notebook.Entry("सीखा: अच्छा", "धन टोकन रोज़ एक्सपायर होता है, सुबह 7 बजे ऑटो-रिन्यूअल लगाएँ", now - 15 * day, 1))
        val v = MemFilter.judge(e, now).associate { it.e.q to it.kind }
        assertEquals(MemFilter.Kind.KEEP, v["सीखा: टाइमआउट 2"])
        assertEquals(MemFilter.Kind.DOUBLE, v["सीखा: टाइमआउट 1"])
        assertEquals(MemFilter.Kind.WRONG, v["सीखा: पहुँच"])
        assertEquals(MemFilter.Kind.LOW, v["सीखा: घाटा"])
        assertEquals(MemFilter.Kind.DOUBT, v["सीखा: चारों"])
        assertEquals(MemFilter.Kind.KEEP_RULE, v["सीखा: छूना"])
        assertEquals(MemFilter.Kind.KEEP_RULE, v["मालिक कौन/भाषा"])
        assertEquals(MemFilter.Kind.LOW, v["BOT KING आज का हाल 08 Dec 2026"])
        assertEquals(MemFilter.Kind.LOW, v["BOT KING सुधार: x"])
        assertEquals(MemFilter.Kind.KEEP, v["BOT KING सुधार: y"])
        assertEquals(MemFilter.Kind.KEEP_RULE, v["सीखा: अच्छा"])
        // apply moves only double, wrong, low; everything stays in the archive with its reason
        val n = nb(); e.forEach { n.add(it.q, it.a) }
        e.filter { it.s > 0 }.forEach { n.mark(it.q, 1) }
        val moved = MemFilter.apply(n, now)
        assertEquals(n.taken().size, moved)
        assertTrue(n.taken().all { it.w.startsWith("filtered:") })
        assertEquals(e.size, n.total())
    }

    @Test fun taughtWordsAreNeverDropped() {
        Samjho.learned = ArrayList()
        repeat(400) { Samjho.learn("शब्द नंबर $it", "मतलब $it") }
        assertEquals(400, Samjho.learned.size)
    }

    @Test fun searchStaysFastWithManyEntries() {
        val n = nb()
        val words = listOf("बॉट", "सर्वर", "रिपोर्ट", "चाबी", "टोकन", "घाटा", "नियम", "सुधार", "कैमरा", "याद", "VIX", "CALL", "PUT", "लॉट", "ऑप्शन")
        val arch = (0 until 20000).map { i -> Notebook.Archived(Notebook.Entry("सीखा: बात $i " + words[i % 15], "[BOT KING] " + (0 until 12).joinToString(" ") { words[(i * 7 + it) % 15] + (i % 97) }, i.toLong()), "old", 0L) }
        n.toArchive(arch)
        repeat(Notebook.KEEP) { i -> n.add("सवाल $i " + words[i % 15], "जवाब " + words[(i + 3) % 15]) }
        n.relevant("बॉट सर्वर रिपोर्ट", 8)   // warms the word cache
        val t0 = System.nanoTime(); repeat(10) { n.relevant("VIX का CALL घाटा क्यों", 8) }; val ms = (System.nanoTime() - t0) / 1e6 / 10
        println("MEMBENCH relevant over " + n.total() + " entries: " + "%.1f".format(ms) + " ms")
        assertTrue("search too slow: $ms ms", ms < 400)
    }
}

class KeyCheck276Test {
    @Test fun volumeKingNotSelectedIsNamed() {
        val jobs = """{"jobs":[{"steps":[{"name":"चाबी: है","conclusion":"success"},{"name":"चाबी: volume-king पढ़ना","conclusion":"success"},
            {"name":"चाबी: volume-king में लिखने का हक़","conclusion":"failure"},{"name":"चाबी: 4g-ai-memory में लिखना","conclusion":"success"}]}]}"""
        val t = GhJob.keyCheckText(jobs, "2027-03-30")
        assertTrue(t, t.startsWith("✕"))
        assertTrue(t, t.contains("✕ volume-king में लिखने का हक़ → चाबी volume-king में अपनी शाखा नहीं बना सकती"))
        assertTrue(GhJob.stopReason(jobs)!!.contains("Workflows"))
    }
}

class RefHint277Test {
    @Test fun hints() {
        assertTrue(SelfEdit.refHint(403, "Resource not accessible by personal access token").contains("Workflows"))
        assertTrue(SelfEdit.refHint(404, "Not Found").contains("Repository access"))
        assertTrue(SelfEdit.refHint(403, "refused by the job's write guard").contains("ताले"))
    }
}

class StripClose277Test {
    private fun prefsWith(end: String): RealPrefs {
        val p = RealPrefs()
        val j = GhJob.Job("20261230-165935", "VIX लाइन ठीक करो", "backend/server_report.py", "sent", System.currentTimeMillis() - 5 * 60_000L)
        GhJob.keepLast(p, j, end, if (end == "stopped") "चाबी" else "")
        return p
    }
    @Test fun closeHidesOnlyThatStrip() {
        val p = prefsWith("failed")
        assertNotNull(GhJob.endedStrip(p))
        GhJob.hideEnded(p)
        assertNull(GhJob.endedStrip(p))
        // a newer job's strip shows again
        val j2 = GhJob.Job("20261230-175000", "VIX लाइन ठीक करो", "backend/server_report.py", "sent", System.currentTimeMillis() - 60_000L)
        GhJob.keepLast(p, j2, "ready", "")
        assertNotNull(GhJob.endedStrip(p))
    }
    @Test fun passedKeyCheckClearsAStopButNotADone() {
        val p = prefsWith("failed")
        GhJob.clearStopAfterCheck(p, "✕ GitHub काम-चाबी में कमी है:")
        assertNotNull(GhJob.endedStrip(p))
        GhJob.clearStopAfterCheck(p, "✔ GitHub काम-चाबी ठीक है:")
        assertNull(GhJob.endedStrip(p))
        val d = prefsWith("ready")
        GhJob.clearStopAfterCheck(d, "✔ GitHub काम-चाबी ठीक है:")
        assertNotNull(GhJob.endedStrip(d))
    }
}
