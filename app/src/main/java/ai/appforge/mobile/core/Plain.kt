package ai.appforge.mobile.core

/**
 * 2.73.2: what 4G AI says about its own work is in everyday Hindi; the technical part (branch, CI, HTTP code, file names) goes
 * behind an "और जानकारी" press, so a fault can still be found. Where the app waits for an answer, 2-3 buttons under the message
 * send the answer for the owner; typed and spoken answers keep working. A button belongs to its own question: as soon as the
 * owner sends anything, or a newer question comes, the old buttons go dead.
 *
 * Both parts travel inside the message text, so SelfEdit and FixAgent stay plain functions that return text:
 *   text + MORE + detail       -> the detail is hidden behind "और जानकारी"
 *   text + ASK + "label=cmd|…" -> buttons (label shown, cmd sent as the owner's own message)
 */
object Plain {
    const val MORE = "\n⟦और⟧\n"
    const val ASK = "\n⟦चुनें⟧"

    fun more(text: String, detail: String): String = if (detail.isBlank()) text else text + MORE + detail.trim()

    fun ask(text: String, vararg choices: Pair<String, String>): String =
        if (choices.isEmpty()) text else text + ASK + choices.joinToString("|") { it.first.replace("|", "/").replace("=", "-") + "=" + it.second.replace("|", "/") }

    data class Parts(val shown: String, val detail: String, val choices: List<Pair<String, String>>)

    fun split(t: String): Parts {
        var body = t
        var ch = emptyList<Pair<String, String>>()
        val ai = body.lastIndexOf(ASK)
        if (ai >= 0) {
            ch = body.substring(ai + ASK.length).split("|").mapNotNull { c -> c.split("=", limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }?.let { it[0].trim() to it[1].trim() } }.take(3)
            body = body.substring(0, ai)
        }
        val mi = body.indexOf(MORE)
        return if (mi >= 0) Parts(body.substring(0, mi).trimEnd(), body.substring(mi + MORE.length).trim(), ch) else Parts(body.trimEnd(), "", ch)
    }

    /** the text without buttons (detail kept), for the chat record and copying. */
    fun noAsk(t: String): String { val i = t.lastIndexOf(ASK); return if (i >= 0) t.substring(0, i) else t }

    /** what each target is called in a message. */
    fun name(t: SelfEdit.Target): String = when (t.key) { "BOT KING" -> "BOT KING"; "TV ऐप" -> "TV ऐप"; else -> "4G AI" }

    /** the plain words a message about its own work must not carry outside "और जानकारी" (checked by a test). */
    val TECH = Regex("(?i)\\bbranch\\b|शाखा|\\bmain\\b|\\bCI\\b|draft|\\bPR\\b|commit|HTTP|JSON|\\.py\\b|\\.kt\\b|self/\\d")
}
