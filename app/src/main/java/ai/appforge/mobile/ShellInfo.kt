package ai.appforge.mobile

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the shell tells the app inside (and the doctor page): which code is running, and the error log. */
object ShellInfo {
    const val SHELL_API = 3   // 2: "Share → 4G AI" (core method onIntent, called by name); 3: microphone permission (core method onPermission, called by name)
    @Volatile var source: String = "APK में बंद कोड"
    @Volatile var build: Int = 0
    @Volatile var checking: String = ""
    @Volatile var checkNow: (() -> Unit)? = null
    private var file: File? = null

    fun init(c: Context) {
        file = File(c.filesDir, "doctor.log")
    }

    @Synchronized
    fun note(msg: String) {
        val f = file ?: return
        try {
            val line = SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(Date()) + "  " + msg.replace('\n', ' ').take(300) + "\n"
            var old = if (f.exists()) f.readText() else ""
            if (old.length > 8000) old = old.takeLast(6000)
            f.writeText(old + line)
        } catch (e: Exception) {
        }
    }

    fun log(): String = try { file?.takeIf { it.exists() }?.readText()?.trim() ?: "" } catch (e: Exception) { "" }

    fun clear() { try { file?.delete() } catch (e: Exception) { } }
}
