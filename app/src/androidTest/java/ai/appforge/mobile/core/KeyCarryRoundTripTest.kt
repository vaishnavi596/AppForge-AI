package ai.appforge.mobile.core

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** 2.72.3: keys carried across an uninstall. Phase "export" on the old install, then the app is removed and installed again, then phase "import". Dummy keys only. */
@RunWith(AndroidJUnit4::class)
class KeyCarryRoundTripTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = ctx.getSharedPreferences("appforge_owner", Context.MODE_PRIVATE)
    private val pass = "dummy-pass-2026"
    private val dummy = mapOf("github" to "ghp_DUMMY_github_0001", "gemini" to "AIzaDUMMYgemini0002", "nvidia" to "nvapi-DUMMY-0003",
        "claude" to "sk-ant-DUMMY-0004", "groq" to "gsk_DUMMY_0005", "botking" to "dummy-session-0006")
    private val server = "http://10.0.2.2:9999"
    private val name = "4G-AI-chabiyan-TEST.4gkeys"

    @Test fun export() {
        val sb = SecretBox(prefs)
        dummy.forEach { (k, v) -> sb.put(k, v) }
        prefs.edit().putString("bk_server", server).commit()
        val data = KeyCarry.collect(prefs) { sb.get(it) }
        assertEquals(dummy.size + 1, data.size)
        KeyCarry.writeDownload(ctx.contentResolver, name, KeyCarry.seal(data, pass.toCharArray()))
        println("KEYCARRY_EXPORT_OK ${data.size}")
    }

    @Test fun import() {
        assertTrue("fresh install must have no keys", prefs.all.keys.none { it.startsWith("secret_") })
        // a reinstalled app does not own the old file: read it the way the picker hands it over (bytes), here through the shell
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cat /sdcard/Download/$name")
        val blob = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        assertTrue("file missing after uninstall", blob.size > 40)
        assertNull("wrong password must open nothing", KeyCarry.open(blob, "wrong-pass-1".toCharArray()))
        assertTrue(prefs.all.keys.none { it.startsWith("secret_") })
        val sb = SecretBox(prefs)
        val map = KeyCarry.open(blob, pass.toCharArray())!!
        val names = KeyCarry.apply(map, prefs) { n, v -> sb.put(n, v) }
        dummy.forEach { (k, v) -> assertEquals(k, v, sb.get(k)) }
        assertEquals(server, prefs.getString("bk_server", null))
        assertTrue(prefs.edit().commit())   // the test process ends at once; the app's own process lives on and writes these by itself
        println("KEYCARRY_IMPORT_OK " + names.joinToString(","))
    }
}
