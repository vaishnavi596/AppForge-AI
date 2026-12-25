package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.72.4: OpenRouter, a spare AI. The owner makes the key on openrouter.ai and types it in Settings → चाबियाँ.
 * Only free models are ever used: the list is read at run time and a model counts only when its prompt AND completion
 * price are 0, so nothing is charged. Without credits OpenRouter allows about 50 free requests a day; 10 of them are
 * kept for code fixes (chat stops at 40). Every message is scrubbed of key-like text before it leaves; no photos.
 */
object OpenRouter {
    const val URL_CHAT = "https://openrouter.ai/api/v1/chat/completions"
    const val URL_MODELS = "https://openrouter.ai/api/v1/models"
    const val DAY_LIMIT = 50
    const val CHAT_LIMIT = 40
    const val MAX_CHARS = 24000
    @Volatile var used = ""
    @Volatile private var free: List<String> = emptyList()
    @Volatile private var freeAt = 0L
    @Volatile private var day = ""
    @Volatile var count = 0
    @Volatile var dayDone = false
    /** Coding first when the free list has them (the owner's 24 Dec list), then the rest. */
    private val PREFER = listOf("glm", "particle", "flint", "nemotron", "qwen", "deepseek", "coder", "gpt-oss")

    private val SECRET = Regex("nvapi-\\S+|AIza\\S+|github_pat_\\S+|ghp_\\S+|gsk_\\S+|sk-ant-\\S+|sk-or-\\S+|[A-Za-z0-9_\\-]{32,}")
    fun scrub(s: String): String = s.replace(SECRET, "[छिपा]")

    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
    private fun roll() { val t = today(); if (t != day) { day = t; count = 0; dayDone = false } }

    /** Free models only: pricing.prompt and pricing.completion both exactly 0. */
    fun pickFree(modelsJson: String): List<String> {
        val arr = JSONObject(modelsJson).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val p = m.optJSONObject("pricing") ?: continue
            val zero = listOf("prompt", "completion").all { k -> p.optString(k, "x").toDoubleOrNull() == 0.0 } &&
                listOf("request", "image").all { k -> (p.optString(k, "0").toDoubleOrNull() ?: 1.0) == 0.0 }
            val text = m.optJSONObject("architecture")?.optJSONArray("output_modalities")?.let { a -> (0 until a.length()).any { a.optString(it) == "text" } } ?: true
            if (zero && text && m.optString("id").isNotBlank()) out.add(m.optString("id"))
        }
        return out.sortedBy { id -> PREFER.indexOfFirst { id.lowercase().contains(it) }.let { if (it < 0) 99 else it } }
    }

    private fun models(k: String): List<String> {
        if (free.isNotEmpty() && System.currentTimeMillis() - freeAt < 6 * 3600_000L) return free
        val c = URL(URL_MODELS).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Authorization", "Bearer $k")
            if (c.responseCode != 200) emptyList() else pickFree(c.inputStream.bufferedReader().use { it.readText() }).also { free = it; freeAt = System.currentTimeMillis() }
        } catch (e: Exception) { emptyList() } finally { c.disconnect() }
    }

    /** forCode = a code fix (may use all 50); chat stops at 40 so code fixes keep 10. */
    fun ask(key: String, history: List<ChatTurn>, system: String, forCode: Boolean = false): AiAnswer {
        val k = AiClient.cleanKey(key)
        if (k.length < 20) return AiAnswer("", emptyList(), "OpenRouter चाबी नहीं")
        roll()
        if (dayDone || count >= DAY_LIMIT) return AiAnswer("", emptyList(), "OpenRouter के आज के 50 मुफ़्त सवाल पूरे हो गए; कल फिर चलेगा")
        if (!forCode && count >= CHAT_LIMIT) return AiAnswer("", emptyList(), "OpenRouter के आज के बाक़ी मुफ़्त सवाल सुधार-कोड के लिए रखे हैं")
        val list = models(k)
        if (list.isEmpty()) return AiAnswer("", emptyList(), "OpenRouter पर अभी कोई मुफ़्त मॉडल नहीं मिला (या सूची नहीं खुली); पैसे वाला मॉडल कभी नहीं लगाते")
        var last = AiAnswer("", emptyList(), "OpenRouter नहीं चला")
        for (m in list.take(3)) {
            if (count >= DAY_LIMIT) break
            val r = one(k, m, Groq.fit(history, MAX_CHARS), system)
            if (r.error == null) { used = m; return r }
            last = r
            if (r.error.contains("चाबी") || dayDone) break
        }
        return last
    }

    private fun one(k: String, model: String, history: List<ChatTurn>, system: String): AiAnswer {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", scrub(system)))
        history.forEach { t -> msgs.put(JSONObject().put("role", if (t.role == "user") "user" else "assistant").put("content", scrub(t.text))) }
        val body = JSONObject().put("model", model).put("messages", msgs).put("max_tokens", 2000).put("temperature", 0.2)
        val c = URL(URL_CHAT).openConnection() as HttpURLConnection
        count++
        return try {
            c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 90000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Authorization", "Bearer $k")
            c.setRequestProperty("X-Title", "4G AI")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val raw = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            when {
                code == 401 || code == 403 -> AiAnswer("", emptyList(), "OpenRouter चाबी नहीं चली ($code): सेटिंग में चाबी दोबारा डालें")
                code == 402 -> AiAnswer("", emptyList(), "OpenRouter: यह मॉडल मुफ़्त नहीं निकला (402), छोड़ दिया")
                code == 429 && raw.contains("per-day", true) -> { dayDone = true; AiAnswer("", emptyList(), "OpenRouter के आज के 50 मुफ़्त सवाल पूरे हो गए; कल फिर चलेगा") }
                code == 429 -> AiAnswer("", emptyList(), "OpenRouter $model अभी व्यस्त (429)")
                code !in 200..299 -> AiAnswer("", emptyList(), "OpenRouter $model: HTTP $code " + raw.take(100))
                else -> {
                    val t = (JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "").trim()
                        .replace(Regex("(?s)<think>.*?</think>"), "").trim()
                    if (t.isEmpty() || t == "null") AiAnswer("", emptyList(), "OpenRouter ने ख़ाली जवाब दिया") else AiAnswer(t, emptyList())
                }
            }
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "OpenRouter नेटवर्क गड़बड़ी: " + e.javaClass.simpleName)
        } finally { c.disconnect() }
    }
}
