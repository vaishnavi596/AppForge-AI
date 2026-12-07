package ai.appforge.mobile.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Layer 3 — a free, key-less web look-up (DuckDuckGo instant answers, Wikipedia summary) before any AI is asked.
 * It answers definitions and facts; it does not read news pages (that is what the AI with web search is for).
 */
object WebLookup {
    data class Hit(val text: String, val title: String, val url: String)

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "AppForgeAI/1.3 (personal)")
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    fun lookup(question: String): Hit? {
        val q = URLEncoder.encode(question.trim(), "UTF-8")
        get("https://api.duckduckgo.com/?q=$q&format=json&no_html=1&skip_disambig=1")?.let { raw ->
            try {
                val o = JSONObject(raw)
                val ans = o.optString("Answer")
                if (ans.isNotBlank()) return Hit(ans, "DuckDuckGo", "https://duckduckgo.com/?q=$q")
                val abs = o.optString("AbstractText")
                if (abs.length > 40) return Hit(abs, o.optString("AbstractSource", "Web"), o.optString("AbstractURL"))
            } catch (e: Exception) {
            }
        }
        // Wikipedia (Hindi first, then English) when the question looks like a name / term
        val words = Notebook.words(question)
        if (words.size in 1..4) {
            val title = URLEncoder.encode(question.trim().replace(" ", "_"), "UTF-8")
            for (lang in listOf("hi", "en")) {
                get("https://$lang.wikipedia.org/api/rest_v1/page/summary/$title")?.let { raw ->
                    try {
                        val o = JSONObject(raw)
                        val ex = o.optString("extract")
                        if (ex.length > 40 && o.optString("type") != "disambiguation")
                            return Hit(ex, "Wikipedia ($lang)", o.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "")
                    } catch (e: Exception) {
                    }
                }
            }
        }
        return null
    }
}
