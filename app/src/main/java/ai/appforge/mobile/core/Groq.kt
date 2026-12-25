package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.72.0: Groq as the third online AI, after Gemini and NVIDIA. The owner makes the key on Groq's own site and types it
 * in Settings → चाबियाँ; it stays in the phone's Keystore. Free plan (Groq's own page, Dec 2026): about 100 questions a day
 * and 8,000 tokens a minute per model, so the question is kept short and each model is tried in turn.
 */
object Groq {
    const val URL_CHAT = "https://api.groq.com/openai/v1/chat/completions"
    val MODELS = listOf("openai/gpt-oss-120b", "qwen/qwen3.8-27b", "openai/gpt-oss-20b")
    const val MAX_CHARS = 9000   // about 6,000 tokens with Hindi, under the 8,000 a minute limit
    @Volatile var used = ""

    /** The newest turns that fit, the last (the question) always kept. */
    fun fit(history: List<ChatTurn>, max: Int = MAX_CHARS): List<ChatTurn> {
        if (history.isEmpty()) return history
        val last = history.last().let { if (it.text.length > max) ChatTurn(it.role, it.text.take(max / 2) + "\n…\n" + it.text.takeLast(max / 2 - 10)) else it }
        val out = ArrayList<ChatTurn>(); var size = last.text.length
        for (t in history.dropLast(1).asReversed()) { if (size + t.text.length > max) break; out.add(0, t); size += t.text.length }
        out.add(last)
        return out
    }

    fun ask(key: String, history: List<ChatTurn>, system: String): AiAnswer {
        val k = AiClient.cleanKey(key)
        if (k.length < 20) return AiAnswer("", emptyList(), "Groq चाबी नहीं")
        var last = AiAnswer("", emptyList(), "Groq नहीं चला")
        for (m in MODELS) {
            val r = one(k, m, fit(history), system)
            if (r.error == null) { used = m; return r }
            last = r
            if (r.error.contains("चाबी")) break
        }
        return last
    }

    private fun one(k: String, model: String, history: List<ChatTurn>, system: String): AiAnswer {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach { t -> msgs.put(JSONObject().put("role", if (t.role == "user") "user" else "assistant").put("content", t.text)) }
        val body = JSONObject().put("model", model).put("messages", msgs).put("max_tokens", 1500).put("temperature", 0.3)
        val c = URL(URL_CHAT).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 60000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Authorization", "Bearer $k")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val raw = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            when {
                code == 401 || code == 403 -> AiAnswer("", emptyList(), "Groq चाबी नहीं चली ($code): सेटिंग में चाबी दोबारा डालें")
                code == 429 -> AiAnswer("", emptyList(), "Groq $model की मुफ़्त सीमा पूरी (429)")
                code !in 200..299 -> AiAnswer("", emptyList(), "Groq $model: HTTP $code " + raw.take(100))
                else -> {
                    val t = (JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "").trim()
                        .replace(Regex("(?s)<think>.*?</think>"), "").trim()
                    if (t.isEmpty() || t == "null") AiAnswer("", emptyList(), "Groq ने ख़ाली जवाब दिया") else AiAnswer(t, emptyList())
                }
            }
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "Groq नेटवर्क गड़बड़ी: " + e.javaClass.simpleName)
        } finally { c.disconnect() }
    }
}
