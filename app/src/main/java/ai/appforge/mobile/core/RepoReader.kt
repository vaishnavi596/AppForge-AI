package ai.appforge.mobile.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 2.6.1: reads the real files of any (public, or token-readable) GitHub repo for a question. Used for the TV hub app. */
object RepoReader {
    const val TV = "vaishnavi596/tv-app"
    private val TEXT = listOf(".py", ".kt", ".java", ".yml", ".yaml", ".toml", ".md", ".gradle", ".kts", ".xml", ".sh")
    @Volatile var status = ""

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<Int, String>>>()

    /** 2.12.0: the same GitHub page is not downloaded again for 5 minutes (it was re-read for every question). */
    private fun get(url: String, accept: String, token: String): Pair<Int, String> {
        val key = accept + "|" + url
        val hit = cache[key]
        if (hit != null && System.currentTimeMillis() - hit.first < 300_000L) return hit.second
        val r = getRaw(url, accept, token)
        if (r.first == 200) cache[key] = Pair(System.currentTimeMillis(), r)
        return r
    }

    private fun getRaw(url: String, accept: String, token: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "AppForgeAI")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 33..126 })
            val code = c.responseCode
            Pair(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            Pair(-1, e.javaClass.simpleName)
        } finally {
            c.disconnect()
        }
    }

    private fun words(q: String): List<String> =
        q.lowercase().split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.length >= 3 }.distinct()

    /** Text for the AI, or "" (status says why). Blocking. */
    fun read(repo: String, question: String, token: String): String {
        status = ""
        val (c, t) = get("https://api.github.com/repos/$repo/git/trees/HEAD?recursive=1", "application/vnd.github+json", token)
        if (c != 200) { status = "⚠ $repo की फ़ाइल-सूची नहीं मिली (HTTP $c) — जवाब बिना कोड के, भरोसा कम"; return "" }
        val arr = JSONObject(t).optJSONArray("tree") ?: return ""
        val files = ArrayList<Pair<String, Int>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val p = o.optString("path")
            if (o.optString("type") == "blob" && TEXT.any { p.endsWith(it) } && !p.contains("__pycache__")) files.add(p to o.optInt("size"))
        }
        val w = words(question)
        val ranked = files.sortedByDescending { (p, _) ->
            var sc = 0
            val lp = p.lowercase()
            for (x in w) if (lp.contains(x)) sc += 3
            if (lp.startsWith("src/") && !lp.contains("test")) sc += 2
            if (lp.endsWith("main.py") || lp.endsWith("main.kt")) sc += 1
            if (lp.startsWith(".github/")) sc += if (w.any { it in listOf("workflow", "ci", "build", "apk", "वर्कफ़्लो") }) 4 else 0
            sc
        }.take(3)
        val sb = StringBuilder("$repo का असली कोड (GitHub) — सिर्फ़ संदर्भ: पहले सवाल का सीधा जवाब दें; कोड सिर्फ़ तब इस्तेमाल करें जब सवाल उसी के बारे में हो। फ़ाइल सूची (केवल यही हैं): " +
            files.joinToString(" ") { it.first } + "\n")
        val fetched = ranked.map { (p, _) -> p to java.util.concurrent.atomic.AtomicReference<Pair<Int, String>?>(null) }
        fetched.map { (p, ref) -> Thread { ref.set(get("https://api.github.com/repos/$repo/contents/$p", "application/vnd.github.raw", token)) }.also { it.start() } }.forEach { it.join(35000) }   // 2.12.0: files download in parallel
        for ((p, ref) in fetched) {
            val (c2, src) = ref.get() ?: continue
            if (c2 != 200) continue
            val lines = src.lines()
            val hit = lines.indices.filter { i -> w.any { lines[i].lowercase().contains(it) } }.take(6)
            val keep = if (src.length <= 8000) lines.indices.toList() else (hit.flatMap { (it - 12)..(it + 12) }.filter { it in lines.indices }.distinct().sorted().ifEmpty { (0 until 120).toList() })
            sb.append("── ").append(p).append(" (").append(lines.size).append(" लाइन) ──\n")
            var prev = -2
            for (j in keep) { if (j != prev + 1) sb.append("…\n"); sb.append(j + 1).append(": ").append(lines[j].take(200)).append("\n"); prev = j }
            if (sb.length > 24000) break
        }
        status = "📖 $repo का कोड पढ़ा: " + ranked.joinToString(", ") { it.first }
        return sb.toString().take(26000)
    }
}
