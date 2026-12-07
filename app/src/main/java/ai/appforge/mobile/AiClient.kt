package ai.appforge.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One chat turn. role = "user" or "model". */
data class ChatTurn(val role: String, val text: String)

/** The answer: text + web sources (title, url) when a web search was used. */
data class AiAnswer(val text: String, val sources: List<Pair<String, String>>, val error: String? = null)

/**
 * Talks to an AI service. Today: Google Gemini (free tier). The provider name is a setting so that
 * Claude can be added later without a new screen.
 */
object AiClient {
    const val DEFAULT_MODEL = "gemini-flash-latest"
    private const val SYSTEM = "आप AppForge AI हैं, मालिक के निजी सहायक। हमेशा सरल हिंदी में, छोटा और साफ़ जवाब दें। " +
        "जहाँ ताज़ा जानकारी चाहिए वहाँ वेब-सर्च का इस्तेमाल करें और अंदाज़े को तथ्य की तरह न लिखें। " +
        "कोई कमांड या कोड सुझाएँ तो बताएँ कि वह क्या करेगा; ख़तरनाक काम (मिटाना, बंद करना) पर साफ़ चेतावनी दें।"

    fun ask(apiKey: String, model: String, history: List<ChatTurn>, webSearch: Boolean): AiAnswer {
        val first = gemini(apiKey, model, history, webSearch)
        // Some models/keys refuse the search tool: try once more without it rather than failing.
        if (first.error != null && webSearch && first.error.contains("tool", ignoreCase = true)) {
            return gemini(apiKey, model, history, false)
        }
        return first
    }

    private fun gemini(apiKey: String, model: String, history: List<ChatTurn>, webSearch: Boolean): AiAnswer {
        val body = JSONObject()
        val contents = JSONArray()
        history.takeLast(20).forEach { t ->
            contents.put(JSONObject().put("role", t.role).put("parts", JSONArray().put(JSONObject().put("text", t.text))))
        }
        body.put("contents", contents)
        body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
        if (webSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        val m = model.trim().ifEmpty { DEFAULT_MODEL }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent")
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 90000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", apiKey.trim())
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }
                return AiAnswer("", emptyList(), explain(code, msg))
            }
            parse(raw)
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName} (इंटरनेट देखें)")
        } finally {
            conn.disconnect()
        }
    }

    private fun explain(code: Int, msg: String): String = when (code) {
        400 -> "अनुरोध ग़लत ($msg)"
        401, 403 -> "चाबी नहीं चली: सेटिंग में चाबी जाँचें ($msg)"
        404 -> "मॉडल नहीं मिला: सेटिंग में मॉडल का नाम $DEFAULT_MODEL रखें ($msg)"
        429 -> "मुफ़्त सीमा पूरी: कुछ मिनट बाद फिर पूछें ($msg)"
        else -> "AI सेवा की गड़बड़ी $code ($msg)"
    }.take(300)

    fun parse(raw: String): AiAnswer {
        val root = JSONObject(raw)
        val cands = root.optJSONArray("candidates") ?: return AiAnswer("", emptyList(), "AI से जवाब नहीं आया")
        if (cands.length() == 0) return AiAnswer("", emptyList(), "AI से जवाब नहीं आया")
        val cand = cands.getJSONObject(0)
        val parts = cand.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        val sources = mutableListOf<Pair<String, String>>()
        val chunks = cand.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
        if (chunks != null) for (i in 0 until chunks.length()) {
            val web = chunks.getJSONObject(i).optJSONObject("web") ?: continue
            val u = web.optString("uri")
            if (u.isNotEmpty()) sources.add(web.optString("title", u) to u)
        }
        val text = sb.toString().trim()
        if (text.isEmpty()) return AiAnswer("", sources, "AI ने ख़ाली जवाब दिया (${cand.optString("finishReason")})")
        return AiAnswer(text, sources.distinctBy { it.second }.take(5))
    }
}
