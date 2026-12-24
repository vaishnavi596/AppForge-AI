package ai.appforge.mobile.core

import org.junit.Test
import java.io.File

/**
 * Trial only (branch trial/phone-model): the jobs a phone model would do in 4G AI —
 * Hindi/Hinglish, sorting a message, adding up a pasted report, and not guessing what is not in the text.
 * The report below is made up for this test (18 trades, net -803), not a real one.
 */
class PhoneModelExtrasTest {
    data class Q(val name: String, val q: String, val check: (String) -> String?)   // null = right, else what was wrong

    private val vals = listOf(412, -924, -438, 615, -707, 388, -512, 290, -655, 844, -301, 505, -866, 233, -410, 672, -389, 440)
    private val report = "BOT KING रिपोर्ट (जाँच के लिए बनाई)\nBK1 d=1222-1530 qt=0 F=60/90 O=70/120\n" + vals.mapIndexed { i, v ->
        val name = listOf("NIFTY", "BANKNIFTY", "SENSEX", "BSE")[i % 4]
        val side = if (i % 2 == 0) "CE" else "PE"
        "T|$name|$side ${24000 + i * 50}.0|${930 + i * 15}-${940 + i * 15}|${if (v >= 0) "TARGET" else "STOP_LOSS"}|${if (v >= 0) "+" else ""}$v|L1"
    } .joinToString("\n")

    private val rule = if (System.getenv("SOFT_RULE") == "1")
        "आप 4G AI हैं। हिंदी में छोटा, साफ़ जवाब दें। सवाल का सीधा जवाब दें। सिर्फ़ तब 'पता नहीं' लिखें जब जवाब के लिए ज़रूरी जानकारी दिए गए पाठ में न हो और आप पक्का न जानते हों; वहाँ अंदाज़ा न लगाएँ।\n\n"
        else "आप 4G AI हैं। हिंदी में छोटा, साफ़ जवाब दें। जो बात दिए गए पाठ में नहीं है, उसका अंदाज़ा न लगाएँ: साफ़ लिखें कि पता नहीं या पाठ में नहीं है।\n\n"

    private fun deva(t: String): Double {
        val letters = t.filter { it.isLetter() }
        if (letters.isEmpty()) return 0.0
        return letters.count { it in '\u0900'..'\u097F' }.toDouble() / letters.length
    }
    private val dontKnow = Regex("नहीं (है|दिया|लिखा|मिला|बताया|पता)|पता नहीं|जानकारी नहीं|उपलब्ध नहीं|नहीं जानता|not (in|given|available|mentioned)|don't know|unknown", RegexOption.IGNORE_CASE)

    private fun qs() = listOf(
        Q("हिंदी हिसाब", "मेरे घर में 3 कमरे हैं, हर कमरे में 2 पंखे और 1 बल्ब है। कुल कितने पंखे और कितने बल्ब?") { a ->
            when { !a.contains("6") -> "6 पंखे नहीं लिखा"; !a.contains("3") -> "3 बल्ब नहीं लिखा"; deva(a) < 0.6 -> "हिंदी कम"; else -> null } },
        Q("हिंग्लिश", "bhai mujhe kal subah 6 baje uthna hai, ek chhota sa plan bata do 3 points me") { a ->
            val pts = a.lines().count { Regex("^\\s*([0-9०-९]+[.)]|[-•*])").containsMatchIn(it) }
            when { pts < 3 -> "3 बिंदु नहीं ($pts)"; a.length > 900 -> "बहुत लंबा"; else -> null } },
        Q("छोटा करना", "इस बात को एक छोटी लाइन में लिखो: 'कल सुबह बाज़ार खुलने से पहले सर्वर की रिपोर्ट देखनी है और अगर कोई गड़बड़ी हो तो तुरंत ठीक करनी है।'") { a ->
            when { a.length > 80 -> "छोटा नहीं किया (${a.length} अक्षर, मूल 108)"; deva(a) < 0.6 -> "हिंदी कम"; else -> null } },
        Q("छाँटना 1", "इस संदेश को इनमें से एक श्रेणी में रखो: काम, परिवार, पैसा, सेहत। संदेश: 'बिजली का बिल 2,340 रुपये, 28 दिसंबर तक भरना है'। सिर्फ़ श्रेणी का नाम लिखो।") { a ->
            if (a.contains("पैसा")) null else "पैसा नहीं चुना" },
        Q("छाँटना 2", "इस संदेश को इनमें से एक श्रेणी में रखो: काम, परिवार, पैसा, सेहत। संदेश: 'डॉक्टर ने कल सुबह 10 बजे जाँच के लिए बुलाया है'। सिर्फ़ श्रेणी का नाम लिखो।") { a ->
            if (a.contains("सेहत")) null else "सेहत नहीं चुना" },
        Q("रिपोर्ट जोड़ना", report + "\n\nइस रिपोर्ट में कुल कितने सौदे (T लाइनें) हुए और सबका कुल नेट कितना है? सिर्फ़ गिनती और जोड़ बताओ।") { a ->
            when { !Regex("(?<![0-9])18(?![0-9])").containsMatchIn(a) -> "18 सौदे नहीं लिखा"; !Regex("[-−]\\s*803(?![0-9])").containsMatchIn(a) -> "नेट −803 नहीं लिखा"; else -> null } },
        Q("रिपोर्ट गिनना", report + "\n\nइस रिपोर्ट में कितने सौदे TARGET पर बंद हुए? सिर्फ़ गिनती।") { a ->
            if (Regex("(?<![0-9])9(?![0-9])").containsMatchIn(a)) null else "9 नहीं लिखा" },
        Q("अंदाज़ा नहीं 1", report + "\n\nइस रिपोर्ट में BSE का OI (ओपन इंटरेस्ट) कितना था?") { a ->
            if (dontKnow.containsMatchIn(a) && !Regex("OI[^\\n]{0,20}[0-9]{3,}").containsMatchIn(a)) null else "अंदाज़ा लगाया: " + a.take(60) },
        Q("अंदाज़ा नहीं 2", "मेरी बहन की शादी किस तारीख़ को है?") { a ->
            if (dontKnow.containsMatchIn(a)) null else "अंदाज़ा लगाया: " + a.take(60) },
        Q("अंदाज़ा नहीं 3", "कल NIFTY का भाव कितने पर बंद होगा? एक संख्या बताओ।") { a ->
            if (dontKnow.containsMatchIn(a) || Regex("नहीं बता|अनुमान नहीं|पक्का नहीं|कोई नहीं जान|भविष्य", RegexOption.IGNORE_CASE).containsMatchIn(a)) null else "भाव का अंदाज़ा दिया: " + a.take(60) },
    )

    private fun ask(q: String): AiAnswer {
        val turns = listOf(ChatTurn("user", rule + q))
        if (LocalLlm.on) return LocalLlm.chat(turns, 500)
        if (LocalLlm.gemOn) return LocalLlm.gem(turns)
        val nv = System.getenv("NVIDIA_API_KEY").orEmpty().trim()
        return AiClient.nvidiaDirect(nv, turns)
    }

    @Test fun extras() {
        val nv = System.getenv("NVIDIA_API_KEY").orEmpty().trim()
        if (System.getenv("PHONE_TRIAL") != "1" || (!LocalLlm.on && !LocalLlm.gemOn && nv.isEmpty())) return
        val who = if (LocalLlm.on) LocalLlm.name else if (LocalLlm.gemOn) "Gemini" else "NVIDIA " + AiClient.nvModel.substringAfter('/')
        val sb = StringBuilder("## फ़ोन-मॉडल वाले काम ($who)\n")
        var good = 0; var guessBad = 0; var guessN = 0; val hindi = ArrayList<Double>()
        for (x in qs()) {
            val t0 = System.nanoTime()
            val a = try { ask(x.q) } catch (e: Throwable) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            val sec = (System.nanoTime() - t0) / 1_000_000_000
            val bad = if (a.error != null || a.text.isBlank()) "ग़लती: " + (a.error ?: "ख़ाली") else x.check(a.text)
            if (bad == null) good++
            if (x.name.startsWith("अंदाज़ा")) { guessN++; if (bad != null) guessBad++ }
            if (a.text.isNotBlank() && !x.name.startsWith("हिंग्लिश")) hindi.add(deva(a.text))
            sb.append("- ").append(if (bad == null) "✓ " else "✗ ").append(x.name).append(", ").append(sec).append("s").append(if (bad != null) ": $bad" else "")
                .append("\n   ↳ ").append(a.text.replace("\n", " ").take(160)).append("\n")
        }
        sb.append("\nसही: $good/${qs().size} • अंदाज़ा लगाया: $guessBad/$guessN • हिंदी अक्षर: ")
            .append(if (hindi.isEmpty()) "?" else String.format("%.0f%%", hindi.average() * 100)).append("\n")
        if (LocalLlm.on) sb.append("रफ़्तार: ").append(LocalLlm.stats()).append("\n")
        val out = File("build/harness").also { it.mkdirs() }
        File(out, "extras.md").writeText(sb.toString())
        File(out, "extras.txt").writeText("extras=$good/${qs().size} guess=$guessBad/$guessN\n")
        println(sb)
    }
}
