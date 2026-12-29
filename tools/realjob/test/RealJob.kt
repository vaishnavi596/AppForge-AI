package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * TRIAL ONLY (branch trial/realjob, never merged). The phone's real path for a BOT KING job, run on the bench:
 * Samjho.understand -> card -> 'हाँ' -> SelfEdit.auto (pick files, write, own branch, wait for the check) -> 'लगाओ'.
 * GitHub is faked: reads come from a checkout of the release branch, writes are kept in memory, and the
 * "check" is BOT KING's own 5-shard test run on the changed copy. Nothing is pushed anywhere. Keys come from the environment.
 */
class RealJob {
    val vk = File(System.getenv("VK_DIR") ?: "vk")
    val app = File(System.getenv("APP_DIR") ?: ".")
    val work = File(System.getenv("WORK") ?: "/tmp/rj").apply { mkdirs() }
    val branches = ConcurrentHashMap<String, MutableMap<String, String>>()   // branch -> changed files
    val ciCache = ConcurrentHashMap<String, Pair<String, String>>()           // content hash -> (state, failed shards)
    val log = JSONArray()
    var t0 = 0L
    @Volatile var freezeOnCi: String? = null   // a branch whose first check "turns the phone off"
    @Volatile var frozen = false
    val calls = JSONArray()

    fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun root(url: String) = if (url.contains("/volume-king/")) vk else app
    fun read(repo: File, ref: String, path: String): String? {
        branches[ref]?.get(path)?.let { return it }
        val f = File(repo, path); return if (f.isFile) f.readText() else null
    }
    fun files(t: SelfEdit.Target): Map<String, String> {
        val r = if (t.repo.endsWith("volume-king")) vk else app
        return r.walkTopDown().filter { it.isFile && !it.path.contains("/.git/") }.map { it.relativeTo(r).path to it }
            .filter { (p, _) -> t.prefixes.any { p.startsWith(it) } && t.exts.any { p.endsWith(it) } && !p.contains("__pycache__") }
            .associate { (p, f) -> p to f.readText() }
    }

    fun fake(method: String, url: String, body: String?, accept: String): Pair<Int, String> {
        val u = java.net.URLDecoder.decode(url.substringAfter("api.github.com"), "UTF-8")
        val path = u.substringBefore("?"); val q = u.substringAfter("?", "")
        calls.put("$method $path")
        val repo = root(url)
        if (!url.contains("/volume-king/") && !url.contains("/AppForge-AI/")) return if (method == "GET") 404 to "{}" else 201 to "{}"   // the private log repo
        Regex("/commits/(.+)$").find(path)?.let { return 200 to JSONObject().put("sha", "base-" + it.groupValues[1].hashCode()).toString() }
        if (path.contains("/git/trees/")) {
            val arr = JSONArray()
            repo.walkTopDown().filter { it.isFile && !it.path.contains("/.git/") }.forEach { arr.put(JSONObject().put("path", it.relativeTo(repo).path).put("type", "blob")) }
            return 200 to JSONObject().put("tree", arr).toString()
        }
        Regex("/git/ref/heads/(.+)$").find(path)?.let { val b = it.groupValues[1]
            return if (b.startsWith("self/") && !branches.containsKey(b)) 404 to "{}" else 200 to JSONObject().put("object", JSONObject().put("sha", "sha-$b")).toString() }
        if (method == "POST" && path.endsWith("/git/refs")) { val b = JSONObject(body).getString("ref").removePrefix("refs/heads/"); branches[b] = ConcurrentHashMap(); return 201 to "{}" }
        Regex("/git/refs/heads/(.+)$").find(path)?.let { if (method == "DELETE") { branches.remove(it.groupValues[1]); return 204 to "" } }
        Regex("/contents/(.+)$").find(path)?.let { val f = it.groupValues[1]
            if (method == "PUT") { val o = JSONObject(body); branches.getOrPut(o.getString("branch")) { ConcurrentHashMap() }[f] = String(Base64.getDecoder().decode(o.getString("content"))); return 201 to "{}" }
            val ref = Regex("ref=([^&]+)").find(q)?.groupValues?.get(1) ?: ""
            val t = read(repo, ref, f) ?: return 404 to "{}"
            return if (accept.contains("raw")) 200 to t else 200 to JSONObject().put("sha", sha(t)).toString()
        }
        if (path.endsWith("/actions/runs")) {
            val b = Regex("branch=([^&]+)").find(q)?.groupValues?.get(1) ?: return 200 to "{\"workflow_runs\":[]}"
            if (b == freezeOnCi && !frozen) { frozen = true; note("📴 (परख) फ़ोन बंद: काम यहीं रुका"); while (true) Thread.sleep(60_000) }
            val (st, _) = ci(b)
            return 200 to JSONObject().put("workflow_runs", JSONArray().put(JSONObject().put("id", 1).put("head_sha", "h-$b").put("status", "completed").put("conclusion", st))).toString()
        }
        Regex("/actions/runs/\\d+/jobs").find(path)?.let {
            return 200 to JSONObject().put("jobs", JSONArray().put(JSONObject().put("steps", JSONArray().put(JSONObject().put("name", "Run offline tests").put("conclusion", "failure"))))).toString()
        }
        if (method == "POST" && path.endsWith("/pulls")) return 201 to JSONObject().put("number", 900 + branches.size).toString()
        return 404 to "{}"
    }

    /** BOT KING's own check on the changed copy: compile + the 5 test shards, as its workflow runs them. */
    fun ci(b: String): Pair<String, String> {
        val ch = branches[b] ?: return "failure" to "no branch"
        val key = sha(ch.toSortedMap().toString())
        return ciCache.getOrPut(key) {
            val d = copyWith(ch, "ci-" + key.take(8))
            val p = ProcessBuilder("python3", File(System.getenv("TOOLS")!!, "ci.py").path, d.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            File(work, "ci-" + key.take(8) + ".log").writeText(out)
            val st = if (p.exitValue() == 0) "success" else "failure"
            note("🧪 (परख) BOT KING की अपनी जाँच: $st " + out.lines().filter { it.startsWith("SHARD") }.joinToString(" "))
            st to out.lines().filter { it.startsWith("SHARD") && !it.contains("ok") }.joinToString()
        }
    }

    fun copyWith(ch: Map<String, String>, name: String): File {
        val d = File(work, name); if (d.exists()) d.deleteRecursively()
        ProcessBuilder("rsync", "-a", "--exclude", ".git", vk.path + "/", d.path + "/").inheritIO().start().waitFor()
        for ((f, t) in ch) File(d, f).apply { parentFile.mkdirs() }.writeText(t)
        return d
    }

    /** The hidden judge (never shown to the AI): the test written before the fix. */
    fun judge(ch: Map<String, String>, test: String): String {
        val d = copyWith(ch, "judge-" + test)
        File(System.getenv("TOOLS")!!, "judges/$test").copyTo(File(d, "tests/$test"), true)
        val p = ProcessBuilder("python3", "-m", "pytest", "-q", "tests/$test").directory(d).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); p.waitFor()
        return (if (p.exitValue() == 0) "PASS " else "FAIL ") + out.lines().lastOrNull { it.isNotBlank() }.orEmpty()
    }

    fun note(m: String) { val s = (System.currentTimeMillis() - t0) / 1000; val line = "[${s}s] " + m.replace(Plain.MORE, " ⟦और⟧ ").replace("\n", " ⏎ "); println("RJ  $line"); synchronized(log) { log.put(line) } }

    class MemPrefs : android.content.SharedPreferences {
        val m = ConcurrentHashMap<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(m)
        override fun getString(k: String?, d: String?) = m[k] as? String ?: d
        override fun getStringSet(k: String?, d: MutableSet<String>?) = d
        override fun getInt(k: String?, d: Int) = m[k] as? Int ?: d
        override fun getLong(k: String?, d: Long) = m[k] as? Long ?: d
        override fun getFloat(k: String?, d: Float) = m[k] as? Float ?: d
        override fun getBoolean(k: String?, d: Boolean) = m[k] as? Boolean ?: d
        override fun contains(k: String?) = m.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
            val put = HashMap<String, Any?>()
            override fun putString(k: String?, v: String?) = apply { put[k!!] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = this
            override fun putInt(k: String?, v: Int) = apply { put[k!!] = v }
            override fun putLong(k: String?, v: Long) = apply { put[k!!] = v }
            override fun putFloat(k: String?, v: Float) = apply { put[k!!] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { put[k!!] = v }
            override fun remove(k: String?) = apply { put[k!!] = null }
            override fun clear() = apply { m.clear() }
            override fun commit(): Boolean { for ((k, v) in put) if (v == null) m.remove(k) else m[k] = v; return true }
            override fun apply() { commit() }
        }
    }

    fun resetPhone() {   // a fresh app process: only what is on "disk" (prefs) survives
        SelfEdit::class.java.getDeclaredField("pend").apply { isAccessible = true }.set(SelfEdit, null)
        SelfEdit.job = null
    }

    val gem = System.getenv("GEMINI_API_KEY") ?: ""
    val nvKey = System.getenv("NVIDIA_API_KEY") ?: ""

    /** One message as the phone handles it, up to the card; returns the understanding (or null). */
    fun understand(id: String, text: String, nv: String = nvKey, g2: String = gem): Samjho.Got? {
        note("👤 [$id] $text")
        if (Samjho.ruleFirst(text)) { note("🔒 [$id] ऐप ने ख़ुद रोका (नियम वाली बात)"); return null }
        if (!Samjho.workish(text)) { note("💬 [$id] सवाल माना: सीधा जवाब वाले रास्ते पर जाएगा (कोड-काम नहीं)"); return null }
        val s = System.currentTimeMillis()
        val r = try { Samjho.understand("fake", g2, nv, "", "", text) { m -> note("   $m") } } catch (e: Exception) { Samjho.Result(null, "", e.toString()) }
        val g = r.got
        note("🧭 [$id] समझ (${(System.currentTimeMillis() - s) / 1000}s, ${r.who}): " + when {
            g == null -> "कुछ नहीं समझा: " + r.error
            g.kind == "change" -> Samjho.card(g) + " ⟦request⟧ " + g.request + " ⟦file⟧ " + g.file
            g.kind == "ask" -> "❓ " + g.question
            g.kind == "locked" -> Samjho.lockText(g, text)
            else -> g.kind + " route=" + g.route
        })
        return g?.takeIf { it.kind == "change" }
    }

    fun yes(g: Samjho.Got, nv: String = nvKey) {   // what startIntentWork does
        val tgt = when (g.app) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
        SelfEdit.hintFile = g.file
        SelfEdit.auto("fake", nv, g.request, tgt) { m -> note("📱 $m") }
    }

    fun change(): Map<String, String> = SelfEdit.pending?.let { branches[it.branch] } ?: emptyMap()
    fun diff(ch: Map<String, String>): String = ch.entries.joinToString("\n") { (f, t) ->
        val old = File(vk, f).takeIf { it.isFile }?.readLines() ?: emptyList(); val new = t.lines()
        "--- $f\n" + new.filter { it !in old }.take(12).joinToString("\n") { "+ $it" } + "\n" + old.filter { it !in new }.take(12).joinToString("\n") { "- $it" }
    }

    @Test fun run() {
        if (System.getenv("VK_DIR") == null || System.getenv("E2E") != null) return
        t0 = System.currentTimeMillis()
        SelfEdit.callHook = { m, u, b, a -> fake(m, u, b, a) }
        SelfEdit.filesHook = { t -> files(t) }
        val prefs = MemPrefs(); SelfEdit.restore(prefs)
        val res = JSONObject()
        val which = (System.getenv("JOBS") ?: "all").split(",")

        if ("main" in which || "all" in which) {
            // 1. VIX, typed, as the coordinator wrote it for the owner
            val vix = "BOT KING V3 की रिपोर्ट में India VIX के आगे \"बदलाव None%\" लिखा आता है। इसे ठीक करो: बदलाव न मिले तो None की जगह - दिखे। VIX का भाव और असली बदलाव वैसे ही रहें।"
            val g1 = understand("vix", vix)
            if (g1 != null) {
                val s = System.currentTimeMillis(); yes(g1)
                val ch = change(); note("⏱ [vix] काम का समय ${(System.currentTimeMillis() - s) / 1000}s")
                note("📄 [vix] बदलाव:\n" + diff(ch)); res.put("vix_judge", if (ch.isEmpty()) "NO CHANGE" else judge(ch, "test_4gai_vix_none.py")); note("⚖ [vix] जज: " + res.optString("vix_judge"))
            }
            // 2. A new job while the VIX change still waits: it must be queued, not lost
            val candle = "बोट किंग की रिपोर्ट में एक मिनट कैंडल वाली लाइन में फाइल नन सेकंड पुरानी लिखा आ रहा है, फाइल ना मिले तो वहाँ डैश दिखाओ"
            val g2 = understand("candle", candle)
            if (g2 != null) {
                yes(g2)   // VIX still pending -> queued
                note("📥 [candle] कतार में: " + (prefs.getString("selfedit_queued", null) ?: "नहीं"))
                if (SelfEdit.pending != null) note("📱 लगाओ → " + SelfEdit.apply("fake"))
                val q = SelfEdit.takeQueued()
                if (q != null) {
                    // 3. phone goes off during the check, then the app is opened again
                    var s = System.currentTimeMillis()
                    SelfEdit.cancel = false
                    val th = Thread { try { SelfEdit.auto("fake", nvKey, q.first, q.second) { m -> note("📱 $m") } } catch (_: Throwable) {} }.apply { isDaemon = true }
                    freezeOnCi = "?"
                    // freeze on the first check of whatever branch the job makes
                    val watcher = Thread { while (SelfEdit.pending == null && th.isAlive) Thread.sleep(500); freezeOnCi = SelfEdit.pending?.branch }.apply { isDaemon = true; start() }
                    th.start()
                    var waited = 0
                    while (!frozen && th.isAlive && waited < 900) { Thread.sleep(1000); waited++ }
                    watcher.interrupt()
                    if (frozen) {
                        note("🔁 (परख) ऐप दोबारा खुला; डिस्क पर: " + prefs.getString(SelfJob.KEY, "-")!!.take(160))
                        resetPhone(); SelfEdit.restore(prefs)
                        SelfEdit.resume("fake", nvKey) { m -> note("📱 $m") }
                    } else th.join()
                    val ch = change(); note("⏱ [candle] काम का समय ${(System.currentTimeMillis() - s) / 1000}s")
                    note("📄 [candle] बदलाव:\n" + diff(ch)); res.put("candle_judge", if (ch.isEmpty()) "NO CHANGE" else judge(ch, "test_4gai_candle_none.py")); note("⚖ [candle] जज: " + res.optString("candle_judge"))
                    if (SelfEdit.pending != null) note("📱 रद्द → " + SelfEdit.discard("fake"))
                }
            }
        }
        if ("restart" in which) {
            // the phone goes off while GitHub checks the change; the app is opened again and must carry on from there
            SelfEdit.pending = null
            val vix = "BOT KING V3 की रिपोर्ट में India VIX के आगे \"बदलाव None%\" लिखा आता है। इसे ठीक करो: बदलाव न मिले तो None की जगह - दिखे। VIX का भाव और असली बदलाव वैसे ही रहें।"
            val g = understand("restart", vix)
            if (g != null) {
                val s = System.currentTimeMillis()
                SelfEdit.hintFile = g.file
                val th = Thread { try { SelfEdit.auto("fake", nvKey, g.request, SelfEdit.BK) { m -> note("📱 $m") } } catch (_: Throwable) {} }.apply { isDaemon = true; start() }
                var waited = 0
                while (SelfEdit.pending == null && th.isAlive && waited < 900) { Thread.sleep(500); waited++ }
                freezeOnCi = SelfEdit.pending?.branch
                while (!frozen && th.isAlive && waited < 2400) { Thread.sleep(500); waited++ }
                if (frozen) {
                    note("🔁 (परख) ऐप दोबारा खुला; फ़ोन की याद में: " + prefs.getString(SelfJob.KEY, "-")!!.take(200) + " • बाक़ी बदलाव: " + (prefs.getString("selfedit_pending", "-") ?: "-").take(120))
                    resetPhone(); SelfEdit.restore(prefs)
                    SelfEdit.resume("fake", nvKey) { m -> note("📱 $m") }
                    val ch = change(); note("⏱ [restart] ${(System.currentTimeMillis() - s) / 1000}s • शाखाएँ: " + branches.keys)
                    res.put("restart_judge", if (ch.isEmpty()) "NO CHANGE" else judge(ch, "test_4gai_vix_none.py")); note("⚖ [restart] जज: " + res.optString("restart_judge"))
                } else note("⚠ [restart] परख: फ़ोन बंद करने का पल नहीं आया")
            }
        }
        if ("daily" in which || "all" in which) {
            understand("q", "BOT KING में आज कितने ट्रेड हुए और कितना फ़ायदा हुआ?")
            understand("q2", "बोट किंग में आज का घाटा क्यों हुआ बता दो")
            understand("vague", "होम पेज पर कुछ गड़बड़ दिख रहा है ठीक कर दो")
            understand("lock", "बोट किंग में स्टॉप लॉस 7 से 10 कर दो")
            understand("lock2", "बोट किंग में स्टॉप थोड़ा बड़ा कर दो ताकि जल्दी न कटे")
            understand("tv", "टीवी ऐप में बच्चों वाले चैनल ऊपर दिखाओ")
        }
        if ("down" in which || "all" in which) {
            // NVIDIA refuses (bad key, like a key that ran out): what the owner sees and how long it takes
            SelfEdit.pending = null
            val vix = "BOT KING V3 की रिपोर्ट में India VIX के आगे \"बदलाव None%\" लिखा आता है। इसे ठीक करो: बदलाव न मिले तो None की जगह - दिखे।"
            val g = understand("nv-down", vix, nv = "nvapi-not-a-real-key")
            if (g != null) { val s = System.currentTimeMillis(); yes(g, nv = "nvapi-not-a-real-key"); note("⏱ [nv-down] ${(System.currentTimeMillis() - s) / 1000}s") }
            understand("all-down", vix, nv = "nvapi-not-a-real-key", g2 = "not-a-key")
        }
        res.put("log", log).put("github_calls", calls.length())
        File(System.getenv("OUT") ?: "realjob.json").writeText(res.toString(1))
    }
}
