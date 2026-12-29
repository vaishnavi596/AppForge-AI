package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * TRIAL ONLY (branch trial/bkjob2, never merged): the whole 2.74.0 path end to end with the real code on both sides and a fake GitHub:
 * phone hands over (GhJob.handOver) -> "GitHub" runs BkJobRun.go (NVIDIA writes, BOT KING's own check) -> phone off ->
 * phone opens (GhJob.look) -> result with [लगाओ][हटाओ] -> 'लगाओ' (draft only). Then a job stopped before it started, and a locked one.
 */
class E2E {
    @Test fun run() {
        if (System.getenv("E2E") == null) return
        val rj = RealJob(); rj.t0 = System.currentTimeMillis()
        val mem = ConcurrentHashMap<String, String>()
        val runs = JSONArray()
        var runner: Thread? = null
        val holdStart = System.getenv("HOLD") != null
        SelfEdit.filesHook = { t -> rj.files(t) }
        SelfEdit.callHook = { m, u, b, a ->
            val path = java.net.URLDecoder.decode(u.substringAfter("api.github.com").substringBefore("?"), "UTF-8")
            when {
                u.contains("/4g-ai-memory/contents/") -> {
                    val f = path.substringAfter("/contents/")
                    if (m == "PUT") { mem[f] = String(Base64.getDecoder().decode(JSONObject(b).getString("content"))); 201 to "{}" }
                    else mem[f]?.let { 200 to JSONObject().put("sha", "s").put("content", Base64.getEncoder().encodeToString(it.toByteArray())).toString() } ?: (404 to "{}")
                }
                path.endsWith("/actions/workflows/bk-job.yml/dispatches") -> {
                    val id = JSONObject(b).getJSONObject("inputs").getString("job")
                    rj.note("☁ (परख) GitHub ने काम $id शुरू किया; फ़ोन अब बंद")
                    runs.put(JSONObject().put("id", runs.length() + 1).put("display_title", "BOT KING काम $id").put("status", "in_progress"))
                    if (!holdStart) runner = Thread { BkJobRun().go(id, "fake", rj.nvKey, rj.gem); synchronized(runs) { for (i in 0 until runs.length()) runs.getJSONObject(i).takeIf { it.getString("display_title").endsWith(id) }?.put("status", "completed")?.put("conclusion", "success") } }.apply { start() }
                    204 to ""
                }
                path.endsWith("/actions/workflows/bk-job.yml/runs") -> 200 to JSONObject().put("workflow_runs", runs).toString()
                Regex("/actions/runs/\\d+/cancel$").containsMatchIn(path) && u.contains("AppForge-AI") -> { rj.note("⏹ (परख) GitHub पर रन रोका"); 202 to "{}" }
                else -> rj.fake(m, u, b, a)
            }
        }
        val prefs = RealJob.MemPrefs(); SelfEdit.restore(prefs); GhJob.setOn(prefs, true)
        val req = "रिपोर्ट की India VIX लाइन में 'बदलाव None%' छपता है। बदलाव न मिले तो None की जगह - दिखे; VIX का भाव और असली बदलाव वैसे ही रहें। सिर्फ़ यही ठीक करो।"
        rj.note("👤 'हाँ' दबाया")
        rj.note("📱 " + GhJob.handOver("fake", req, "backend/server_report.py", prefs))
        rj.note("📱 (दूसरा काम उसी समय) " + GhJob.handOver("fake", "कैंडल लाइन", "backend/server_report.py", prefs))
        runner?.join()
        rj.resetPhone()   // a fresh app process later: only prefs survive
        SelfEdit.restore(prefs)
        rj.note("📱 ऐप खुला → " + (GhJob.look("fake", prefs) ?: "(अभी चल रहा)"))
        val ch = SelfEdit.pending?.let { rj.branches[it.branch] } ?: emptyMap()
        rj.note("⚖ जज: " + (if (ch.isEmpty()) "NO CHANGE" else rj.judge(ch, "test_4gai_vix_none.py")))
        if (SelfEdit.pending != null) rj.note("📱 लगाओ → " + SelfEdit.apply("fake"))
        rj.note("🔒 ताला: " + GhJob.handOver("fake", "ऑटो बोट में स्टॉप लॉस 7% से 10% कर दो", "backend/auto_bot.py", prefs))
        runner?.join(); rj.resetPhone(); SelfEdit.restore(prefs)
        rj.note("📱 ऐप खुला → " + (GhJob.look("fake", prefs) ?: "(अभी चल रहा)"))
        println("E2E-DONE")
    }
}
