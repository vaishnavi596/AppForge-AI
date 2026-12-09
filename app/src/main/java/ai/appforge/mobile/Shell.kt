package ai.appforge.mobile

import android.app.Activity
import dalvik.system.DexClassLoader
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The frozen shell: picks which code runs (a downloaded, verified OTA jar or the one built into the APK),
 * downloads newer code from GitHub (branch "ota", published by CI only after the build is green), and falls back
 * to the built-in code when a new version fails to start or crashes in its first seconds.
 */
object Shell {
    const val CORE_CLASS = "ai.appforge.mobile.core.AppCore"
    private const val BASE = "https://raw.githubusercontent.com/vaishnavi596/AppForge-AI/ota/"
    private const val MAX_BYTES = 4_000_000

    /** The core package is loaded from the OTA jar first; everything else (kotlin, android, CoreApi) from the parent. */
    private class ChildFirst(dex: String, opt: String, parent: ClassLoader) : DexClassLoader(dex, opt, null, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (!name.startsWith("ai.appforge.mobile.core.")) return super.loadClass(name, resolve)
            synchronized(this) {
                findLoadedClass(name)?.let { return it }
                return try { findClass(name) } catch (e: ClassNotFoundException) { super.loadClass(name, resolve) }
            }
        }
    }

    private fun dir(a: Activity) = File(a.filesDir, "ota").apply { mkdirs() }
    private fun read(f: File, def: String = ""): String = try { if (f.exists()) f.readText().trim() else def } catch (e: Exception) { def }

    private fun bad(a: Activity): Set<Int> = read(File(dir(a), "bad.txt")).split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()

    private fun markBad(a: Activity, build: Int, why: String) {
        try {
            File(dir(a), "bad.txt").writeText((bad(a) + build).joinToString(","))
            File(dir(a), "core.jar").let { it.setWritable(true); it.delete() }
            File(dir(a), "build.txt").delete()
            File(dir(a), "trying.txt").delete()
        } catch (e: Exception) {
        }
        ShellInfo.note("❌ नया कोड #$build रद्द, पुराना ठीक कोड चलेगा: $why")
    }

    /** Creates the core: the OTA one when present and not known-bad, else the built-in. */
    fun create(a: Activity): CoreApi {
        val d = dir(a)
        // a new APK replaces the OTA code (the APK's own code is newer than anything downloaded before it)
        try {
            val vc = a.packageManager.getPackageInfo(a.packageName, 0).longVersionCode
            val seen = read(File(d, "apk.txt"), "0").toLongOrNull() ?: 0L
            if (seen != vc) {
                File(d, "core.jar").let { it.setWritable(true); it.delete() }
                File(d, "build.txt").delete(); File(d, "bad.txt").delete(); File(d, "trying.txt").delete()
                File(d, "apk.txt").writeText(vc.toString())
            }
        } catch (e: Exception) {
        }
        // the last launch of a new code never reached "stable": it crashed early
        val tried = read(File(d, "trying.txt")).toIntOrNull()
        if (tried != null) markBad(a, tried, "पिछली बार शुरू में ही टूटा")
        val build = read(File(d, "build.txt")).toIntOrNull() ?: 0
        val jar = File(d, "core.jar")
        if (build > 0 && jar.exists() && build !in bad(a)) {
            try {
                File(d, "trying.txt").writeText(build.toString())
                val opt = File(a.codeCacheDir, "ota").apply { mkdirs() }
                val cl = ChildFirst(jar.absolutePath, opt.absolutePath, Shell::class.java.classLoader!!)
                val core = cl.loadClass(CORE_CLASS).getConstructor(Activity::class.java).newInstance(a) as CoreApi
                ShellInfo.source = "डाउनलोड हुआ कोड #$build"
                ShellInfo.build = build
                return core
            } catch (t: Throwable) {
                markBad(a, build, t.javaClass.simpleName + ": " + (t.message ?: "").take(120))
            }
        }
        ShellInfo.source = "APK में बंद कोड"
        ShellInfo.build = 0
        return Class.forName(CORE_CLASS).getConstructor(Activity::class.java).newInstance(a) as CoreApi
    }

    /** Called some seconds after a successful start: the downloaded code is now trusted. */
    fun confirm(a: Activity) {
        File(dir(a), "trying.txt").delete()
    }

    /** The code failed inside start(): never run it again. */
    fun failed(a: Activity, t: Throwable) {
        val b = ShellInfo.build
        if (b > 0) markBad(a, b, "start: " + t.javaClass.simpleName + " " + (t.message ?: "").take(100))
        else ShellInfo.note("❌ बंद कोड में गड़बड़ी: " + t.javaClass.simpleName + " " + (t.message ?: "").take(120))
    }

    private fun get(url: String, limit: Int): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 10000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", "AppForgeShell/1")
            if (c.responseCode != 200) return null
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            c.inputStream.use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > limit) return null
                }
            }
            out.toByteArray()
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Background: newer verified code on GitHub? Downloads it and restarts the screen on it. */
    @Volatile private var checkingNow = false   // 2.21.1: two checks at once downloaded the same code twice and the 2nd restart looked like a crash

    fun check(a: Activity, manual: Boolean) {
        if (checkingNow) return
        checkingNow = true
        Thread {
            try {
                ShellInfo.checking = "देख रहा है…"
                val m = get(BASE + "manifest.json?t=" + System.currentTimeMillis() / 60000, 20000)
                if (m == null) { ShellInfo.checking = "GitHub से नहीं जुड़ा"; return@Thread }
                val o = JSONObject(String(m, Charsets.UTF_8))
                val core = o.getInt("core")
                val want = o.getString("sha256").lowercase()
                if (o.optInt("min_shell", 1) > ShellInfo.SHELL_API) { ShellInfo.checking = "नया कोड नई APK माँगता है"; ShellInfo.note("ℹ नया कोड #$core के लिए नई APK चाहिए"); return@Thread }
                if (core <= ShellInfo.build || core in bad(a)) { ShellInfo.checking = "नया कोड नहीं (अभी #" + ShellInfo.build + ")"; return@Thread }
                val jar = get(BASE + o.getString("file"), MAX_BYTES)
                if (jar == null) { ShellInfo.checking = "कोड उतरा नहीं"; ShellInfo.note("⚠ कोड #$core उतरा नहीं"); return@Thread }
                if (sha256(jar) != want) { ShellInfo.checking = "हिसाब-जाँच (SHA) मेल नहीं खाई"; ShellInfo.note("❌ कोड #$core की हिसाब-जाँच मेल नहीं खाई: इस्तेमाल नहीं किया"); return@Thread }
                val d = dir(a)
                val tmp = File(d, "core.tmp")
                tmp.writeBytes(jar)
                val f = File(d, "core.jar")
                f.setWritable(true); f.delete()
                if (!tmp.renameTo(f)) { ShellInfo.checking = "फ़ाइल रखी नहीं जा सकी"; return@Thread }
                f.setReadOnly()
                File(d, "trying.txt").delete()   // the code that was running is fine; do not blame the new one
                File(d, "build.txt").writeText(core.toString())
                ShellInfo.note("✅ नया कोड #$core उतरा और जाँचा गया (" + o.optString("version") + ")")
                ShellInfo.checking = "नया कोड #$core तैयार"
                a.runOnUiThread { a.recreate() }
            } catch (e: Exception) {
                ShellInfo.checking = "जाँच में गड़बड़ी: " + e.javaClass.simpleName
            } finally { checkingNow = false }
        }.start()
    }
}
