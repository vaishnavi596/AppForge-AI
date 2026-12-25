package ai.appforge.mobile.core

import android.content.SharedPreferences
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 2.72.3: carry the keys to a reinstalled app without typing them again.
 * One file on the phone itself, sealed with a password the user makes up (PBKDF2-SHA256 200k + AES-256-GCM).
 * It never goes to GitHub, a server, the chat or a log. A wrong password opens nothing and changes nothing.
 */
object KeyCarry {
    const val MAGIC = "AF4GKEY1"
    const val ITER = 200_000
    const val MIN_PASS = 8
    /** Plain settings that make a sign-in work again (no secrets): the BOT KING server address and the chosen project. */
    val EXTRA_PREFS = listOf("bk_server", "selected_project")
    val NAMES = mapOf("nvidia" to "NVIDIA", "gemini" to "Gemini", "claude" to "Claude", "groq" to "Groq", "openrouter" to "OpenRouter", "github" to "GitHub", "botking" to "BOT KING लॉगिन")

    private fun derive(pass: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(pass, salt, ITER, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    fun seal(data: Map<String, String>, pass: CharArray, rnd: SecureRandom = SecureRandom()): ByteArray {
        require(pass.size >= MIN_PASS)
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(pass, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC.toByteArray())
        val body = c.doFinal(JSONObject(data as Map<*, *>).toString().toByteArray(Charsets.UTF_8))
        return MAGIC.toByteArray() + salt + iv + body
    }

    /** null = not our file, or the wrong password. */
    fun open(blob: ByteArray, pass: CharArray): Map<String, String>? {
        val m = MAGIC.toByteArray()
        if (blob.size < m.size + 28 + 16 || !blob.copyOfRange(0, m.size).contentEquals(m)) return null
        val salt = blob.copyOfRange(m.size, m.size + 16)
        val iv = blob.copyOfRange(m.size + 16, m.size + 28)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, derive(pass, salt), GCMParameterSpec(128, iv))
            c.updateAAD(m)
            val o = JSONObject(String(c.doFinal(blob.copyOfRange(m.size + 28, blob.size)), Charsets.UTF_8))
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) { null }
    }

    /** "s:<name>" for every key in the phone's lock, "p:<pref>" for the plain sign-in settings. */
    fun collect(prefs: SharedPreferences, get: (String) -> String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        prefs.all.keys.filter { it.startsWith("secret_") }.sorted().forEach { k ->
            val n = k.removePrefix("secret_"); val v = get(n); if (!v.isNullOrBlank()) out["s:$n"] = v
        }
        EXTRA_PREFS.forEach { p -> prefs.getString(p, null)?.takeIf { it.isNotBlank() }?.let { out["p:$p"] = it } }
        return out
    }

    /** Puts everything back; returns the key names (never values). */
    fun apply(data: Map<String, String>, prefs: SharedPreferences, put: (String, String) -> Unit): List<String> {
        val names = ArrayList<String>()
        val e = prefs.edit()
        data.forEach { (k, v) ->
            when {
                k.startsWith("s:") -> { val n = k.removePrefix("s:"); put(n, v); names.add(NAMES[n] ?: n) }
                k.startsWith("p:") && k.removePrefix("p:") in EXTRA_PREFS -> e.putString(k.removePrefix("p:"), v)
            }
        }
        e.apply()
        return names
    }

    /** Writes the sealed file into the phone's Download folder (Android 10+, no permission needed); it stays after the app is removed. */
    fun writeDownload(cr: android.content.ContentResolver, name: String, blob: ByteArray): android.net.Uri {
        val cv = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download")
        }
        val uri = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("no file")
        cr.openOutputStream(uri)!!.use { it.write(blob) }
        return uri
    }

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "4G-AI-chabiyan-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date(now)) + ".4gkeys"
}
