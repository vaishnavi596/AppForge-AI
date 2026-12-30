package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 2.78.0: the active memory holds 2,000; nothing is lost; the filter, search and backup stay quick at that size. */
class Memory278Test {
    private fun nb(): Notebook { val f = File.createTempFile("arch", ".jsonl"); f.delete(); f.deleteOnExit(); return Notebook(RealPrefs(), f) }
    private val topics = listOf("निफ्टी", "बैंकनिफ्टी", "सेंसेक्स", "क्रिप्टो", "सोना", "चाँदी", "सर्वर", "बैकअप", "चाबी", "रिपोर्ट", "टीवी", "मेकअप", "होमस्टे", "सिलीगुड़ी", "बिजली", "ईंट")
    private fun entry(i: Int, t0: Long): Notebook.Entry {
        val a = topics[i % topics.size]; val b = topics[(i / 7) % topics.size]; val c = topics[(i / 31) % topics.size]
        val q = "सवाल $i: $a और $b का हाल क्या है, नंबर ${i * 13 % 997}"
        val ans = "जवाब $i: $a $b $c के बारे में तय हुआ कि शब्द${i} शब्द${i + 1} शब्द${i * 3} आगे देखेंगे। " + "विवरण ".repeat(40 + i % 60)
        return Notebook.Entry(q, ans, t0 + i * 60_000L)
    }

    /** The pair-by-pair filter of 2.76.0/2.77.0, kept here only to prove the new one gives the very same answer. */
    private fun oldJudge(list: List<Notebook.Entry>): Map<String, String> {
        val chat = Regex("आपकी अनुमति के साथ|मैंने .*शुरू कर दी|मैं अभी|कृपया|धन्यवाद")
        val sha = Regex(", ([0-9a-f]{7,})\\)\\s*$")
        fun g(q: String) = when { q.startsWith("सीखा: ") -> "s"; q.startsWith("BOT KING सुधार") -> "b"; else -> "o" }
        val keeper = HashMap<String, String>(); val seen = ArrayList<Pair<Set<String>, Notebook.Entry>>()
        for (e in list.sortedByDescending { it.t }) {
            val b = MemFilter.body(e)
            if (chat.containsMatchIn(b) || Notebook.isDenial(e.q + " " + e.a)) continue
            val w = Notebook.words(b); var k: Notebook.Entry? = null
            for ((w2, e2) in seen) {
                if (g(e.q) != g(e2.q)) continue
                if (g(e.q) == "b") { val s1 = sha.find(e.a)?.groupValues?.get(1); if (s1 != null && s1 == sha.find(e2.a)?.groupValues?.get(1)) { k = e2; break }; continue }
                if (w.size < 4 || w2.size < 4) continue
                val c = w.count { it in w2 }
                if (c.toDouble() / (w.size + w2.size - c) >= 0.6 || c.toDouble() / minOf(w.size, w2.size) >= 0.8) { k = e2; break }
            }
            if (k == null) seen.add(w to e) else keeper[e.q] = k.q
        }
        return keeper
    }

    @Test fun limitIs2000() { assertEquals(2000, Notebook.KEEP) }

    @Test fun twoThousandStayActiveAndMoreGoToArchiveNotLost() {
        val n = nb(); val t0 = 1_700_000_000_000L
        val list = (0 until 2200).map { entry(it, t0) }
        n.mergeFrom(list)
        assertEquals(2000, n.all().size)
        assertEquals(200, n.archive().size)
        assertEquals(2200, n.total())
        // the oldest 200 are in the archive and still found by search
        assertTrue(n.archive().all { it.w == "old" })
        val r = n.relevant(list[5].q, 8)
        assertTrue(r.any { it.q == list[5].q })
    }

    @Test fun oldPhoneWith303PlusArchiveKeepsEverything() {
        val n = nb(); val t0 = 1_700_000_000_000L
        val active = (0 until 303).map { entry(it, t0) }
        n.mergeFrom(active)
        n.toArchive((303 until 473).map { Notebook.Archived(entry(it, t0 - 10_000_000L), "old", t0) })
        assertEquals(303, n.all().size); assertEquals(473, n.total())
        repeat(5) { n.add("नया सवाल $it क्या है", "नया जवाब $it") }
        assertEquals(308, n.all().size); assertEquals(478, n.total())
    }

    @Test fun quickAt2200() {
        val n = nb(); val t0 = 1_700_000_000_000L
        val list = (0 until 2200).map { entry(it, t0) }
        var s = System.nanoTime(); n.mergeFrom(list); val tMerge = (System.nanoTime() - s) / 1_000_000
        s = System.nanoTime(); repeat(20) { n.add("और सवाल $it निफ्टी सोना", "और जवाब $it") }; val tAdd = (System.nanoTime() - s) / 1_000_000 / 20
        s = System.nanoTime(); repeat(50) { n.relevant("निफ्टी और सोना का हाल क्या है नंबर $it", 8) }; val tRel = (System.nanoTime() - s) / 1_000_000 / 50
        s = System.nanoTime(); repeat(50) { n.find("सवाल $it: निफ्टी और बैंकनिफ्टी का हाल") }; val tFind = (System.nanoTime() - s) / 1_000_000 / 50
        s = System.nanoTime(); val v = MemFilter.judge(n.all()); val tJudge = (System.nanoTime() - s) / 1_000_000
        s = System.nanoTime(); oldJudge(n.all()); val tOld = (System.nanoTime() - s) / 1_000_000
        repeat(3) { MemFilter.judge(n.all()) }
        s = System.nanoTime(); MemFilter.doubles(n.all()); val tD = (System.nanoTime() - s) / 1_000_000
        s = System.nanoTime(); MemFilter.judge(n.all()); val tJ2 = (System.nanoTime() - s) / 1_000_000
        s = System.nanoTime(); n.all().forEach { Notebook.words(MemFilter.body(it)) }; val tW = (System.nanoTime() - s) / 1_000_000
        println("BENCH warm: doubles ${tD}ms judge ${tJ2}ms words ${tW}ms")
        println("BENCH 2200: merge ${tMerge}ms, add ${tAdd}ms, relevant ${tRel}ms, find ${tFind}ms, filter ${tJudge}ms (old way ${tOld}ms), verdicts ${v.size}")
        assertTrue("filter $tJudge ms", tJudge < 1500)
        assertTrue("relevant $tRel ms", tRel < 200)
    }

    @Test fun newFilterSameAsOld() {
        val t0 = 1_700_000_000_000L
        val base = (0 until 600).map { entry(it, t0) }
        // doubles: near copies of some entries, BOT KING lines with a shared commit id, short ones
        val extra = (0 until 80).map { val e = base[it * 7]; Notebook.Entry(e.q + " दोबारा", e.a.replace("आगे", "बाद में"), t0 + 10_000_000L + it) } +
            (0 until 20).map { Notebook.Entry("BOT KING सुधार $it", "लगा $it (pilot, ${if (it % 2 == 0) "a1b2c3d4" else "ffee0011"})", t0 + 20_000_000L + it) } +
            (0 until 20).map { Notebook.Entry("सीखा: बात $it", "[सीख] निफ्टी सोना चाँदी सर्वर ${it % 3} बैकअप", t0 + 30_000_000L + it) }
        val all = base + extra
        val oldK = oldJudge(all)
        val newK = MemFilter.doubles(all).mapValues { it.value.q }
        assertTrue(oldK.size >= 40)
        assertEquals(oldK, newK)
        // and on 2,200
        val big = (0 until 2200).map { entry(it, t0) } + extra
        assertEquals(oldJudge(big), MemFilter.doubles(big).mapValues { it.value.q })
    }

    @Test fun bigBackupIsReadAsPlainText() {
        // over 1 MB GitHub gives no inline text: the raw read is used; a failed raw read stops (nothing is overwritten)
        val arr = JSONArray(); (0 until 2000).forEach { arr.put(JSONObject().put("q", "q$it").put("a", "उत्तर ".repeat(120)).put("t", it)) }
        val text = arr.toString()
        assertTrue(text.toByteArray().size > 1_000_000)
        val big = JSONObject().put("sha", "abc").put("size", text.toByteArray().size).put("encoding", "none").put("content", "")
        assertEquals(text, MemorySync.contentOf(big) { Pair(200, text) })
        assertNull(MemorySync.contentOf(big) { Pair(403, "") })
        val small = JSONObject().put("sha", "abc").put("size", 4).put("encoding", "base64").put("content", java.util.Base64.getEncoder().encodeToString("[1]".toByteArray()))
        assertEquals("[1]", MemorySync.contentOf(small) { fail("no raw read for a small file"); Pair(0, "") })
        val empty = JSONObject().put("sha", "abc").put("size", 0).put("encoding", "base64").put("content", "")
        assertEquals("", MemorySync.contentOf(empty) { Pair(500, "") })
    }
}
