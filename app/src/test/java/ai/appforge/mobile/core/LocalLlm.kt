package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Trial only (branch trial/phone-model): a small model on this machine through llama.cpp's OpenAI-style server. */
object LocalLlm {
    val url: String = System.getenv("LOCAL_LLM_URL").orEmpty().trim()
    val name: String = System.getenv("LOCAL_LLM_NAME").orEmpty().ifBlank { "local" }
    val on get() = url.isNotEmpty()
    val genSpeed = ArrayList<Double>()      // tokens per second, writing
    val readSpeed = ArrayList<Double>()     // tokens per second, reading the question
    val secs = ArrayList<Long>()

    fun chat(msgs: List<ChatTurn>, maxTokens: Int = 700): AiAnswer {
        val t0 = System.nanoTime()
        return try {
            val arr = JSONArray()
            msgs.forEach { arr.put(JSONObject().put("role", if (it.role == "model") "assistant" else it.role).put("content", it.text)) }
            val body = JSONObject().put("messages", arr).put("temperature", 0.3).put("max_tokens", maxTokens)
                .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 900000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val raw = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().readText()
            if (code !in 200..299) return AiAnswer("", emptyList(), "HTTP $code " + raw.take(120))
            val j = JSONObject(raw)
            j.optJSONObject("timings")?.let { tm ->
                synchronized(this) { genSpeed.add(tm.optDouble("predicted_per_second", 0.0)); readSpeed.add(tm.optDouble("prompt_per_second", 0.0)) }
            }
            var text = j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "")
            text = text.replace(Regex("(?s)<think>.*?</think>"), "").trim()
            AiAnswer(text, emptyList())
        } catch (e: Throwable) {
            AiAnswer("", emptyList(), e.javaClass.simpleName + " " + (e.message ?: "").take(80))
        } finally {
            synchronized(this) { secs.add((System.nanoTime() - t0) / 1_000_000_000) }
        }
    }

    /** Cloud baseline: Gemini, the app's main AI, with the app's own fallback models. */
    val gemOn get() = System.getenv("GEMINI_TRIAL") == "1" && System.getenv("GEMINI_API_KEY").orEmpty().isNotBlank()
    var gemUsed = ""
    fun gem(msgs: List<ChatTurn>): AiAnswer {
        val key = System.getenv("GEMINI_API_KEY").orEmpty().trim()
        var r = AiClient.ask(key, "gemini-3.5-flash", msgs, false); gemUsed = "gemini-3.5-flash"
        if (r.error != null) for (m in AiClient.gemQuotaFallback("gemini-3.5-flash")) { r = AiClient.ask(key, m, msgs, false); gemUsed = m; if (r.error == null) break }
        return r
    }

    fun stats(): String {
        fun avg(l: List<Double>) = if (l.isEmpty()) "?" else String.format("%.1f", l.filter { it > 0 }.average())
        return "लिखने की रफ़्तार " + avg(genSpeed) + " टोकन/सेकंड, सवाल पढ़ने की " + avg(readSpeed) + " टोकन/सेकंड, औसत " +
            (if (secs.isEmpty()) "?" else secs.average().toLong().toString()) + "s प्रति जवाब (GitHub का 4-कोर कंप्यूटर, फ़ोन नहीं)"
    }
}
