package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 2.7.0: the Notebook is backed up to a PRIVATE GitHub repo (memory/notebook.json) so an uninstall never loses it. */
object MemorySync {
    const val REPO = "vaishnavi596/4g-ai-memory"
    private const val PATH = "memory/notebook.json"
    private val SECRET = Regex("nvapi|AIza|github_pat|ghp_|[A-Za-z0-9_\\-]{32,}|\\d{10,}")
    @Volatile var status = "बैकअप: अभी नहीं हुआ"
    @Volatile private var pending = false

    private fun call(method: String, url: String, tok: String, body: String? = null, accept: String = "application/vnd.github+json"): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", accept); c.setRequestProperty("User-Agent", "AppForgeAI")
            c.setRequestProperty("Authorization", "Bearer " + tok.filter { it.code in 33..126 })
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            Pair(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) { Pair(-1, e.javaClass.simpleName) } finally { c.disconnect() }
    }

    /** 2.78.0: GitHub gives a file's text inside the answer only up to 1 MB; a bigger one (2,000 memories can pass that) is read again as plain text. */
    fun contentOf(o: JSONObject, raw: () -> Pair<Int, String>): String? {
        val inline = o.optString("content", "").replace("\n", "")
        if (inline.isNotEmpty() && o.optString("encoding", "base64") == "base64") return String(Base64.decode(inline, Base64.DEFAULT), Charsets.UTF_8)
        if (o.optLong("size", 0L) == 0L) return ""
        val (c, t) = raw()
        return if (c == 200) t else null
    }

    private fun remote(tok: String): Triple<Int, String?, List<Notebook.Entry>> {
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$PATH", tok)
        if (c != 200) return Triple(c, null, emptyList())
        val o = JSONObject(t)
        val raw = contentOf(o) { call("GET", "https://api.github.com/repos/$REPO/contents/$PATH", tok, accept = "application/vnd.github.raw") } ?: return Triple(-3, null, emptyList())
        val out = mutableListOf<Notebook.Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) { val e = arr.getJSONObject(i); out.add(Notebook.Entry(e.getString("q"), e.getString("a"), e.optLong("t"), e.optInt("s"))) }
        } catch (e: Exception) { if (raw.isNotBlank()) return Triple(-4, null, emptyList()) }   // 2.78.0: an unreadable backup is never overwritten by a smaller one
        return Triple(200, o.optString("sha"), out)
    }

    /** One-shot test with exact HTTP codes for each step (shown in the Notebook screen). Blocking. */
    fun diagnose(tok: String, nb: Notebook): String {
        if (tok.isBlank()) return "GitHub टोकन ऐप में सेव नहीं है (AI सेटिंग → GitHub टोकन)"
        val (uc, ut) = call("GET", "https://api.github.com/user", tok)
        val who = if (uc == 200) try { JSONObject(ut).optString("login") } catch (e: Exception) { "?" } else "?"
        val (rc, _) = call("GET", "https://api.github.com/repos/$REPO", tok)
        val (fc, _) = call("GET", "https://api.github.com/repos/$REPO/contents/$PATH", tok)
        val sb = StringBuilder("जाँच: टोकन-खाता HTTP $uc ($who) • रेपो HTTP $rc • फ़ाइल HTTP $fc")
        if (uc == 401) sb.append("\n→ ऐप की टोकन गलत/पुरानी है (नई बनाई या Regenerate की हो तो AI सेटिंग में नई चिपकाएँ)")
        else if (rc == 404) sb.append("\n→ ऐप की टोकन को रेपो 4g-ai-memory की अनुमति नहीं (शायद पुरानी टोकन है; AI सेटिंग में वही टोकन चिपकाएँ जिसमें यह रेपो जुड़ा है)")
        else if (rc == 200) sb.append("\n→ " + backup(tok, nb))
        return sb.toString()
    }

    /** Pull the backup and merge it into the Notebook (newer entry per question wins). Blocking. */
    fun restore(tok: String, nb: Notebook): String {
        if (tok.isBlank()) return "बैकअप: GitHub टोकन नहीं"
        val (c, _, list) = remote(tok)
        if (c == 404) {   // no backup file yet: is the repo itself reachable? then make the first backup now
            val (rc, _) = call("GET", "https://api.github.com/repos/$REPO", tok)
            if (rc == 200) return backup(tok, nb)
            status = "बैकअप: निजी रेपो 4g-ai-memory नहीं मिला (या टोकन को उसकी अनुमति नहीं)"
            return status
        }
        status = if (c == 200) "बैकअप से ${nb.mergeFrom(list)} नई बातें वापस आईं" else "बैकअप: पढ़ नहीं सका (HTTP $c)"
        return status
    }

    /** Push the Notebook (keys/numbers filtered out). Blocking. */
    fun backup(tok: String, nb: Notebook): String {
        if (tok.isBlank()) return "बैकअप: GitHub टोकन नहीं"
        val (c, sha, remoteList) = remote(tok)
        if (c != 200 && c != 404) { status = "बैकअप: HTTP $c"; return status }
        if (c == 200) nb.mergeFrom(remoteList)
        val arr = JSONArray()
        nb.all().filter { !SECRET.containsMatchIn(it.q + it.a) }.forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("t", it.t).put("s", it.s)) }
        val body = JSONObject().put("message", "memory backup").put("content", Base64.encodeToString(arr.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        if (sha != null) body.put("sha", sha)
        val (pc, _) = call("PUT", "https://api.github.com/repos/$REPO/contents/$PATH", tok, body.toString())
        status = if (pc in 200..299) "बैकअप ✓ ${arr.length()} बातें" else if (pc == 403 || pc == 404) "बैकअप: टोकन में Contents (Read and write) की अनुमति चाहिए (HTTP $pc)" else "बैकअप: लिख नहीं सका (HTTP $pc)"
        return status
    }

    /** 2.20.0: the chat itself is backed up too (memory/chat.json, text only, keys filtered) so a reinstall brings the conversation back. */
    private const val CHAT_PATH = "memory/chat.json"
    @Volatile private var chatPending = false

    fun chatBackup(tok: String, json: String): String {
        if (tok.isBlank()) return ""
        val clean = if (SECRET.containsMatchIn(json.replace(Regex("\\s+"), " ")) ) json.replace(Regex("nvapi-[A-Za-z0-9_\\-]+|AIza[A-Za-z0-9_\\-]+|github_pat_[A-Za-z0-9_]+|ghp_[A-Za-z0-9]+"), "[छिपा]") else json
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$CHAT_PATH", tok)
        val sha = if (c == 200) try { JSONObject(t).optString("sha") } catch (e: Exception) { null } else null
        val body = JSONObject().put("message", "chat backup").put("content", Base64.encodeToString(clean.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        if (!sha.isNullOrEmpty()) body.put("sha", sha)
        val (pc, _) = call("PUT", "https://api.github.com/repos/$REPO/contents/$CHAT_PATH", tok, body.toString())
        return if (pc in 200..299) "चैट बैकअप ✓" else "चैट बैकअप: HTTP $pc"
    }

    /** The backed-up chat as a JSON array string, or "" when none. */
    fun chatRestore(tok: String): String {
        if (tok.isBlank()) return ""
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$CHAT_PATH", tok)
        if (c != 200) return ""
        return try { String(Base64.decode(JSONObject(t).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8) } catch (e: Exception) { "" }
    }

    fun chatSchedule(tok: () -> String, json: () -> String) {
        if (chatPending) return
        chatPending = true
        Thread {
            try { Thread.sleep(15000) } catch (e: Exception) { }
            chatPending = false
            try { chatBackup(tok(), json()) } catch (e: Exception) { }
        }.start()
    }

    /** 2.72.0: saved lists and settings choices are backed up too (memory/settings.json; never keys or the BOT KING login), so a reinstall
     *  brings them back once the GitHub key is entered again. */
    private const val SET_PATH = "memory/settings.json"
    val SET_KEYS = listOf("lists_v1", "improve_list", "review_log", "primary_nv", "primary_claude", "ai_mode", "ai_model", "ai_provider", "ai_web", "auto_ai",
        "learn", "local_ai", "stream_on", "nv_model", "nv_fallback", "extra_repos", "journal_auto", "agent_on", "free_web", "gem_primary_set")

    fun settingsJson(p: android.content.SharedPreferences): String {
        val o = JSONObject()
        p.all.filterKeys { it in SET_KEYS }.forEach { (k, v) ->
            when (v) {
                is Boolean -> o.put(k, JSONObject().put("b", v))
                is String -> if (!SECRET.containsMatchIn(v)) o.put(k, JSONObject().put("s", v))
                is Long -> o.put(k, JSONObject().put("l", v))
                is Int -> o.put(k, JSONObject().put("i", v))
            }
        }
        return o.toString()
    }

    fun settingsBackup(tok: String, p: android.content.SharedPreferences): String {
        if (tok.isBlank()) return ""
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$SET_PATH", tok)
        val sha = if (c == 200) try { JSONObject(t).optString("sha") } catch (e: Exception) { null } else null
        val body = JSONObject().put("message", "settings backup").put("content", Base64.encodeToString(settingsJson(p).toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        if (!sha.isNullOrEmpty()) body.put("sha", sha)
        val (pc, _) = call("PUT", "https://api.github.com/repos/$REPO/contents/$SET_PATH", tok, body.toString())
        if (pc in 200..299) p.edit().putLong("set_bk_at", System.currentTimeMillis()).apply()
        return if (pc in 200..299) "सेटिंग बैकअप ✓" else "सेटिंग बैकअप: HTTP $pc"
    }

    /** After a reinstall: puts back only what this phone does not have yet. */
    fun settingsRestore(tok: String, p: android.content.SharedPreferences): String {
        if (tok.isBlank() || p.getBoolean("settings_restored", false)) return ""
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$SET_PATH", tok)
        if (c != 200) { if (c == 404) p.edit().putBoolean("settings_restored", true).apply(); return "" }
        val o = try { JSONObject(String(Base64.decode(JSONObject(t).getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)) } catch (e: Exception) { return "" }
        val e = p.edit(); var n = 0
        o.keys().forEach { k ->
            if (k !in SET_KEYS || p.contains(k)) return@forEach
            val v = o.optJSONObject(k) ?: return@forEach
            when { v.has("b") -> e.putBoolean(k, v.getBoolean("b")); v.has("s") -> e.putString(k, v.getString("s")); v.has("l") -> e.putLong(k, v.getLong("l")); v.has("i") -> e.putInt(k, v.getInt("i")); else -> return@forEach }
            n++
        }
        e.putBoolean("settings_restored", true).apply()
        return "सेटिंग वापस आईं: $n"
    }

    /** Debounced background backup after the Notebook changed. */
    fun schedule(tok: () -> String, nb: Notebook) {
        if (pending) return
        pending = true
        Thread {
            try { Thread.sleep(20000) } catch (e: Exception) { }
            pending = false
            try { backup(tok(), nb) } catch (e: Exception) { status = "बैकअप: " + e.javaClass.simpleName }
        }.start()
    }

    // ---------------- 2.76.0: the archive and the owner's taught words are backed up too; both only grow ----------------
    private const val ARC_PATH = "memory/notebook-archive.json"
    private const val LEARN_PATH = "memory/intent-learned.json"

    private fun getFile(tok: String, path: String): Triple<Int, String?, String> {
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/contents/$path", tok)
        if (c != 200) return Triple(c, null, "")
        return try { val o = JSONObject(t); val txt = contentOf(o) { call("GET", "https://api.github.com/repos/$REPO/contents/$path", tok, accept = "application/vnd.github.raw") } ?: return Triple(-3, null, "")
            Triple(200, o.optString("sha"), txt) } catch (e: Exception) { Triple(-2, null, "") }
    }

    private fun putFile(tok: String, path: String, sha: String?, text: String, msg: String): Int {
        val body = JSONObject().put("message", msg).put("content", Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        if (!sha.isNullOrEmpty()) body.put("sha", sha)
        return call("PUT", "https://api.github.com/repos/$REPO/contents/$path", tok, body.toString()).first
    }

    /** Two-way: what the backup has and the phone not comes into the phone's archive; then the union goes up. True when both copies hold everything. */
    fun archiveSync(tok: String, nb: Notebook): Boolean {
        if (tok.isBlank() || nb.archiveFile == null) return false
        val (c, sha, raw) = getFile(tok, ARC_PATH)
        if (c != 200 && c != 404) return false
        val remote = ArrayList<Notebook.Archived>()
        if (c == 200) try { val a = JSONArray(raw); for (i in 0 until a.length()) Notebook.archLine(a.getJSONObject(i).toString())?.let { remote.add(it) } } catch (e: Exception) { return false }
        nb.toArchive(remote)
        val local = nb.archive().filter { !SECRET.containsMatchIn(it.e.q + it.e.a) }
        val rk = remote.map { it.e.q + "\u0000" + it.e.a }.toHashSet()
        if (c == 200 && local.all { (it.e.q + "\u0000" + it.e.a) in rk }) return true
        val arr = JSONArray(); local.forEach { arr.put(JSONObject(Notebook.archJson(it))) }
        return putFile(tok, ARC_PATH, sha, arr.toString(), "memory archive") in 200..299
    }

    /** The owner's corrections ("मालिक ने सिखाया" / शब्द-याद): union of phone and backup, newer wins for the same words. True when backed up. */
    fun learnedSync(tok: String, p: android.content.SharedPreferences): Boolean {
        if (tok.isBlank()) return false
        val (c, sha, raw) = getFile(tok, LEARN_PATH)
        if (c != 200 && c != 404) return false
        Samjho.load(p)
        val byKey = LinkedHashMap<String, Samjho.Learned>()
        Samjho.learned.forEach { byKey[it.kind + "\u0000" + it.said] = it }
        var fromRemote = 0
        if (c == 200) try { val a = JSONArray(raw); for (i in 0 until a.length()) { val o = a.getJSONObject(i); val l = Samjho.Learned(o.optString("s"), o.optString("m"), o.optLong("t"), o.optString("k", "m").ifEmpty { "m" })
            val k = l.kind + "\u0000" + l.said; val cur = byKey[k]; if (cur == null || l.at > cur.at) { byKey[k] = l; fromRemote++ } } } catch (e: Exception) { return false }
        if (fromRemote > 0) { Samjho.learned = byKey.values.sortedBy { it.at }.toMutableList(); Samjho.save(p) }
        val arr = JSONArray(); byKey.values.sortedBy { it.at }.forEach { arr.put(JSONObject().put("s", it.said).put("m", it.meant).put("t", it.at).put("k", it.kind)) }
        if (c == 200 && raw.trim() == arr.toString()) return true
        return putFile(tok, LEARN_PATH, sha, arr.toString(), "taught words backup") in 200..299
    }

    /** 2.76.0: the memory filter runs only right after the memory, its archive and the taught words are safely backed up. */
    fun filterIfDue(tok: String, nb: Notebook, p: android.content.SharedPreferences, force: Boolean = false, now: Long = System.currentTimeMillis()): String {
        if (!force && (!p.getBoolean("memfilter_on", false) || now - p.getLong("memfilter_at", 0L) < 86_400_000L)) return ""   // the daily run starts only after the owner's first press

        if (tok.isBlank()) return "याद की छँटाई नहीं हुई: पहले बैकअप चाहिए, पर GitHub चाबी नहीं है"
        val b = backup(tok, nb)
        val ok = b.startsWith("बैकअप ✓") && archiveSync(tok, nb) && learnedSync(tok, p)
        if (!ok) return "याद की छँटाई नहीं हुई: बैकअप पूरा नहीं हुआ (" + b.take(60) + ")"
        val n = MemFilter.apply(nb, now)
        if (n > 0) archiveSync(tok, nb)
        val line = "🧹 याद छाँटी: " + n + " बातें 'हटाई हुई याद' में गईं (एक दबाव में वापस आ सकती हैं); बैकअप पहले हुआ"
        p.edit().putLong("memfilter_at", now).putString("memfilter_last", line).putBoolean("memfilter_on", true).apply()
        return line
    }
}
