package ai.appforge.mobile.core

/**
 * 2.73.1: the phone's speech-to-text writes the owner's project names wrongly ("बोट किंग वर्जन 3" for BOT KING V3).
 * The phone is asked for up to 5 guesses with the names as hints (Android 13+ may use them), then this corrects the names in
 * the best guess. Ordinary sentences stay as they are: "वोट" and "किंग" alone are real words (and "वोट" is a real BOT KING word
 * for the boxes), "धन" is wealth, "विक्स" is also a cold balm, "फोर जी" can be the network. Such words change only next to
 * their partner word or with a clear context. Words the owner fixed in the box before sending are learned (kind "v" in the
 * same word memory as Samjho, seen with "शब्द-याद", removed with "शब्द-याद हटाओ N"). The text stays in the box; it is never sent by itself.
 */
object Awaaz {
    /** names given to the recognizer as hints (EXTRA_BIASING_STRINGS, Android 13+; older phones ignore it). */
    val HINTS = arrayListOf("BOT KING", "BOT KING V3", "4G AI", "VIX", "India VIX", "NIFTY", "BANKNIFTY", "SENSEX", "Dhan", "Delta", "GitHub", "OpenRouter", "Gemini", "NVIDIA")

    private const val L = "(?<![\\p{L}\\p{M}\\p{N}])"   // a word starts here (Devanagari-safe; \b is not)
    private const val R = "(?![\\p{L}\\p{M}\\p{N}])"    // a word ends here
    private fun rx(core: String) = Regex(L + "(?:" + core + ")" + R, RegexOption.IGNORE_CASE)

    private data class Fix(val re: Regex, val to: String, val needs: Regex? = null)

    // 26 Dec on the owner's phone "बोट किंग वर्जन 3" came out as "हॉट किंग वर्जन 3": the first word varies, so any short word that
    // sounds like बोट (a letter or two, an o-sound, then ट/ठ/ड/द/त) counts, but only right before किंग
    private val BOT = "(?:\\p{IsDevanagari}{1,2}[ोॉौ][टठडदत]|बोर्ड|बूट|bot|boat|vote|bought|hot|but)"
    private val KING = "(?:किंग|कींग|किन्ग|king|keng)"
    private val CTX_BK = Regex("BOT KING|रिपोर्ट|सर्वर|लाइन|बोट|बॉट|पेज|सौदा|सौदे|बाज़ार|बाजार|शेयर|इंडेक्स", RegexOption.IGNORE_CASE)
    private val CTX_DHAN = Regex("टोकन|token|ब्रोकर|broker|api|एपीआई|लॉगिन|login|ऐप|app|डेटा|data|भाव", RegexOption.IGNORE_CASE)

    private val FIXES: List<Fix> = listOf(
        // the bot's name: the two words together only ("वोट" and "किंग" alone stay as they are)
        Fix(rx("$BOT\\s*$KING|बोटकिंग|बॉटकिंग|वोटकिंग|botking|boatking"), "BOT KING"),
        Fix(Regex("BOT KING\\s*(?:वर्जन|वर्ज़न|वर्शन|वरजन|वर्जन|version|वी|v)\\s*(?:3|३|तीन|थ्री|three)$R", RegexOption.IGNORE_CASE), "BOT KING V3"),
        Fix(rx("वी\\s*(?:3|३|थ्री)|v\\s+3"), "V3", CTX_BK),
        // this app
        Fix(rx("(?:फ़ोर|फोर|4|४)\\s*(?:जी|g)\\s*(?:एआई|ए\\s*आई|ai|ए\\.आई\\.)|फोरजी\\s*(?:एआई|ai)|4जी\\s*(?:एआई|ai)"), "4G AI"),
        // market names (one meaning only)
        Fix(rx("बैंक\\s*निफ्टी|बैंक\\s*निफ़्टी|बैंक\\s*निफटी|बैंकनिफ्टी|bank\\s*nifty"), "BANKNIFTY"),
        Fix(rx("निफ्टी|निफ़्टी|निफटी|nifty"), "NIFTY"),
        Fix(rx("सेंसेक्स|सेनसेक्स|sensex"), "SENSEX"),
        Fix(rx("(?:इंडिया|india)\\s*(?:विक्स|विक्स|विक्स|vix|वी\\s*आई\\s*एक्स)"), "India VIX"),
        Fix(rx("वीआईएक्स|वी\\s*आई\\s*एक्स|विक्स|vix"), "VIX", CTX_BK),
        // services
        Fix(rx("धन"), "Dhan", CTX_DHAN),
        Fix(rx("ओपन\\s*राउटर|ओपनराउटर|open\\s*router"), "OpenRouter"),
        Fix(rx("गिटहब|गिट\\s*हब|गिथब|गिटहाब|github|git\\s*hub"), "GitHub"),
        Fix(Regex(L + "डेल्टा" + R + "(?=\\s*(?:एक्सचेंज|exchange|डेमो|demo))", RegexOption.IGNORE_CASE), "Delta"),
        Fix(rx("एनवीडिया|एन\\s*वीडिया|nvidia"), "NVIDIA"),
        Fix(rx("जेमिनी|जैमिनी|gemini"), "Gemini"),
    )

    /** the names fixed in one text, and what was changed (for the one-line note). */
    data class Out(val text: String, val changes: List<Pair<String, String>>)

    fun fix(text: String, learned: List<Samjho.Learned> = emptyList()): Out {
        var t = text
        val ch = ArrayList<Pair<String, String>>()
        for (l in learned.filter { it.kind == "v" }.sortedByDescending { it.said.length }) {   // the owner's own fixes first, longest first
            val re = Regex(L + Regex.escape(l.said) + R, RegexOption.IGNORE_CASE)
            if (re.containsMatchIn(t)) { ch.add(l.said to l.meant); t = re.replace(t, Regex.escapeReplacement(l.meant)) }
        }
        for (f in FIXES) {
            if (f.needs != null && !f.needs.containsMatchIn(t)) continue
            val ms = f.re.findAll(t).map { it.value }.filter { it != f.to }.toList()
            if (ms.isEmpty()) continue
            t = f.re.replace(t, Regex.escapeReplacement(f.to))
            ms.distinct().forEach { ch.add(it to f.to) }
        }
        return Out(t.replace(Regex("[ \\t]{2,}"), " ").trim(), ch.distinctBy { it.first })
    }

    /** the best of the phone's guesses: the first one (the phone's own pick) unless a later one holds more known names. */
    fun best(results: List<String>, learned: List<Samjho.Learned> = emptyList()): Out {
        val rs = results.map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        if (rs.isEmpty()) return Out("", emptyList())
        val outs = rs.map { fix(it, learned) }
        fun names(o: Out) = HINTS.count { n -> Regex(L + Regex.escape(n) + R, RegexOption.IGNORE_CASE).containsMatchIn(o.text) }
        var bi = 0
        for (i in 1 until outs.size) if (names(outs[i]) > names(outs[bi])) bi = i   // a later guess wins only with more of the names
        return outs[bi]
    }

    /**
     * What the owner changed in the voice text before sending: the one differing middle part (common start and end removed),
     * if it is short (1-4 words on each side). That pair is learned for next time.
     */
    fun edit(heard: String, sent: String): Pair<String, String>? {
        val a = heard.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val b = sent.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (a.isEmpty() || b.isEmpty() || a == b) return null
        var p = 0
        while (p < a.size && p < b.size && a[p] == b[p]) p++
        var s = 0
        while (s < a.size - p && s < b.size - p && a[a.size - 1 - s] == b[b.size - 1 - s]) s++
        val x = a.subList(p, a.size - s); val y = b.subList(p, b.size - s)
        if (x.isEmpty() || y.isEmpty() || x.size > 4 || y.size > 4) return null   // an added or removed word, or a rewrite, teaches nothing
        if (p + s == 0 && (a.size > 4 || b.size > 4)) return null
        return x.joinToString(" ") to y.joinToString(" ")
    }
}
