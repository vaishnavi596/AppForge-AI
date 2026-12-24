package ai.appforge.mobile.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Shell 2.3.0: inside the app's own process (as on the phone), the engine from the APK's library folder starts and answers. */
@RunWith(AndroidJUnit4::class)
class EngineStartTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun engineIsPackedAndRuns() {
        val bin = GgufEngine.bin(ctx)
        println("ENGINE_PATH " + bin.absolutePath + " exists=" + bin.exists() + " canExecute=" + bin.canExecute())
        assertTrue("engine not in the APK's library folder", GgufEngine.has(ctx))
        val p = ProcessBuilder(bin.absolutePath, "--version").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        println("ENGINE_VERSION exit=$code " + out.lines().filter { it.isNotBlank() }.take(3).joinToString(" | "))
        assertTrue("engine did not run: exit $code", code == 0)
    }

    @Test fun engineAnswers() {
        val model = File(ctx.getExternalFilesDir(null), "tiny.gguf")
        println("MODEL " + model.absolutePath + " " + model.length())
        assertTrue("test model not pushed", model.length() > 1_000_000L)
        // the app keeps models in its own storage, like the real download
        val dst = File(File(ctx.filesDir, "phone_ai").apply { mkdirs() }, "tiny.gguf")
        model.copyTo(dst, overwrite = true)
        val t0 = System.currentTimeMillis()
        val ans = GgufEngine.ask(ctx, dst.absolutePath, "Say hello in one short sentence.", 24)
        println("ENGINE_ANSWER " + (System.currentTimeMillis() - t0) + "ms :: " + ans.replace("\n", " ").take(160) + " :: speed " + GgufEngine.lastSpeed)
        GgufEngine.stop()
        assertTrue("empty answer", ans.isNotBlank())
    }
}
