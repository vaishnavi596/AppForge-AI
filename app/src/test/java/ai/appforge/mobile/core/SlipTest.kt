package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlipTest {
    private val slip = """
        पिछला नतीजा • 14 Dec 18:17 IST
        ✅ स्थिति देखें
        botking-clone-v2.service: active
        botking-clone-signal-runner.service: active
        botking-autoupdate.timer: active
         12:47:05 up 40 days,  7:23,  1 user,  load average: 0.42, 0.58, 0.34
        /dev/mapper/ocivolume-root   30G   11G   20G  36% /
        Mem:             945         528         412           9         152         417
        updater: {"at":"2026-12-14 18:16 IST","applied_at":"2026-12-14 18:12 IST","sha":"3d54722","result":"UP_TO_DATE"}
    """.trimIndent()
    private val now = java.time.LocalDateTime.of(2026, 12, 14, 23, 56)

    @Test fun readsTheSlip() {
        assertTrue(Slip.detect(slip))
        assertTrue(Bk1.pasted(slip))
        assertFalse(Slip.hasOwnWords(slip))
        assertTrue(Slip.hasOwnWords(slip + "\nRAM इतनी कम क्यों है?"))
        val r = Slip.read(slip, now)
        assertTrue(r.problems.isEmpty())
        assertTrue(r.text, r.text.contains("3 सेवाएँ चालू") && r.text.contains("UP_TO_DATE") && r.text.contains("417 MB") && r.text.contains("36%"))
        assertTrue(r.text, r.text.contains("5 घंटे 39 मिनट पुरानी"))
        assertEquals(339L, Slip.ageMinutes(slip, now))
    }

    @Test fun flagsAStoppedService() {
        val r = Slip.read(slip.replace("signal-runner.service: active", "signal-runner.service: failed"), now)
        assertEquals(1, r.problems.size)
        assertTrue(r.text.startsWith("⚠"))
    }

    @Test fun notASlip() {
        assertFalse(Slip.detect("BOT KING में आज कितने सौदे हुए?"))
    }

    @Test fun picksTheCurrentPendingList() {
        assertEquals("docs/BOT_KING_PENDING_FIXES.md", Bk1.pendingPath(listOf("docs/BOT_KING_DECISIONS.md", "docs/V3_PENDING_FIXES.md", "docs/BOT_KING_PENDING_FIXES.md")))
        assertEquals("", Bk1.pendingPath(listOf("docs/V3_PENDING_FIXES.md")))
    }

    @Test fun waitingUpdaterNeedsAttention() {
        val r = Slip.read(slip.replace("UP_TO_DATE", "WAITING_FOR_CI_STATUS"), now)
        assertEquals(1, r.problems.size)
        assertTrue(r.text, r.text.startsWith("⏳ ध्यान दें") && r.text.contains("WAITING_FOR_CI_STATUS"))
    }
}
