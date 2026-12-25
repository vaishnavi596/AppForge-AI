package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.72.6: one "बदलो:" job written down at every stage, so a killed app or a phone that went off picks it up where it stopped,
 * never repeats a finished stage and never makes a second branch for the same request.
 * Stages: writing (the AI writes, no branch yet; the branch name is noted just before it is made), ci (branch pushed, GitHub
 * check running), green (check green, waits for "लगाओ"). A finished job (draft made, merged, cancelled, given up) is removed.
 */
object SelfJob {
    const val KEY = "selfedit_job"
    const val MAX_AGE_MS = 24 * 3600_000L

    data class Job(val req: String, val cur: String, val t: Int, val attempt: Int, val stage: String,
                   val branch: String = "", val keep: List<String> = emptyList(), val last: String = "", val checks: Int = 0, val at: Long = 0L)

    fun toJson(j: Job): String = JSONObject().put("req", j.req).put("cur", j.cur).put("t", j.t).put("a", j.attempt).put("s", j.stage)
        .put("b", j.branch).put("k", JSONArray(j.keep)).put("l", j.last).put("c", j.checks).put("at", j.at).toString()

    fun fromJson(s: String?): Job? = try {
        if (s.isNullOrBlank()) null else JSONObject(s).let { o ->
            val k = o.optJSONArray("k") ?: JSONArray()
            Job(o.getString("req"), o.optString("cur", o.getString("req")), o.optInt("t"), o.optInt("a", 1), o.optString("s", "writing"),
                o.optString("b"), List(k.length()) { k.getString(it) }, o.optString("l"), o.optInt("c"), o.optLong("at"))
        }
    } catch (e: Exception) { null }

    enum class Act { NONE, REWRITE, REWRITE_DROP_BRANCH, WAIT_CI, READY }

    /** What to do on opening the app: pendingBranch = the pushed branch the app remembers; branchOnGitHub = the noted branch exists there. */
    fun plan(j: Job?, pendingBranch: String?, branchOnGitHub: Boolean, now: Long = System.currentTimeMillis()): Act {
        if (j == null) return if (pendingBranch != null) Act.WAIT_CI else Act.NONE
        if (j.at > 0 && now - j.at > MAX_AGE_MS) return if (pendingBranch != null) Act.WAIT_CI else Act.NONE
        return when (j.stage) {
            "writing" -> when {
                pendingBranch != null -> Act.WAIT_CI                       // pushed, then the phone went off before the stage was noted
                j.branch.isNotEmpty() && branchOnGitHub -> Act.REWRITE_DROP_BRANCH   // half-made branch: remove it, so there is never a second one
                else -> Act.REWRITE
            }
            "ci" -> if (pendingBranch != null) Act.WAIT_CI else Act.REWRITE
            "green" -> if (pendingBranch != null) Act.READY else Act.NONE
            else -> Act.NONE
        }
    }

    /** The one line the owner sees on opening the app. */
    fun line(j: Job?, act: Act, branch: String?): String {
        val what = j?.req?.take(60)?.let { "\"" + it.trim() + (if ((j.req.length) > 60) "…" else "") + "\" • " } ?: ""
        val n = j?.attempt ?: 1
        return when (act) {
            Act.REWRITE -> "↻ अधूरा काम मिला: ${what}कोशिश $n/3 • AI कोड लिख रहा था, शाखा नहीं बनी थी → फिर लिखवा रहा हूँ"
            Act.REWRITE_DROP_BRANCH -> "↻ अधूरा काम मिला: ${what}कोशिश $n/3 • आधी बनी शाखा ${j?.branch} हटाई (दूसरी शाखा नहीं बनेगी) → फिर लिखवा रहा हूँ"
            Act.WAIT_CI -> "↻ अधूरा काम मिला: ${what}कोशिश $n/3 • कोड लिखा ✓ • शाखा ${branch ?: j?.branch} ✓ • GitHub जाँच चल रही" + (if ((j?.checks ?: 0) > 0) " (जाँच ${j!!.checks}/45 हो चुकी)" else "")
            Act.READY -> "↻ अधूरा काम मिला: ${what}कोड लिखा ✓ • GitHub जाँच हरी ✓ • अब 'लगाओ' लिखें"
            Act.NONE -> ""
        }
    }
}
