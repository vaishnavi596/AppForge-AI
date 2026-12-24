package ai.appforge.mobile.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.72.0: the phone's own model in GGUF form (suggested: Ternary Bonsai 4B, 0.9 GB, Apache-2.0), run by PrismML's llama.cpp server.
 * The shell APK (2.3.0+) carries the server as lib/arm64-v8a/libllama_server.so (Android lets an app run only files from its
 * own library folder). It listens on 127.0.0.1 only, starts when a question needs it and stops after 5 idle minutes,
 * so it does not hold 2 GB of memory or warm the phone when nobody asks. An older APK just reports "नया APK चाहिए".
 */
internal object GgufEngine {
    const val PORT = 8139
    private const val IDLE_MS = 5 * 60_000L
    @Volatile private var proc: Process? = null
    @Volatile private var model = ""
    @Volatile private var lastUse = 0L
    @Volatile var lastSpeed = 0.0      // tokens a second, writing
    @Volatile var lastRead = 0.0       // tokens a second, reading the question
    private var watcher: Thread? = null

    fun bin(ctx: Context): File = File(ctx.applicationInfo.nativeLibraryDir ?: "", "libllama_server.so")
    fun has(ctx: Context): Boolean = try { bin(ctx).exists() } catch (t: Throwable) { false }
    fun isGguf(f: File?): Boolean = f != null && f.name.endsWith(".gguf", ignoreCase = true)
    fun running(): Boolean = try { proc?.isAlive == true } catch (t: Throwable) { false }

    private fun health(): Boolean = try {
        val c = URL("http://127.0.0.1:$PORT/health").openConnection() as HttpURLConnection
        c.connectTimeout = 1500; c.readTimeout = 1500
        val ok = c.responseCode == 200; c.disconnect(); ok
    } catch (e: Exception) { false }

    @Synchronized
    private fun ensure(ctx: Context, path: String) {
        if (running() && model == path && health()) return
        stop()
        val log = File(File(ctx.filesDir, "phone_ai").apply { mkdirs() }, "server.log")
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8).let { if (it >= 8) 4 else (it / 2).coerceAtLeast(2) }   // the big cores only
        val pb = ProcessBuilder(bin(ctx).absolutePath, "-m", path, "-c", "4096", "-t", threads.toString(), "-np", "1",
            "--host", "127.0.0.1", "--port", PORT.toString(), "--jinja")
            .redirectErrorStream(true).redirectOutput(log)
        pb.environment()["LD_LIBRARY_PATH"] = ctx.applicationInfo.nativeLibraryDir ?: ""
        proc = pb.start(); model = path
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 120_000L) {
            if (!running()) throw RuntimeException("मॉडल-इंजन बंद हो गया: " + try { log.readLines().takeLast(3).joinToString(" | ").take(200) } catch (e: Exception) { "" })
            if (health()) break
            Thread.sleep(500)
        }
        if (!health()) { stop(); throw RuntimeException("मॉडल 120 सेकंड में नहीं खुला: " + try { log.readLines().takeLast(4).joinToString(" | ").take(300) } catch (e: Exception) { "" }) }
        if (watcher?.isAlive != true) watcher = Thread {
            while (true) {
                try { Thread.sleep(30_000L) } catch (e: InterruptedException) { return@Thread }
                if (running() && System.currentTimeMillis() - lastUse > IDLE_MS) stop()
                if (!running()) return@Thread
            }
        }.also { it.isDaemon = true; it.start() }
    }

    fun ask(ctx: Context, path: String, prompt: String, maxTokens: Int = 400): String {
        lastUse = System.currentTimeMillis()
        ensure(ctx, path)
        val body = JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("max_tokens", maxTokens).put("temperature", 0.3).put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        val c = URL("http://127.0.0.1:$PORT/v1/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 3000; c.readTimeout = 180_000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val raw = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("मॉडल-इंजन: HTTP $code " + raw.take(100))
            val j = JSONObject(raw)
            j.optJSONObject("timings")?.let { lastSpeed = it.optDouble("predicted_per_second", 0.0); lastRead = it.optDouble("prompt_per_second", 0.0) }
            return (j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "")
                .replace(Regex("(?s)<think>.*?</think>"), "").trim()
        } finally { c.disconnect(); lastUse = System.currentTimeMillis() }
    }

    @Synchronized
    fun stop() {
        try { proc?.destroy() } catch (t: Throwable) { }
        try { if (proc?.isAlive == true) proc?.destroyForcibly() } catch (t: Throwable) { }
        proc = null; model = ""
    }
}
