package ai.appforge.mobile.core

import org.junit.Assert.*
import org.junit.Test

class KeyCarryTest {
    private val keys = mapOf("s:github" to "ghp_dummy123", "s:gemini" to "AIzaDummy", "s:botking" to "sess-xyz", "p:bk_server" to "http://1.2.3.4:8080")

    @Test fun roundTrip() {
        val blob = KeyCarry.seal(keys, "pass-word-1".toCharArray())
        assertTrue(String(blob.copyOfRange(0, 8)) == KeyCarry.MAGIC)
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("ghp_dummy123"))
        assertEquals(keys, KeyCarry.open(blob, "pass-word-1".toCharArray()))
    }

    @Test fun wrongPasswordOrTamperOpensNothing() {
        val blob = KeyCarry.seal(keys, "pass-word-1".toCharArray())
        assertNull(KeyCarry.open(blob, "pass-word-2".toCharArray()))
        val bad = blob.copyOf(); bad[bad.size - 1] = (bad[bad.size - 1].toInt() xor 1).toByte()
        assertNull(KeyCarry.open(bad, "pass-word-1".toCharArray()))
        assertNull(KeyCarry.open("hello".toByteArray(), "pass-word-1".toCharArray()))
    }

    @Test(expected = IllegalArgumentException::class) fun shortPasswordRefused() { KeyCarry.seal(keys, "short".toCharArray()) }

    @Test fun twoSealsDiffer() {
        assertFalse(KeyCarry.seal(keys, "pass-word-1".toCharArray()).contentEquals(KeyCarry.seal(keys, "pass-word-1".toCharArray())))
    }
}
