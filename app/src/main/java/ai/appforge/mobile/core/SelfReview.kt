package ai.appforge.mobile.core

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.9.0: the app's own quality loop. Every serious answer is logged with its confidence; once a day the app reviews the weak ones
 * (low confidence or marked wrong by the owner) with NVIDIA and writes a short "सुधार सूची". Memory fixes are applied by the app itself;
 * code changes are only ever proposed (the owner says "ऐप बदलो: …" / "लगाओ", and CI must be green).
 */
class SelfReview(private val prefs: SharedPreferences) {
    data class Item(val q: String, val a: String, val conf: String, val t: Long)

    fun log(q: String, a: String, conf: String) {
        try {
            val arr = JSONArray(prefs.getString("review_log", "[]"))
            arr.put(JSONObject().put("q", q.take(200)).put("a", a.take(500)).put("c", conf).put("t", System.currentTimeMillis()))
            val keep = JSONArray()
            for (i in maxOf(0, arr.length() - 60) until arr.length()) keep.put(arr.get(i))
            prefs.edit().putString("review_log", keep.toString()).apply()
        } catch (e: Exception) {
        }
    }

    private fun items(): List<Item> = try {
        val arr = JSONArray(prefs.getString("review_log", "[]"))
        (0 until arr.length()).map { val o = arr.getJSONObject(it); Item(o.optString("q"), o.optString("a"), o.optString("c"), o.optLong("t")) }
    } catch (e: Exception) { emptyList() }

    fun lastList(): String = prefs.getString("improve_list", "") ?: ""
    fun lastAt(): Long = prefs.getLong("improve_at", 0L)

    /** Runs at most once a day. Returns the new list text, or "" when nothing was due / nothing weak. Blocking. */
    fun daily(nvKey: String, notebook: Notebook, now: Long = System.currentTimeMillis()): String {
        if (nvKey.isBlank() || now - lastAt() < 20L * 3600000) return ""
        val weak = items().filter { it.conf.contains("कम") || it.conf.contains("मध्यम") }.takeLast(8)
        val wrong = notebook.all().filter { it.s < 0 }.takeLast(5)
        prefs.edit().putLong("improve_at", now).apply()
        if (weak.isEmpty() && wrong.isEmpty()) return ""
        val sb = StringBuilder("नीचे ऐप के कमज़ोर जवाब (कम भरोसा) और मालिक के 'गलत' चिह्न वाली बातें हैं।\n")
        weak.forEach { sb.append("सवाल: ${it.q}\nजवाब: ${it.a.take(260)}\nभरोसा: ${it.conf}\n\n") }
        wrong.forEach { sb.append("गलत चिह्नित याद: ${it.q} → ${it.a.take(200)}\n") }
        sb.append("\nसरल हिंदी में सिर्फ़ 3 से 5 पंक्तियाँ लिखो, हर पंक्ति 'याद:' या 'कोड:' से शुरू हो। 'याद:' = एक छोटा सही तथ्य जो ऐप को याद रखना चाहिए (सिर्फ़ तभी जब ऊपर की बातों से पक्का हो)। 'कोड:' = ऐप के कोड में क्या सुधार होना चाहिए। अंदाज़े से तथ्य मत गढ़ो।")
        val r = AiClient.nvidiaDirect(nvKey, listOf(ChatTurn("user", sb.toString())))
        if (r.error != null || r.text.length < 20) return ""
        val lines = r.text.lines().map { it.trim().trimStart('-', '•', '*', ' ') }.filter { it.startsWith("याद:") || it.startsWith("कोड:") }.take(5)
        if (lines.isEmpty()) return ""
        lines.filter { it.startsWith("याद:") }.forEach { notebook.addLearned(it.removePrefix("याद:").trim(), "सुधार") }
        val text = lines.joinToString("\n") { "• " + it }
        prefs.edit().putString("improve_list", text).apply()
        return text
    }
}
