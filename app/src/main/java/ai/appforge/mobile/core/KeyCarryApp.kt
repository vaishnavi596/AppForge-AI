package ai.appforge.mobile.core

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.text.InputType
import android.widget.LinearLayout
import ai.appforge.mobile.core.AppCore.Companion.GOLD
import ai.appforge.mobile.core.AppCore.Companion.MUTED

/** 2.72.3: the two buttons, "चाबियाँ साथ ले जाएँ" (make the sealed file in Download) and "चाबियाँ वापस लाएँ" (pick it, type the password). */
internal fun AppCore.keyCarryCard() {
    val c = card()
    c.addView(label("🔐 नया ऐप लगाने से पहले: चाबियाँ एक फ़ाइल में ले जाएँ", 13f, GOLD, true))
    c.addView(label("फ़ाइल फ़ोन के Download फ़ोल्डर में बनती है और आपके बनाए पासवर्ड से बंद रहती है। वह GitHub, सर्वर या चैट में कभी नहीं जाती। नए ऐप में 'चाबियाँ वापस लाएँ' दबाकर वही पासवर्ड डालें, तो सारी चाबियाँ और BOT KING लॉगिन लौट आते हैं, और GitHub चाबी से याद, चैट और सेटिंग भी।", 11f, MUTED))
    c.addView(row(action("🔐 चाबियाँ साथ ले जाएँ", true) { keyExportDialog() }, action("🔓 चाबियाँ वापस लाएँ") { keyImportPick() }))
    content.addView(c)
}

private fun AppCore.passBox(vararg hints: String): Pair<LinearLayout, List<android.widget.EditText>> {
    val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(16), dp(8), dp(16), 0)
    val fs = hints.map { h -> field(h).also { it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; box.addView(it) } }
    return box to fs
}

internal fun AppCore.keyExportDialog() {
    val data = KeyCarry.collect(prefs) { secrets.get(it) }
    if (data.keys.none { it.startsWith("s:") }) { toast("ऐप में अभी कोई चाबी सेव नहीं है"); return }
    if (Build.VERSION.SDK_INT < 29) { toast("इस फ़ोन पर फ़ाइल नहीं बन सकती (Android 10 या नया चाहिए)"); return }
    val (box, fs) = passBox("नया पासवर्ड (कम से कम ${KeyCarry.MIN_PASS} अक्षर)", "वही पासवर्ड दोबारा")
    AlertDialog.Builder(this).setTitle("चाबियाँ साथ ले जाएँ").setMessage("यह पासवर्ड कहीं लिख लें। इसके बिना फ़ाइल नहीं खुलेगी, और ऐप इसे कहीं नहीं रखता।").setView(box)
        .setNegativeButton("रद्द", null).setPositiveButton("फ़ाइल बनाएँ") { _, _ ->
            val p1 = fs[0].text.toString(); val p2 = fs[1].text.toString()
            fs.forEach { it.setText("") }
            if (p1.length < KeyCarry.MIN_PASS) { toast("पासवर्ड कम से कम ${KeyCarry.MIN_PASS} अक्षर का हो"); return@setPositiveButton }
            if (p1 != p2) { toast("दोनों पासवर्ड एक जैसे नहीं"); return@setPositiveButton }
            toast("फ़ाइल बना रहा…")
            Thread {
                val msg = try {
                    val blob = KeyCarry.seal(data, p1.toCharArray())
                    val name = KeyCarry.fileName()
                    KeyCarry.writeDownload(contentResolver, name, blob)
                    val n = data.keys.filter { it.startsWith("s:") }.map { KeyCarry.NAMES[it.removePrefix("s:")] ?: it.removePrefix("s:") }
                    prefs.edit().putString("key_carry_at", name).apply()
                    "✓ फ़ाइल बनी: Download/$name\nइसमें: " + n.joinToString(", ")
                } catch (e: Exception) { "⚠ फ़ाइल नहीं बनी: " + e.javaClass.simpleName }
                runOnUiThread { AlertDialog.Builder(this).setTitle("चाबियाँ साथ ले जाएँ").setMessage(msg).setPositiveButton("ठीक", null).show(); try { renderSettings("keys") } catch (e: Exception) { } }
            }.start()
        }.show()
}

internal fun AppCore.keyImportPick() {
    try {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        @Suppress("DEPRECATION")
        startActivityForResult(i, keyFileRequest)
    } catch (e: Exception) { toast("फ़ाइल चुनने की सुविधा नहीं मिली") }
}

internal fun AppCore.keyImportFile(data: Intent?) {
    val uri: Uri = data?.data ?: return
    val blob = try { contentResolver.openInputStream(uri)!!.use { it.readBytes() } } catch (e: Exception) { toast("फ़ाइल नहीं पढ़ी गई"); return }
    if (blob.size > 200_000 || !String(blob.copyOfRange(0, minOf(8, blob.size))).startsWith(KeyCarry.MAGIC)) { toast("यह 4G AI की चाबियों वाली फ़ाइल नहीं है"); return }
    val (box, fs) = passBox("फ़ाइल बनाते समय वाला पासवर्ड")
    AlertDialog.Builder(this).setTitle("चाबियाँ वापस लाएँ").setView(box).setNegativeButton("रद्द", null).setPositiveButton("खोलें") { _, _ ->
        val p = fs[0].text.toString(); fs[0].setText("")
        toast("खोल रहा…")
        Thread {
            val map = KeyCarry.open(blob, p.toCharArray())
            runOnUiThread {
                if (map == null) { toast("पासवर्ड ग़लत है, कुछ नहीं बदला"); return@runOnUiThread }
                val names = KeyCarry.apply(map, prefs) { n, v -> secrets.put(n, v) }
                secrets.get("github")?.takeIf { it.isNotBlank() }?.let { afterGithubKey(it) }
                try { renderSettings("keys") } catch (e: Exception) { }
                AlertDialog.Builder(this).setTitle("✓ चाबियाँ लौट आईं").setMessage(names.joinToString(", ") + (if (secrets.has("github")) "\n\nGitHub चाबी से याद, चैट और सेटिंग भी लौट रहे हैं।" else "") + "\n\nफ़ाइल का काम हो गया। उसे फ़ोन से हटा दूँ?")
                    .setNegativeButton("रहने दें", null)
                    .setPositiveButton("हटाएँ") { _, _ -> val ok = try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (e: Exception) { false }
                        toast(if (ok) "फ़ाइल हटा दी" else "फ़ाइल यहाँ से नहीं हटी: Files ऐप → Download से हटा दें") }.show()
            }
        }.start()
    }.show()
}
