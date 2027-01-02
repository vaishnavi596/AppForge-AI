package ai.appforge.mobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/** The frozen shell. Everything the owner sees lives in ai.appforge.mobile.core (downloaded from GitHub or built in). */
class MainActivity : Activity() {
    private var core: CoreApi? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShellInfo.init(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 77)   // 2.19.0: only for the small "AI is working" notification
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            ShellInfo.note("💥 ऐप टूटा: " + e.javaClass.simpleName + " " + (e.message ?: "").take(160))
            prev?.uncaughtException(t, e)
        }
        ShellInfo.checkNow = { Shell.check(this, true) }
        var c = Shell.create(this)
        try {
            c.start()
        } catch (t: Throwable) {
            Shell.failed(this, t)
            c = Shell.create(this)   // the built-in code
            c.start()
        }
        core = c
        deliver(intent)
        Handler(Looper.getMainLooper()).postDelayed({ Shell.confirm(this) }, 6000)
        Shell.check(this, false)
    }

    /** shell v2: a shared text / file reaches the app inside. The core method is looked up by name, so an older core
     *  without it simply ignores the share (no crash), and a newer core needs no new APK to handle it better. */
    private fun deliver(i: Intent?) {
        if (i == null || i.action != Intent.ACTION_SEND) return
        val c = core ?: return
        try { c.javaClass.getMethod("onIntent", Intent::class.java).invoke(c, i) }
        catch (e: NoSuchMethodException) { ShellInfo.note("ℹ शेयर आया, पर यह कोड अभी उसे नहीं लेता") }
        catch (t: Throwable) { ShellInfo.note("⚠ शेयर: " + (t.cause ?: t).javaClass.simpleName) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        deliver(intent)
    }

    @Deprecated("plain Activity back handling")
    override fun onBackPressed() {
        if (core?.onBack() == true) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    /** shell v3: the answer to the microphone question goes to the core by name (an older core simply does not have it). */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val c = core ?: return
        try { c.javaClass.getMethod("onPermission", Int::class.javaPrimitiveType, IntArray::class.java).invoke(c, requestCode, grantResults) }
        catch (e: NoSuchMethodException) { }
        catch (t: Throwable) { ShellInfo.note("⚠ इजाज़त: " + (t.cause ?: t).javaClass.simpleName) }
    }

    @Deprecated("plain Activity result handling")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        core?.onResult(requestCode, resultCode, data)
    }
}
