package ai.appforge.mobile.core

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
    /** 2.9.2: the model must know what the APP can do for it (it kept answering "I have no GitHub / memory access, paste it here"). */
    const val ABILITIES = " आप एक ऐप (4G AI) के अंदर चल रहे हैं। ऐप के असली औज़ार: (1) GitHub से CI की असली स्थिति, रेपो की फ़ाइलें और कोड पढ़ना (4G AI, BOT KING, TV), " +
        "(2) मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia) और Gemini की Google-खोज, जिसका नतीजा सबूत में आता है, (3) याद: पहले के सवाल-जवाब और दी गई सूचियाँ ('5 नंबर' जैसी), बैकअप निजी रेपो 4g-ai-memory में, " +
        "(4) फ़ोन की घड़ी, तारीख़ और फ़ोन का हाल (बैटरी, नेट, ख़ाली जगह), (5) तस्वीर, कैमरा की फ़ोटो-वीडियो, PDF और लंबी फ़ाइलें टुकड़ों में पढ़ना, उनकी जानकारी (नाम, साइज़, तारीख़, फ़ोटो कब-कहाँ ली) के साथ, " +
        "(6) फ़ोन का अपना छोटा AI (सिर्फ़ तब, जब नीचे 'अभी का हाल' में चालू लिखा हो): सवाल समझकर सही औज़ार चुनना, नेट न हो तो छोटा जवाब, (7) BOT KING की निगरानी, (8) सादी बात से ऐप/बॉट/TV कोड बदलवाना और GitHub वर्कफ़्लो चलाना, दोनों 'हाँ' मिलने पर ही, (9) 'चारों से' कई AI से एक साथ पूछना। " +
        "कभी यह न कहें कि 'मेरे पास GitHub, नेट या याद का एक्सेस नहीं है' या 'फ़ाइल पेस्ट करो'। जो जानकारी इस संदेश में नहीं आई, उसके लिए कहें 'ऐप ने यह अभी नहीं पढ़ा' और बताएँ कि कौन-सा सवाल या आदेश दें (जैसे 'CI देखो')। " +
        "बात करने वाले को 'आप' कहें, 'मालिक' शब्द न लिखें। जवाब सीधे काम की बात से शुरू करें; 'मैंने समझा', 'आप जानना चाहते हैं' जैसी भूमिका न लिखें।"

    /** 2.46.2: the phone AI's real state right now, set by the chat before each question (so the list never calls it ready when no model is there). */
    @Volatile var phoneNow = " अभी का हाल: फ़ोन का AI — मॉडल अभी नहीं जुड़ा। इसे तैयार न बताएँ।"
    private val SYSTEM: String get() = SYSTEM_BASE + phoneNow
    private const val SYSTEM_BASE = "आप AppForge AI हैं, मालिक के निजी सहायक। हमेशा सरल हिंदी में, छोटा और साफ़ जवाब दें। पहली पंक्ति में सिर्फ़ नतीजा (हुआ / नहीं हुआ / क्या मिला), कुल 3-4 पंक्ति से ज़्यादा नहीं; क्या-क्या पढ़ा, कौन-से चरण चले, कितनी रिपोर्ट देखीं — यह तभी बताएँ जब मालिक पूछे। " +
        "जहाँ ताज़ा जानकारी चाहिए वहाँ वेब-सर्च का इस्तेमाल करें और अंदाज़े को तथ्य की तरह न लिखें। " +
        "कोई कमांड या कोड सुझाएँ तो बताएँ कि वह क्या करेगा; ख़तरनाक काम (मिटाना, बंद करना) पर साफ़ चेतावनी दें। " +
        "अपने शब्दों में सोचकर जवाब दें: रटी लाइनें ('हाँ, लागू करें' जैसी) न लिखें; जहाँ काम का हो, अपनी राय एक लाइन में दें और ग़लत बात हो तो साफ़ बताएँ; बात अधूरी या दो मतलब वाली हो तो अंदाज़ा न लगाएँ, आख़िर में एक छोटा सवाल पूछें।" + ABILITIES

    /** Gemini says 503 when it is busy for a moment: wait and try again (twice) before giving up. */
    private fun geminiRetry(apiKey: String, model: String, history: List<ChatTurn>, webSearch: Boolean): AiAnswer {
        var a = gemini(apiKey, model, history, webSearch)
        var n = 0
        while (a.error != null && a.error!!.contains("503") && n < 2) {
            try { Thread.sleep(if (n == 0) 2500L else 5000L) } catch (e: Exception) { }
            a = gemini(apiKey, model, history, webSearch)
            n++
        }
        return a
    }

    fun ask(apiKey: String, model: String, history: List<ChatTurn>, webSearch: Boolean): AiAnswer {
        val first = geminiRetry(apiKey, model, history, webSearch)
        // Some models/keys refuse the search tool: try once more without it rather than failing.
        if (first.error != null && webSearch && first.error.contains("tool", ignoreCase = true)) {
            return gemini(apiKey, model, history, false)
        }
        return first
    }

    /** 2.27.0: Gemini looks at a picture (JPEG, base64) and returns what it says / shows. */
    fun geminiVision(apiKey: String, jpegB64: String, prompt: String): AiAnswer {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", jpegB64))))))
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$DEFAULT_MODEL:generateContent").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 120000; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8"); conn.setRequestProperty("x-goog-api-key", cleanKey(apiKey))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) { val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }; return AiAnswer("", emptyList(), explain(code, msg)) }
            parse(raw)
        } catch (e: Exception) { AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName}") } finally { conn.disconnect() }
    }

    /** 2.33.0: turn a spoken Hindi drawing request into a short English image prompt (free drawing services do not understand Hindi). */
    fun imagePromptEnglish(nvKey: String, text: String): String {
        val hindi = Regex("[\\u0900-\\u097F]")
        if (!hindi.containsMatchIn(text)) return text
        val small = nvAllIds.filter { it !in nvGone && (it.contains("8b-instruct") || it.contains("nano") || it.contains("mistral-7b") || it.contains("llama-3.2-3b") || it.contains("phi-3")) }.take(2)
        for (m in (small + listOf("meta/llama-3.3-70b-instruct", NVIDIA_MODEL)).distinct().filter { it !in nvGone }) {   // 2.34.0: llama-3.3-70b / 253b are retired (410) on this key
            try {
                val sys = "Convert the user's request into ONE short English prompt (max 25 words) for an image generator. Describe only the picture asked for. Drop words like 'draw/show/make'. If it asks for a business or visiting card, describe a clean flat graphic design of a business card layout with text areas, no people. Output only the English prompt."
                val r = nvidia(nvKey, listOf(ChatTurn("user", text)), sys, m)
                val t = r.text.trim().trim('"').take(300)
                if (r.error == null && t.length >= 5 && !hindi.containsMatchIn(t)) return t
            } catch (e: Exception) { }
        }
        if (Regex("(कार्ड|card)", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "clean flat vector business card design layout, blue gradient, empty text areas, no people"
        return ""   // could not translate: do not send Hindi to the free service
    }

    /** 2.31.0: keyless free drawing service (Pollinations) as the last fallback. */
    fun freeImage(prompt: String): Pair<ByteArray?, String> {
        return try {
            val u = "https://image.pollinations.ai/prompt/" + java.net.URLEncoder.encode(prompt + ", safe for work", "UTF-8").replace("+", "%20") + "?width=768&height=768&nologo=true&model=flux"
            val conn = URL(u).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000; conn.readTimeout = 120000
            val code = conn.responseCode
            if (code !in 200..299) return Pair(null, "मुफ़्त सेवा: HTTP $code")
            val b = conn.inputStream.use { it.readBytes() }
            if (b.size < 2000) Pair(null, "मुफ़्त सेवा: चित्र ख़ाली") else Pair(b, "jpg")
        } catch (e: Exception) { Pair(null, "मुफ़्त सेवा: " + e.javaClass.simpleName) }
    }

    /** 2.29.0: NVIDIA draws a picture (FLUX / Stable Diffusion hosted endpoints), no daily limit like Gemini's. Returns (bytes, ext) or (null, error). */
    fun nvidiaImage(nvKey: String, prompt: String): Pair<ByteArray?, String> {
        val k = cleanKey(nvKey)
        if (k.length < 20) return Pair(null, "NVIDIA चाबी नहीं")
        var last = ""
        for (m in listOf("black-forest-labs/flux.1-schnell", "black-forest-labs/flux.1-dev", "stabilityai/stable-diffusion-3-medium")) {
            val body = JSONObject().put("prompt", prompt).put("seed", 0)
            if (m.contains("schnell")) body.put("width", 1024).put("height", 1024).put("steps", 4) else if (m.contains("flux")) body.put("width", 1024).put("height", 1024).put("steps", 30).put("cfg_scale", 3.5).put("mode", "base") else body.put("aspect_ratio", "1:1").put("cfg_scale", 5).put("steps", 28)
            val conn = URL("https://ai.api.nvidia.com/v1/genai/$m").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 150000; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json"); conn.setRequestProperty("Accept", "application/json"); conn.setRequestProperty("Authorization", "Bearer $k")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) { last += (if (last.isEmpty()) "" else " | ") + m.substringAfter('/') + ": HTTP $code " + raw.replace("\n"," ").take(90); continue }
                val j = JSONObject(raw)
                val b64 = j.optJSONArray("artifacts")?.optJSONObject(0)?.optString("base64") ?: j.optString("image")
                if (b64.length > 100) return Pair(android.util.Base64.decode(b64, android.util.Base64.DEFAULT), "jpg")
                last += " | " + m.substringAfter('/') + ": चित्र ख़ाली " + raw.take(60)
            } catch (e: Exception) { last += " | " + m.substringAfter('/') + ": " + e.javaClass.simpleName } finally { conn.disconnect() }
        }
        return Pair(null, last)
    }

    /** 2.27.0: Gemini draws a picture. Returns (image bytes, extension) or (null, error text). */
    fun geminiImage(apiKey: String, prompt: String): Pair<ByteArray?, String> {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 180000; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8"); conn.setRequestProperty("x-goog-api-key", cleanKey(apiKey))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) { val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }; return Pair(null, explain(code, msg) + " (चित्र बनाने का मॉडल इस चाबी पर चालू न हो तो ऐसा होता है)") }
            val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                val b = android.util.Base64.decode(d.optString("data"), android.util.Base64.DEFAULT)
                return Pair(b, if (d.optString("mimeType", d.optString("mime_type")).contains("jpeg")) "jpg" else "png")
            }
            Pair(null, "मॉडल ने चित्र नहीं दिया (शायद सवाल रोका गया): " + raw.take(160))
        } catch (e: Exception) { Pair(null, "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName}") } finally { conn.disconnect() }
    }

    /** 2.73.0: one short Gemini call with its own system line (the intent step), 40 s at most. */
    fun geminiSys(apiKey: String, prompt: String, system: String, model: String = DEFAULT_MODEL, think: Int = 512, readMs: Int = 60000): AiAnswer {
        val a = geminiSys0(apiKey, prompt, system, model, think, readMs)
        // 2.73.3: on 29 Dec "gemini-flash-lite-latest" refused the thinking setting ("Request contains an invalid argument"), so the whole
        // understanding step failed whenever NVIDIA was down: the same question goes once more without that setting
        return if (think >= 0 && a.error != null && a.error!!.contains("invalid", true)) geminiSys0(apiKey, prompt, system, model, -1, readMs) else a
    }

    private fun geminiSys0(apiKey: String, prompt: String, system: String, model: String, think: Int, readMs: Int): AiAnswer {
        val gen = JSONObject().put("temperature", 0.2).put("responseMimeType", "application/json")
        if (think >= 0) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", think))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("generationConfig", gen)   // a short answer: little thinking, JSON only
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = readMs; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", cleanKey(apiKey))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }
                return AiAnswer("", emptyList(), if (code == 429) quotaKind(raw) + " ($model)" else explain(code, msg))
            }
            parse(raw)
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName} ($model)")
        } finally { conn.disconnect() }
    }

    /** 2.79.0: one request with a recording (or any inline file) and a text, JSON answer. Used by the new hearing (Sun): Gemini hears the owner's voice itself. */
    /** 2.79.1: models that refused the thinking setting ("invalid argument"); they are asked without it from then on. */
    private val noThink = java.util.Collections.synchronizedSet(HashSet<String>())

    fun geminiMedia(apiKey: String, mime: String, b64: String, prompt: String, system: String, model: String = DEFAULT_MODEL, readMs: Int = 60000): AiAnswer {
        // 2.79.1: on the owner's phone every recording came back empty: like the understanding step on 29 Dec, the model refuses
        // "thinkingBudget 0" with "invalid argument". The same recording goes once more without it, and that model keeps it off.
        if (model !in noThink) {
            val a = geminiMedia0(apiKey, mime, b64, prompt, system, model, readMs, true)
            if (a.error == null || !a.error.contains("invalid", true)) return a
            noThink.add(model)
        }
        return geminiMedia0(apiKey, mime, b64, prompt, system, model, readMs, false)
    }

    private fun geminiMedia0(apiKey: String, mime: String, b64: String, prompt: String, system: String, model: String, readMs: Int, think0: Boolean): AiAnswer {
        val parts = JSONArray().put(JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", b64))).put(JSONObject().put("text", prompt))
        val gen = JSONObject().put("temperature", 0.1).put("responseMimeType", "application/json")
        if (think0) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))).put("generationConfig", gen)
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = readMs; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8"); conn.setRequestProperty("x-goog-api-key", cleanKey(apiKey))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) { val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }; return AiAnswer("", emptyList(), if (code == 429) quotaKind(raw) + " ($model)" else explain(code, msg)) }
            parse(raw)
        } catch (e: Exception) { AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName} ($model)") } finally { conn.disconnect() }
    }

    private fun gemini(apiKey: String, model: String, history: List<ChatTurn>, webSearch: Boolean, system: String = SYSTEM, readMs: Int = 90000): AiAnswer {
        val body = JSONObject()
        val contents = JSONArray()
        history.takeLast(20).forEach { t ->
            contents.put(JSONObject().put("role", t.role).put("parts", JSONArray().put(JSONObject().put("text", t.text))))
        }
        body.put("contents", contents)
        body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        if (webSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        val m = model.trim().ifEmpty { DEFAULT_MODEL }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent")
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = readMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", cleanKey(apiKey))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try { JSONObject(raw).getJSONObject("error").optString("message") } catch (e: Exception) { raw.take(200) }
                if (code == 429) return AiAnswer("", emptyList(), quotaKind(raw) + " ($model)")   // 2.65.0: which limit, and when it opens
                return AiAnswer("", emptyList(), explain(code, msg))
            }
            parse(raw)
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName} (इंटरनेट देखें)")
        } finally {
            conn.disconnect()
        }
    }

    /** 2.61.0: other Gemini models to try when one model's free limit is used up (each has its own limit). */
    fun gemQuotaFallback(used: String): List<String> =
        listOf("gemini-3.5-flash-lite", "gemini-flash-lite-latest", "gemini-3.5-flash", "gemini-flash-latest").filter { it != used }   // 2.62.0: checked on GitHub 21 Dec; the 2.5 models are closed to new users

    /** 2.62.0: a Gemini error worth trying another Gemini model for: free limit used up, model busy (503) or model closed/not found. */
    fun gemTryOther(err: String?): Boolean = err != null && (err.contains("सीमा पूरी") || err.contains("मॉडल नहीं मिला") || err.contains("503") || err.contains("high demand"))

    /** 2.65.0: Google's 429 names the limit (quotaId): per minute or per day, requests or tokens. The words keep "सीमा पूरी" for the fallbacks. */
    fun quotaKind(raw: String): String {
        val ids = Regex("\"quotaId\"\\s*:\\s*\"([^\"]+)\"").findAll(raw).map { it.groupValues[1] }.toList()
        val all = ids.joinToString(" ")
        return when {
            all.contains("PerDay", true) -> "Gemini की दिन की मुफ़्त सीमा पूरी: रोज़ दोपहर लगभग 1:30 बजे (भारत समय) फिर खुलती है"
            all.contains("Token", true) -> "Gemini की मिनट की सीमा पूरी (भेजा पाठ ज़्यादा): 1-2 मिनट रुककर फिर पूछें"
            all.contains("PerMinute", true) -> "Gemini की मिनट की सीमा पूरी (बहुत सवाल एक साथ): 1-2 मिनट रुककर फिर पूछें"
            else -> "Gemini की मुफ़्त सीमा पूरी: कुछ मिनट बाद फिर पूछें"
        }
    }

    private fun explain(code: Int, msg: String): String = when (code) {
        400 -> "अनुरोध ग़लत ($msg)"
        401, 403 -> "चाबी नहीं चली: सेटिंग में चाबी जाँचें ($msg)"
        404 -> "मॉडल नहीं मिला/आपकी चाबी पर चालू नहीं ($msg)"
        410 -> "मॉडल आपकी चाबी पर बंद/हटा है (410)"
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

    // ---------- 1.5: NVIDIA Nemotron (OpenAI-style, free endpoint) + Hindi <-> English route ----------
    const val NVIDIA_URL = "https://integrate.api.nvidia.com/v1/chat/completions"
    /** 2.72.0: checked on GitHub with the owner's key on 24 Dec: ultra-550b now answers 404 "Function not found" for this account;
     *  super-vl-120b (2 s, clean Hindi, tool calls) and nano-omni-30b (2 s) answer. */
    const val NVIDIA_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"
    @Volatile var nvModel: String = NVIDIA_MODEL   // 2.8.0: chosen in AI सेटिंग
    /** 2.62.0: checked on GitHub with the owner's key on 21 Dec: ultra-550b answered every call with 400 "DEGRADED function cannot be invoked" (down on NVIDIA's side); super-vl-120b answers tool calls. */
    const val NV_BACKUP = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
    val NV_CHOICES = listOf(NVIDIA_MODEL, NV_BACKUP)   // 2.36.0: the other three are retired on the owner's key (410/404) - ONE model, no confusion
    private const val SYSTEM_EN = "You are AppForge AI, a private assistant for the owner. Answer briefly and clearly in plain English. " +
        "Do not state guesses as facts. If you suggest a command or code, say what it does and warn clearly about anything destructive."

    /** 2.41.0: set by the chat while a question runs: receives the answer so far (streaming). null = no streaming. */
    @Volatile var nvStream: ((String) -> Unit)? = null

    // ---------- 2.41.0: Claude (Anthropic) - the same packet works; only a key is needed ----------
    const val CLAUDE_URL = "https://api.anthropic.com/v1/messages"
    @Volatile var claudeModelId = ""

    fun claudeHttp(url: String, key: String, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 20000; c.readTimeout = 240000
            c.setRequestProperty("x-api-key", cleanKey(key))
            c.setRequestProperty("anthropic-version", "2023-06-01")
            if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            Pair(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) { Pair(-1, "नेटवर्क: " + e.javaClass.simpleName) } finally { c.disconnect() }
    }

    /** The model is not written into the app: the key's own model list is read and a "sonnet" model is preferred. */
    fun claudeModel(key: String): String {
        if (claudeModelId.isNotBlank()) return claudeModelId
        val (code, raw) = claudeHttp("https://api.anthropic.com/v1/models?limit=50", key, null)
        if (code != 200) return ""
        val a = JSONObject(raw).optJSONArray("data") ?: return ""
        val ids = (0 until a.length()).map { a.getJSONObject(it).optString("id") }.filter { it.isNotBlank() }
        claudeModelId = ids.firstOrNull { it.contains("sonnet") } ?: ids.firstOrNull() ?: ""
        return claudeModelId
    }

    /** Turns -> Anthropic messages: same-role turns are joined, the first is always the user's (pure, tested). */
    fun claudeTurns(history: List<ChatTurn>): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (t in history) {
            val r = if (t.role == "user") "user" else "assistant"
            if (out.isEmpty() && r == "assistant") continue
            if (out.isNotEmpty() && out.last().first == r) out[out.size - 1] = Pair(r, out.last().second + "\n\n" + t.text)
            else out.add(Pair(r, t.text))
        }
        return out.filter { it.second.isNotBlank() }
    }

    fun claudeMessages(history: List<ChatTurn>): JSONArray {
        val out = JSONArray()
        claudeTurns(history).forEach { out.put(JSONObject().put("role", it.first).put("content", it.second)) }
        return out
    }

    fun claude(key: String, history: List<ChatTurn>, system: String = SYSTEM_NV): AiAnswer {
        if (cleanKey(key).length < 20) return AiAnswer("", emptyList(), "Claude चाबी ख़ाली या अधूरी (चाबी)")
        val model = claudeModel(key)
        if (model.isBlank()) return AiAnswer("", emptyList(), "Claude: चाबी से मॉडल-सूची नहीं मिली (चाबी/नेट देखें)")
        val body = JSONObject().put("model", model).put("max_tokens", 4000).put("system", system).put("messages", claudeMessages(history))
        val (code, raw) = claudeHttp(CLAUDE_URL, key, body.toString())
        if (code !in 200..299) return AiAnswer("", emptyList(), "Claude HTTP $code " + raw.take(140))
        val c = JSONObject(raw).optJSONArray("content") ?: return AiAnswer("", emptyList(), "Claude ने ख़ाली जवाब दिया")
        val text = (0 until c.length()).map { c.getJSONObject(it) }.filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }.trim()
        return if (text.isEmpty()) AiAnswer("", emptyList(), "Claude ने ख़ाली जवाब दिया") else AiAnswer(text, emptyList())
    }

    /** A pasted key may carry spaces, new lines or invisible characters: keep only what a key can contain. */
    fun cleanKey(k: String): String = k.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' || it == '.' }

    /** One OpenAI-style chat call (NVIDIA hosted Nemotron). */
    fun nvidia(apiKey: String, history: List<ChatTurn>, system: String, model: String = nvModel, maxTokens: Int = 3500, thinkBudget: Int = 0): AiAnswer {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.takeLast(12).forEach { t ->
            msgs.put(JSONObject().put("role", if (t.role == "user") "user" else "assistant").put("content", t.text))
        }
        val stream = nvStream
        val body = JSONObject().put("model", model.ifBlank { NVIDIA_MODEL }).put("messages", msgs).put("max_tokens", maxTokens).put("temperature", 0.3)
        if (thinkBudget > 0) body.put("chat_template_kwargs", JSONObject().put("enable_thinking", true)).put("reasoning_budget", thinkBudget)   // 2.72.5: its thinking stops here, so the answer has room (NVIDIA honours it; tested 25 Dec)
        if (stream != null) body.put("stream", true)
        val conn = URL(NVIDIA_URL).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = if (maxTokens > 3500) 240000 else 100000   // 2.12.0: was 4 minutes - a hung call now falls back to the other AI sooner; 2.72.5: a long code answer gets 4 minutes
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val k = cleanKey(apiKey)
            if (k.length < 20) return AiAnswer("", emptyList(), "NVIDIA चाबी ख़ाली या अधूरी: AI सेटिंग में पूरी चाबी (nvapi-...) दोबारा चिपकाकर सेव करें")
            conn.setRequestProperty("Authorization", "Bearer " + k)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299 && stream != null) {   // 2.41.0: the answer arrives word by word and is shown live in the status strip
                val sb = StringBuilder()
                var shown = 0L
                conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (l in lines) {
                        if (!l.startsWith("data:")) continue
                        val d = l.substring(5).trim()
                        if (d == "[DONE]") break
                        val piece = try { JSONObject(d).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content", "") ?: "" } catch (e: Exception) { "" }
                        if (piece.isNotEmpty() && piece != "null") sb.append(piece)
                        val now = System.currentTimeMillis()
                        if (now - shown > 350 && sb.isNotEmpty()) { shown = now; try { stream(sb.toString()) } catch (e: Exception) { } }
                    }
                }
                val text = sb.toString().trim()
                return if (text.isEmpty()) AiAnswer("", emptyList(), "Nemotron ने ख़ाली जवाब दिया") else AiAnswer(text, emptyList())
            }
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) return AiAnswer("", emptyList(), explain(code, raw.take(160)))
            val text = (JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim() ?: "").let { if (it == "null") "" else it }   // 2.64.0: a JSON null content is no answer, not the word "null"
            if (text.isEmpty()) AiAnswer("", emptyList(), "Nemotron ने ख़ाली जवाब दिया") else AiAnswer(text, emptyList())
        } catch (e: IllegalArgumentException) {
            AiAnswer("", emptyList(), "NVIDIA चाबी में ग़लत अक्षर: AI सेटिंग में चाबी हटाकर दोबारा चिपकाएँ (" + (e.message ?: "").take(60) + ")")
        } catch (e: Exception) {
            AiAnswer("", emptyList(), "नेटवर्क की गड़बड़ी: ${e.javaClass.simpleName} (इंटरनेट देखें)")
        } finally {
            conn.disconnect()
        }
    }

    /** Hindi -> English or English -> Hindi through Gemini (translation only, no search). */
    fun translate(geminiKey: String, model: String, text: String, toEnglish: Boolean): AiAnswer {
        val sys = if (toEnglish) "Translate the user's text into English. Keep share-market terms, names, numbers and symbols exact. Output only the translation."
        else "इस अंग्रेज़ी पाठ को सरल हिंदी में बदलिए। शेयर-बाज़ार के शब्द, नाम, संख्याएँ और चिह्न जस के तस रखें। सिर्फ़ अनुवाद दें।"
        return gemini(geminiKey, model, listOf(ChatTurn("user", text)), false, sys)
    }

    /** Route B: Hindi question -> English -> Nemotron -> Hindi answer. */
    fun nvidiaViaEnglish(nvKey: String, geminiKey: String, model: String, history: List<ChatTurn>): AiAnswer {
        val q = history.lastOrNull()?.text ?: return AiAnswer("", emptyList(), "सवाल ख़ाली")
        var en = translate(geminiKey, model, q, true)
        if (en.error != null) { try { Thread.sleep(2500L) } catch (e: Exception) { }; en = translate(geminiKey, model, q, true) }
        if (en.error != null) return nvidia(nvKey, history, SYSTEM)   // translator busy: ask Nemotron in Hindi directly
        val ans = nvidia(nvKey, history.dropLast(1) + ChatTurn("user", en.text), SYSTEM_EN)
        if (ans.error != null) return ans
        val hi = translate(geminiKey, model, ans.text, false)
        return if (hi.error != null) AiAnswer(ans.text, emptyList()) else AiAnswer(hi.text, emptyList())
    }

    private val SYSTEM_NV: String get() = SYSTEM_NV_BASE + phoneNow
    /** 2.72.0: the third online AI (Groq), with the same instructions as NVIDIA. */
    fun groq(key: String, history: List<ChatTurn>): AiAnswer = Groq.ask(key, history, SYSTEM_NV)
    fun openRouter(key: String, history: List<ChatTurn>): AiAnswer = OpenRouter.ask(key, history, SYSTEM_NV)
    private const val SYSTEM_NV_BASE = "आप AppForge AI हैं, मालिक के निजी सहायक। हमेशा सरल हिंदी में, छोटा और साफ़ जवाब दें। " +
        "आप ख़ुद वेब नहीं खोलते; ताज़ा भाव या ख़बर तभी बताएँ जब ऐप की नेट-खोज का नतीजा सबूत में हो, नहीं तो साफ़ कहें। अंदाज़े को तथ्य की तरह न लिखें। " +
        "कोई कमांड या कोड सुझाएँ तो बताएँ कि वह क्या करेगा; ख़तरनाक काम (मिटाना, बंद करना) पर साफ़ चेतावनी दें। " +
        "अपने शब्दों में सोचकर जवाब दें: रटी लाइनें ('हाँ, लागू करें' जैसी) न लिखें; जहाँ काम का हो, अपनी राय एक लाइन में दें और ग़लत बात हो तो साफ़ बताएँ; बात अधूरी या दो मतलब वाली हो तो अंदाज़ा न लगाएँ, आख़िर में एक छोटा सवाल पूछें।" + ABILITIES

    /** Route A: Hindi straight to Nemotron. */
    /** 2.13.1: quick everyday questions go to a fast model (about 3-6 s); the big 550B model (20-55 s) is kept for code/CI/BOT KING questions. */
    const val NV_FAST = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"   // 2.72.0: ultra-550b is gone for this key
    // ---------- 2.16.0: model ladder (fast lane / quality lane), cool-down of failed models, speed test, ask-all ----------
    private val nvDown = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile var nvSpeed: Map<String, Double> = emptyMap()      // measured seconds per model (speed test), empty until measured
    @Volatile var nvFallbackOn = true
    @Volatile var nvUsed = ""                                    // the model that really answered last
    @Volatile var nvNote: ((String) -> Unit)? = null             // status-strip reporter (set by the chat while a question runs)
    const val NV_ULTRA253 = "nvidia/llama-3.1-nemotron-ultra-253b-v1"
    const val NV_R1 = "deepseek-ai/deepseek-r1"
    private const val DOWN_MS = 5 * 60 * 1000L
    /** Models NVIDIA answered with 404/410 (removed or not enabled for this key): skipped for the rest of the app session. */
    val nvGone: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** Quality lane (code, CI, hard analysis): the biggest models first; the slow thinking model is left out. */
    fun nvQualityLane(): List<String> = listOf(NVIDIA_MODEL, NV_BACKUP).filter { it !in nvGone }.ifEmpty { listOf(NVIDIA_MODEL, NV_BACKUP) }

    /** Fast lane (everyday questions): ordered by the measured speed when a speed test exists, else the known order. */
    fun nvFastLane(): List<String> {
        val known = listOf(NVIDIA_MODEL, NV_BACKUP)
        val sp = nvSpeed
        val usable = known.filter { it !in nvGone }.ifEmpty { known }
        return if (sp.size >= 2) usable.sortedBy { sp[it] ?: 9999.0 } else usable
    }

    private fun lane(fast: Boolean): List<String> {
        val l = if (fast) nvFastLane() else nvQualityLane()
        return if (nvModel == NVIDIA_MODEL) l else listOf(nvModel) + l.filter { it != nvModel }
    }

    // ---------- 2.48.0: Gemini first when it is the main AI, NVIDIA second - every question, fix check and report read that goes through nvidiaChain ----------
    @Volatile var gemKey: String = ""
    @Volatile var gemModel: String = ""
    @Volatile var geminiFirst: Boolean = false
    @Volatile var gemSkip: Boolean = false   // true while NVIDIA is the fallback after Gemini already failed (do not ask Gemini twice)
    @Volatile var chainSrc: String = ""

    internal fun geminiChainAsk(history: List<ChatTurn>, system: String): AiAnswer {
        var a = gemini(gemKey, gemModel, history, false, system)
        var n = 0
        while (a.error != null && a.error!!.contains("503") && n < 2) {
            try { Thread.sleep(if (n == 0) 2500L else 5000L) } catch (e: Exception) { }
            a = gemini(gemKey, gemModel, history, false, system)
            n++
        }
        return a
    }

    /** One question through the lane: the first model that answers wins; a failed one rests for 5 minutes. */
    fun nvidiaChain(nvKey: String, history: List<ChatTurn>, system: String, fast: Boolean): AiAnswer {
        if (geminiFirst && gemKey.isNotBlank() && !gemSkip) {   // 2.48.0
            nvNote?.invoke("Gemini • " + gemModel.trim().ifEmpty { DEFAULT_MODEL } + " से पूछ रहा (मुख्य)")
            val g = geminiChainAsk(history, system)
            if (g.error == null) { chainSrc = "Gemini " + gemModel.trim().ifEmpty { DEFAULT_MODEL }; return g }
            nvNote?.invoke("Gemini फेल (" + (g.error ?: "").take(40) + ") → NVIDIA")
        }
        chainSrc = "NVIDIA"
        if (!nvFallbackOn) { val r = nvidia(nvKey, history, system, nvModel); if (r.error == null) nvUsed = nvModel; return r }
        var last = AiAnswer("", emptyList(), "कोई NVIDIA मॉडल उपलब्ध नहीं")
        val now = System.currentTimeMillis()
        var order = lane(fast).filter { (nvDown[it] ?: 0L) + DOWN_MS < now && it !in nvGone }
        if (order.isEmpty()) order = lane(fast).filter { it !in nvGone }.ifEmpty { lane(fast) }   // everything is resting: try them anyway rather than give up
        for ((i, m) in order.withIndex()) {
            nvNote?.invoke("NVIDIA • " + m.substringAfter('/') + (if (i > 0) " (अगला मॉडल)" else ""))
            val t0 = System.currentTimeMillis()
            val r = nvidia(nvKey, history, system, m)
            if (r.error == null) { nvUsed = m; nvDown.remove(m); return r }
            last = r
            if (r.error?.contains("चाबी") == true) return r          // key problems are the same for every model
            if (r.error?.contains("(410)") == true || r.error?.contains("(404)") == true || r.error?.contains("नहीं मिला") == true || r.error?.contains("DEGRADED") == true) nvGone.add(m)
            nvDown[m] = System.currentTimeMillis()
            nvNote?.invoke(m.substringAfter('/') + " फेल (" + ((System.currentTimeMillis() - t0) / 1000) + " से) → अगला")
        }
        return last
    }

    fun nvidiaDirect(nvKey: String, history: List<ChatTurn>, fast: Boolean = false): AiAnswer = nvidiaChain(nvKey, history, SYSTEM_NV, fast)

    /** Which of our models does this key really see? (GET /v1/models) - the ones missing are skipped from now on. Silent on any problem. */
    fun nvidiaCheckAvailable(nvKey: String) {
        val k = cleanKey(nvKey)
        if (k.length < 20) return
        val c = URL("https://integrate.api.nvidia.com/v1/models").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Authorization", "Bearer $k")
            if (c.responseCode != 200) return
            val data = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: return
            if (data.length() < 5) return   // a short or odd list proves nothing
            val ids = HashSet<String>()
            for (i in 0 until data.length()) ids.add(data.getJSONObject(i).optString("id"))
            NV_CHOICES.forEach { if (it in ids) nvGone.remove(it) else nvGone.add(it) }
            nvAllIds = ids
        } catch (e: Exception) {
        } finally { c.disconnect() }
    }

    /** 2.28.0: every model id this NVIDIA key can see (filled by nvidiaCheckAvailable) - used to find picture-reading models. */
    @Volatile var nvAllIds: Set<String> = emptySet()

    private val VISION_KNOWN = listOf("meta/llama-3.2-90b-vision-instruct", "nvidia/llama-3.1-nemotron-nano-vl-8b-v1", "nvidia/nemotron-nano-12b-v2-vl",
        "meta/llama-3.2-11b-vision-instruct", "microsoft/phi-3.5-vision-instruct", "meta/llama-4-maverick-17b-128e-instruct", "meta/llama-4-scout-17b-16e-instruct")

    fun nvVisionLane(): List<String> {
        val ids = nvAllIds
        val found = ids.filter { Regex("vision|[-_]vl[-_]|[-_]vl$|vlm|pixtral|llava|neva|paligemma", RegexOption.IGNORE_CASE).containsMatchIn(it) && !it.contains("guard", true) && !Regex("embed|retriever|rerank|parse|ocdr", RegexOption.IGNORE_CASE).containsMatchIn(it) && it !in VISION_KNOWN }   // 2.44.2: search/embedding models cannot answer
        val known = if (ids.isEmpty()) VISION_KNOWN else VISION_KNOWN.filter { it in ids }
        return (known + found).filter { it !in nvGone }.take(5)
    }

    /** 2.28.0: NVIDIA reads a picture (no daily limit like Gemini's). The small JPEG must stay under ~180 KB as text. Returns (text, model) or (null, error). */
    fun nvidiaVision(nvKey: String, smallB64: String, prompt: String): Pair<String?, String> {
        val k = cleanKey(nvKey)
        if (k.length < 20) return Pair(null, "NVIDIA चाबी नहीं")
        val lane = nvVisionLane()
        if (lane.isEmpty()) return Pair(null, "इस चाबी पर तस्वीर पढ़ने वाला कोई NVIDIA मॉडल नहीं मिला")
        var lastErr = ""
        val errs = ArrayList<String>()   // 2.44.1: every model's reason, not only the last one
        for ((i, m) in (lane + lane.take(1)).withIndex()) {   // 2.44.2: a busy (503) first model gets one more try at the end
            if (lastErr.isNotEmpty() && (errs.isEmpty() || errs.last() != lastErr)) errs.add(lastErr)
            if (m in nvGone) continue
            if (i == lane.size) {
                if (errs.none { it == m.substringAfter('/') + ": HTTP 503" }) break
                try { Thread.sleep(4000L) } catch (e: InterruptedException) { }
                lastErr = ""
            }
            val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$smallB64")))
            val body = JSONObject().put("model", m).put("max_tokens", 1500).put("temperature", 0.1).put("stream", false)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            val conn = URL(NVIDIA_URL).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 120000; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8"); conn.setRequestProperty("Authorization", "Bearer $k")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) { lastErr = m.substringAfter('/') + ": HTTP $code"; if (code == 404 || code == 410) nvGone.add(m); continue }
                val txt = JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content", "")?.trim() ?: ""
                if (txt.length > 15) return Pair(txt, m.substringAfter('/'))
                lastErr = m.substringAfter('/') + ": ख़ाली जवाब"
            } catch (e: Exception) { lastErr = m.substringAfter('/') + ": " + e.javaClass.simpleName } finally { conn.disconnect() }
        }
        if (lastErr.isNotEmpty() && (errs.isEmpty() || errs.last() != lastErr)) errs.add(lastErr)
        return Pair(null, errs.joinToString(" • ").ifEmpty { lastErr })
    }

    class NvRun(val model: String, val sec: Double, val answer: AiAnswer)

    /** The same question to several models at once (each on its own thread); whatever is back within the limit is returned. */
    fun nvidiaAll(nvKey: String, history: List<ChatTurn>, system: String, models: List<String> = NV_CHOICES, limitMs: Long = 90000L): List<NvRun> {
        val out = java.util.concurrent.CopyOnWriteArrayList<NvRun>()
        val threads = models.map { m ->
            Thread {
                val t0 = System.currentTimeMillis()
                val r = nvidia(nvKey, history, system, m)
                out.add(NvRun(m, (System.currentTimeMillis() - t0) / 1000.0, r))
            }.also { it.start() }
        }
        val end = System.currentTimeMillis() + limitMs
        for (t in threads) { val left = end - System.currentTimeMillis(); if (left > 0) try { t.join(left) } catch (e: Exception) { } }
        return out.toList().sortedBy { it.sec }
    }

    /** Speed test: the same short question to every model; the measured seconds order the fast lane from now on. */
    fun nvidiaBenchmark(nvKey: String): List<NvRun> {
        val runs = nvidiaAll(nvKey, listOf(ChatTurn("user", "एक छोटे वाक्य में बताइए: शेयर बाज़ार में स्टॉप-लॉस क्या होता है?")), SYSTEM_NV, NV_CHOICES, 70000L)
        nvSpeed = runs.filter { it.answer.error == null }.associate { it.model to it.sec }
        runs.forEach { if (it.answer.error == null) nvGone.remove(it.model) else if (it.answer.error?.contains("410") == true || it.answer.error?.contains("नहीं मिला") == true) nvGone.add(it.model) }
        return runs
    }

    /** The strongest model reads every answer and writes ONE result: what all agree on, what only some say, where they differ. */
    fun nvidiaJudge(nvKey: String, question: String, runs: List<NvRun>): AiAnswer {
        val sb = StringBuilder("मालिक का सवाल:\n").append(question.take(6000)).append("\n\nनीचे अलग-अलग AI के जवाब हैं:\n")
        runs.filter { it.answer.error == null }.forEachIndexed { i, r -> sb.append("\n--- AI ").append(i + 1).append(" (").append(r.model.substringAfter('/')).append(") ---\n").append(r.answer.text.take(4500)).append("\n") }
        sb.append("\nआपका काम: (1) जिन बातों पर सब सहमत हैं वे 'पक्की'; (2) जो सिर्फ़ कुछ ने कहीं वे 'शक वाली'; (3) जहाँ जवाब अलग हैं वहाँ अंतर और कौन सही लगता है, कारण सहित; (4) अंत में सबसे अच्छा एक रास्ता और उसके पहले 2-3 कदम। सरल हिंदी, छोटा। जो पता नहीं उसे अनुमान न बताएँ।")
        return nvidiaChain(nvKey, listOf(ChatTurn("user", sb.toString())), SYSTEM_NV, false)
    }

    /** Learning: up to 2 lasting facts / decisions / preferences from one exchange (empty when there is nothing worth keeping). */
    fun learn(nvKey: String, question: String, answer: String): List<String> {
        val sys = "आप एक याद-सहायक हैं। नीचे मालिक के सवाल और AI के जवाब से सिर्फ़ वे बातें निकालिए जो आगे भी काम आएँगी: मालिक की पसंद, फ़ैसले, प्रोजेक्ट के पक्के तथ्य, सही किया हुआ तरीक़ा। " +
            "हर बात एक छोटी हिंदी पंक्ति में, अधिकतम 2 पंक्तियाँ। चाबी, पासवर्ड, PIN, नंबर, निजी बात बिल्कुल न लिखें। काम की कोई बात न हो तो सिर्फ़ NONE लिखें।"
        val r = nvidia(nvKey, listOf(ChatTurn("user", "सवाल: " + question.take(600) + "\n\nजवाब: " + answer.take(1500))), sys)
        if (r.error != null || r.text.trim().equals("NONE", ignoreCase = true)) return emptyList()
        return r.text.lines().map { it.trim() }.filter { it.length >= 12 && !it.contains("NONE") }.take(2)
    }

    /** 2.48.0: one tap check of the Gemini key: does it work, which models it sees. NOTE: a Google AI Plus subscription is a consumer plan; it does not change an API key's limits. */
    @Volatile var lastBestGemini: String = ""
    fun geminiCheck(apiKey: String): String {
        val k = cleanKey(apiKey)
        if (k.length < 20) return "Gemini चाबी ख़ाली या अधूरी"
        return try {
            val c1 = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100").openConnection() as HttpURLConnection
            c1.connectTimeout = 15000; c1.readTimeout = 20000; c1.setRequestProperty("x-goog-api-key", k)
            val code1 = c1.responseCode
            val raw1 = (if (code1 in 200..299) c1.inputStream else c1.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            c1.disconnect()
            if (code1 !in 200..299) return "Gemini चाबी नहीं चली: HTTP $code1 " + raw1.take(80)
            val arr = JSONObject(raw1).optJSONArray("models")
            val names = ArrayList<String>()
            val gen = ArrayList<String>()   // 2.48.3: models of THIS key that support generateContent
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i); val n = o.optString("name").removePrefix("models/"); names.add(n)
                val ms = o.optJSONArray("supportedGenerationMethods")
                if (ms != null && (0 until ms.length()).any { ms.getString(it) == "generateContent" }) gen.add(n)
            }
            val pro = names.filter { it.contains("pro") && it.startsWith("gemini") }.take(2)
            val bad = listOf("tts", "image", "live", "audio", "native", "robotics", "computer", "embedding", "thinking-exp", "vision")
            val flash = gen.filter { it.startsWith("gemini") && (it.contains("flash") || it.startsWith("gemini-4")) && bad.none { b -> it.contains(b) } }   // 2.49.1: the new Gemini 4 family (e.g. gemini-4-hydrogen) is tried too
            val g4 = flash.filter { it.startsWith("gemini-4") }
            val cands = (g4.take(2) + listOf(DEFAULT_MODEL) + flash.filter { !it.startsWith("gemini-4") }.sortedBy { if (it.contains("lite")) 0 else 1 }).distinct().take(6)
            val tests = ArrayList<String>()
            lastBestGemini = ""
            var bestMs = Long.MAX_VALUE
            for (m in cands) {   // 2.48.3: only models this key really has; 20 s each; the fastest working one becomes the app's Gemini model
                val t0 = System.currentTimeMillis()
                val test = gemini(k, m, listOf(ChatTurn("user", "एक शब्द में उत्तर दो: ठीक?")), false, SYSTEM, 20000)
                val ms = System.currentTimeMillis() - t0
                if (test.error == null && ms < bestMs) { bestMs = ms; lastBestGemini = m }
                tests.add(m + ": " + (if (test.error == null) "ठीक " + ms + " ms" else "फेल " + (test.error ?: "").take(50) + " (" + ms + " ms)"))
            }
            if (lastBestGemini.isNotEmpty()) tests.add("→ सबसे तेज़: " + lastBestGemini)
            "✔ चाबी चलती है • " + names.size + " मॉडल दिखे • Pro: " + (if (pro.isEmpty()) "नहीं दिखा" else pro.joinToString(", ")) + "\n\nपरीक्षण-सवाल:\n" + tests.joinToString("\n") +
                "\n\nध्यान: Google AI Plus ऑफ़र खाते का है; API चाबी की सीमा (प्रति मिनट/दिन) उससे नहीं बदलती — वह Google AI Studio में चाबी के प्रोजेक्ट से तय होती है।"
        } catch (e: Exception) {
            "Gemini जाँच नहीं हो पाई: " + e.javaClass.simpleName
        }
    }
}
