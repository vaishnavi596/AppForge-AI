package ai.appforge.mobile.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.5: the app changes its own core code on request.
 * Safety: never writes to main directly. Every change goes to a separate branch (self/...), CI builds it,
 * and it is merged into main (which publishes the OTA update) only when the owner says "लगाओ" AND CI is green.
 * Only files under CORE_DIR may be changed (the frozen shell and the workflows are out of reach).
 */
object SelfEdit {
    private const val REPO = "vaishnavi596/AppForge-AI"
    private const val BASE = "main"
    private const val CORE_DIR = "app/src/main/java/ai/appforge/mobile/core"
    private const val MAX_FILES = 3
    private const val PER_FILE = 45000
    private const val MAX_EDITS = 6
    private const val SYS = "आप AppForge AI ऐप के Kotlin कोड के अनुभवी इंजीनियर हैं। सिर्फ़ मांगा गया JSON लौटाएँ, कोई और शब्द नहीं। कोड सिर्फ़ उन्हीं फ़ाइलों से लें जो आपको दी गईं; कोई नाम गढ़ें नहीं।"

    class Pending(val branch: String, val summary: String, val files: List<String>)

    @Volatile var pending: Pending? = null

    private fun call(method: String, url: String, token: String, body: String? = null, accept: String = "application/vnd.github+json"): Pair<Int, String> {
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

    private fun ask(nv: String, prompt: String): AiAnswer = AiClient.nvidia(nv, listOf(ChatTurn("user", prompt)), SYS)

    /** Blocking. Returns the text to show the owner. */
    fun propose(gh: String, nv: String, request: String): String {
        if (gh.isBlank()) return "⚠ पहले AI सेटिंग में GitHub टोकन डालें"
        if (nv.isBlank()) return "⚠ पहले NVIDIA चाबी सेव करें"
        if (pending != null) return "⚠ पिछला बदलाव (${pending!!.branch}) अभी बाक़ी है: 'लगाओ' या 'रद्द' कहें"
        val (lc, ltext) = call("GET", "https://api.github.com/repos/$REPO/contents/$CORE_DIR?ref=$BASE", gh)
        if (lc != 200) return "⚠ कोड-सूची नहीं मिली (HTTP $lc) — टोकन या नेट देखें"
        val names = ArrayList<String>()
        val arr = JSONArray(ltext)
        for (i in 0 until arr.length()) arr.getJSONObject(i).optString("name").takeIf { it.endsWith(".kt") }?.let { names.add(it) }
        val pick = ask(nv, "ऐप की फ़ाइलें: " + names.joinToString(", ") + "\nमालिक का अनुरोध: " + request +
            "\nकौन सी (अधिकतम $MAX_FILES) फ़ाइलें बदलनी पड़ेंगी? सिर्फ़ यह JSON: {\"files\":[\"AppCore.kt\"]}")
        if (pick.error != null) return "⚠ NVIDIA: " + pick.error
        val want = json(pick.text)?.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.getString(it) } }?.filter { it in names }?.take(MAX_FILES).orEmpty()
        if (want.isEmpty()) return "⚠ AI तय नहीं कर पाया कि कौन सी फ़ाइल बदलनी है — अनुरोध को और साफ़ लिखें"
        val src = LinkedHashMap<String, String>()
        val shas = HashMap<String, String>()
        for (n in want) {
            val (c1, t1) = call("GET", "https://api.github.com/repos/$REPO/contents/$CORE_DIR/$n?ref=$BASE", gh, accept = "application/vnd.github.raw")
            val (c2, t2) = call("GET", "https://api.github.com/repos/$REPO/contents/$CORE_DIR/$n?ref=$BASE", gh)
            if (c1 != 200 || c2 != 200) return "⚠ $n पढ़ नहीं पाया (HTTP $c1)"
            src[n] = t1
            shas[n] = JSONObject(t2).optString("sha")
        }
        val big = src.filter { it.value.length > PER_FILE }.keys
        if (big.isNotEmpty()) return "⚠ ${big.joinToString()} बहुत बड़ी है; अनुरोध किसी छोटे हिस्से तक रखें"
        val code = src.entries.joinToString("\n\n") { "=== ${it.key} ===\n${it.value}" }
        val fmt = "सिर्फ़ यह JSON: {\"summary\":\"हिंदी में 1-2 वाक्य\",\"edits\":[{\"file\":\"AppCore.kt\",\"old\":\"कोड का सटीक टुकड़ा जो फ़ाइल में ठीक एक बार है\",\"new\":\"उसकी जगह नया टुकड़ा\"}]}. अधिकतम $MAX_EDITS edits; old अक्षरशः और अनूठा हो; Kotlin कम्पाइल होना चाहिए; कुछ और न बदलें।"
        val first = ask(nv, "कोड:\n$code\n\nमालिक का अनुरोध: $request\n$fmt")
        if (first.error != null) return "⚠ NVIDIA: " + first.error
        var plan = json(first.text) ?: return "⚠ AI का जवाब JSON में नहीं था — दोबारा कहें"
        val rev = ask(nv, "कोड:\n$code\n\nअनुरोध: $request\nप्रस्तावित बदलाव: ${plan}\nइसे जाँचो: क्या old हर जगह फ़ाइल में ठीक एक बार है? क्या Kotlin कम्पाइल होगा? क्या कुछ ऐप तोड़ेगा? ज़रूरत हो तो सुधारकर, वरना वही, उसी JSON रूप में लौटाओ।\n$fmt")
        if (rev.error == null) json(rev.text)?.takeIf { it.optJSONArray("edits") != null }?.let { plan = it }
        val edits = plan.optJSONArray("edits") ?: return "⚠ AI ने कोई बदलाव नहीं दिया"
        if (edits.length() == 0 || edits.length() > MAX_EDITS) return "⚠ बदलावों की गिनती ठीक नहीं (${edits.length()})"
        val out = HashMap<String, String>(src)
        for (i in 0 until edits.length()) {
            val e = edits.getJSONObject(i)
            val f = e.optString("file"); val old = e.optString("old"); val new = e.optString("new")
            val cur = out[f] ?: return "⚠ AI ने ऐसी फ़ाइल बताई जो दी ही नहीं गई: $f — कुछ नहीं बदला"
            if (old.isEmpty() || old == new) return "⚠ एक बदलाव ख़ाली/बराबर था — कुछ नहीं बदला"
            val n = cur.split(old).size - 1
            if (n != 1) return "⚠ $f में AI का 'old' टुकड़ा $n बार मिला (ठीक 1 चाहिए) — कुछ नहीं बदला, दोबारा कहें"
            out[f] = cur.replace(old, new)
        }
        val (rc, rt) = call("GET", "https://api.github.com/repos/$REPO/git/ref/heads/$BASE", gh)
        if (rc != 200) return "⚠ main की जानकारी नहीं मिली (HTTP $rc)"
        val sha = JSONObject(rt).getJSONObject("object").getString("sha")
        val branch = "self/" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val (bc, _) = call("POST", "https://api.github.com/repos/$REPO/git/refs", gh, JSONObject().put("ref", "refs/heads/$branch").put("sha", sha).toString())
        if (bc != 201) return "⚠ नई शाखा नहीं बनी (HTTP $bc) — टोकन में 'Contents: Read and write' चाहिए"
        val changed = ArrayList<String>()
        val summary = plan.optString("summary", request)
        for ((f, text) in out) {
            if (text == src[f]) continue
            val body = JSONObject().put("message", "self-edit: " + summary.take(80)).put("branch", branch)
                .put("sha", shas[f]).put("content", Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            val (pc, _) = call("PUT", "https://api.github.com/repos/$REPO/contents/$CORE_DIR/$f", gh, body.toString())
            if (pc !in 200..201) { call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/$branch", gh); return "⚠ $f लिखा नहीं गया (HTTP $pc) — शाखा हटा दी, main सुरक्षित" }
            changed.add(f)
        }
        pending = Pending(branch, summary, changed)
        return "🛠 बदलाव तैयार (शाखा $branch, main अभी वैसा ही है)\n$summary\nफ़ाइलें: ${changed.joinToString()}\n\nCI जाँच रहा है। कहें: 'जाँचो' (CI देखने), 'लगाओ' (main में डालकर ऐप अपडेट), 'रद्द' (हटाना)"
    }

    /** "success" / "failure" / "running" / "none" for the pending branch. */
    private fun ci(gh: String, branch: String): String {
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/actions/runs?branch=" + branch.replace("/", "%2F") + "&per_page=1", gh)
        if (c != 200) return "none"
        val r = JSONObject(t).optJSONArray("workflow_runs")?.optJSONObject(0) ?: return "none"
        return if (r.optString("status") != "completed") "running" else r.optString("conclusion", "failure")
    }

    private fun failedSteps(gh: String, branch: String): String {
        val (c, t) = call("GET", "https://api.github.com/repos/$REPO/actions/runs?branch=" + branch.replace("/", "%2F") + "&per_page=1", gh)
        val id = if (c == 200) JSONObject(t).optJSONArray("workflow_runs")?.optJSONObject(0)?.optLong("id") ?: return "" else return ""
        val (c2, t2) = call("GET", "https://api.github.com/repos/$REPO/actions/runs/$id/jobs", gh)
        if (c2 != 200) return ""
        val out = ArrayList<String>()
        val jobs = JSONObject(t2).optJSONArray("jobs") ?: return ""
        for (i in 0 until jobs.length()) {
            val st = jobs.getJSONObject(i).optJSONArray("steps") ?: continue
            for (j in 0 until st.length()) st.getJSONObject(j).takeIf { it.optString("conclusion") == "failure" }?.let { out.add(it.optString("name")) }
        }
        return out.joinToString(", ")
    }

    /** Whole job in one go (blocking, run in a thread): propose -> wait for CI -> merge when green; on red retry up to 3 times with the failure in the prompt. */
    fun auto(gh: String, nv: String, request: String, say: (String) -> Unit) {
        var req = request
        for (attempt in 1..3) {
            val r = propose(gh, nv, req)
            if (!r.startsWith("🛠")) { say(r); return }
            val p = pending ?: return
            say("🛠 कोशिश $attempt: ${p.summary}\nफ़ाइलें: ${p.files.joinToString()}\nCI जाँच रहा है, हरा होते ही ख़ुद लग जाएगा।")
            var state = "running"
            for (i in 1..45) {   // up to ~15 min
                try { Thread.sleep(20000L) } catch (e: Exception) { }
                state = ci(gh, p.branch)
                if (state == "success" || (state != "running" && state != "none")) break
            }
            if (state == "success") { say(apply(gh)); return }
            if (state == "running" || state == "none") { say("⏳ CI बहुत देर लगा रहा है। शाखा ${p.branch} बची है; बाद में 'जाँचो' / 'लगाओ' कहें"); return }
            val steps = failedSteps(gh, p.branch)
            discard(gh)
            if (attempt == 3) { say("❌ 3 कोशिशों में CI हरा नहीं हुआ (फेल: $steps)। main सुरक्षित है, कुछ नहीं बदला। अनुरोध बदलकर या छोटा करके दोबारा कहें"); return }
            say("❌ CI लाल (फेल: $steps)। बदलाव हटाकर दूसरा तरीका आज़मा रहा हूँ…")
            req = request + "\n(पिछली कोशिश CI में फेल हुई, फेल स्टेप: $steps; पिछला बदलाव: ${p.summary}. इस बार कम और सुरक्षित बदलाव करो, कम्पाइल पक्का करो।)"
        }
    }

    fun check(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        return when (ci(gh, p.branch)) {
            "success" -> "✅ CI हरा। 'लगाओ' कहें तो main में जाकर ऐप अपडेट होगा"
            "running", "none" -> "⏳ CI अभी चल रहा है (2-4 मिनट) — फिर 'जाँचो' कहें"
            else -> "❌ CI लाल: बदलाव में गड़बड़ है। 'रद्द' कहें और अनुरोध दोबारा दें (main सुरक्षित)"
        }
    }

    fun apply(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        if (ci(gh, p.branch) != "success") return check(gh) + "\n(CI हरा होने तक नहीं लगाऊँगा)"
        val (c, t) = call("POST", "https://api.github.com/repos/$REPO/merges", gh, JSONObject().put("base", BASE).put("head", p.branch).put("commit_message", "self-edit: " + p.summary.take(80)).toString())
        if (c != 201 && c != 204) return "⚠ main में मिलाना नहीं हुआ (HTTP $c ${t.take(80)}) — शाखा ${p.branch} बची है"
        call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/${p.branch}", gh)
        pending = null
        return "✅ main में गया। CI फिर चलेगा, हरा होने पर ऐप ख़ुद नया हो जाएगा (~5 मिनट बाद ऐप दोबारा खोलें)"
    }

    fun discard(gh: String): String {
        val p = pending ?: return "कोई बदलाव बाक़ी नहीं"
        call("DELETE", "https://api.github.com/repos/$REPO/git/refs/heads/${p.branch}", gh)
        pending = null
        return "🗑 बदलाव हटा दिया, main वैसा ही है"
    }
}
