package ai.appforge.mobile.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.75.0: the GitHub strip, the true reason of a stopped run, the key check, the last 10, the key's end date, the colours. */
class GhJob275Test {
    private val job = GhJob.Job("20261230-115302", "VIX लाइन ठीक करो", "backend/server_report.py", "sent", 1767075182000L,
        "India VIX लाइन में 'बदलाव None%' छपता है", "बदलाव न मिले तो None की जगह - दिखे")

    private fun jobs(vararg steps: Pair<String, String>) = JSONObject().put("jobs", org.json.JSONArray().put(JSONObject().put("steps",
        org.json.JSONArray().apply { steps.forEach { put(JSONObject().put("name", it.first).put("conclusion", it.second)) } }))).toString()

    @Test fun todaysStopSaysTheRealReasonNotSuccess() {
        val j = jobs("job number" to "success", "चाबी: है" to "success", "चाबी: निजी रेपो 4g-ai-memory पढ़ना" to "failure", "चाबी: volume-king पढ़ना" to "success")
        assertEquals("चाबी को निजी रेपो 4g-ai-memory नहीं दिखता", GhJob.stopReason(j))
        assertEquals("चाबी BOT KING की जाँच नहीं पढ़ सकती (Actions: Read-only चाहिए)", GhJob.stopReason(jobs("चाबी: BOT KING की जाँच पढ़ना" to "failure")))
        assertTrue(GhJob.stopReason(jobs("काम (SelfEdit GitHub पर)" to "failure"))!!.contains("काम (SelfEdit"))
        assertNull(GhJob.stopReason(jobs("a" to "success")))
        assertNull(GhJob.stopReason("not json"))
    }

    @Test fun stripCountsStagesFromTheRealStart() {
        val status = JSONObject().put("done", 3).put("try", 1)
        val run = JSONObject().put("run_started_at", "2026-12-30T06:23:05Z").put("status", "in_progress")
        val now = GhJob.parseIso("2026-12-30T06:35:05Z")!!
        val s = GhJob.strip(job, status, run, now, true)
        assertEquals("run", s.state)
        assertTrue(s.head, s.head.contains("12 मिनट से चल रहा है") && s.head.contains("5 में से 3 पूरे") && s.head.contains("India VIX"))
        assertEquals(listOf("✔ GitHub ने काम लिया", "✔ ताले जाँचे", "✔ बदलाव लिखा (कोशिश 1/3)", "↻ BOT KING की जाँच…", "○ नतीजा"), s.lines)
        val w = GhJob.strip(job, JSONObject().put("done", 2).put("try", 2), run, now, true)
        assertEquals("↻ बदलाव लिखा (कोशिश 2/3)…", w.lines[2])
        assertEquals("nonet", GhJob.strip(job, null, null, now, false).state)
        val none = GhJob.strip(job, null, run, now, true)   // no status file yet: counted as 0 done
        assertTrue(none.head.contains("5 में से 0 पूरे"))
    }

    @Test fun endedStripKeepsTheReasonForTwoHours() {
        val p = RealPrefs()
        GhJob.keepLast(p, job, "stopped", "चाबी को निजी रेपो 4g-ai-memory नहीं दिखता")
        val s = GhJob.endedStrip(p)!!
        assertEquals("stop", s.state)
        assertTrue(s.lines.joinToString().contains("चाबी को निजी रेपो 4g-ai-memory नहीं दिखता"))
        assertFalse(s.head.contains("success"))
        assertNull(GhJob.endedStrip(p, System.currentTimeMillis() + 3 * 3600_000L))
    }

    @Test fun keyCheckIsYesNoOnly() {
        val t = GhJob.keyCheckText(jobs("चाबी: है" to "success", "चाबी: निजी रेपो 4g-ai-memory पढ़ना" to "failure", "चाबी: volume-king पढ़ना" to "success",
            "चाबी: BOT KING की जाँच पढ़ना" to "success", "चाबी: 4g-ai-memory में लिखना" to "failure", "काम (SelfEdit GitHub पर)" to "skipped"), "")
        assertTrue(t, t.startsWith("✕ GitHub काम-चाबी में कमी है"))
        assertTrue(t.contains("✕ निजी रेपो 4g-ai-memory पढ़ना") && t.contains("✔ volume-king पढ़ना"))
        assertFalse(t.contains("काम (SelfEdit"))
        val ok = GhJob.keyCheckText(jobs("चाबी: है" to "success", "चाबी: 4g-ai-memory में लिखना" to "success"), "2027-03-30")
        assertTrue(ok.startsWith("✔") && ok.contains("2027-03-30"))
    }

    @Test fun historyRowsAndExpiry() {
        assertEquals("✔ पास • 115302 • VIX लाइन में None की जगह - • 8 मिनट", GhJob.historyRow("20261230-115302", JSONObject().put("state", "ready").put("secs", 470).put("summary", "VIX लाइन में None की जगह -")))
        assertTrue(GhJob.historyRow("20261230-115302", null).startsWith("?"))
        val p = RealPrefs()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        p.edit().putString(GhJob.KEY_EXP, "2027-01-04").apply()
        val note = GhJob.expiryNote(p, fmt.parse("2026-12-30")!!)
        assertNotNull(note); assertTrue(note!!.contains("5 दिन"))
        assertNull(GhJob.expiryNote(p, fmt.parse("2026-12-30")!!))   // once a day
        p.edit().putString(GhJob.KEY_EXP, "2027-03-30").remove("ghjob_exp_told").apply()
        assertNull(GhJob.expiryNote(p, fmt.parse("2026-12-30")!!))
    }

    @Test fun beforeLagaoSaysWhatChanges() {
        val r = JSONObject().put("id", job.id).put("state", "ready").put("branch", "self/20261230-115400").put("summary", "VIX").put("secs", 480)
        val msg = GhJob.outcome(r.toString(), job).first
        assertTrue(msg, msg.contains("पहले: India VIX लाइन में 'बदलाव None%' छपता है") && msg.contains("अब: बदलाव न मिले तो None की जगह - दिखे"))
        assertEquals("", GhJob.beforeAfter(job.copy(seen = "VIX shows None", want = "show -")))
    }

    @Test fun guardAllowsOnlyTheStatusFileBesideTheResult() {
        val mem = "https://api.github.com/repos/vaishnavi596/4g-ai-memory/contents/"
        assertTrue(SelfEdit.bkJobMayWrite("PUT", mem + "jobs/20261230-115302.status.json", """{"content":"x"}"""))
        assertFalse(SelfEdit.bkJobMayWrite("PUT", mem + "jobs/20261230-115302.other.json", """{"content":"x"}"""))
    }

    @Test fun coloursAreReadableInBothSets() {
        for (l in listOf(false, true)) {
            Look.light = l
            listOf(Look.AMBER_H, Look.TEAL_H, Look.VIOLET_H, Look.INDIGO_H, Look.SLATE_H, Look.CORAL_H).forEach { h ->
                assertTrue("ink on card ($l)", Look.contrast(Look.INK, h.bg) >= 7.0)
                assertTrue("small text on card ($l)", Look.contrast(Look.INK2, h.bg) >= 4.5)
            }
            listOf(Look.BLUE_BG, Look.GREEN_BG, Look.RED_BG).forEach { bg -> assertTrue("strip ($l)", Look.contrast(Look.INK, bg) >= 7.0 && Look.contrast(Look.INK2, bg) >= 4.5) }
            assertTrue("pass/fail on page ($l)", Look.contrast(Look.PASS, Look.PAGE) >= 3.0 && Look.contrast(Look.FAIL, Look.PAGE) >= 3.0)
        }
        Look.light = false
    }
}

/** A plain in-memory SharedPreferences for tests. */
class RealPrefs : android.content.SharedPreferences {
    val m = HashMap<String, Any?>()
    override fun getAll(): MutableMap<String, *> = m
    override fun getString(k: String?, d: String?) = (m[k] as? String) ?: d
    override fun getStringSet(k: String?, d: MutableSet<String>?) = @Suppress("UNCHECKED_CAST") (m[k] as? MutableSet<String>) ?: d
    override fun getInt(k: String?, d: Int) = (m[k] as? Int) ?: d
    override fun getLong(k: String?, d: Long) = (m[k] as? Long) ?: d
    override fun getFloat(k: String?, d: Float) = (m[k] as? Float) ?: d
    override fun getBoolean(k: String?, d: Boolean) = (m[k] as? Boolean) ?: d
    override fun contains(k: String?) = m.containsKey(k)
    override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        override fun putString(k: String?, v: String?) = apply { m[k!!] = v }
        override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { m[k!!] = v }
        override fun putInt(k: String?, v: Int) = apply { m[k!!] = v }
        override fun putLong(k: String?, v: Long) = apply { m[k!!] = v }
        override fun putFloat(k: String?, v: Float) = apply { m[k!!] = v }
        override fun putBoolean(k: String?, v: Boolean) = apply { m[k!!] = v }
        override fun remove(k: String?) = apply { m.remove(k) }
        override fun clear() = apply { m.clear() }
        override fun commit() = true
        override fun apply() {}
    }
}
