package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File

/** 2.73.0 trial: the intent step on spoken-style requests with the real free models (keys from the environment, never printed). */
class SamjhoLive {
    private fun load(root: String, t: SelfEdit.Target): Map<String, String> = File(root).walkTopDown().filter { it.isFile }
        .map { it.relativeTo(File(root)).path to it }
        .filter { (p, _) -> t.prefixes.any { p.startsWith(it) } && t.exts.any { p.endsWith(it) } && !p.contains("__pycache__") }
        .associate { (p, f) -> p to f.readText() }

    @Test fun run() {
        val msgs = System.getenv("MSGS") ?: return
        if (!File(msgs).exists()) return
        val gem = System.getenv("GEMINI_API_KEY") ?: ""; val nv = System.getenv("NVIDIA_API_KEY") ?: ""
        val gq = System.getenv("GROQ_API_KEY") ?: ""; val orK = System.getenv("OPENROUTER_API_KEY") ?: ""
        val only = System.getenv("ONLY") ?: ""   // "gemini" or "nvidia": one model alone
        val bk = load(System.getenv("VK_DIR")!!, SelfEdit.BK); val app = load(System.getenv("APP_DIR")!!, SelfEdit.APP)
        val learned = System.getenv("LEARNED")?.let { File(it) }?.takeIf { it.exists() }?.readText()
        if (learned != null) { val a = JSONArray(learned); for (i in 0 until a.length()) Samjho.learn(a.getJSONObject(i).getString("s"), a.getJSONObject(i).getString("m")) }
        val a = JSONArray(File(msgs).readText())
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            var text = if (o.has("voice")) Awaaz.best((0 until o.getJSONArray("voice").length()).map { o.getJSONArray("voice").getString(it) }).text else o.getString("text")
            var heard = ""
            if (o.has("voice")) {   // 2.73.1: the dictated message is read as a whole first
                val gs = (0 until o.getJSONArray("voice").length()).map { Awaaz.fix(o.getJSONArray("voice").getString(it)).text }
                val (h, _) = Samjho.askWith(Samjho.voicePrompt(gs, Samjho.hints(text)), if (only == "nvidia") "" else gem, if (only == "gemini") "" else nv, "", "") { Samjho.parseHeard(it) }
                if (h != null) { heard = h.text + (if (!h.sure) " (पक्का नहीं; दूसरा: " + h.other + ")" else ""); text = h.text }
                Thread.sleep(4000)
            }
            val t0 = System.currentTimeMillis()
            val r = JSONObject().put("id", o.get("id").toString()).put("text", text).put("heard", heard)
            if (!Samjho.workish(text)) r.put("route", "question-path (no intent step)")
            if (Samjho.ruleFirst(text)) { r.put("kind", "locked").put("who", "app") }
            else if (Samjho.workish(text)) {
                val hits = LinkedHashMap<String, List<Samjho.Hit>>()
                for (tg in Samjho.targets(text)) hits[tg] = Samjho.codeHits(if (tg == "BK") bk else app, text)
                val p = Samjho.prompt(text, Samjho.hints(text), hits, "", Samjho.LOCK_NOTE)
                val (g0, who) = Samjho.askAi(p, if (only == "nvidia") "" else gem, if (only == "gemini") "" else nv, if (only.isEmpty()) gq else "", if (only.isEmpty()) orK else "")
                val g = g0?.let { Samjho.check(it, text, bk.keys) }
                r.put("who", who).put("hits", JSONArray(hits.flatMap { (k, v) -> v.take(4).map { "$k ${it.file}:${it.line}" } }))
                if (g == null) r.put("kind", "fail") else r.put("app", g.app).put("kind", g.kind).put("file", g.file).put("seen", g.seen).put("want", g.want)
                    .put("request", g.request).put("question", g.question).put("more", g.more).put("route", g.route)
                if (g != null && g.kind == "locked") r.put("lock", Samjho.lockText(g, text))
                if (g != null && g.kind == "change") r.put("card", Samjho.card(g))
                Thread.sleep(6500)   // free-tier pace
            }
            r.put("ms", System.currentTimeMillis() - t0)
            out.put(r)
            println("INTENT " + r.toString())
        }
        File(System.getenv("OUT") ?: "intent-out.json").writeText(out.toString(1))
    }
}
