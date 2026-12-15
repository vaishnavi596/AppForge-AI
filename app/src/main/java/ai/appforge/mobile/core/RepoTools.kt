package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 2.17.0: read-only repo tools an AI can call (list repos, file tree, read lines, grep one file, search, CI).
 *  The GitHub token stays on the phone: the AI only ever sees what a tool returns. Any repo can be added in AI settings. */
object RepoTools {
    class Repo(val name: String, val repo: String, val branch: String)

    @Volatile var extra: List<Repo> = emptyList()
    private const val OUT_MAX = 20000
    private val TEXT = listOf(".py", ".kt", ".java", ".yml", ".yaml", ".toml", ".md", ".gradle", ".kts", ".xml", ".sh", ".json", ".txt", ".html", ".js", ".ts", ".css")

    fun repos(): List<Repo> = listOf(
        Repo("4G AI", "vaishnavi596/AppForge-AI", "main"),
        Repo("TV", RepoReader.TV, "main"),
        Repo("BOT KING", BotKing.REPO, BotKing.BRANCH)) + extra

    /** One repo per line: name=owner/repo@branch  (branch optional, default main). */
    fun parseExtra(text: String): List<Repo> = text.lines().mapNotNull { l ->
        val n = l.substringBefore('=').trim()
        val rest = l.substringAfter('=', "").trim()
        val repo = rest.substringBefore('@').trim()
        val br = if (rest.contains('@')) rest.substringAfter('@').trim().ifBlank { "main" } else "main"
        if (n.isNotBlank() && repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) Repo(n, repo, br) else null
    }

    private fun find(key: String): Repo? {
        val k = key.trim().lowercase()
        return repos().firstOrNull { it.name.lowercase() == k || it.repo.lowercase() == k }
            ?: repos().firstOrNull { it.name.lowercase().contains(k) || k.contains(it.name.lowercase()) }
    }

    // ---- what was really read (the coverage line) ----
    private val readSet = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val fileSet = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    /** 2.24.0: everything the tools really returned (capped) - the answer's names are checked against it. */
    private val evidence = StringBuilder()
    /** 2.49.0: base names of files the tools really returned (not merely listed or mentioned in a log). */
    fun readFileNames(): Set<String> = synchronized(fileSet) { fileSet.map { it.substringAfterLast('/') }.toSet() }
    fun readCount(): Int = readSet.size   // 2.38.0: how many pieces the tools really returned (0 = the AI answered without reading)
    fun evidenceText(): String = synchronized(evidence) { evidence.toString() }
    /** 2.47.1: set when the app has already read something for this question; the next Agent.run keeps it instead of clearing. */
    @Volatile var preserve = false
    fun resetCoverage() { readSet.clear(); fileSet.clear(); synchronized(evidence) { evidence.setLength(0) } }
    fun coverage(): String =
        if (readSet.isEmpty()) "AI ने कोई फ़ाइल नहीं पढ़ी — जवाब सिर्फ़ अंदाज़े/बातचीत पर है"
        else "AI ने ख़ुद पढ़ा: " + fileSet.size + " फ़ाइल, " + readSet.size + " हिस्से — " + fileSet.toList().take(6).joinToString(", ") { it.substringAfterLast('/') } + (if (fileSet.size > 6) " …" else "")

    // ---- GitHub (read only, small cache) ----
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
    private fun http(url: String, accept: String, token: String): Pair<Int, String> {
        val key = accept + "|" + url
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.first < 300_000L) return Pair(200, hit.second)
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "AppForgeAI")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 200) cache[key] = Pair(System.currentTimeMillis(), body)
            Pair(code, body)
        } catch (e: Exception) {
            Pair(-1, e.javaClass.simpleName)
        } finally {
            c.disconnect()
        }
    }

    private fun enc(p: String) = p.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun fileText(r: Repo, path: String, token: String): Pair<Int, String> =
        http("https://api.github.com/repos/${r.repo}/contents/${enc(path)}?ref=" + URLEncoder.encode(r.branch, "UTF-8"), "application/vnd.github.raw", token)

    fun schema(): JSONArray {
        fun tool(name: String, desc: String, props: JSONObject, req: List<String>) = JSONObject().put("type", "function").put("function",
            JSONObject().put("name", name).put("description", desc).put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))))
        fun s(d: String) = JSONObject().put("type", "string").put("description", d)
        fun n(d: String) = JSONObject().put("type", "integer").put("description", d)
        return JSONArray()
            .put(tool("list_repos", "List the repos you can read (name = owner/repo @branch).", JSONObject(), emptyList()))
            .put(tool("tree", "List files of a repo (optionally only under a path prefix) with sizes. Use this first to find the right file.", JSONObject().put("repo", s("repo name or owner/repo")).put("prefix", s("optional path prefix, e.g. backend/")), listOf("repo")))
            .put(tool("read_file", "Read numbered lines of one file (max about 250 lines per call; call again with a later start to continue).", JSONObject().put("repo", s("repo name")).put("path", s("file path from tree")).put("start", n("first line, default 1")).put("end", n("last line, default start+249")), listOf("repo", "path")))
            .put(tool("grep", "Find lines matching a text in ONE file (case-insensitive). Returns line numbers so you can read_file around them.", JSONObject().put("repo", s("repo name")).put("path", s("file path")).put("pattern", s("text to find")), listOf("repo", "path", "pattern")))
            .put(tool("search", "Search a text across ALL files of a repo (.py, .sh, .kt, configs). Use it to find where a line or key is built, e.g. \"BK1 \" or \"छोटी रिपोर्ट\", instead of grepping file after file. If GitHub's index has nothing, the app reads every code file itself.", JSONObject().put("repo", s("repo name")).put("query", s("words to search")), listOf("repo", "query")))
            .put(tool("ci", "Latest GitHub Actions status of the owner's repos.", JSONObject(), emptyList()))
            .put(tool("clock", "The phone clock now: time, day and date (India time). Use it for any question about now / today.", JSONObject(), emptyList()))
            .put(tool("calc", "Exact calculator on the phone (no guessing): + - * / ^ % sqrt and brackets, e.g. (1200-450)*12/100. Use it for every number you state.", JSONObject().put("expr", s("arithmetic expression")), listOf("expr")))
    }

    fun describe(name: String, args: JSONObject): String = when (name) {
        "read_file" -> "पढ़ रहा: " + args.optString("repo") + " / " + args.optString("path").substringAfterLast('/') + " " + args.optInt("start", 1) + "–"
        "grep" -> "खोज रहा: " + args.optString("path").substringAfterLast('/') + " में “" + args.optString("pattern").take(24) + "”"
        "tree" -> "फ़ाइल-सूची: " + args.optString("repo") + " " + args.optString("prefix")
        "search" -> "कोड-खोज: " + args.optString("query").take(30)
        "ci" -> "CI स्थिति"
        "clock" -> "घड़ी देख रहा"
        "calc" -> "हिसाब: " + args.optString("expr").take(30)
        else -> name
    }

    fun run(name: String, argsJson: String, token: String): String {
        val a = try { JSONObject(if (argsJson.isBlank()) "{}" else argsJson) } catch (e: Exception) { return "ग़लत तर्क (JSON नहीं): " + argsJson.take(80) }
        val out = try {
            when (name) {
                "list_repos" -> repos().joinToString("\n") { it.name + " = " + it.repo + " @" + it.branch }
                "ci" -> CiStatus.report(token)
                "clock" -> Toolbox.clock(java.time.LocalDateTime.now())
                "calc" -> Calc.tool(JSONObject(argsJson.ifBlank { "{}" }).optString("expr"))
                else -> {
                    val r = find(a.optString("repo")) ?: return "ऐसा repo नहीं मिला: " + a.optString("repo") + " (list_repos देखें)"
                    when (name) {
                        "tree" -> tree(r, a.optString("prefix"), token)
                        "read_file" -> readFile(r, a.optString("path"), a.optInt("start", 1), a.optInt("end", 0), token)
                        "grep" -> grep(r, a.optString("path"), a.optString("pattern"), token)
                        "search" -> search(r, a.optString("query"), token)
                        else -> "अनजान टूल: $name"
                    }
                }
            }
        } catch (e: Exception) { "टूल में गड़बड़ी: " + e.javaClass.simpleName }
        synchronized(evidence) { if (evidence.length < 700_000) evidence.append(out).append('\n') }
        return if (out.length > OUT_MAX) out.take(OUT_MAX) + "\n…(कटा हुआ; छोटा हिस्सा माँगें)" else out
    }

    private fun tree(r: Repo, prefix: String, token: String): String {
        val (c, t) = http("https://api.github.com/repos/${r.repo}/git/trees/" + URLEncoder.encode(r.branch, "UTF-8") + "?recursive=1", "application/vnd.github+json", token)
        if (c != 200) return "फ़ाइल-सूची नहीं मिली (HTTP $c)"
        val arr = JSONObject(t).optJSONArray("tree") ?: return "सूची ख़ाली"
        val lines = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val p = o.optString("path")
            if (o.optString("type") == "blob" && TEXT.any { p.endsWith(it) } && !p.contains("__pycache__") && p.startsWith(prefix.trim())) lines.add(p + " (" + o.optInt("size") + ")")
        }
        return if (lines.isEmpty()) "इस prefix में कोई फ़ाइल नहीं" else lines.take(400).joinToString("\n") + (if (lines.size > 400) "\n… कुल ${lines.size} फ़ाइलें; prefix से छोटा करें" else "")
    }

    /** 2.47.0: the newest part of the BOT KING work log and the pending-fixes list, read before a BOT KING answer, so done work is not suggested again. */
    fun freshNote(token: String): String {
        val r = Repo("BOT KING", BotKing.REPO, BotKing.BRANCH)
        val sb = StringBuilder()
        val (c, t) = fileText(r, "docs/BOT_KING_WORK_LOG.md", token)
        if (c == 200 && t.isNotBlank()) {
            val part = Bk1.newestPart(t, 9000)
            readSet.add("BOT KING:docs/BOT_KING_WORK_LOG.md:newest"); fileSet.add("docs/BOT_KING_WORK_LOG.md")
            sb.append("काम-लॉग का सबसे नया हिस्सा (सबसे बड़ा नंबर B").append(Bk1.maxB(t)).append("):\n").append(part).append("\n\n")
        }
        try {
            val (tc, tt) = http("https://api.github.com/repos/${r.repo}/git/trees/" + URLEncoder.encode(r.branch, "UTF-8") + "?recursive=1", "application/vnd.github+json", token)
            if (tc == 200) {
                val arr = JSONObject(tt).optJSONArray("tree")
                val paths = ArrayList<String>()
                if (arr != null) for (i in 0 until arr.length()) paths.add(arr.getJSONObject(i).optString("path"))
                val path = Bk1.pendingPath(paths)   // 2.47.2: docs/BOT_KING_PENDING_FIXES.md first, never the old V3 list
                if (path.isNotEmpty()) {
                    val (pc, pt) = fileText(r, path, token)
                    if (pc == 200 && pt.isNotBlank()) {
                        readSet.add("BOT KING:$path"); fileSet.add(path)
                        sb.append("बाक़ी सुधारों की सूची (").append(path).append("):\n").append(pt.take(5000)).append("\n")
                    }
                }
            }
        } catch (e: Exception) { }
        if (sb.isEmpty()) return ""
        synchronized(evidence) { if (evidence.length < 700_000) evidence.append(sb).append('\n') }
        return "ताज़ा बिल्ड (GitHub से अभी पढ़ा): जो इसमें हो चुका है उसे दोबारा सुझाव न बनाएँ; सुधार सुझाएँ तो पहले देखें कि वह बाक़ी सूची में है या पहले ही बन चुका।\n" + sb.toString().trimEnd()
    }

    private fun readFile(r: Repo, path: String, start: Int, end: Int, token: String): String {
        val (c, t) = fileText(r, path, token)
        if (c != 200) return "फ़ाइल नहीं पढ़ी (HTTP $c): $path"
        val lines = t.lines()
        val s = maxOf(1, start)
        val e = minOf(lines.size, if (end > 0) minOf(end, s + 399) else s + 249)
        if (s > lines.size) return "फ़ाइल में सिर्फ़ ${lines.size} लाइनें हैं"
        readSet.add(r.name + ":" + path + ":" + s + "-" + e); fileSet.add(path)
        val sb = StringBuilder("[" + path + " लाइन " + s + "–" + e + " / कुल " + lines.size + "]\n")
        for (i in s..e) sb.append(i).append(": ").append(lines[i - 1].take(240)).append("\n")
        return sb.toString()
    }

    private fun grep(r: Repo, path: String, pattern: String, token: String): String {
        if (pattern.isBlank()) return "pattern ख़ाली है"
        val (c, t) = fileText(r, path, token)
        if (c != 200) return "फ़ाइल नहीं पढ़ी (HTTP $c): $path"
        val lines = t.lines()
        val hits = lines.indices.filter { lines[it].contains(pattern, ignoreCase = true) }
        if (hits.isEmpty()) return "“$pattern” इस फ़ाइल (${lines.size} लाइनें) में नहीं मिला"
        readSet.add(r.name + ":" + path + ":grep:" + pattern.take(20)); fileSet.add(path)
        return "[" + path + " में " + hits.size + " मिलान" + (if (hits.size > 40) ", पहले 40" else "") + "]\n" + hits.take(40).joinToString("\n") { (it + 1).toString() + ": " + lines[it].take(200) }
    }

    /** 2.47.5: every code/script file of the repo read by the app and searched for the text (code first, docs last). */
    internal fun scanOrder(paths: List<String>): List<String> {
        val code = listOf(".py", ".sh", ".kt", ".kts", ".java", ".js", ".ts")
        val conf = listOf(".yml", ".yaml", ".toml", ".json", ".txt", ".gradle", ".xml", ".html")
        fun rank(p: String) = if (code.any { p.endsWith(it) }) 0 else if (conf.any { p.endsWith(it) }) 1 else 2
        return paths.filter { p -> TEXT.any { p.endsWith(it) } && !p.contains("__pycache__") && !p.contains("node_modules") }.sortedBy { rank(it) }
    }

    private fun scanAll(r: Repo, query: String, token: String): String {
        if (query.length < 2) return ""
        val (tc, tt) = http("https://api.github.com/repos/${r.repo}/git/trees/" + URLEncoder.encode(r.branch, "UTF-8") + "?recursive=1", "application/vnd.github+json", token)
        if (tc != 200) return ""
        val arr = JSONObject(tt).optJSONArray("tree") ?: return ""
        val paths = ArrayList<String>()
        for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); if (o.optString("type") == "blob" && o.optInt("size") in 1..400_000) paths.add(o.optString("path")) }
        val pick = scanOrder(paths).take(120)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val jobs = pick.map { p -> pool.submit<List<String>> {
            val (fc, ft) = fileText(r, p, token)
            if (fc != 200) emptyList() else ft.lines().withIndex().filter { it.value.contains(query, ignoreCase = true) }.take(4).map { p + ":" + (it.index + 1) + ": " + it.value.trim().take(180) }
        } }
        val hits = ArrayList<String>()
        val end = System.currentTimeMillis() + 40_000
        for (j in jobs) { try { hits.addAll(j.get(maxOf(1L, end - System.currentTimeMillis()), java.util.concurrent.TimeUnit.MILLISECONDS)) } catch (e: Exception) { } }
        pool.shutdownNow()
        if (hits.isEmpty()) return ""
        hits.map { it.substringBefore(':') }.distinct().forEach { readSet.add(r.name + ":" + it + ":scan:" + query.take(20)); fileSet.add(it) }
        return "[ऐप ने पूरी repo की ${pick.size} फ़ाइलें ख़ुद खोजीं: “$query” " + hits.size + " जगह]\n" + hits.take(30).joinToString("\n")
    }

    private fun search(r: Repo, query: String, token: String): String {
        if (query.isBlank()) return "query ख़ाली है"
        val (c, t) = http("https://api.github.com/search/code?per_page=8&q=" + URLEncoder.encode(query + " repo:" + r.repo, "UTF-8"), "application/vnd.github.text-match+json", token)
        val items = if (c == 200) JSONObject(t).optJSONArray("items") else null
        if (items == null || items.length() == 0) {   // 2.47.5: GitHub's index misses files or new code; the app reads every code file itself
            val own = scanAll(r, query.trim().trim('"'), token)
            return if (own.isNotEmpty()) own else "कुछ नहीं मिला: GitHub खोज" + (if (c != 200) " (HTTP $c)" else "") + " और ऐप की पूरी-repo खोज (सभी कोड फ़ाइलें), दोनों में नहीं"
        }
        val sb = StringBuilder()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            sb.append(it.optString("path")).append("\n")
            val tm = it.optJSONArray("text_matches")
            if (tm != null) for (j in 0 until minOf(2, tm.length())) sb.append("   … ").append(tm.getJSONObject(j).optString("fragment").replace("\n", " ").take(200)).append("\n")
        }
        return sb.toString()
    }
}
