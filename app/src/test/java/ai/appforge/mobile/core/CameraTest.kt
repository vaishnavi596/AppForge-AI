package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTest {
    @Test fun shortVideoGetsTwoFrames() {
        val t = Camera.frameTimesMs(3000)
        assertEquals(2, t.size)
        assertTrue(t.all { it in 0L..3000L })
    }

    @Test fun longVideoCappedAtEight() {
        val t = Camera.frameTimesMs(60000)
        assertEquals(8, t.size)
        assertTrue(t.zipWithNext().all { (a, b) -> b > a })
        assertTrue(t.last() < 60000L)
    }

    @Test fun unknownLengthStillGivesOneFrame() {
        assertEquals(listOf(0L), Camera.frameTimesMs(0))
    }

    @Test fun summaryHasEveryFrame() {
        val p = Camera.summaryPrompt(listOf("एक मेज़", "एक किताब"))
        assertTrue(p.contains("एक मेज़") && p.contains("एक किताब"))
    }
}
