package ai.appforge.mobile.core

import org.json.JSONObject

/**
 * 2.40.0: the automatic way back. Before the app merges its OWN change (self-edit) into main it writes down the exam marks
 * and main's previous commit. When the new code has arrived (a newer OTA build runs), the exam runs again:
 *  - marks same or higher -> the change stays (noted in the Doctor log),
 *  - marks lower -> main is put back to the previous commit (a new commit with the old files; history stays), and CI ships the old code again.
 * Only the app's own changes are guarded, and only while nothing else was pushed after them (then it only warns).
 * A new code that crashes at start is already rejected by the shell itself.
 */
object Guard {
    private const val KEY = "guard_v1"
    @Volatile var lastLine = ""

    fun record(p: android.content.SharedPreferences?, repo: String, prevSha: String, mergeSha: String, summary: String) {
        p ?: return
        val r = try { Exam.run() } catch (t: Throwable) { null } ?: return
        if (Knowledge.count() == 0) return   // without the knowledge packs the marks mean nothing
        val o = JSONObject().put("repo", repo).put("prev", prevSha).put("merge", mergeSha).put("sum", summary.take(120))
            .put("before", r.total()).put("line", r.line()).put("build", ai.appforge.mobile.ShellInfo.build).put("at", System.currentTimeMillis())
        p.edit().putString(KEY, o.toString()).apply()
        ai.appforge.mobile.ShellInfo.note("🛡 बदलाव से पहले परीक्षा: " + r.line())
    }

    fun pendingText(p: android.content.SharedPreferences): String = try {
        val o = JSONObject(p.getString(KEY, "") ?: "")
        "जाँच बाक़ी: '" + o.optString("sum") + "' • पहले " + o.optInt("before") + "/" + Exam.MAX
    } catch (e: Exception) { "" }

    /** Called in the background a little after start. Does nothing until a newer code build is running. */
    fun checkAfterUpdate(p: android.content.SharedPreferences, gh: String, version: String) {
        val raw = p.getString(KEY, "") ?: ""
        if (raw.isBlank()) return
        val o = try { JSONObject(raw) } catch (e: Exception) { p.edit().remove(KEY).apply(); return }
        if (System.currentTimeMillis() - o.optLong("at") > 3L * 86400000) { p.edit().remove(KEY).apply(); return }   // too old: forget it
        if (ai.appforge.mobile.ShellInfo.build <= o.optInt("build")) return            // the new code has not arrived yet
        if (Knowledge.count() == 0) return                                                // packs not loaded yet: try next start
        val r = Exam.run()
        Exam.save(p, r, version)
        val before = o.optInt("before")
        val after = r.total()
        if (after >= before) {
            p.edit().remove(KEY).apply()
            lastLine = "✅ अपना बदलाव पक्का: परीक्षा $before → $after/${Exam.MAX} (" + o.optString("sum").take(60) + ")"
            ai.appforge.mobile.ShellInfo.note(lastLine)
            return
        }
        val repo = o.optString("repo"); val prev = o.optString("prev"); val merge = o.optString("merge")
        if (gh.isBlank()) { lastLine = "⚠ परीक्षा गिरी ($before → $after) पर GitHub टोकन नहीं, वापस नहीं कर सका"; ai.appforge.mobile.ShellInfo.note(lastLine); return }
        val (hc, ht) = SelfEdit.call("GET", "https://api.github.com/repos/$repo/git/ref/heads/main", gh)
        if (hc != 200) return   // net problem: try again next start
        val head = JSONObject(ht).getJSONObject("object").getString("sha")
        p.edit().remove(KEY).apply()
        if (head != merge) {
            lastLine = "⚠ परीक्षा गिरी ($before → $after) पर उसके बाद और बदलाव आ चुके हैं: अपने-आप वापस नहीं किया। डॉक्टर लॉग Claude को भेजें"
            ai.appforge.mobile.ShellInfo.note(lastLine); return
        }
        val (cc, ct) = SelfEdit.call("GET", "https://api.github.com/repos/$repo/git/commits/$prev", gh)
        if (cc != 200) { lastLine = "⚠ परीक्षा गिरी ($before → $after), पुराना कमिट नहीं मिला (HTTP $cc)"; ai.appforge.mobile.ShellInfo.note(lastLine); return }
        val tree = JSONObject(ct).getJSONObject("tree").getString("sha")
        val msg = "guard: परीक्षा $before → $after गिरी, अपना बदलाव वापस (" + o.optString("sum").take(60) + ")"
        val (nc, nt) = SelfEdit.call("POST", "https://api.github.com/repos/$repo/git/commits", gh, JSONObject().put("message", msg).put("tree", tree).put("parents", org.json.JSONArray().put(head)).toString())
        if (nc != 201) { lastLine = "⚠ वापसी का कमिट नहीं बना (HTTP $nc)"; ai.appforge.mobile.ShellInfo.note(lastLine); return }
        val newSha = JSONObject(nt).getString("sha")
        val (uc, _) = SelfEdit.call("PATCH", "https://api.github.com/repos/$repo/git/refs/heads/main", gh, JSONObject().put("sha", newSha).put("force", false).toString())
        lastLine = if (uc == 200) "↩ परीक्षा $before → $after गिरी: अपना बदलाव वापस किया, पुराना कोड ~5 मिनट में OTA से आएगा" else "⚠ वापसी नहीं हुई (HTTP $uc)"
        ai.appforge.mobile.ShellInfo.note(lastLine)
    }
}
