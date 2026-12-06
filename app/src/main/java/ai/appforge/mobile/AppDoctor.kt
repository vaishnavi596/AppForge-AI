package ai.appforge.mobile

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/**
 * Local, privacy-conscious diagnostics for the Android client.
 * Captures uncaught app crashes and creates a report the owner can copy.
 * It does not read other apps, device-wide logs, credentials, or server logs.
 */
object AppDoctor {
    private const val CRASH_FILE = "appforge-last-crash.txt"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        synchronized(this) {
            if (installed) return
            installed = true
            val appContext = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val trace = StringWriter().also { writer ->
                        throwable.printStackTrace(PrintWriter(writer))
                    }.toString()
                    val crash = buildString {
                        appendLine("Captured: \${timestamp()}")
                        appendLine("Thread: \${thread.name}")
                        appendLine("Exception: \${throwable.javaClass.name}")
                        appendLine(sanitize(trace))
                    }
                    File(appContext.filesDir, CRASH_FILE).writeText(crash.take(12000))
                }
                if (previous != null) {
                    previous.uncaughtException(thread, throwable)
                } else {
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            }
        }
    }

    fun buildReport(context: Context, selectedProject: String, projectCount: Int): String {
        val appContext = context.applicationContext
        val storageOk = runCatching {
            val probe = File(appContext.filesDir, "doctor-check.tmp")
            probe.writeText("ok")
            val readable = probe.readText() == "ok"
            probe.delete()
            readable
        }.getOrDefault(false)
        val preferencesOk = runCatching {
            appContext.getSharedPreferences("appforge_owner", Context.MODE_PRIVATE)
                .getString("selected_project", null) != null
        }.getOrDefault(false)
        val projectDataOk = selectedProject.isNotBlank() && projectCount > 0
        val packageInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        val versionName = packageInfo?.versionName ?: "unknown"
        val crashFile = File(appContext.filesDir, CRASH_FILE)
        val crashText = runCatching { if (crashFile.isFile) crashFile.readText() else "" }
            .getOrDefault("")
        val checks = listOf(
            "App package metadata" to (packageInfo != null),
            "Internal storage read/write" to storageOk,
            "Owner preferences readable" to preferencesOk,
            "Selected project data" to projectDataOk
        )
        val allOk = checks.all { it.second }

        return buildString {
            appendLine("APPFORGE AI — APP DOCTOR REPORT")
            appendLine("Generated: \${timestamp()}")
            appendLine("App version: $versionName")
            appendLine("Package: \${appContext.packageName}")
            appendLine("Android: \${Build.VERSION.RELEASE} (SDK \${Build.VERSION.SDK_INT})")
            appendLine("Selected project: \${sanitize(selectedProject)}")
            appendLine("Saved project count: $projectCount")
            appendLine()
            appendLine("LOCAL HEALTH: \${if (allOk) "PASS" else "NEEDS ATTENTION"}")
            checks.forEach { (name, ok) ->
                appendLine("\${if (ok) "PASS" else "FAIL"} — $name")
            }
            appendLine()
            appendLine("LATEST CAPTURED APP CRASH:")
            if (crashText.isBlank()) {
                appendLine("No uncaught app crash has been captured.")
            } else {
                appendLine(sanitize(crashText).take(12000))
            }
            appendLine()
            appendLine("KNOWN LIMITS:")
            appendLine("- This report checks this AppForge Android app only.")
            appendLine("- It cannot read Android-wide logcat, other apps, backend/server logs, or remote API health.")
            appendLine("- It does not collect passwords, API keys, access tokens, or private credentials.")
            appendLine("Please copy this report and send it to support for review.")
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())

    private fun sanitize(value: String): String {
        val credentialPattern = Regex(
            "(?i)(access[-_ ]?token|refresh[-_ ]?token|api[-_ ]?key|client[-_ ]?secret|password|authorization)\\\\s*[:=]\\\\s*[^\\\\s,;]+"
        )
        return value
            .replace(credentialPattern, "\$1=[REDACTED]")
            .replace(Regex("(?i)Bearer\\\\s+[^\\\\s,;]+"), "Bearer [REDACTED]")
    }
}
