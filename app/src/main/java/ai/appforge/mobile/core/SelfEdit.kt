package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.5 / 2.14: the app changes code on request - its own, the TV app and BOT KING.
 * Safety: never writes to the base branch directly. Every change goes to a separate branch (self/...), CI builds/tests it,
 * and it is merged only when the owner says "लगाओ" (or the one-shot auto mode sees CI green). Only files under the target's allowed folders may change
 * (workflows, secrets and the frozen shell are out of reach).
 */
object SelfEdit {
    class Target(val key: String, val repo: String, val base: String, val prefixes: List<String>, val exts: List<String>, val lang: String,
                 val allow: List<String>? = null, val guide: String = "", val draftOnly: Boolean = false)

    val APP = Target("4G AI ऐप", "vaishnavi596/AppForge-AI", "main", listOf("app/src/main/java/ai/appforge/mobile/core/"), listOf(".kt"), "Kotlin")
    val TV = Target("TV ऐप", "vaishnavi596/tv-app", "main", listOf("src/", "tools/", "tests/"), listOf(".py"), "Python (Flet)")
    // 2.72.4: BOT KING = allow-listed display files only, its guide before every task, and "लगाओ" opens a draft PR (never the release branch)
    val BK = Target("BOT KING", "vaishnavi596/volume-king", "pilot/v1-pure-original-clone-phone-20261120", listOf("backend/", "src/", "tests/"), listOf(".py"), "Python 3.9",
        BkGuide.ALLOW, BkGuide.TEXT, true)
    @Volatile var orKey = ""
    /** 2.80.0: on GitHub a green 4G AI change waits for the owner's 'लगाओ' too (it is never merged by itself there). */
    @Volatile var noApply = false
    /** 2.73.0: the file the intent step found for this job (shown to the AI like a quoted sentence's file; the lock still decides). */
    @Volatile var hintFile = ""
    @Volatile var groqKey: String = ""

    /** 2.72.4: words to find code with. Hindi vowel signs are marks (\p{M}), so they must not split a word; mixed "hटाNone" also gives "hटा" and "None". */
    fun words(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (tok in text.split(Regex("[^\\p{L}\\p{M}\\p{N}_]+"))) {
            if (tok.length >= 3) out.add(tok)
            Regex("[A-Za-z0-9_]{3,}|[\\p{IsDevanagari}A-Za-z]{2,}?[\\p{IsDevanagari}]+").findAll(tok).forEach { if (it.value.length >= 3 && it.value != tok) out.add(it.value) }
            Regex("[\\p{IsDevanagari}]+").findAll(tok).forEach { if (it.value.length >= 2 && it.value != tok) out.add(it.value) }
        }
        return out.toList()
    }

    /** 2.72.4: the wrong output the owner quoted ('hटाNone', 'RAM NoneMB') turned into what the code prints there ("hटा%s", "RAM %sMB"). */
    fun anchors(request: String): List<String> {
        val out = ArrayList<String>()
        Regex("['\"‘’“”]([^'\"‘’“”\\n]{3,60})['\"‘’“”]").findAll(request).forEach { m ->
            val q = m.groupValues[1]
            if (q.contains("None")) out.add(q.replace("None", "%s").trim())
        }
        return out.distinct()
    }

    /** The named line (or 3 lines around it) must print the quoted wrong output, when the owner quoted one. */
    /** Line number of the AI's named line: its first non-blank line, matched trimmed (AIs add or drop spaces and line ends). -1 if absent. */
    fun lineAt(file: String, line: String): Int {
        val key = line.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return -1
        val ls = file.lines()
        val exact = ls.indexOfFirst { it.trim().contains(key) }
        if (exact >= 0) return exact
        // 2.73.7: on 29 Dec the AI named the right VIX line but not letter for letter, and the job stopped. Spaces and \" are
        // ignored, then the file line that holds at least 85% of the named line's words (and they are at least 4) counts as it
        fun norm(s: String) = s.replace("\\\"", "\"").replace("\\'", "'").replace(Regex("\\s+"), "")
        val nk = norm(key)
        if (nk.length >= 8) ls.indexOfFirst { norm(it).contains(nk) }.let { if (it >= 0) return it }
        val toks = key.split(Regex("[^\\p{L}\\p{M}\\p{N}_%]+")).filter { it.length >= 2 }
        if (toks.size < 4) return -1
        var best = -1; var bestN = 0
        for ((i, l) in ls.withIndex()) { val n = toks.count { l.contains(it) }; if (n > bestN) { bestN = n; best = i } }
        return if (bestN * 100 >= toks.size * 85) best else -1
    }

    fun anchored(file: String, line: String, request: String): Boolean {
        val a = anchors(request)
        if (a.isEmpty()) return true
        val n = lineAt(file, line); if (n < 0) return false
        val ls = file.lines()
        val win = ls.subList(maxOf(0, n - 3), minOf(ls.size, n + 4 + line.trim().count { it == '\n' })).joinToString("\n")
        return a.any { an -> win.contains(an) || an.split("%s").map { it.trim() }.filter { it.length >= 2 }.let { p -> p.isNotEmpty() && p.all { win.contains(it) } } }
    }

    /** 2.72.4 proof: the edit must sit on (or within 12 lines of) the line the AI named as the one that makes the wrong output. */
    fun nearLine(file: String, line: String, old: String, span: Int = 12): Boolean {
        val ln = lineAt(file, line); val oi = file.indexOf(old)
        if (line.isBlank() || ln < 0 || oi < 0) return false
        val on = file.substring(0, oi).count { it == '\n' }
        val oEnd = on + old.count { it == '\n' }
        return ln in (on - span)..(oEnd + span)
    }

    /** 2.72.5: exact sentences the owner or a red check quoted: '…', "…", “…”, ‘…’ (4-90 characters, not pure numbers). */
    fun phrases(text: String): List<String> {
        val out = ArrayList<String>()
        // overlapping on purpose (a lookahead): a stray quote between two quoted sentences must not swallow the second one
        Regex("(?=[\"“”]([^\"“”\\n]{4,90})[\"“”])|(?=['‘’]([^'‘’\\n]{4,90})['‘’])").findAll(text).forEach { m ->
            val q = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            if (q.length >= 4 && !q.all { it.isDigit() || it.isWhitespace() || it in ".,:+-%" } && q !in out) out.add(q)
        }
        return out.take(16)
    }

    /** Files that hold the sentences: phrase -> count of distinct phrases per file. Tests are left out (they quote the same words). */
    fun rankByPhrases(files: Map<String, String>, ph: List<String>): List<Pair<String, Int>> {
        if (ph.isEmpty()) return emptyList()
        val keys = ph.flatMap { p -> listOf(p) + (if (p.contains("None")) listOf(p.replace("None", "%s"), p.replace(Regex("\\s*None\\s*"), "%s"), p.replace(Regex("None\\s+"), "%s"), p.replace(Regex("\\s+None"), "%s")) else emptyList()) }.distinct()   // 2.73.0: "RAM None MB" as spoken = "RAM %sMB" in code
        return files.entries.filter { !it.key.startsWith("tests/") && !it.key.contains("/test_") }
            .map { (f, t) -> f to keys.count { t.contains(it) } }.filter { it.second > 0 }.sortedByDescending { it.second }
    }

    /** The release branch is not the default one, so GitHub's code search can't see it: the app reads the branch's own zip once (cached by commit) and searches every file. */
    @Volatile private var zipCache: Pair<String, Map<String, String>>? = null
    /** 2.73.0: the files of a target's release branch (its own prefixes and file kinds), for the intent step's code search. Empty on any failure. */
    internal fun filesOf(gh: String, t: Target): Map<String, String> = try {
        val (hc, ht) = call("GET", "https://api.github.com/repos/${t.repo}/commits/" + t.base.replace("/", "%2F"), gh)
        val sha = if (hc == 200) JSONObject(ht).optString("sha") else ""
        if (sha.isEmpty()) emptyMap() else branchFiles(gh, t, sha).filterKeys { k -> t.prefixes.any { k.startsWith(it) } && t.exts.any { k.endsWith(it) } && !k.contains("__pycache__") }
    } catch (e: Exception) { emptyMap() }

    private fun branchFiles(gh: String, t: Target, sha: String): Map<String, String> {
        zipCache?.let { if (it.first == t.repo + "@" + sha) return it.second }
        val out = HashMap<String, String>()
        val c = URL("https://api.github.com/repos/${t.repo}/zipball/$sha").openConnection() as HttpURLConnection
        var conn = c
        try {
            c.connectTimeout = 20000; c.readTimeout = 90000; c.instanceFollowRedirects = false
            c.setRequestProperty("Authorization", "Bearer " + gh.filter { it.code in 33..126 })
            c.setRequestProperty("User-Agent", "AppForgeAI")
            var code = c.responseCode
            if (code in 301..308) {   // the zip lives on codeload: follow without the token (the link carries its own)
                val loc = c.getHeaderField("Location") ?: return out
                conn = URL(loc).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000; conn.readTimeout = 90000; conn.setRequestProperty("User-Agent", "AppForgeAI")
                code = conn.responseCode
            }
            if (code != 200) return out
            java.util.zip.ZipInputStream(conn.inputStream.buffered()).use { z ->
                var total = 0L
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name.substringAfter('/')
                    if (e.isDirectory || !t.prefixes.any { name.startsWith(it) } || !t.exts.any { name.endsWith(it) } || name.contains("__pycache__")) continue
                    val b = z.readBytes(); total += b.size
                    if (b.size <= 400_000) out[name] = String(b, Charsets.UTF_8)
                    if (total > 40_000_000) break
                }
            }
        } catch (e: Exception) { } finally { c.disconnect(); if (conn !== c) conn.disconnect() }
        if (out.isNotEmpty()) zipCache = (t.repo + "@" + sha) to out
        return out
    }

    /** A file a try changed stays in the next try of the same job. */
    @Volatile var keepFiles: List<String> = emptyList()
    /** 2.73.7: why the last try was stopped before anything was written, when another try can fix it ("" = not retryable). */
    @Volatile var retryWhy = ""
    @Volatile var lastChange = ""

    /** 2.72.4: code is written by NVIDIA first, then Groq, then Gemini; an empty or non-JSON answer goes to the next AI. */
    private fun askCode(nv: String, prompt: String, bigOnly: Boolean = false, ok: (JSONObject) -> Boolean): Pair<JSONObject?, String> {
        val h = listOf(ChatTurn("user", prompt))
        val tries = ArrayList<Pair<String, () -> AiAnswer>>()
        if (bigOnly) {   // 2.72.5: code is written by the big model only; small ones pick files and read
            if (nv.isNotBlank()) repeat(2) { tries.add("NVIDIA बड़ा" to { AiClient.nvidia(nv, h, SYS, AiClient.NVIDIA_MODEL, maxTokens = 8000, thinkBudget = 3000) }) }   // its thinking ate every token (8,000 of 8,000 on 25 Dec): thinking stops at 3,000, the rest is for the answer   // an empty or broken answer gets one more go on the same big model
        } else if (nv.isNotBlank()) {
            tries.add("NVIDIA" to { AiClient.nvidia(nv, h, SYS, AiClient.NVIDIA_MODEL) })
            tries.add("NVIDIA-2" to { AiClient.nvidia(nv, h, SYS, AiClient.NV_BACKUP) })
        }
        if (groqKey.isNotBlank()) tries.add("Groq" to { Groq.ask(groqKey, h, SYS) })
        if (orKey.isNotBlank()) tries.add("OpenRouter" to { OpenRouter.ask(orKey, h, SYS, forCode = true) })
        if (AiClient.gemKey.isNotBlank()) tries.add("Gemini" to { AiClient.geminiChainAsk(h, SYS) })
        val why = ArrayList<String>()
        for ((name, f) in tries) {
            val a = try { f() } catch (e: Exception) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            if (a.error != null) { why.add(name + ": " + a.error!!.take(60)); continue }
            val j = json(a.text)
            if (j != null && ok(j)) return j to name
            why.add(name + ": " + (if (a.text.isBlank()) "ख़ाली जवाब" else "JSON ठीक नहीं"))
        }
        return null to why.joinToString("; ")
    }

    /** 2.72.4: one readable line per try in the private memory repo (memory/selfedit-log.md). Never keys. */
    private fun logTry(gh: String, t: Target, request: String, result: String) {
        if (gh.isBlank()) return
        try {
            val clean = { s: String -> s.replace(Regex("nvapi-\\S+|AIza\\S+|github_pat_\\S+|ghp_\\S+|gsk_\\S+|sk-ant-\\S+|[A-Za-z0-9_\\-]{32,}"), "[छिपा]").replace("\n", " ").take(300) }
            val line = "- " + java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US).format(java.util.Date()) + " | " + t.key + " | " + clean(request).take(140) + " | " + clean(result) + "\n"
            val url = "https://api.github.com/repos/" + MemorySync.REPO + "/contents/memory/selfedit-log.md"
            val (c, tx) = call("GET", url, gh)
            val old = if (c == 200) String(Base64.decode(JSONObject(tx).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8) else "# 4G AI: हर सुधार-कोशिश का रिकॉर्ड\n\n"
            val body = JSONObject().put("message", "selfedit log").put("content", Base64.encodeToString((old + line).toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            if (c == 200) body.put("sha", JSONObject(tx).optString("sha"))
            call("PUT", url, gh, body.toString())
        } catch (e: Exception) { }
    }

    private const val MAX_FILES = 5
    private const val PER_FILE = 45000
    private const val MAX_CODE = 60000
    private const val EXCERPT_TOTAL = 45000
    private const val MAX_EDITS = 12
    private const val SYS = "आप अनुभवी सॉफ़्टवेयर इंजीनियर हैं। सिर्फ़ मांगा गया JSON लौटाएँ, कोई और शब्द नहीं। कोड सिर्फ़ उन्हीं फ़ाइलों से लें जो आपको दी गईं; कोई नाम गढ़ें नहीं।"

    class Pending(val branch: String, val summary: String, val files: List<String>, val target: Target)

    private var store: android.content.SharedPreferences? = null
    internal fun storeOrNull() = store
    @Volatile private var pend: Pending? = null
    var pending: Pending?
        get() = pend
        set(v) {
            pend = v
            try {
                store?.edit()?.apply {
                    if (v == null) remove("selfedit_pending") else putString("selfedit_pending", JSONObject().put("b", v.branch).put("s", v.summary).put("f", org.json.JSONArray(v.files)).put("t", listOf(APP, TV, BK).indexOf(v.target)).toString())
                }?.commit()   // 2.72.6: on disk at once, a phone that goes off a second later still knows the branch
            } catch (_: Exception) {}
        }

    /** 2.15: the waiting change survives an app restart (restored from prefs once). */
    fun restore(p: android.content.SharedPreferences) {
        store = p
        if (pend != null) return
        try {
            val j = JSONObject(p.getString("selfedit_pending", null) ?: return)
            val f = j.getJSONArray("f")
            pend = Pending(j.getString("b"), j.getString("s"), List(f.length()) { f.getString(it) }, listOf(APP, TV, BK).getOrElse(j.getInt("t")) { APP })
        } catch (_: Exception) {}
        if (job == null) job = SelfJob.fromJson(p.getString(SelfJob.KEY, null))
    }

    /** 2.72.6: the job written down at every stage (see SelfJob). */
    @Volatile var job: SelfJob.Job? = null
    internal fun saveJobPublic(j: SelfJob.Job?) = saveJob(j)

    private fun saveJob(j: SelfJob.Job?) {
        job = j
        try { store?.edit()?.apply { if (j == null) remove(SelfJob.KEY) else putString(SelfJob.KEY, SelfJob.toJson(j)) }?.commit() } catch (_: Exception) {}   // commit: on disk before the next step
    }
    fun hasJob(): Boolean = job != null || (store?.getString(SelfJob.KEY, null) != null)
    private fun targetOf(i: Int) = listOf(APP, TV, BK).getOrElse(i) { APP }

    /** 2.73.2: the three waiting states in plain words, each with its buttons. */
    internal fun stopped(p: Pending) = Plain.ask(Plain.more("⏹ रोक दिया। बना हुआ बदलाव (" + p.summary.lines().first().take(80) + ") बचा है।", "शाखा ${p.branch}"),
        "🔄 जाँच देखो" to "जाँचो", "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
    internal fun slow(p: Pending) = Plain.ask(Plain.more("⏳ GitHub की जाँच बहुत देर ले रही है। बना हुआ बदलाव (" + p.summary.lines().first().take(80) + ") बचा है; ऐप खोलने पर मैं फिर देखूँगा।", "शाखा ${p.branch}"),
        "🔄 फिर देखो" to "जाँचो", "🗑 हटाओ" to "रद्द")
    internal fun red(p: Pending) = Plain.ask(Plain.more("❌ बदलाव (" + p.summary.lines().first().take(80) + ") जाँच में पास नहीं हुआ। असली " + Plain.name(p.target) + " सुरक्षित है। इसे हटाकर बात दोबारा कहें।", "शाखा ${p.branch}"),
        "🗑 हटाओ" to "रद्द")

    /** 2.73.1: every file of the waiting change reads the same on the released branch as on its own branch (e.g. it went out in a bundle). */
    internal fun alreadyIn(gh: String, p: Pending): Boolean = try {
        p.files.isNotEmpty() && p.files.all { f ->
            val enc = f.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
            val (a, ta) = call("GET", "https://api.github.com/repos/${p.target.repo}/contents/$enc?ref=" + p.target.base.replace("/", "%2F"), gh, accept = "application/vnd.github.raw")
            val (b, tb) = call("GET", "https://api.github.com/repos/${p.target.repo}/contents/$enc?ref=" + p.branch.replace("/", "%2F"), gh, accept = "application/vnd.github.raw")
            a == 200 && b == 200 && ta == tb
        }
    } catch (e: Exception) { false }

    /** 2.73.1: the job the owner said yes to while an old change waited; it starts by itself after 'लगाओ' or 'रद्द'. */
    fun queue(request: String, t: Target) {
        store?.edit()?.putString("selfedit_queued", JSONObject().put("r", request).put("t", listOf(APP, TV, BK).indexOf(t).coerceAtLeast(0)).put("f", hintFile).toString())?.commit()
    }

    fun takeQueued(): Pair<String, Target>? {
        val st = store ?: return null
        val raw = st.getString("selfedit_queued", null) ?: return null
        st.edit().remove("selfedit_queued").commit()
        return try { val o = JSONObject(raw); hintFile = o.optString("f"); o.getString("r") to targetOf(o.optInt("t")) } catch (e: Exception) { null }
    }

    /** 2.74.0: set only by the GitHub job runner (tools/bkjob). Every write (not GET) must pass it, or it is refused before it leaves. */
    /** 2.77.0: what to fix when GitHub refuses to make the self/ branch. A fine-grained key needs Workflows (write) as well as Contents
     *  (write) here, because BOT KING's pilot branch carries other workflow files than its main branch (30 Dec: 403 with both other rights in place). */
    fun refHint(code: Int, said: String): String = when {
        said.contains("guard") -> "ऐप के अपने ताले ने रोका (यह ऐप की ग़लती है, चाबी की नहीं)।"
        code == 404 -> "चाबी को यह रेपो नहीं दिखता: चाबी के Repository access में इसे चुनें।"
        else -> "चाबी में Permissions → Workflows को Read and write करें (Contents भी Read and write रहे, और यह रेपो चुना हो)।"
    }

    @Volatile var writeGuard: ((String, String, String?) -> Boolean)? = null

    /** 2.74.0: the GitHub job may write only: a self/ branch in BOT KING (make, fill, delete) and jobs/ + the try log in the private memory repo. */
    fun bkJobMayWrite(method: String, url: String, body: String?): Boolean = jobMayWrite(method, url, body, BK)

    /** 2.80.0: the same guard for all three apps: only a self/<time> branch of the job's own app (make, fill, delete), never its
     *  .github folder, for 4G AI only files under its code folder; and the job's result, stage and try log in the private repo. */
    fun jobMayWrite(method: String, url: String, body: String?, t: Target): Boolean {
        if (method == "GET") return true
        val repo = "https://api.github.com/repos/" + t.repo + "/"
        val mem = "https://api.github.com/repos/" + MemorySync.REPO + "/contents/"
        val b = try { if (body.isNullOrBlank()) org.json.JSONObject() else org.json.JSONObject(body) } catch (e: Exception) { return false }
        val selfName = Regex("^self/\\d{8}-\\d{6}$")
        return when {
            url.startsWith(mem) -> method == "PUT" && url.removePrefix(mem).let { Regex("^jobs/\\d{8}-\\d{6}\\.(result|status)\\.json$").matches(it) || it == "memory/selfedit-log.md" }
            !url.startsWith(repo) -> false
            method == "POST" && url == repo + "git/refs" -> selfName.matches(b.optString("ref").removePrefix("refs/heads/"))
            method == "PUT" && url.startsWith(repo + "contents/") -> {
                val path = url.removePrefix(repo + "contents/").substringBefore("?")
                selfName.matches(b.optString("branch")) && !path.startsWith(".github") && (t !== APP || t.prefixes.any { path.startsWith(it) })
            }
            method == "DELETE" && url.startsWith(repo + "git/refs/heads/") -> selfName.matches(url.removePrefix(repo + "git/refs/heads/"))
            else -> false   // no PATCH of any branch, no pull request, no merge
        }
    }

    internal fun call(method: String, url: String, token: String, body: String? = null, accept: String = "application/vnd.github+json"): Pair<Int, String> {
        writeGuard?.let { g -> if (!g(method, url, body)) return 403 to "{\"message\":\"refused by the job's write guard\"}" }
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method
            c.connectTimeout = 20000
            c.readTimeout = 60000
            c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "AppForgeAI")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            Pair(code, text)
        } catch (e: Exception) {
            Pair(-1, e.javaClass.simpleName)
        } finally {
            c.disconnect()
        }
    }

    private fun json(text: String): JSONObject? = try {
        JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
    } catch (e: Exception) {
        null
    }

    private fun ask(nv: String, prompt: String): AiAnswer = AiClient.nvidiaChain(nv, listOf(ChatTurn("user", prompt)), SYS, false)   // 2.16: quality lane with fallback

    /** 2.72.4: the rarest words first (a common word like "None" no longer crowds out "RAM %sMB"), and a hit on a "def" line keeps the whole function. */
    internal fun excerpt(src: String, words: List<String>): String {
        val lines = src.lines()
        val low = lines.map { it.lowercase() }
        val w = words.map { it.lowercase() }.filter { it.length >= 3 }.distinct()
        val per = w.map { k -> low.indices.filter { low[it].contains(k) } }.filter { it.isNotEmpty() }.sortedBy { it.size }
        val hits = LinkedHashSet<Int>()
        for (idx in per) { idx.take(3).forEach { hits.add(it) }; if (hits.size >= 12) break }
        val keepSet = java.util.TreeSet<Int>()
        for (h in hits) {
            val t = lines[h].trimStart()
            if (t.startsWith("def ") || t.startsWith("fun ") || t.startsWith("class ")) {
                val ind = lines[h].length - t.length
                var e = h + 1
                while (e < lines.size && e - h < 160 && (lines[e].isBlank() || lines[e].length - lines[e].trimStart().length > ind)) e++
                (maxOf(0, h - 3) until e).forEach { keepSet.add(it) }
            } else ((h - 40)..(h + 40)).filter { it in lines.indices }.forEach { keepSet.add(it) }
        }
        val keep = keepSet.toList().ifEmpty { (0 until minOf(150, lines.size)).toList() }
        val sb = StringBuilder()
        var prev = -2
        for (j in keep) { if (j != prev + 1) sb.append("…\n"); sb.append(lines[j]).append("\n"); prev = j; if (sb.length > EXCERPT_TOTAL) break }
        return sb.toString()
    }

    /** Blocking. Returns the text to show the owner. 2.72.4: every result is logged. */
    fun propose(gh: String, nv: String, request: String, t: Target = APP): String {
        val r = propose0(gh, nv, request, t)
        if (!r.startsWith("⚠ पिछला बदलाव")) logTry(gh, t, request, r.lines().take(3).joinToString(" "))
        return r
    }

    /** 2.72.4: BOT KING's trade rules, orders, Demo/Delta, records and updater stay with the owner and Claude, not the phone. */
    private val RULE_WORDS = Regex("(?i)स्टॉप|टारगेट|लॉट|ऑर्डर|डेल्टा|डेमो|अपडेटर|stop|target|\\blot\\b|order|delta|demo|updater|leverage|लीवरेज")
    fun ruleAsk(request: String): Boolean = RULE_WORDS.containsMatchIn(request)
    /** 2.73.7: every AI that was tried refused the key (403/401): say so, with where to look. */
    fun keyTrouble(why: String): String? {
        val parts = why.split("; ").filter { it.isNotBlank() }
        return if (parts.isNotEmpty() && parts.all { it.contains("चाबी नहीं चली") || it.contains("not valid", true) })
            "⚠ AI की चाबी नहीं चली (" + parts.map { it.substringBefore(":").trim() }.distinct().joinToString() + "), इसलिए कुछ नहीं बदला। सेटिंग → चाबियाँ में यह चाबी देखें।" else null
    }
    /** A changed number before a % sign (7% to 10%) is a rule change even inside a page's words. */
    fun changesPercent(old: String, new: String): Boolean {
        val r = Regex("(\\d+(?:\\.\\d+)?)\\s*%")
        return r.findAll(old).map { it.groupValues[1] }.toList() != r.findAll(new).map { it.groupValues[1] }.toList()
    }

    private fun propose0(gh: String, nv: String, request: String, t: Target): String {
        retryWhy = ""
        if (t.allow != null && ruleAsk(request)) return "🔒 स्टॉप, टारगेट, लॉट, ऑर्डर, Demo/Delta और अपडेटर जैसे बदलाव फ़ोन से नहीं होते — ये Claude के साथ, आपकी हाँ से होते हैं। कुछ नहीं बदला"
        if (gh.isBlank()) return "⚠ पहले AI सेटिंग में GitHub टोकन डालें"
        if (nv.isBlank()) return "⚠ पहले NVIDIA चाबी सेव करें"
        if (pending != null) return Plain.ask(Plain.more("⚠ पहले का एक बदलाव अभी बाक़ी है: " + pending!!.summary.lines().first().take(120), "शाखा " + pending!!.branch), "✅ पुराना लगाओ" to "लगाओ", "🗑 पुराना हटाओ" to "रद्द")
        val (lc, ltext) = call("GET", "https://api.github.com/repos/${t.repo}/git/trees/" + t.base.replace("/", "%2F") + "?recursive=1", gh)
        if (lc != 200) return Plain.more("⚠ " + Plain.name(t) + " का कोड नहीं पढ़ पाया। इंटरनेट देखें, या सेटिंग → चाबियाँ में GitHub चाबी की अनुमति। कुछ नहीं बदला।", "फ़ाइल-सूची HTTP $lc (${t.repo})")
        val names = ArrayList<String>()
        val arr = JSONObject(ltext).optJSONArray("tree") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val path = o.optString("path")
            if (o.optString("type") == "blob" && t.prefixes.any { path.startsWith(it) } && t.exts.any { path.endsWith(it) } && !path.contains("__pycache__")) names.add(path)
        }
        // 2.72.5: the app itself finds the files that hold the quoted sentence; they are always shown, whatever the AI picks
        val ph = phrases(request)
        var found: List<Pair<String, Int>> = emptyList()
        if (ph.isNotEmpty()) {
            val (hc, ht) = call("GET", "https://api.github.com/repos/${t.repo}/commits/" + t.base.replace("/", "%2F"), gh)
            val headSha = if (hc == 200) JSONObject(ht).optString("sha") else ""
            if (headSha.isNotEmpty()) found = rankByPhrases(branchFiles(gh, t, headSha), ph)
        }
        val allNames = ArrayList(names)
        if (t.allow != null) names.retainAll { BkGuide.allowed(it, t.allow) }   // 2.72.4: the lock
        val hf = hintFile; hintFile = ""
        val forcedAll = (found.map { it.first } + listOfNotNull(hf.takeIf { it.isNotBlank() })).distinct().filter { it in allNames }.take(3)
        val forced = forcedAll.filter { it in names }
        if (t.allow != null && forcedAll.isNotEmpty() && forced.isEmpty())
            return Plain.more("🔒 आपकी बताई बात (" + ph.take(2).joinToString(" / ") { "'" + it.take(40) + "'" } + ") उस हिस्से में है जिस पर अभी ताला है। अभी फ़ोन से सिर्फ़ रिपोर्ट और कुछ दिखने वाले पेज बदलते हैं; यह सुधार Claude से करवाएँ। कुछ नहीं बदला।", "फ़ाइल: " + forcedAll.joinToString())
        val keep = keepFiles.filter { it in names }
        if (names.isEmpty()) return "⚠ ${t.key} में बदलने लायक़ फ़ाइलें नहीं मिलीं"
        val guide = if (t.guide.isNotEmpty()) "\n\n" + t.guide + "\n" else ""
        val foundNote = if (forced.isEmpty() && keep.isEmpty()) "" else "\nऐप ने ख़ुद पक्का किया है कि ये फ़ाइलें ज़रूर देखनी हैं (आपकी बताई बात इनमें लिखी है, या पिछली कोशिश ने इन्हें बदला): " + (forced + keep).distinct().joinToString() +
            (if (found.size > 3) " (और " + (found.size - 3) + " फ़ाइलों में भी मिली)" else "")
        val pickPrompt = guide + "${t.key} (${t.lang}) की फ़ाइलें: " + names.take(400).joinToString(", ") + foundNote + "\nमालिक का अनुरोध: " + request +
            "\nकौन सी (अधिकतम $MAX_FILES) फ़ाइलें बदलनी पड़ेंगी (पूरा पाथ), और बड़ी फ़ाइल में कोड खोजने के 3-6 शब्द/फ़ंक्शन-नाम? सिर्फ़ यह JSON: {\"files\":[\"${names.first()}\"],\"words\":[\"शब्द\"]}"
        val pj: JSONObject?
        if (t.allow != null) {
            val (pj0, who) = askCode(nv, pickPrompt) { it.optJSONArray("files") != null }
            pj = pj0 ?: return Plain.more(keyTrouble(who) ?: "⚠ AI तय नहीं कर पाया कि कहाँ बदलना है। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", who)
        } else {
            val pick = ask(nv, pickPrompt)
            if (pick.error != null) return Plain.more("⚠ AI अभी जवाब नहीं दे पाया। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", "NVIDIA: " + pick.error)
            pj = json(pick.text)
        }
        if (t.allow != null) pj?.optJSONArray("files")?.let { a2 -> (0 until a2.length()).map { a2.getString(it) }.firstOrNull { !BkGuide.allowed(it, t.allow) } }?.let { bad ->
            if ((pj.optJSONArray("files")?.length() ?: 0) == 1) return Plain.more("🔒 यह हिस्सा अभी फ़ोन से नहीं बदलता (अभी सिर्फ़ रिपोर्ट और कुछ दिखने वाले पेज)। कुछ नहीं बदला।", "फ़ाइल: $bad")
        }
        val want = (forced + keep + (pj?.optJSONArray("files")?.let { a2 -> (0 until a2.length()).map { a2.getString(it) } }?.filter { it in names }.orEmpty())).distinct().take(MAX_FILES)
        val words = pj?.optJSONArray("words")?.let { a2 -> (0 until a2.length()).map { a2.getString(it) } }.orEmpty()
        if (want.isEmpty()) return "⚠ AI तय नहीं कर पाया कि कहाँ बदलना है। कौन सा पेज या रिपोर्ट की कौन सी लाइन है, थोड़ा और बताकर दोबारा कहें।"
        val src = LinkedHashMap<String, String>()
        val shown = LinkedHashMap<String, String>()
        val shas = HashMap<String, String>()
        for (n in want) {
            val enc = n.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
            val (c1, t1) = call("GET", "https://api.github.com/repos/${t.repo}/contents/$enc?ref=" + t.base.replace("/", "%2F"), gh, accept = "application/vnd.github.raw")
            val (c2, t2) = call("GET", "https://api.github.com/repos/${t.repo}/contents/$enc?ref=" + t.base.replace("/", "%2F"), gh)
            if (c1 != 200 || c2 != 200) return Plain.more("⚠ कोड का एक हिस्सा पढ़ नहीं पाया। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", "$n HTTP $c1")
            src[n] = t1
            shown[n] = if (t1.length > PER_FILE) excerpt(t1, ph + anchors(request) + words + words(request)) else t1   // 2.72.4: the quoted output first, Hindi words stay whole
            shas[n] = JSONObject(t2).optString("sha")
        }
        var room = MAX_CODE   // 2.72.5: too much code at once left the big model empty; the files the app found come first, the rest only while there is room
        for (k in shown.keys.toList()) { val v = shown[k]!!; if (room <= 0) { shown.remove(k); continue }; if (v.length > room) shown[k] = v.take(room) + "\n…"; room -= v.length }
        val code = shown.entries.joinToString("\n\n") { "=== ${it.key}" + (if (src[it.key]!!.length > PER_FILE) " (बड़ी फ़ाइल: सिर्फ़ ज़रूरी टुकड़े; … = बीच का कोड छूटा) " else "") + " ===\n${it.value}" }
        val fmt = "सिर्फ़ यह JSON: {\"summary\":\"हिंदी में 1-2 वाक्य\",\"edits\":[{\"file\":\"${want.first()}\",\"old\":\"कोड का सटीक टुकड़ा जो पूरी फ़ाइल में ठीक एक बार है\",\"new\":\"उसकी जगह नया टुकड़ा\"}]}. अधिकतम $MAX_EDITS edits; old अक्षरशः (सफ़ेद जगह समेत) और अनूठा हो; ${t.lang} में सही चले; कुछ और न बदलें; टेस्ट न तोड़ें।"
        val proof = t.allow != null
        val fmtX = if (!proof) fmt else fmt.replace("{\"summary\":", "{\"line\":\"वह असली कोड-लाइन (अक्षरशः) जो ग़लत चीज़ छापती/बनाती है\",\"summary\":") + " पहले line में वह लाइन लिखो, फिर बदलाव उसी लाइन पर करो।"
        var plan: JSONObject
        var writer = "NVIDIA"
        if (proof) {
            val (p0, who) = askCode(nv, guide + "कोड:\n$code\n\nमालिक का अनुरोध: $request\n$fmtX", bigOnly = true) { it.optJSONArray("edits") != null }
            plan = p0 ?: return Plain.more(keyTrouble(who) ?: "⚠ AI अभी बदलाव नहीं लिख पाया। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", "बड़ा मॉडल (NVIDIA " + AiClient.NVIDIA_MODEL.substringAfter('/') + "): $who; छोटे मॉडल से कोड नहीं लिखवाते")
            writer = who
        } else {
            val first = AiClient.nvidia(nv, listOf(ChatTurn("user", "कोड:\n$code\n\nमालिक का अनुरोध: $request\n$fmt")), SYS, AiClient.NVIDIA_MODEL, maxTokens = 8000, thinkBudget = 3000)   // 2.72.5: the big model writes
            if (first.error != null) return Plain.more("⚠ AI अभी बदलाव नहीं लिख पाया। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", "बड़ा मॉडल (NVIDIA): " + first.error!!.take(120))
            plan = json(first.text) ?: return Plain.more("⚠ AI का जवाब पढ़ने लायक़ नहीं था। कुछ नहीं बदला; दोबारा कहें।", "JSON नहीं")
        }
        val revPrompt = "कोड:\n$code\n\nअनुरोध: $request\nप्रस्तावित बदलाव: ${plan}\nइसे जाँचो: क्या old हर जगह फ़ाइल में ठीक एक बार है? क्या ${t.lang} चलेगा/कम्पाइल होगा? क्या कुछ तोड़ेगा या टेस्ट फेल करेगा? ज़रूरत हो तो सुधारकर, वरना वही, उसी JSON रूप में लौटाओ।\n" + (if (proof) fmtX else fmt)
        if (proof) askCode(nv, guide + revPrompt, bigOnly = true) { it.optJSONArray("edits") != null && it.optString("line").isNotBlank() }.first?.let { plan = it }   // 2.72.5: a review that rewrites is writing, so the big model only
        else { val rev = AiClient.nvidia(nv, listOf(ChatTurn("user", revPrompt)), SYS, AiClient.NVIDIA_MODEL, maxTokens = 8000, thinkBudget = 3000); if (rev.error == null) json(rev.text)?.takeIf { it.optJSONArray("edits") != null }?.let { plan = it } }
        val edits = plan.optJSONArray("edits") ?: return "⚠ AI ने कोई बदलाव नहीं दिया। कुछ नहीं बदला।"
        if (edits.length() == 0 || edits.length() > MAX_EDITS) return Plain.more("⚠ AI का बदलाव बहुत बड़ा या ख़ाली था। कुछ नहीं बदला; बात छोटी करके दोबारा कहें।", "edits: ${edits.length()}")
        val out = HashMap<String, String>(src)
        for (i in 0 until edits.length()) {
            val e = edits.getJSONObject(i)
            val f = e.optString("file"); val old = e.optString("old"); val new = e.optString("new")
            if (t.allow != null && !BkGuide.allowed(f, t.allow)) return Plain.more("🔒 AI ने उस हिस्से को बदलना चाहा जिस पर ताला है। कुछ नहीं बदला।", "फ़ाइल: $f")   // 2.72.4: the lock, whatever the AI wrote
            if (t.allow != null && changesPercent(old, new)) return "🔒 AI ने % वाली कोई संख्या बदलनी चाही। यह सौदे के नियम जैसा बदलाव है, फ़ोन से नहीं होता। कुछ नहीं बदला।"
            if (proof && !anchored(src[f] ?: "", plan.optString("line"), request)) { retryWhy = "तुमने जो line बताई (" + plan.optString("line").take(160) + ") फ़ाइल $f में ठीक वैसी नहीं मिली, या वहाँ से '" + anchors(request).joinToString().take(60) + "' नहीं छपता। फ़ाइल की असली लाइन अक्षरशः line में लिखो।" }
            if (proof && !anchored(src[f] ?: "", plan.optString("line"), request)) return Plain.more("⚠ AI ने ग़लत जगह बदलनी चाही (वहाँ से '" + anchors(request).joinToString().replace("%s", "None").take(60) + "' नहीं छपता)। कुछ नहीं बदला; मैं दूसरी कोशिश में सही जगह ढूँढूँगा, या आप बात दोबारा कहें।", "line: " + plan.optString("line").take(160))
            if (proof && !nearLine(src[f] ?: "", plan.optString("line"), old)) { retryWhy = "तुम्हारा बदलाव (old) उस line से दूर था जो ग़लत चीज़ छापती है। बदलाव उसी line पर करो।" }
            if (proof && !nearLine(src[f] ?: "", plan.optString("line"), old)) return Plain.more("⚠ AI का बदलाव उस जगह से दूर था जहाँ गड़बड़ है। कुछ नहीं बदला; बात दोबारा कहें।", "line: " + plan.optString("line").take(120) + " • $f")
            if (f !in shown) return Plain.more("⚠ AI ने ऐसा हिस्सा बदलना चाहा जो उसने पढ़ा ही नहीं था। कुछ नहीं बदला।", "फ़ाइल: $f")
            val cur = out[f] ?: return Plain.more("⚠ AI ने ऐसा हिस्सा बताया जो उसे दिया ही नहीं गया था। कुछ नहीं बदला।", "फ़ाइल: $f")
            if (old.isEmpty() || old == new) return "⚠ AI का एक बदलाव ख़ाली था। कुछ नहीं बदला; दोबारा कहें।"
            val n = cur.split(old).size - 1
            if (n != 1) retryWhy = "तुम्हारा old टुकड़ा $f में $n बार मिला; ठीक 1 बार चाहिए। फ़ाइल से अक्षरशः और अनूठा टुकड़ा लो।"
            if (n != 1) return Plain.more("⚠ AI ने जो जगह बताई वह कोड में ठीक से नहीं मिली। कुछ नहीं बदला; दोबारा कहें।", "$f: old टुकड़ा $n बार मिला (ठीक 1 चाहिए)")
            out[f] = cur.replace(old, new)
        }
        val (rc, rt) = call("GET", "https://api.github.com/repos/${t.repo}/git/ref/heads/" + t.base, gh)
        if (rc != 200) return Plain.more("⚠ GitHub से " + Plain.name(t) + " का ताज़ा कोड नहीं मिला। कुछ नहीं बदला; थोड़ी देर बाद दोबारा कहें।", "${t.base} HTTP $rc")
        val sha = JSONObject(rt).getJSONObject("object").getString("sha")
        val branch = "self/" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        job?.let { saveJob(it.copy(branch = branch)) }   // 2.72.6: noted before it exists, so a half-made branch is found and removed after a restart
        val (bc, bt) = call("POST", "https://api.github.com/repos/${t.repo}/git/refs", gh, JSONObject().put("ref", "refs/heads/$branch").put("sha", sha).toString())
        val ghSaid = try { JSONObject(bt).optString("message") } catch (e: Exception) { "" }   // 2.77.0: GitHub's own reason goes into the message
        if (bc == 403 || bc == 404) return Plain.more("⚠ GitHub पर बदलाव रखने की जगह नहीं बन पाई (" + t.repo.substringAfter("/") + ")। कुछ नहीं बदला।\n" + refHint(bc, ghSaid),
            "नई शाखा HTTP $bc" + (if (ghSaid.isNotBlank()) "; GitHub: " + ghSaid.take(160) else ""))   // 2.76.0: the 30 Dec job said 'write right' while the repo was not selected
        if (bc != 201) return Plain.more("⚠ GitHub पर बदलाव रखने की जगह नहीं बन पाई। सेटिंग → चाबियाँ में GitHub चाबी को लिखने की अनुमति चाहिए। कुछ नहीं बदला।", "नई शाखा HTTP $bc; टोकन में 'Contents: Read and write'")
        val changed = ArrayList<String>()
        val summary = plan.optString("summary", request)   // 2.73.7: which AI wrote it goes behind "और जानकारी", not into every line the owner reads
        for ((f, text) in out) {
            if (text == src[f]) continue
            val enc = f.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
            val body = JSONObject().put("message", "self-edit: " + summary.take(80)).put("branch", branch)
                .put("sha", shas[f]).put("content", Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            val (pc, _) = call("PUT", "https://api.github.com/repos/${t.repo}/contents/$enc", gh, body.toString())
            if (pc !in 200..201) { call("DELETE", "https://api.github.com/repos/${t.repo}/git/refs/heads/$branch", gh); return Plain.more("⚠ बदलाव GitHub पर लिखा नहीं जा सका। कुछ नहीं बदला, असली " + Plain.name(t) + " सुरक्षित है।", "$f HTTP $pc; शाखा हटा दी") }
            changed.add(f)
        }
        pending = Pending(branch, summary, changed, t)
        keepFiles = changed.toList()
        lastChange = (0 until edits.length()).joinToString("\n") { i -> edits.getJSONObject(i).let { e -> e.optString("file") + ":\n- " + e.optString("old").take(300) + "\n+ " + e.optString("new").take(300) } }
        return Plain.more("🛠 " + Plain.name(t) + ": बदलाव तैयार। असली " + Plain.name(t) + " अभी वैसा ही है।\n$summary\nअब GitHub पर इसकी जाँच चल रही है।", "शाखा $branch • फ़ाइलें: ${changed.joinToString()}" + (if (proof) " • लिखा: $writer" else ""))
    }

    /** "success" / "failure" / "running" / "none": ALL workflows that ran for the newest commit of the branch must be done and green. */
    private fun ci(gh: String, t: Target, branch: String): String {
        val (c, tx) = call("GET", "https://api.github.com/repos/${t.repo}/actions/runs?branch=" + branch.replace("/", "%2F") + "&per_page=12", gh)
        if (c != 200) return "none"
        val runs = JSONObject(tx).optJSONArray("workflow_runs") ?: return "none"
        if (runs.length() == 0) return "none"
        val head = runs.getJSONObject(0).optString("head_sha")
        var running = false
        var failed = false
        for (i in 0 until runs.length()) {
            val r = runs.getJSONObject(i)
            if (r.optString("head_sha") != head) continue
            if (r.optString("status") != "completed") running = true
            else if (r.optString("conclusion") !in listOf("success", "skipped", "neutral")) failed = true
        }
        return if (failed) "failure" else if (running) "running" else "success"
    }

    private fun failedSteps(gh: String, t: Target, branch: String): String {
        val (c, tx) = call("GET", "https://api.github.com/repos/${t.repo}/actions/runs?branch=" + branch.replace("/", "%2F") + "&per_page=12", gh)
        if (c != 200) return ""
        val runs = JSONObject(tx).optJSONArray("workflow_runs") ?: return ""
        if (runs.length() == 0) return ""
        val head = runs.getJSONObject(0).optString("head_sha")
        for (k in 0 until runs.length()) {
            val r = runs.getJSONObject(k)
            if (r.optString("head_sha") != head || r.optString("conclusion") in listOf("success", "skipped", "neutral", "")) continue
            val (c2, t2) = call("GET", "https://api.github.com/repos/${t.repo}/actions/runs/${r.optLong("id")}/jobs", gh)
            if (c2 != 200) continue
            val out = ArrayList<String>()
            val jobs = JSONObject(t2).optJSONArray("jobs") ?: continue
            for (i in 0 until jobs.length()) {
                val st = jobs.getJSONObject(i).optJSONArray("steps") ?: continue
                for (j in 0 until st.length()) st.getJSONObject(j).takeIf { it.optString("conclusion") == "failure" }?.let { out.add(it.optString("name")) }
            }
            if (out.isNotEmpty()) return out.joinToString(", ")
        }
        return ""
    }

    /** Whole job in one go (blocking, run in a thread): propose -> wait for CI -> merge when green; on red retry up to 3 times with the failure in the prompt. */
    @Volatile var cancel = false

    /** 2.15: after an app restart the waiting change is picked up again: wait for CI, then merge (4G AI) or report. */
    fun resume(gh: String, say: (String) -> Unit) = resume(gh, "", say)

    /** 2.72.6: on opening the app, an unfinished job carries on from the stage it reached; a finished stage is never repeated. */
    fun resume(gh: String, nv: String, say: (String) -> Unit) {
        cancel = false
        val j = job
        val pb = pending?.branch
        val t = j?.let { targetOf(it.t) } ?: pending?.target ?: APP
        val onGh = j != null && j.stage == "writing" && j.branch.isNotEmpty() && pb == null &&
            call("GET", "https://api.github.com/repos/${t.repo}/git/ref/heads/" + j.branch, gh).first == 200
        val act = SelfJob.plan(j, pb, onGh)
        if (act == SelfJob.Act.NONE) { if (j != null) saveJob(null); return }
        say(SelfJob.line(j, act, pb))
        if (j != null) { keepFiles = j.keep; lastChange = j.last }
        when (act) {
            SelfJob.Act.REWRITE_DROP_BRANCH -> { call("DELETE", "https://api.github.com/repos/${t.repo}/git/refs/heads/${j!!.branch}", gh); run(gh, nv, t, say, false) }
            SelfJob.Act.REWRITE -> run(gh, nv, t, say, false)
            SelfJob.Act.WAIT_CI -> if (j != null) { if (j.stage != "ci" || j.branch != pb) saveJob(j.copy(stage = "ci", branch = pb ?: j.branch)); run(gh, nv, t, say, true) } else oldResume(gh, say)
            SelfJob.Act.READY -> say(check(gh))
            SelfJob.Act.NONE -> {}
        }
    }

    /** 2.15: after an app restart the waiting change (no job noted, older version) is picked up again: wait for CI, then merge (4G AI) or report. */
    private fun oldResume(gh: String, say: (String) -> Unit) {
        val p = pending ?: return
        var state = "running"
        for (i in 1..45) {
            if (cancel) { say(stopped(p)); return }
            state = ci(gh, p.target, p.branch)
            if (state != "running" && state != "none") break
            say("⏱ GitHub पर जाँच चल रही है ($i/45)")
            try { Thread.sleep(20000L) } catch (e: Exception) { }
        }
        when (state) {
            "success" -> say(if (p.target === APP) apply(gh) else check(gh))
            "running", "none" -> say(slow(p))
            else -> say(red(p))
        }
    }

    /** Waits for CI on the pending branch: "success" / "failure" / "running" / "none" / "cancel". */
    private fun waitCi(gh: String, p: Pending, say: (String) -> Unit, from: Int = 1): String {
        var state = "running"
        for (i in from.coerceIn(1, 45)..45) {   // up to ~15 min
            if (cancel) return "cancel"
            job?.let { if (it.branch == p.branch) saveJob(it.copy(checks = i)) }   // 2.72.6: how far the check got survives a restart
            say("⏱ GitHub पर जाँच चल रही है ($i/45)")
            try { Thread.sleep(20000L) } catch (e: Exception) { }
            state = ci(gh, p.target, p.branch)
            if (state == "success" || (state != "running" && state != "none")) break
        }
        return state
    }

    /** 2.40.0: sure fixes from the book, written onto the SAME branch (no AI). Returns what was fixed, or "" when the book knows none. */
    private fun bookFix(gh: String, p: Pending, errs: List<CiErrors.CiError>): String {
        val done = ArrayList<String>()
        val byFile = errs.filter { e -> p.target.prefixes.any { e.file.startsWith(it) } }.groupBy { it.file }
        for ((f, list) in byFile.entries.take(3)) {
            val enc = f.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
            val ref = "?ref=" + p.branch.replace("/", "%2F")
            val (c1, src0) = call("GET", "https://api.github.com/repos/${p.target.repo}/contents/$enc$ref", gh, accept = "application/vnd.github.raw")
            val (c2, meta) = call("GET", "https://api.github.com/repos/${p.target.repo}/contents/$enc$ref", gh)
            if (c1 != 200 || c2 != 200) continue
            var src = src0
            val why = ArrayList<String>()
            for (e in list.sortedByDescending { it.line }) {   // bottom-up: an added import line does not shift the lines still to fix
                val ed = FixBook.tryFix(e, src) ?: continue
                if (src.split(ed.old).size - 1 != 1) continue
                src = src.replace(ed.old, ed.new); why.add(ed.why)
            }
            if (why.isEmpty()) continue
            val body = JSONObject().put("message", "fixbook: " + why.joinToString("; ").take(90)).put("branch", p.branch)
                .put("sha", JSONObject(meta).optString("sha")).put("content", Base64.encodeToString(src.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            val (pc, _) = call("PUT", "https://api.github.com/repos/${p.target.repo}/contents/$enc", gh, body.toString())
            if (pc in 200..201) done.add(f.substringAfterLast('/') + ": " + why.distinct().joinToString("; "))
        }
        return done.joinToString("\n")
    }

    /** 2.72.6: said once at the start, so the wait is no surprise. */
    const val WAIT_LINE = "GitHub की जाँच में आम तौर पर 5-10 मिनट लगते हैं। इस बीच आप ऐप से बाहर जा सकते हैं या स्क्रीन बंद कर सकते हैं, काम पीछे चलता रहेगा (ऊपर सूचना दिखेगी)। फ़ोन बंद हो जाए तो ऐप खोलते ही वहीं से आगे चलेगा।"

    fun auto(gh: String, nv: String, request: String, t: Target = APP, say: (String) -> Unit) {
        pending?.let { p ->   // 2.73.1: an old change that is already in the released branch is closed by itself; otherwise say what it was, and keep the new job
            if (alreadyIn(gh, p)) {
                say("✓ पिछला बदलाव (" + p.summary.lines().first().take(80) + ") असली ऐप में पहले से लगा है, उसे बंद करके आपका नया काम शुरू कर रहा")
                pending = null; saveJob(null)
            } else {
                queue(request, t); hintFile = ""
                say(Plain.ask(Plain.more("⚠ पहले का एक बदलाव अभी बाक़ी है: " + p.summary.lines().first().take(120) + "\nपहले उसे लगाएँ या हटाएँ; उसके बाद आपका नया काम अपने आप शुरू होगा, दोबारा कहना नहीं पड़ेगा।", "शाखा " + p.branch), "✅ पुराना लगाओ" to "लगाओ", "🗑 पुराना हटाओ" to "रद्द"))
                return
            }
        }
        cancel = false
        keepFiles = emptyList(); lastChange = ""   // 2.72.5: a new job starts clean; its own tries keep their files
        saveJob(SelfJob.Job(request, request, listOf(APP, TV, BK).indexOf(t).coerceAtLeast(0), 1, "writing", at = System.currentTimeMillis()))
        say(WAIT_LINE)
        run(gh, nv, t, say, false)
    }

    /** The job's loop; it reads and writes [job] at every stage. resumeCi = the branch is already pushed: go straight to the check. */
    private fun run(gh: String, nv: String, t: Target, say: (String) -> Unit, resumeCi: Boolean) {
        var lastErrs: List<CiErrors.CiError> = emptyList()   // errors of the previous failed try: learned when a later try turns green
        var skipWrite = resumeCi
        while (true) {
            val j = job ?: return
            val attempt = j.attempt
            val request = j.req
            if (cancel) { saveJob(null); say("⏹ रोक दिया। कुछ नहीं बदला।"); return }
            if (!skipWrite) {
                saveJob(j.copy(stage = "writing", branch = "", checks = 0))
                say("⏱ AI से बदलाव बनवा रहा (कोशिश $attempt/3)")
                val r = propose(gh, nv, j.cur, t)
                if (cancel) { if (pending != null) discard(gh) else saveJob(null); say("⏹ रोक दिया। बना हुआ बदलाव हटा दिया, असली " + Plain.name(t) + " वैसा ही है।"); return }
                if (!r.startsWith("🛠") && retryWhy.isNotEmpty() && attempt < 3) {   // 2.73.7: nothing was written; the next try is told why
                    say(Plain.more("↻ कोशिश $attempt में AI ने ग़लत जगह चुनी, कुछ नहीं बदला। दूसरी कोशिश कर रहा हूँ…", Plain.split(r).shown + "\n" + Plain.split(r).detail))
                    saveJob(j.copy(cur = request + "\n(पिछली कोशिश रुकी: " + retryWhy + ")", attempt = attempt + 1, stage = "writing", branch = "", checks = 0))
                    continue
                }
                if (!r.startsWith("🛠")) { saveJob(null); say(r); return }
                val p0 = pending ?: run { saveJob(null); return }
                saveJob((job ?: j).copy(stage = "ci", branch = p0.branch, keep = keepFiles, last = lastChange, checks = 0))
                say(Plain.more("🛠 कोशिश $attempt: ${p0.summary}\nअब GitHub पर इसकी जाँच चल रही है। " + (if (t === APP) "जाँच में पास होते ही यह 4G AI में जुड़ जाएगा।" else if (t.draftOnly) "पास होने पर 'लगाओ' दबाएँगे, तो यह Claude के देखने के लिए अलग रखा जाएगा; असली बोट तब भी नहीं बदलेगा।" else "पास होने पर आपकी हाँ के बाद ही लगेगा।"), "शाखा ${p0.branch} • फ़ाइलें: ${p0.files.joinToString()}"))
            }
            val p = pending ?: run { saveJob(null); return }
            var state = waitCi(gh, p, say, if (skipWrite) (job?.checks ?: 1) else 1)
            skipWrite = false
            var errs: List<CiErrors.CiError> = emptyList()
            if (state == "failure") {   // 2.40.0: read the REAL errors; the sure-fix book tries first (no AI)
                errs = try { CiErrors.fetch(gh, p.target.repo, p.branch) } catch (e: Exception) { emptyList() }
                if (errs.isNotEmpty()) say(Plain.more("📖 जाँच में ग़लती मिली; उसे पढ़कर ठीक करने की कोशिश कर रहा हूँ।", CiErrors.brief(errs, 5)))
                val fixed = if (errs.isEmpty()) "" else try { bookFix(gh, p, errs) } catch (e: Exception) { "" }
                if (fixed.isNotEmpty()) {
                    say(Plain.more("📗 पहले सीखी बात से ग़लती ठीक की (बिना AI); फिर जाँच हो रही है…", fixed))
                    state = waitCi(gh, p, say)
                    if (state == "success") ai.appforge.mobile.ShellInfo.note("📗 पक्की किताब ने CI ठीक किया: " + fixed.take(120))
                }
            }
            if (state == "cancel") { say(stopped(p)); return }
            if (state == "success") {
                if (lastErrs.isNotEmpty()) FixBook.learn(store, lastErrs, p.summary)   // this try fixed what the last one broke: remember how
                logTry(gh, t, request, "CI हरा, शाखा ${p.branch}")
                if (t === APP && !noApply) { saveJob(null); say(apply(gh)) }
                else { job?.let { saveJob(it.copy(stage = "green")) }; say(check(gh) + (if (t.draftOnly) "" else "\n(${t.key} में चालू होने से पहले तुम्हारी मंज़ूरी चाहिए)")) }
                return
            }
            if (state == "running" || state == "none") { say(slow(p)); return }
            val steps = failedSteps(gh, p.target, p.branch)
            logTry(gh, t, request, "CI लाल (कोशिश $attempt): $steps")
            val keepNow = keepFiles; val lastNow = lastChange
            discard(gh)
            val errText = CiErrors.brief(errs, 8)
            val hint = FixBook.hints(store, errs)
            if (errs.isNotEmpty()) lastErrs = errs
            if (attempt == 3) { saveJob(null); say(Plain.more("❌ 3 कोशिशों में भी बदलाव जाँच में पास नहीं हुआ। असली " + Plain.name(t) + " वैसा ही है, कुछ नहीं बदला। बात थोड़ी और साफ़ या छोटी करके दोबारा कहें।", "फेल: $steps" + (if (errText.isNotEmpty()) "\n$errText" else ""))); return }
            say(Plain.more("❌ जाँच में ग़लती निकली। वह बदलाव हटाकर दूसरा तरीका आज़मा रहा हूँ…", "फेल: $steps"))
            val next = request + "\n(पिछली कोशिश CI में फेल हुई, फेल स्टेप: $steps; पिछला बदलाव: ${p.summary}." +
                (if (lastNow.isNotEmpty()) "\nतुम्हारे पिछले बदलाव ने यह किया (यह काम नहीं आया, इसे मत दोहराओ):\n" + lastNow.take(1200) else "") +
                (if (errText.isNotEmpty()) "\nCI की असली ग़लतियाँ (फ़ाइल:लाइन — संदेश):\n$errText" else "") +
                (if (hint.isNotEmpty()) "\nपहले के सफल सुधार से सीख:\n$hint" else "") +
                "\nइस बार इन्हीं ग़लतियों को ठीक करो, कम और सुरक्षित बदलाव करो, कम्पाइल पक्का करो।)"
            keepFiles = keepNow; lastChange = lastNow
            saveJob(j.copy(cur = next, attempt = attempt + 1, stage = "writing", branch = "", keep = keepNow, last = lastNow, checks = 0))
        }
    }

    fun check(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        return when (ci(gh, p.target, p.branch)) {
            "success" -> if (p.target.draftOnly) Plain.ask(Plain.more("✅ " + Plain.name(p.target) + " का बदलाव जाँच में पास: " + p.summary.lines().first().take(100) + "\n'लगाओ' दबाएँ तो यह Claude के देखने के लिए अलग रखा जाएगा; असली बोट, सर्वर और फ़ोन अभी नहीं बदलेंगे।", "शाखा ${p.branch}"), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
                else Plain.ask(Plain.more("✅ " + Plain.name(p.target) + " का बदलाव जाँच में पास: " + p.summary.lines().first().take(100) + "\n'लगाओ' दबाएँ तो यह चालू होगा।", "शाखा ${p.branch} → ${p.target.base}"), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
            "running", "none" -> Plain.ask("⏳ GitHub पर जाँच अभी चल रही है (2-4 मिनट)।", "🔄 फिर देखो" to "जाँचो")
            else -> red(p)
        }
    }

    fun apply(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        if (ci(gh, p.target, p.branch) != "success") return check(gh).let { Plain.split(it).let { q -> Plain.ask(Plain.more(q.shown + "\nजाँच में पास होने तक नहीं लगाऊँगा।", q.detail), *q.choices.toTypedArray()) } }
        if (p.target.draftOnly) {   // 2.72.4: BOT KING never goes to the release branch from the phone: a draft PR for review
            val (c, t) = call("POST", "https://api.github.com/repos/${p.target.repo}/pulls", gh, JSONObject().put("title", "4G AI सुधार: " + p.summary.take(70))
                .put("head", p.branch).put("base", p.target.base).put("draft", true)
                .put("body", "4G AI ने यह बदलाव लिखा। CI हरा है। असली शाखा में अपने-आप नहीं जाएगा: जाँच के बाद ही मिलेगा।\n\nफ़ाइलें: " + p.files.joinToString()).toString())
            if (c != 201) { logTry(gh, p.target, p.summary, "मसौदा नहीं बना HTTP $c"); return Plain.ask(Plain.more("⚠ बदलाव को अलग रख नहीं पाया। बना हुआ बदलाव बचा है; थोड़ी देर बाद 'लगाओ' फिर दबाएँ।", "draft PR HTTP $c ${t.take(80)} • शाखा ${p.branch}"), "🔁 फिर लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द") }
            val num = try { JSONObject(t).optInt("number") } catch (e: Exception) { 0 }
            pending = null; saveJob(null)
            logTry(gh, p.target, p.summary, "मसौदा #$num बना, शाखा ${p.branch}")
            return Plain.more("📝 " + Plain.name(p.target) + ": बदलाव अलग रख दिया (नंबर #$num): " + p.summary.lines().first().take(100) + "\nअसली बोट, सर्वर और फ़ोन वैसे ही हैं। Claude इसे पढ़ेगा, फिर आपकी हाँ पर ही लगेगा।", "मसौदा (draft PR) #$num • शाखा ${p.branch}")
        }
        val prev = try { val (rc, rt) = call("GET", "https://api.github.com/repos/${p.target.repo}/git/ref/heads/" + p.target.base, gh); if (rc == 200) JSONObject(rt).getJSONObject("object").getString("sha") else "" } catch (e: Exception) { "" }
        val (c, t) = call("POST", "https://api.github.com/repos/${p.target.repo}/merges", gh, JSONObject().put("base", p.target.base).put("head", p.branch).put("commit_message", "self-edit: " + p.summary.take(80)).toString())
        if (c != 201 && c != 204) return Plain.ask(Plain.more("⚠ बदलाव जोड़ नहीं पाया। बना हुआ बदलाव बचा है।", "merge HTTP $c ${t.take(80)} • शाखा ${p.branch}"), "🔁 फिर लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द")
        call("DELETE", "https://api.github.com/repos/${p.target.repo}/git/refs/heads/${p.branch}", gh)
        pending = null; saveJob(null)
        if (p.target === APP && prev.isNotEmpty()) {   // 2.40.0: marks before; the new code is examined again and undone if they drop
            val mergeSha = try { JSONObject(t).optString("sha") } catch (e: Exception) { "" }
            if (mergeSha.isNotEmpty()) try { Guard.record(store, p.target.repo, prev, mergeSha, p.summary) } catch (e: Throwable) { }
        }
        return Plain.more("✅ " + Plain.name(p.target) + " में जुड़ गया: " + p.summary.lines().first().take(100) + "\n" + (if (p.target === APP) "जाँच के बाद यह फ़ोन पर अपने आप आएगा (करीब 5-10 मिनट); ऐप खुला छोड़ दें।" else "जाँच के बाद यह अपने आप चालू होगा।"), "मर्ज ${p.branch} → ${p.target.base}")
    }

    fun discard(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        call("DELETE", "https://api.github.com/repos/${p.target.repo}/git/refs/heads/${p.branch}", gh)
        pending = null; saveJob(null)
        return Plain.more("🗑 बदलाव हटा दिया: " + p.summary.lines().first().take(100) + "\nअसली " + Plain.name(p.target) + " वैसा ही है।", "शाखा ${p.branch}")
    }
}
