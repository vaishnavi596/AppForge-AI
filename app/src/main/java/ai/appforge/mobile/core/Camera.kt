package ai.appforge.mobile.core

/**
 * 2.40.0: camera. Photos and videos are taken with the phone's OWN camera app (no new permission, so no new APK) and
 * saved in the gallery (Pictures/4G AI, Movies/4G AI). A photo is read by a picture-reading AI into a fixed structure;
 * a video is read as a few still frames (its sound is NOT read) and then summed up. The result goes into the notebook (memory).
 * This file holds the pure parts (frame times, prompts) so they can be unit-tested.
 */
object Camera {
    const val PHOTO_DIR = "Pictures/4G AI"
    const val VIDEO_DIR = "Movies/4G AI"

    /** When to take frames from a video of durMs: one every ~2 s, at least 2 and at most max, spread evenly (middle of each part). */
    fun frameTimesMs(durMs: Long, max: Int = 8): List<Long> {
        if (durMs <= 0L) return listOf(0L)
        val n = (durMs / 2000L).toInt().coerceIn(2, max)
        return (0 until n).map { i -> ((i + 0.5) * durMs / n).toLong() }
    }

    val PHOTO_PROMPT = "यह फ़ोन के कैमरे से ली गई फ़ोटो है। सिर्फ़ वही लिखो जो सच में दिख रहा है; पक्का न हो तो 'शायद' लिखो, कुछ गढ़ो मत। ठीक इसी क्रम में, सरल हिंदी में:\n" +
        "1. दिखा: 2-4 पंक्तियों में क्या दिख रहा है (चीज़ें, जगह, लोग नहीं पहचानने)।\n" +
        "2. लिखा हुआ: फ़ोटो में जो भी अक्षर, अंक, स्क्रीन का पाठ या कोड है, ज्यों का त्यों (न हो तो 'कुछ नहीं')।\n" +
        "3. नाप और संख्याएँ: लंबाई, गिनती, दाम, तारीख़ जो दिखें (न हों तो 'कुछ नहीं')।\n" +
        "4. ढाँचा: आख़िर में एक JSON, इसी रूप में: {\"type\":\"दस्तावेज़/स्क्रीन/कमरा/वस्तु/नक्शा/कोड/दूसरा\",\"objects\":[\"...\"],\"text\":\"...\",\"numbers\":[\"...\"],\"code\":\"...\"}"

    fun framePrompt(i: Int, n: Int, sec: Double): String =
        "यह एक वीडियो का फ़्रेम ${i + 1}/$n है (लगभग ${"%.1f".format(sec)} सेकंड पर)। सिर्फ़ जो दिख रहा है वही 2-3 छोटी पंक्तियों में लिखो, और फ़्रेम में कोई लिखा हुआ पाठ/अंक हो तो ज्यों का त्यों। अंदाज़ा हो तो 'शायद' लिखो।"

    const val SUM_SYS = "आप वीडियो के फ़्रेमों के विवरण से सार लिखते हैं। सिर्फ़ दिए गए विवरण पर टिके रहें, कुछ गढ़ें नहीं। सरल हिंदी।"

    fun summaryPrompt(frames: List<String>): String =
        "एक वीडियो के फ़्रेम-दर-फ़्रेम विवरण नीचे हैं (आवाज़ नहीं पढ़ी गई):\n" + frames.mapIndexed { i, f -> "फ़्रेम ${i + 1}: " + f.trim() }.joinToString("\n") +
        "\n\nइसी क्रम में लिखो:\n1. सार: 2-4 पंक्तियों में वीडियो में क्या हो रहा है।\n2. क्रम: क्या पहले, क्या बाद में (छोटी सूची)।\n3. लिखा हुआ और संख्याएँ: जो किसी फ़्रेम में पढ़ा गया।\n" +
        "4. ढाँचा: आख़िर में एक JSON: {\"type\":\"वीडियो\",\"scenes\":[\"...\"],\"text\":\"...\",\"numbers\":[\"...\"]}"

    /** The notebook title of a capture, e.g. "📷 फ़ोटो 11 दिस॰ 17:20 • 4gai_20261211_172001.jpg". */
    fun noteTitle(video: Boolean, whenText: String, name: String): String =
        (if (video) "🎥 वीडियो " else "📷 फ़ोटो ") + whenText + (if (name.isNotBlank()) " • " + name else "")
}
