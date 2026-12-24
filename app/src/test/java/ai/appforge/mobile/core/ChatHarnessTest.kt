package ai.appforge.mobile.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 2.42.0: the test bench. Real chat questions go through the app's own brain without a phone:
 * which way each one goes, the app's own answer and time, and for questions that need the AI,
 * how complete the question packet is. With NVIDIA_API_KEY (and HARNESS_LIVE=1) the packets also
 * go to the real model and each answer is checked (every part answered, sums right, answer shape).
 * The report goes to app/build/harness/report.md; CI prints it and keeps it as an artifact.
 */
class ChatHarnessTest {
    data class Case(val group: String, val q: String, val expect: String, val must: List<String>)
    data class Row(val c: Case, val path: String, val ok: Boolean, val ms: Long, val note: String, val plan: Brain.Plan? = null)

    private val today = LocalDate.of(2026, 12, 11)

    private fun cases(): List<Case> {
        val text = javaClass.classLoader!!.getResource("harness/cases.tsv")!!.readText(Charsets.UTF_8)
        return text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
            val p = l.split('\t')
            Case(p[0], p[1].replace("\\n", "\n"), p.getOrElse(2) { "model" }, p.getOrElse(3) { "" }.split('|').map { it.trim() }.filter { it.isNotEmpty() })
        }
    }

    private fun loadKb() {
        val dir = listOf(File("../kb"), File("kb")).firstOrNull { it.isDirectory } ?: return
        Knowledge.use(dir.listFiles { f -> f.name.endsWith(".txt") }!!.sortedBy { it.name }.flatMap { Knowledge.parse(it.name.removeSuffix(".txt"), it.readText(Charsets.UTF_8)) })
    }

    private fun pathOk(expect: String, path: String) = when (expect) {
        "local" -> path in setOf("calc", "plan-local", "rules", "knowledge")
        else -> path == expect
    }

    @Test fun bench() {
        loadKb()
        val rows = ArrayList<Row>()
        for (c in cases()) {
            val t0 = System.nanoTime()
            val r = try { Router.route(c.q, today) } catch (e: Throwable) { Router.Route("crash:" + e.javaClass.simpleName) }
            val ms = (System.nanoTime() - t0) / 1_000_000
            var ok = pathOk(c.expect, r.path)
            var note = ""
            if (ok && c.must.isNotEmpty()) {
                val a = r.answer ?: ""
                if (c.must.none { a.contains(it) }) { ok = false; note = "जवाब में " + c.must.joinToString(" या ") + " नहीं: " + a.replace("\n", " ").take(90) }
            }
            if (!ok && note.isEmpty()) note = "गया: " + r.path + " (चाहिए: " + c.expect + ")"
            rows.add(Row(c, r.path, ok, ms, note, r.plan))
        }
        // files: CSV summary and a long text, with no model
        val csv = "नाम,दिन,कमाई\nराम,5,2500\nश्याम,7,3500\nमोहन,3,1500\n"
        val s = DocRead.csvSummary(csv)
        rows.add(Row(Case("फ़ाइल", "CSV का सार (कुल/औसत)", "file", emptyList()), "file", s.contains("7500") && s.contains("2500"), 0, if (s.contains("7500")) "" else "सार: " + s.take(90)))
        val long = (1..40).joinToString("\n\n") { i -> if (i == 27) "अध्याय $i: नींव की गहराई कम से कम चार फुट रखें और नीचे पीसीसी डालें।" else "अध्याय $i: " + "सामान्य बातें और विवरण। ".repeat(30) }
        val pieces = LongRead.chunk(long)
        val best = LongRead.relevant(pieces, "नींव की गहराई कितनी रखें", 2)
        val found = best.any { pieces[it].contains("चार फुट") }
        rows.add(Row(Case("फ़ाइल", "लंबा लेख (" + long.length + " अक्षर, " + pieces.size + " टुकड़े): सही टुकड़ा ढूँढना", "file", emptyList()), "file", found, 0, if (found) "" else "सही टुकड़ा नहीं मिला"))

        // the question packets for everything that goes to the AI
        val packets = rows.filter { it.path == "model" && it.plan != null }.map { r ->
            val pk = Brain.packet(r.plan!!, emptyList(), "")
            Triple(r, pk, Router.packetScore(r.plan, pk))
        }

        // live: real model answers (only with a key)
        val live = ArrayList<String>()
        var liveDone = 0; var liveGood = 0
        val nv = System.getenv("NVIDIA_API_KEY").orEmpty().trim()
        val gem = System.getenv("GEMINI_API_KEY").orEmpty().trim()
        val wantLive = System.getenv("HARNESS_LIVE") == "1"
        val local = LocalLlm.on || LocalLlm.gemOn   // trial: a small model on this machine (or Gemini as the cloud baseline) instead of NVIDIA
        fun askAi(m: List<ChatTurn>): AiAnswer = if (LocalLlm.on) LocalLlm.chat(m) else if (LocalLlm.gemOn) LocalLlm.gem(m) else AiClient.nvidiaDirect(nv, m)
        if (wantLive && (nv.isNotEmpty() || local)) {
            val pool = Executors.newFixedThreadPool(if (LocalLlm.on) 1 else 3)
            val jobs = packets.take(15).map { (r, pk, _) ->
                pool.submit<String> {
                    val t0 = System.nanoTime()
                    var a = try { askAi(listOf(ChatTurn("user", pk))) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                    val reqs = if (a.error == null) Toolbox.requests(a.text) else emptyList()
                    if (reqs.isNotEmpty()) {   // 2.46.0: like the app, run the tool round (here the tools find nothing) and score the answer after it
                        val res = reqs.joinToString("\n\n") { "[टूल " + it.first + "]\nइस जाँच में इससे जुड़ा कुछ नहीं मिला।" }
                        val a2 = try { askAi(listOf(ChatTurn("user", pk), ChatTurn("model", a.text), ChatTurn("user", "ऐप ने आपके माँगे टूल चलाए। नतीजे:\n" + res + "\n\nअब इन्हीं नतीजों से मालिक के सवाल का पूरा जवाब दें। TOOL: दोबारा न लिखें।"))) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                        if (a2.error == null && a2.text.isNotBlank()) a = a2
                    }
                    val sec = (System.nanoTime() - t0) / 1_000_000_000
                    if (a.error != null || a.text.isBlank()) return@submit "✗ " + r.c.q.lines().first().take(60) + " — ग़लती: " + (a.error ?: "ख़ाली") + " (" + sec + "s)"
                    val miss = Brain.missingParts(a.text, r.plan!!)
                    val sums = try { Calc.checkText(a.text) } catch (e: Exception) { emptyList() }
                    val shape = Regex("पक्का|अंदाज़ा|अंदाजा|नहीं पता").containsMatchIn(a.text)
                    val enough = a.text.length >= 120
                    val latex = Brain.plainMath(a.text) != a.text
                    val fake = Brain.fakeCommands(a.text)
                    val pts = listOf(miss.isEmpty(), sums.isEmpty(), shape, enough, !latex, fake.isEmpty()).count { it }
                    synchronized(this) { liveDone++; if (pts == 6) liveGood++ }
                    (if (pts == 6) "✓ " else "△ ") + r.c.q.lines().first().take(60) + " — " + pts + "/6, " + sec + "s" +
                        (if (latex) ", LaTeX लिखा (ऐप सादा कर देता है)" else "") + (if (fake.isNotEmpty()) ", गढ़ी कमांड: " + fake.joinToString(" / ") else "") +
                        (if (miss.isNotEmpty()) ", छूटे हिस्से " + miss.joinToString(",") { it.n.toString() } else "") +
                        (if (sums.isNotEmpty()) ", हिसाब ग़लत: " + sums.first().take(60) else "") +
                        (if (!shape) ", पक्का/अंदाज़ा नहीं लिखा" else "") + (if (!enough) ", बहुत छोटा" else "") +
                        "\n   ↳ " + a.text.replace("\n", " ").take(160)
                }
            }
            jobs.forEach { live.add(try { it.get(if (local) 1500L else 240L, TimeUnit.SECONDS) } catch (e: Exception) { "✗ समय पूरा" }) }
            pool.shutdownNow()
            // 2.45.0: does the AI ask for the right tool when it cannot know the answer itself?
            for ((q, want) in listOf("पिछली बार आपने जो सुधारों की सूची दी थी, उसका तीसरा सुधार क्या था?" to "list",
                                     "मेरी जुड़ी हुई फ़ाइल notes.txt में गोदाम का किराया कितना लिखा है?" to "file")) {
                val okNames = if (want == "list") setOf("list", "memory") else setOf(want)   // 2.46.0: memory also gives the saved lists
                val pk = Brain.packet(Brain.plan(q, emptyList()), emptyList(), "")
                val t1 = System.nanoTime()
                val a = try { askAi(listOf(ChatTurn("user", pk))) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
                val got = Toolbox.requests(a.text).map { it.first }
                val ok = a.error == null && got.any { it in okNames }
                liveDone++; if (ok) liveGood++
                live.add((if (ok) "✓ " else "✗ ") + "टूल चुनना: " + q.take(50) + " — चाहिए " + want + ", AI ने माँगा: " + (got.joinToString(",").ifBlank { "कोई नहीं" }) +
                    ", " + (System.nanoTime() - t1) / 1_000_000_000 + "s" + (if (a.error != null) ", ग़लती: " + a.error else "") + "\n   ↳ " + a.text.replace("\n", " ").take(160))
            }
            // a bill photo read by the AI
            if (!local) {
            val b64 = javaClass.classLoader!!.getResource("harness/receipt.jpg.b64")!!.readText().trim()
            val prompt = "इस बिल में दुकान का नाम और कुल रकम (TOTAL) क्या है? छोटा जवाब।"
            val t0 = System.nanoTime()
            // same order as the app (Media.kt): NVIDIA first, Gemini only when NVIDIA cannot
            try { AiClient.nvidiaCheckAvailable(nv) } catch (e: Throwable) { }   // as the app does at start: only models this key can see
            var who = "NVIDIA"; var why = ""
            var img: String? = try { AiClient.nvidiaVision(nv, b64, prompt).let { if (it.first == null) why = "NVIDIA: " + it.second; it.first } } catch (e: Throwable) { why = "NVIDIA: " + e.javaClass.simpleName; null }
            if (img == null && gem.isNotEmpty()) {
                who = "Gemini (NVIDIA नहीं पढ़ पाया)"
                img = try { AiClient.geminiVision(gem, b64, prompt).let { if (it.error != null) { why += " • Gemini: " + it.error; null } else it.text } } catch (e: Throwable) { why += " • Gemini: " + e.javaClass.simpleName; null }
            }
            val text = img ?: ("ग़लती: " + why)
            val sec = (System.nanoTime() - t0) / 1_000_000_000
            val read = text.contains("11700") || text.contains("11,700")
            live.add((if (read) "✓ " else "✗ ") + "बिल की फ़ोटो पढ़ना (" + who + ", " + sec + "s): " + text.replace("\n", " ").take(400))
            liveDone++; if (read) liveGood++
            }
        }

        // the report
        val sb = StringBuilder()
        val okN = rows.count { it.ok }
        sb.append("# 4G AI जाँच-बेंच ").append(AppCore.VERSION).append("\n\n")
        sb.append("**ऐप की अपनी समझ: ").append(okN).append("/").append(rows.size).append(" सही**")
        val modelN = rows.count { it.path == "model" }
        sb.append(" • AI के पास गए: ").append(modelN).append(" • बिना AI: ").append(rows.size - modelN).append("\n\n")
        sb.append("| हिस्सा | सही | औसत समय |\n|---|---|---|\n")
        rows.groupBy { it.c.group }.forEach { (g, l) -> sb.append("| ").append(g).append(" | ").append(l.count { it.ok }).append("/").append(l.size).append(" | ").append(l.map { it.ms }.average().toLong()).append(" ms |\n") }
        val bad = rows.filter { !it.ok }
        if (bad.isNotEmpty()) {
            sb.append("\n## जो ग़लत गया\n")
            bad.forEach { sb.append("- [").append(it.c.group).append("] ").append(it.c.q.replace("\n", " / ").take(80)).append(" → ").append(it.note).append("\n") }
        }
        val gaps = rows.filter { it.path == "model" && it.c.expect != "model" }
        if (gaps.isNotEmpty()) {
            sb.append("\n## ऐप ख़ुद कर सकता था, पर AI के पास गया (अगला सुधार)\n")
            gaps.forEach { sb.append("- ").append(it.c.q.replace("\n", " / ").take(80)).append("\n") }
        }
        sb.append("\n## AI को जाने वाले सवाल-पैकेट की पूर्णता\n")
        if (packets.isEmpty()) sb.append("कोई नहीं\n") else {
            sb.append("औसत ").append(String.format("%.1f", packets.map { it.third.first }.average())).append("/6\n")
            packets.filter { it.third.first < 6 }.forEach { sb.append("- ").append(it.first.c.q.lines().first().take(60)).append(": ").append(it.third.second.joinToString(", ")).append("\n") }
        }
        sb.append("\n## असली AI से जवाब\n")
        if (!wantLive) sb.append("इस बार नहीं चलाया (सिर्फ़ जाँच-बेंच वाले workflow में चलता है)\n")
        else if (local) { sb.append("मॉडल: ").append(if (LocalLlm.on) LocalLlm.name else "Gemini " + LocalLlm.gemUsed).append(" • ").append(if (LocalLlm.on) LocalLlm.stats() else "क्लाउड").append(" • बिल की फ़ोटो नहीं (यह सिर्फ़ पाठ वाला मॉडल)\n"); sb.append("पूरे और जाँचे हुए: ").append(liveGood).append("/").append(liveDone).append("\n"); live.forEach { sb.append("- ").append(it).append("\n") } }
        else if (nv.isEmpty()) sb.append("NVIDIA चाबी GitHub में नहीं है: AppForge-AI → Settings → Secrets and variables → Actions → New repository secret → NVIDIA_API_KEY\n")
        else { sb.append("पूरे और जाँचे हुए: ").append(liveGood).append("/").append(liveDone).append("\n"); live.forEach { sb.append("- ").append(it).append("\n") } }
        val out = File("build/harness").also { it.mkdirs() }
        File(out, "report.md").writeText(sb.toString())
        File(out, "score.txt").writeText("own=" + okN + "/" + rows.size + " live=" + liveGood + "/" + liveDone + "\n")
        println(sb)

        // hard line: commands and crashes must never break
        val cmdBad = rows.filter { (it.c.group == "आदेश" && !it.ok) || it.path.startsWith("crash") }
        assertTrue("आदेश/क्रैश:\n" + cmdBad.joinToString("\n") { it.c.q + " → " + it.note }, cmdBad.isEmpty())
    }
}
