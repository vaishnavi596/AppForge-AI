package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.79.0: hearing. Until 2.78 the phone's own speech service heard the owner and 4G AI only got its written guess, so a name it
 * did not know ("BOT KING", said quickly) came out as something else and the AI never heard the real voice. Now 4G AI records
 * the voice itself (only while the 🎤 window is open) and Gemini hears the sound, together with the owner's names, the words the
 * owner taught and the last lines of the chat, so a word is understood from the talk. A word Gemini is not sure of comes back as
 * "unsure": the understanding step asks once what it means and keeps the answer. The old way (the phone's service) stays as the
 * spare: no Gemini key, no net, an older APK without the microphone permission, or a long press on 🎤.
 */
object Sun {
    data class Heard(val text: String, val unsure: List<String>)

    const val SYS = "तुम एक सुनने वाले हो। रिकॉर्डिंग में मालिक हिंदी (कभी-कभी अंग्रेज़ी शब्द मिलाकर) बोल रहे हैं। जो बोला, वही लिखो: न जोड़ो, न छोटा करो, न जवाब दो। " +
        "हिंदी देवनागरी में; नाम और अंग्रेज़ी शब्द जैसे बोले गए वैसे रोमन में (BOT KING, NIFTY, VIX, GitHub)। नीचे दिए नाम और सिखाए शब्द ज़रूर पहचानो। " +
        "जो शब्द पक्का न सुना हो, उसे अपने सबसे अच्छे अंदाज़े से लिखो और unsure में भी डालो। सिर्फ़ JSON: {\"text\":\"…\",\"unsure\":[\"…\"]}"

    /** the names, the owner's taught words and the last chat lines go with the sound (kept short: a few hundred words). */
    fun prompt(names: List<String>, learned: List<Samjho.Learned>, recent: List<String>, expect: String = ""): String {
        val sb = StringBuilder("नाम: ").append(names.joinToString(", "))
        val taught = learned.takeLast(40).filter { it.meant.length <= 60 }.map { "'" + it.said.take(40) + "' = '" + it.meant.take(60) + "'" }
        if (taught.isNotEmpty()) sb.append("\nमालिक के सिखाए शब्द: ").append(taught.joinToString("; "))
        if (recent.isNotEmpty()) sb.append("\nअभी की बातचीत (सिर्फ़ समझने के लिए, इसे मत लिखो):\n").append(recent.takeLast(4).joinToString("\n") { "- " + it.replace("\n", " ").take(160) })
        if (expect.isNotBlank()) sb.append("\n(परख: मालिक यह वाक्य पढ़ेंगे, पर जो सच में सुनो वही लिखो)")
        return sb.append("\nअब रिकॉर्डिंग सुनकर JSON दो।").toString()
    }

    fun parse(raw: String): Heard? = try {
        val t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val o = JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1))
        val text = o.optString("text").trim()
        val u = o.optJSONArray("unsure") ?: JSONArray()
        if (text.isEmpty()) null else Heard(text.take(3000), (0 until u.length()).map { u.optString(it).trim() }.filter { it.isNotEmpty() && text.contains(it) }.take(5))
    } catch (e: Exception) { null }

    /** 10 short sentences for the side-by-side test (the owner's own kind of talk, the names that went wrong before). */
    val TEST10 = listOf(
        "BOT KING की पूरी रिपोर्ट भेजो",
        "आज NIFTY में कितने सौदे हुए",
        "India VIX कितना है अभी",
        "4G AI की याद 2000 कर दो",
        "BANKNIFTY का CALL वाला घाटा बताओ",
        "GitHub पर CI हरी है या नहीं",
        "क्रिप्टो पेज पर SOL का हेज देखो",
        "Dhan का टोकन कब ख़त्म होगा",
        "होम पेज पर खुला सौदा सबसे ऊपर रखो",
        "सिलीगुड़ी वाले होमस्टे का नक्शा दिखाओ",
    )

    /** 2.79.1: the same word in either script counts the same (Dhan = धन, CALL = कॉल …), else the score is unfairly low for both ways. */
    private val SAME = listOf(
        "बैंक निफ्टी" to "banknifty", "बैंकनिफ्टी" to "banknifty", "बोट किंग" to "bot king", "बॉट किंग" to "bot king", "गिट हब" to "github",
        "निफ्टी" to "nifty", "निफटी" to "nifty", "कॉल" to "call", "काल" to "call", "धन" to "dhan", "सोल" to "sol", "इंडिया" to "india",
        "विक्स" to "vix", "गिटहब" to "github", "सीआई" to "ci", "एआई" to "ai", "आई" to "ai", "4जी" to "4g", "टोकन" to "टोकन", "बोट" to "bot", "किंग" to "king",
        "ख़त्म" to "खत्म", "सौदे" to "सौदे")
    private fun norm(s: String): List<String> {
        var t = " " + s.lowercase().replace("़", "").replace("ँ", "ं") + " "
        for ((a, b) in SAME) t = t.replace(Regex("(?<![\\p{L}\\p{M}])" + Regex.escape(a.replace("़", "")) + "(?![\\p{L}\\p{M}])"), b)
        return t.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }
    }

    /** share of the sentence's words heard right, 0..100 (order kept: a word counts once). */
    fun score(expected: String, got: String): Int {
        val e = norm(expected); val g = norm(got).toMutableList()
        if (e.isEmpty()) return 0
        var ok = 0
        for (w in e) { val i = g.indexOf(w); if (i >= 0) { ok++; g.removeAt(i) } }
        return ok * 100 / e.size
    }

    /** the result table, one line per sentence and the two averages. */
    fun table(rows: List<Triple<String, String, String>>): String {
        val sb = StringBuilder("🎤 सुनने की परख: नया (Gemini) बनाम पुराना (फ़ोन)\n")
        var a = 0; var b = 0
        rows.forEachIndexed { i, (exp, nw, old) ->
            val sn = score(exp, nw); val so = score(exp, old); a += sn; b += so
            sb.append(i + 1).append(". ").append(exp).append("\n   नया ").append(sn).append("%: ").append(nw.ifBlank { "—" }.take(90))
              .append("\n   पुराना ").append(so).append("%: ").append(old.ifBlank { "—" }.take(90)).append("\n")
        }
        if (rows.isNotEmpty()) sb.append("औसत: नया ").append(a / rows.size).append("% • पुराना ").append(b / rows.size).append("%")
        return sb.toString()
    }
}
