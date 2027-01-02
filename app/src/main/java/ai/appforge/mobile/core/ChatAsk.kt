package ai.appforge.mobile.core

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import ai.appforge.mobile.CoreApi
import ai.appforge.mobile.ShellInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import ai.appforge.mobile.core.AppCore.Msg
import ai.appforge.mobile.core.AppCore.Companion.VERSION
import ai.appforge.mobile.core.AppCore.Companion.BG
import ai.appforge.mobile.core.AppCore.Companion.PANEL
import ai.appforge.mobile.core.AppCore.Companion.PANEL2
import ai.appforge.mobile.core.AppCore.Companion.GOLD
import ai.appforge.mobile.core.AppCore.Companion.TEXT
import ai.appforge.mobile.core.AppCore.Companion.MUTED
import ai.appforge.mobile.core.AppCore.Companion.GREEN
import ai.appforge.mobile.core.AppCore.Companion.RED

// 2.41.0: part of AppCore, moved into its own file so each file stays small enough for the app to read and change itself.

internal fun AppCore.send() {
    val input = chatInput ?: return
    val text = input.text.toString().trim()
    if ((text.isEmpty() && pendingImg == null && pendingDoc == null && pendingPdf == null) || busy) return
    input.setText("")
    killAsks()   // 2.73.2: any answer, pressed or typed, ends the old question's buttons
    sendVoice = if (voiceBox != null && voiceBox == text && voiceGuesses.isNotEmpty()) voiceGuesses else null   // 2.73.1: dictated and sent as it was
    voiceBox?.let { vb ->   // 2.73.1: the owner fixed a word the voice wrote: remember the pair (same word memory, "शब्द-याद")
        voiceBox = null; voiceGuesses = emptyList()
        Awaaz.edit(vb, text)?.let { (heard, meant) -> Samjho.load(prefs); Samjho.learn(heard, meant, kind = "v"); Samjho.save(prefs); toast("🎤 याद रखा: '" + heard + "' → '" + meant + "' (शब्द-याद में दिखेगा)") }
    }
    val doc = pendingDoc
    if (doc != null) {   // 2.41.0: a text / code / CSV file is attached: its text goes with the question (long files are read in pieces)
        pendingDoc = null
        input.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"
        val meta = pendingMeta; pendingMeta = ""
        keepLastDoc(doc.first, doc.second, meta)   // 2.45.0: later questions can still search this file (tool "file")
        add(Msg("user", "📎 " + doc.first + (if (text.isNotEmpty()) "\n" + text else "")))
        askAi((text.ifBlank { "इस फ़ाइल को पढ़कर बताइए: यह क्या है, मुख्य बातें, आँकड़े, और कोई ग़लती या ज़रूरी काम" }) + "\n\n[फ़ाइल: " + doc.first + "]\n" + (if (meta.isNotBlank()) meta + "\n\n" else "") + doc.second)
        return
    }
    val pdf = pendingPdf
    if (pdf != null) { pendingPdf = null; input.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"; add(Msg("user", "📄 PDF (" + pdf.size + " पन्ने) " + text)); runPdfJob(text, pdf); return }
    val img = pendingImg
    if (img != null) {   // 2.27.0: a picture is attached -> Gemini reads it, then the question goes the normal strict way
        pendingImg = null
        input.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"
        add(Msg("user", "🖼 (तस्वीर जुड़ी) " + text))
        val meta = pendingMeta; pendingMeta = ""
        runImageJob(if (meta.isNotBlank()) (text.ifBlank { "इस तस्वीर में क्या है?" }) + "\n\n" + meta else text, img)   // 2.45.0: photo details go with it
        return
    }
    add(Msg("user", text))
    if (Cmd.wf(text) == null && Cmd.drawAsk(text)) { runGenJob(text.trim().trimEnd('।', '.', '?', ' ')); return }   // 2.30.0: "एक car का चित्र बनाओ तो" works too
    // 2.73.0: word memory ("शब्द-याद", "शब्द-याद हटाओ 3"), and a "मैंने यह समझा" card that waits for हाँ / नहीं / "नहीं, …"
    Samjho.memAsk(text)?.let { (_, n) ->
        Samjho.load(prefs)
        if (n != null) { val ok = Samjho.forget(n); Samjho.save(prefs); add(Msg("model", (if (ok) "हटा दिया।\n\n" else "इस नंबर की कोई सिखाई बात नहीं है।\n\n") + Samjho.memText(), "info")) }
        else add(Msg("model", Samjho.memText(), "info"))
        return
    }
    run {   // 2.74.0: BOT KING jobs on GitHub (phone may be off): on/off, and "रोक दो" for the running one
        val t2 = text.trim('।', '.', ' ', '?', '!')
        when {
            Regex("^(?:GitHub|गिटहब|गिटहब) पर काम (?:चालू|शुरू)(?: करो)?$", RegexOption.IGNORE_CASE).matches(t2) -> {
                GhJob.setOn(prefs, true)
                add(Msg("model", "✓ अब BOT KING, 4G AI और TV के बदलाव GitHub पर चलेंगे: भेजने के बाद आप फ़ोन बंद कर सकते हैं, नतीजा ऐप खोलने पर मिलेगा।\nफिर से फ़ोन पर चलाना हो तो लिखें: GitHub पर काम बंद", "info")); return
            }
            Regex("^(?:GitHub|गिटहब) पर काम बंद(?: करो)?$", RegexOption.IGNORE_CASE).matches(t2) -> {
                GhJob.setOn(prefs, false)
                add(Msg("model", "✓ अब बदलाव पहले की तरह फ़ोन पर चलेंगे (फ़ोन खुला रहना चाहिए)। वापस GitHub पर: GitHub पर काम चालू", "info")); return
            }
            Regex("^होम (?:का )?रंग (हल्का|गहरा)$").matches(t2) -> {   // 2.75.0: the two colour sets
                val light = t2.contains("हल्का")
                prefs.edit().putString("home_look", if (light) "light" else "dark").apply()
                add(Msg("model", "✓ होम और GitHub पट्टी अब " + (if (light) "हल्के" else "गहरे") + " रंग में। होम खोलकर देखें।", "info")); return
            }
            Regex("^(?:GitHub|गिटहब) (?:काम-)?चाबी (?:जाँचो|जांचो|जाँच)$", RegexOption.IGNORE_CASE).matches(t2) -> {   // 2.75.0
                val g2 = secrets.get("github") ?: ""
                Thread { val r = try { GhJob.keyCheck(g2, prefs) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")) }; if (r.startsWith("🔑")) ghJobWatch(g2) }.start()
                return
            }
            Regex("^(?:GitHub|गिटहब) काम फिर करो$", RegexOption.IGNORE_CASE).matches(t2) -> {
                val g2 = secrets.get("github") ?: ""
                Thread { val r = try { GhJob.again(g2, prefs) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")); ghStripRefresh() }; if (r.startsWith("☁")) ghJobWatch(g2) }.start()
                return
            }
            Regex("^(?:GitHub|गिटहब) (?:काम सूची|के काम|पिछले काम)$", RegexOption.IGNORE_CASE).matches(t2) -> {
                val g2 = secrets.get("github") ?: ""
                Thread { val r = try { GhJob.history(g2) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")) } }.start()
                return
            }
            Regex("^(?:GitHub|गिटहब) (?:काम-)?चाबी की तारीख़? (\\d{4}-\\d{2}-\\d{2})$", RegexOption.IGNORE_CASE).matches(t2) -> {
                val d = Regex("(\\d{4}-\\d{2}-\\d{2})").find(t2)!!.value
                prefs.edit().putString(GhJob.KEY_EXP, d).remove("ghjob_exp_told").apply()
                add(Msg("model", "✓ याद रखा: GitHub काम-चाबी $d को ख़त्म होगी। 7 दिन पहले से रोज़ एक बार याद दिलाऊँगा।", "info")); return
            }
            GhJob.current(prefs) != null && Regex("^(?:रोक दो|रोको|रोकें|stop)$", RegexOption.IGNORE_CASE).matches(t2) -> {
                val g2 = secrets.get("github") ?: ""
                Thread { val r = try { GhJob.cancel(g2, prefs) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")); ghStripRefresh() } }.start()
                return
            }
        }
    }
    // 2.79.0: hearing and understanding commands
    val tc = text.trim('।', '.', ' ', '?', '!')
    if (Regex("^(?:सुनने की परख|सुनने की जाँच|सुनना परखो)$").matches(tc)) { parakhStart(); return }
    if (Regex("^(?:काम-सूची|काम सूची|चल रहे काम|GitHub काम|गिटहब काम)$", RegexOption.IGNORE_CASE).matches(tc)) {   // 2.80.0
        val g2 = secrets.get("github") ?: ""
        Thread { val r = try { GhJob.listText(g2, prefs) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")) } }.start()
        return
    }
    if (Regex("^(?:समझ की परख|समझ की जाँच|समझ परखो)$").matches(tc)) { samajhParakh(); return }
    if (Regex("^(?:नया|पुराना) सुनना(?: चालू| बंद)?$").matches(tc)) {
        val on = tc.startsWith("नया") != tc.endsWith("बंद"); prefs.edit().putBoolean("hear_gemini", on).apply()
        add(Msg("model", if (on) "✓ 🎤 अब आपकी आवाज़ Gemini सुनेगा। फ़ोन वाला पुराना तरीक़ा: 🎤 को देर तक दबाएँ।" else "✓ 🎤 अब फ़ोन वाला पुराना सुनना चलेगा। वापस: नया सुनना", "info")); return
    }
    if (Regex("^(?:पढ़कर समझना|समझ) (?:चालू|बंद)$").matches(tc)) {
        val on = tc.endsWith("चालू"); prefs.edit().putBoolean("samajh_on", on).apply()
        add(Msg("model", if (on) "✓ अब हर संदेश पिछली बात के साथ पढ़कर समझूँगा।" else "✓ पढ़कर समझना बंद: संदेश पहले की तरह तय शब्दों से छँटेंगे। वापस: समझ चालू", "info")); return
    }
    // 2.79.0: the answer to one short question (often what a word means): kept in the word memory, then the first message goes on with it
    val pc = pendingClarify
    if (pc != null) {
        pendingClarify = null
        if (pc.second.isNotBlank() && text.trim().length in 2..200) { Samjho.load(prefs); Samjho.learn(pc.second, text.trim()); Samjho.save(prefs) }
        val both = pc.first + "\n(मालिक ने बताया: " + text.trim() + ")"
        if (readOn(both)) readFirst(both) else sendOn(both, null)
        return
    }
    if (readOn(text)) { readFirst(text); return }
    sendOn(text, null)
}

internal fun AppCore.readOn(text: String): Boolean = prefs.getBoolean("samajh_on", true) && (secrets.get("gemini") ?: "").isNotBlank() && Samajh.worth(text)

/** 2.79.0: what is waiting right now, in a few words (the card, a change, the AI's last proposal or answer). */
internal fun AppCore.openWork(): String {
    val o = ArrayList<String>()
    pendingIntent?.let { o.add("'मैंने यह समझा' कार्ड हाँ/नहीं के इंतज़ार में: " + it.second.want.ifBlank { it.first }.take(200)) }
    pendingWork?.let { o.add("बदलाव हाँ के इंतज़ार में (" + it.first + "): " + it.second.lines().first().take(200)) }
    SelfEdit.pending?.let { o.add("एक बना बदलाव 'लगाओ' के इंतज़ार में: " + it.summary.lines().first().take(120)) }
    val last = chat.dropLast(1).lastOrNull { it.role == "model" }
    if (last != null) { val pr = if (last.src == "ai") Brain.proposalOf(last.text) else null
        o.add(if (pr != null) "AI का पिछला प्रस्ताव: " + pr.second.lines().first().take(200) else "ऐप का पिछला जवाब: " + last.text.replace("\n", " ").take(240)) }
    return o.joinToString(" | ")
}

/** 2.79.0: one model reads the message with the talk and the open work, then the old path goes on with what it understood. */
internal fun AppCore.readFirst(text: String) {
    busy = true
    chatInput?.hint = "🧠 समझ रहा हूँ…"
    val recent = chat.dropLast(1).takeLast(8).filter { it.role == "user" || it.role == "model" }.map { (if (it.role == "user") "मालिक: " else "AI: ") + it.text }
    val open = openWork()
    Samjho.load(prefs)
    val hints = Samjho.hints(text, 6)
    val mem = try { notebook.relevant(text, 3).map { it.q.take(80) + ": " + it.a.take(120) } } catch (e: Exception) { emptyList() }
    val uns = heardUnsure; heardUnsure = emptyList()
    val key = secrets.get("gemini") ?: ""
    Thread {
        val r = try { samajhRead(key, Samajh.prompt(text, recent, open, hints, mem, uns)) } catch (e: Exception) { null }
        runOnUiThread { busy = false; chatInput?.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"; sendOn(text, r) }
    }.start()
}

internal fun samajhRead(key: String, prompt: String): Samajh.Read? {
    for (m in listOf("gemini-flash-lite-latest", "gemini-flash-lite-latest", AiClient.DEFAULT_MODEL)) {   // 2.79.1: a lost answer is asked once more
        val a = AiClient.geminiSys(key, prompt, Samajh.SYS, m, 0, 15000)
        val r = if (a.error == null) Samajh.parse(a.text) else null
        if (r != null) return r
    }
    return null
}

/** 2.79.0: the 20 real sentences, old sorting against the new reading, on the owner's phone with the owner's Gemini key. */
internal fun AppCore.samajhParakh() {
    val key = secrets.get("gemini") ?: ""
    if (key.isBlank()) { add(Msg("model", "समझ की परख के लिए Gemini चाबी चाहिए (सेटिंग → चाबियाँ → Gemini)।", "info")); return }
    add(Msg("model", "🧠 समझ की परख शुरू: आपके 20 असली वाक्य, हर एक पर पुराना और नया तरीक़ा। लगभग 2 मिनट लगेंगे (मुफ़्त सीमा बचाने को हर वाक्य के बीच 5 सेकंड)।", "info"))
    Thread {
        val rows = ArrayList<Triple<Samajh.Case, String, String>>()
        for (c in Samajh.TEST20) {
            val r = try { samajhRead(key, Samajh.prompt(c.said, if (c.before.isBlank()) emptyList() else listOf(c.before), if (c.open) c.before else "", emptyList(), emptyList(), emptyList())) } catch (e: Exception) { null }
            rows.add(Triple(c, Samajh.oldKind(c.said, c.open), r?.kind ?: "—"))
            val n = rows.size
            runOnUiThread { chatInput?.hint = "🧠 समझ की परख: 20 में से $n हुए…"; if (n % 5 == 0 && n < 20) toast("🧠 समझ की परख: 20 में से $n हुए") }   // 2.79.1: progress
            Thread.sleep(5000)
        }
        val t = Samajh.table(rows)
        runOnUiThread { chatInput?.hint = "यहाँ लिखें या 🎤 दबाकर बोलें…"; add(Msg("model", t, "info")); journalNote(t.lines().last().take(200)) }
    }.start()
}

internal fun AppCore.sendOn(text0: String, r: Samajh.Read?) {
    var text = text0
    if (r != null) {
        val hasOpen = pendingIntent != null || pendingWork != null
        val prevAns = chat.dropLast(1).lastOrNull { it.role == "model" && it.src == "ai" }
        val prop = prevAns?.let { Brain.proposalOf(it.text) }
        when (r.kind) {
            "ask" -> if (r.ask.isNotBlank()) { pendingClarify = text to r.word; add(Msg("model", r.ask, "info")); return }
            "yes" -> if (r.sure) { if (hasOpen) text = "हाँ" else if (prop != null) text = "इसको लागू करें" }
            "no" -> if (r.sure) {
                if (hasOpen) text = "नहीं"
                else { add(Msg("model", "ठीक है, यह अभी नहीं करूँगा। " + r.clean.take(160), "info")); try { notebook.add("मालिक का फ़ैसला: " + r.clean.take(60), r.clean.take(400)) } catch (e: Exception) { }; return }
            }
            "yes_with" -> {
                val cond = r.extra.ifBlank { r.clean }
                if (!r.sure && (hasOpen || prop != null)) {   // 2.79.1: not sure of the condition: one short question before any work
                    pendingClarify = text to ""
                    add(Msg("model", Plain.ask("क्या मैं ऐसे समझूँ: हाँ, पर " + cond.take(150) + "?", "✅ हाँ, ऐसे ही" to "हाँ, ऐसे ही", "✋ नहीं" to "नहीं"), "info"))
                    return
                }
                val pi0 = pendingIntent
                if (pi0 != null) { pendingIntent = null; runIntent(pi0.first + "\n(मालिक ने हाँ कहा, इस शर्त के साथ: " + cond + ")", pi0.first); return }
                val w0 = pendingWork
                if (w0 != null) { pendingWork = w0.first to (w0.second + "\n(मालिक की शर्त: " + cond + ")"); text = "हाँ" }
                else if (prop != null) {
                    val tgt = when (prop.first) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
                    pendingWork = prop.first to (prop.second + "\n(मालिक की शर्त: " + cond + ")")
                    add(Msg("model", Plain.ask("🛠 पिछला प्रस्ताव आपकी शर्त के साथ (" + Plain.name(tgt) + "):\n" + prop.second.lines().first().take(250) + "\nशर्त: " + cond.take(150) +
                        "\n\nअसली ऐप अभी नहीं बदलेगा: बदलाव अलग बनेगा, उसकी जाँच होगी, और आपके 'लगाओ' पर ही जुड़ेगा। शुरू करूँ?", "✅ हाँ, शुरू करो" to "हाँ", "✋ नहीं" to "नहीं"), "info"))
                    return
                }
            }
            "other" -> {
                if (pendingIntent != null) text = "नहीं, " + r.clean.ifBlank { text }
                else if (r.sure) {   // a correction of the last answer: remembered, then asked again with the real meaning
                    val lastQ = chat.dropLast(1).lastOrNull { it.role == "user" }?.text
                    if (lastQ != null && prevAns != null) {
                        Samjho.load(prefs); Samjho.learn(lastQ.take(200), r.clean.take(300)); Samjho.save(prefs)
                        askRest("मेरे पिछले सवाल ('" + lastQ.take(200) + "') का जवाब ठीक नहीं था। मेरा असली मतलब: " + r.clean + "\nअब इसी मतलब पर जवाब दें।")
                        return
                    }
                }
            }
            "work" -> if (r.sure && !hasOpen && (secrets.get("github") ?: "").isNotBlank() && intentKeys()) { val sv = sendVoice; sendVoice = null; runIntent(r.clean.ifBlank { text }, text, sv, direct = true); return }
        }
    }
    val talkOnly = r != null && r.sure && r.kind == "answer"   // a question is never taken as a change because of a word like "बदल"
    val pi = pendingIntent
    if (pi != null) {
        pendingIntent = null
        val t1 = text.trim('।', '.', ' ', '?', '!')
        if (pi.third == "card" && Cmd.yes(t1)) { startIntentWork(pi.second); return }
        val stopWord = Regex("^(?:नहीं|नही|ना|no|मत करो|रहने दो|छोड़ दो|छोड़ो|रद्द|रद्द करो|cancel)$", RegexOption.IGNORE_CASE).matches(t1)
        if (stopWord) {   // 2.73.2: say which thing was cancelled (the new job, not an old waiting change)
            SelfEdit.restore(prefs)
            val old = SelfEdit.pending
            val what = "'" + (pi.second.want.ifBlank { pi.first }).take(80) + "'"
            if (pi.third == "card" && Regex("^(?:नहीं|नही|ना|no)$", RegexOption.IGNORE_CASE).matches(t1)) {
                pendingIntent = Triple(pi.first, pi.second, "no")
                add(Msg("model", Plain.ask("ठीक है, यह नया काम ($what) शुरू नहीं किया, कुछ नहीं बदला।\nग़लत समझा था तो सही बात अपने शब्दों में लिख दें: मैं उसे याद रखूँगा और दोबारा समझूँगा।" +
                    (if (old != null) "\nपहले का एक बदलाव भी बाक़ी है: " + old.summary.lines().first().take(80) else ""),
                    *(listOf("✋ छोड़ दो" to "रहने दो") + (if (old != null) listOf("🗑 पुराना बदलाव हटाओ" to "रद्द") else emptyList())).toTypedArray()), "info"))
            } else add(Msg("model", Plain.ask("ठीक है, यह नया काम ($what) छोड़ दिया, कुछ नहीं बदला।" +
                    (if (old != null) "\nपहले का एक बदलाव अब भी बाक़ी है: " + old.summary.lines().first().take(80) + ". उसे भी हटाना हो तो नीचे दबाएँ।" else ""),
                    *(if (old != null) arrayOf("🗑 पुराना बदलाव हटाओ" to "रद्द") else emptyArray())), "info"))
            return
        }
        val corr = Regex("^(?:नहीं|नही|no)[,।.\\s]+(.{2,})$", RegexOption.IGNORE_CASE).find(t1)?.groupValues?.get(1)
            ?: if (pi.third == "no" || pi.third == "ask") t1 else null
        if (corr != null) {
            if (pi.third != "ask") { Samjho.load(prefs); Samjho.learn(pi.first, corr); Samjho.save(prefs) }
            runIntent(pi.first + "\n(मालिक ने और बताया: " + corr + ")", pi.first)
            return
        }
    }
    // 0a. 2.6: CI view, help pack, and a hint for loose "change yourself" talk
    val t0 = text.trim('।', '.', ' ', '?')
    if (Cmd.ciView(t0) || (Cmd.confirmCheck(t0) && chat.dropLast(1).takeLast(4).any { Regex("\\bCI\\b|workflow|वर्कफ़्लो|वर्कफ्लो|बिल्ड|build|गिटहब|github", RegexOption.IGNORE_CASE).containsMatchIn(it.text) })) {   // 2.50.0: plain "चेक कर लें" after a CI talk
        Thread { val r = try { CiStatus.report(secrets.get("github") ?: "") } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", r, "info")) } }.start()
        return
    }
    if (Cmd.helpPack(t0)) { copyHelpPack(); return }
    if (Cmd.revertAsk(text)) {   // 2.53.0: undo the last AI change
        val g = secrets.get("github") ?: ""
        if (g.isBlank()) { add(Msg("model", "वापस लेने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।", "info")); return }
        busy = true
        Thread { val r = try { FixAgent.revertLast(g) } catch (e: Exception) { "⚠ गड़बड़ी: " + e.javaClass.simpleName }
            if (r.startsWith("↩")) journalNote(r.lines().first().take(160))
            runOnUiThread { busy = false; add(Msg("model", r, "info")) } }.start()
        return
    }
    run {   // 2.51.0: "सुधार कर दो" / the owner's phone-only code -> apply the latest saved fix list (nothing goes to the chat AI)
        val code = secrets.get("fixcode") ?: ""
        val nums = Cmd.fixAsk(text, code) ?: return@run
        if (code.isNotBlank() && Cmd.norm(text).contains(Cmd.norm(code))) {   // the code itself is never kept in the chat history
            if (chat.isNotEmpty() && chat.last().role == "user") { chat[chat.size - 1] = Msg("user", "🔑 सुधार-कोड" + (if (nums.isNotEmpty()) " " + nums.joinToString(" ") else "")); saveChat() }
        }
        val l = savedLists().lastOrNull()
        if (l == null) { add(Msg("model", "लगाने के लिए कोई सहेजी सुधार-सूची नहीं मिली। पहले AI से सूची बनवाएँ (नंबर वाली), फिर 'सुधार कर दो' लिखें।", "info")); return }
        applyFixes(l, nums)
        return
    }
    if (AiList.isAsk(text)) { add(Msg("model", AiList.answer { !(secrets.get(it) ?: "").isBlank() }, "info")); return }   // 2.73.3
    if (workflowCommand(text)) return   // 2.41.0: start / re-run GitHub workflows
    if (Cmd.selfEdit(text) == null && Cmd.selfHint(text)) {
        add(Msg("model", "ऐप से अपना कोड बदलवाने के लिए शुरुआत में 'ऐप बदलो:' (4G AI), 'बॉट बदलो:' (BOT KING) या 'टीवी बदलो:' (TV ऐप) लिखें, जैसे:\nऐप बदलो: चैट के अक्षर बड़े करो\nबॉट बदलो: स्टॉप की सीमा बदलो\nCI देखने के लिए 'CI देखो' लिखें।", "info"))
        return
    }
    // 0. 2.5 self-edit commands
    val ghTok = secrets.get("github") ?: ""
    val selfReq = Cmd.selfEdit(text)   // 2.42.0: "ऐप बदलो: …", "app badlo …", "fix app: …"
    SelfEdit.restore(prefs)
    SelfEdit.groqKey = secrets.get("groq") ?: ""
    SelfEdit.orKey = secrets.get("openrouter") ?: ""   // 2.72.4: OpenRouter's free models write code after Groq   // 2.72.4: Groq writes code when NVIDIA fails
    val selfTarget = when (selfReq?.first) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
    val selfCmd = if (SelfEdit.pending != null || FixAgent.held() != null) Cmd.selfFollow(text) else null   // 2.60.0: a held GitHub fix answers "लगाओ" too
    if (selfReq != null || selfCmd != null) {
        if (selfReq != null) {   // 2.15: same status strip, stop button and resume as the normal chat
            runSelfJob(text) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", selfReq.second, selfTarget) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(200)) } }
            return
        }
        busy = true
        Thread {
            val r = try {
                when {
                    selfCmd == "check" && SelfEdit.pending == null -> FixAgent.held()?.let { Plain.ask(Plain.more("⏸ एक सुधार रुका हुआ है: " + it.optString("summary") + "\nक्यों रुका: " + it.optString("why"), "शाखा " + it.optString("branch")), "✅ लगाओ" to "लगाओ", "🗑 हटाओ" to "रद्द") } ?: "कोई रुका सुधार नहीं"
                    selfCmd == "check" -> SelfEdit.check(ghTok)
                    selfCmd == "apply" -> if (FixAgent.held() != null) FixAgent.applyHeld(ghTok) else SelfEdit.apply(ghTok)   // 2.60.0: a held GitHub fix first
                    SelfEdit.pending == null && FixAgent.held() != null -> { val b = FixAgent.held()?.optString("branch").orEmpty(); FixAgent.dropHeld(); if (b.startsWith("self/")) SelfEdit.call("DELETE", "https://api.github.com/repos/" + FixAgent.REPO + "/git/refs/heads/" + b, ghTok); "🗑 रुका सुधार नहीं लगाया, हटा दिया" }
                    else -> SelfEdit.discard(ghTok)
                }
            } catch (e: Exception) { "⚠ गड़बड़ी: " + e.javaClass.simpleName }
            if (selfCmd == "apply" && !r.startsWith("⚠")) journalNote("अपना बदलाव लगाया: " + r.lines().firstOrNull().orEmpty().take(160))
            runOnUiThread {
                busy = false; add(Msg("model", r, "info"))
                if ((selfCmd == "apply" || selfCmd == "discard") && SelfEdit.pending == null) SelfEdit.takeQueued()?.let { (q, qt) ->   // 2.73.1: the job said yes to before goes on
                    add(Msg("model", "▶ अब आपका पिछला काम शुरू कर रहा: " + q.lines().first().take(160), "info"))
                    runSelfJob(q) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", q, qt) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(160)) } }
                }
            }
        }.start()
        return
    }
    // 2.73.0: plain spoken words -> "मैंने यह समझा: … शुरू करूँ?" before any code work (a plain question goes on as a question)
    val sv = sendVoice; sendVoice = null
    if (!talkOnly && pendingWork == null && (Samjho.workish(text) || (sv != null && sv.any { Samjho.workish(it) })) && ghTok.isNotBlank() && intentKeys()) { runIntent(text, text, sv); return }
    // 0b. 2.45.0: a change asked in plain words ("5 नंबर वाला सुधार लगा दो") -> one line of what will change, then the owner's yes
    val work = pendingWork
    if (work != null) {
        pendingWork = null
        if (Regex("^(?:नहीं|नही|ना|no|मत करो|रहने दो|छोड़ दो|रद्द)$", RegexOption.IGNORE_CASE).matches(t0)) { add(Msg("model", "ठीक है, यह काम शुरू नहीं किया, कुछ नहीं बदला।", "info")); return }   // 2.73.2
        if (Cmd.yes(t0)) {
            val tgt = when (work.first) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
            runSelfJob(text) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", work.second, tgt) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(200)) } }
            return
        }
    }
    if (!talkOnly && pendingWork == null && Cmd.confirmDo(t0)) {   // 2.50.0: "ठीक है, लगा दें" / "इसको लागू करें" = go ahead with what the AI's LAST answer proposed
        val prevAns = chat.dropLast(1).lastOrNull { it.role == "model" && it.src == "ai" }
        val prop = prevAns?.let { Brain.proposalOf(it.text) }
        if (prop != null) {
            if (ghTok.isBlank()) { add(Msg("model", "यह बदलाव करने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।", "info")); return }
            val tgt = when (prop.first) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
            if (prop.third) {   // the AI named one of the app's own commands: run it
                runSelfJob(text) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", prop.second, tgt) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(200)) } }
                return
            }
            pendingWork = prop.first to prop.second   // a guess from plain words: say what will change, and wait for one more "हाँ"
            add(Msg("model", Plain.ask("🛠 मैंने पिछले जवाब से यह काम समझा (" + Plain.name(tgt) + "):\n" + prop.second.lines().first().take(300) +
                "\n\nअसली ऐप अभी नहीं बदलेगा: बदलाव अलग बनेगा, उसकी जाँच होगी, और आपके 'लगाओ' पर ही जुड़ेगा। शुरू करूँ?", "✅ हाँ, शुरू करो" to "हाँ", "✋ नहीं" to "नहीं"), "info"))
            return
        }
    }
    val wa = if (talkOnly) null else Cmd.workAsk(text)
    if (wa != null) {
        if (ghTok.isBlank()) { add(Msg("model", "यह बदलाव करने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।", "info")); return }
        val ref = Lists.resolve(text, savedLists())
        val req = if (ref != null) ref.first.items[ref.second - 1] + "\n(मालिक के शब्द: " + text.trim() + "; सूची: " + ref.first.title + ")" else wa.second
        if (Lists.ref(text) != null && ref == null) { add(Msg("model", "आपने " + Lists.ref(text) + " नंबर कहा, पर ऐप में इतनी लंबी कोई सहेजी सूची नहीं मिली। वह सुधार अपने शब्दों में लिख दें।", "info")); return }
        val tname = when (wa.first) { "BK" -> SelfEdit.BK.key; "TV" -> SelfEdit.TV.key; else -> SelfEdit.APP.key }
        pendingWork = wa.first to req
        add(Msg("model", Plain.ask("🛠 यह काम लगता है। मैं " + tname + " में यह बदलाव बनाऊँगा:\n" + req.lines().first().take(400) +
            "\n\nअसली ऐप अभी नहीं बदलेगा: बदलाव अलग बनेगा, उसकी जाँच होगी, और आपके 'लगाओ' पर ही जुड़ेगा। शुरू करूँ?", "✅ हाँ, शुरू करो" to "हाँ", "✋ नहीं" to "नहीं"), "info"))
        return
    }
    askRest(text)
}

/** 2.73.0: the question path (all four, own rules, memory, web, AI), also used when the intent step finds a plain question. */
internal fun AppCore.askRest(text: String) {
    // 1-. 2.46.2: "चारों से" goes straight to all four models, before the split, memory and web. Empty -> ask which question (no AI call).
    if (askAllNext) {
        askAllNext = false
        if (!Regex("^\\s*(रद्द|नहीं|cancel|no)\\s*[.।!]?\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(text)) { askAll(fixLang(text)); return }
        add(Msg("model", "ठीक है, 'चारों से' रद्द।", "info")); return
    }
    if (Cmd.askAllEmpty(text)) {
        askAllNext = true
        add(Msg("model", Plain.ask("कौन सा सवाल पूछूँ? अगला संदेश चारों AI मॉडलों से पूछूँगा।", "✋ रहने दो" to "नहीं"), "info", text))
        return
    }
    val allPre = Cmd.askAllPrefix(text)
    if (allPre > 0) { askAll(fixLang(text.substring(allPre).trim())); return }
    // 2.46.2: "आप क्या कर सकते हैं": the app's own true list (no web, no AI, phone AI state as it really is)
    if (Brain.capabilityAsk(text)) { add(Msg("model", Brain.capabilityText(phoneAiLine()), "rules", text)); return }
    // 1. own rules: a pasted BOT KING report, or a known question
    if (Playbook.isBotKingReport(text)) {
        val f = Playbook.readReport(text)
        add(Msg("model", f.joinToString("\n\n") { "${it.level} ${it.title}\n→ ${it.fix}" }, "rules", "BOT KING रिपोर्ट की जाँच"))
        return
    }
    // 1a. 2.41.0: the app calculates and splits the question itself before anything else
    if (thinkFirst(text)) return
    val rule = Playbook.answer(text)
    if (rule != null) {
        add(Msg("model", rule.first + "\n" + rule.second, "rules", text))
        return
    }
    // 1b. 2.37.0: the app's own knowledge packs (study / architecture / app-building), offline
    val kd = try { Knowledge.direct(text) } catch (e: Exception) { null }
    if (kd != null) { add(Msg("model", kd.first + "\n" + kd.second, "rules", text)); return }
    // 2. own memory
    val saved = notebook.find(text)?.takeIf { !Bk1.staleNote(it.q + "\n" + it.a) }   // 2.68.0: a stale remembered answer is not given
    if (saved != null) {
        add(Msg("model", saved.a + "\n\n(याद में सेव सवाल: " + saved.q + ")", "memory", text))
        return
    }
    // 3. free web look-up, then 4. AI. 2.41.0: no web look-up for code / BOT KING / long / multi-part questions (it only cost time there)
    val noWeb = brainPlan != null || Brain.chatTalk(text) || text.length > 600 || Brain.kind(text) == Brain.CODE || Brain.kind(text) == Brain.BOTKING
    if (noWeb && autoAiOn()) { askAi(text); return }
    busy = true
    startWork(text)
    stage("मुफ़्त नेट-खोज (DuckDuckGo / Wikipedia)")
    val useWeb = prefs.getBoolean("free_web", true)
    Thread {
        val hit = if (useWeb) WebLookup.lookup(text) else null
        runOnUiThread {
            busy = false
            if (hit != null) {
                usedSource = "नेट: " + hit.title.take(30); finishWork(true)
                val src = if (hit.url.isNotEmpty()) "\n\nस्रोत: " + hit.title + " — " + hit.url else ""
                add(Msg("model", hit.text + src, "web", text))
            } else if (autoAiOn()) {
                askAi(text)
            } else {
                finishWork(false)
                add(Msg("model", "हल-किताब, याद और नेट में सीधा जवाब नहीं मिला।", "info", text))
            }
        }
    }.start()
}

/** 2.16.0: the same question to all four NVIDIA models at once, then the strongest one writes ONE result (agreed / doubtful / different + best path). */
internal fun AppCore.askAll(question: String) {
    if (busy) return
    val nvKey = secrets.get("nvidia") ?: ""
    if (nvKey.isBlank()) { add(Msg("model", "'चारों से' के लिए सेटिंग → चाबियाँ में NVIDIA चाबी चाहिए।", "info")); return }
    if (question.trim().length < 2) { askAllNext = true; add(Msg("model", "कौन सा सवाल पूछूँ? अगला संदेश चारों AI मॉडलों से पूछूँगा।", "info")); return }   // 2.46.2
    notePhoneState()
    busy = true
    startWork(question)
    val myGen = ++gen
    stage("चारों NVIDIA मॉडल से एक साथ पूछ रहा (अधिकतम 90 सेकंड)")
    val hist = mutableListOf<ChatTurn>()
    if (Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन", RegexOption.IGNORE_CASE).containsMatchIn(question)) { try { val c = botKingContext(); if (c.isNotEmpty()) hist.add(ChatTurn("user", c)) } catch (e: Exception) { } }
    hist.add(ChatTurn("user", question))
    val bkQ = Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन|रिपोर्ट", RegexOption.IGNORE_CASE).containsMatchIn(question)
    val ghTok = secrets.get("github") ?: ""
    Thread {
        // 2.35.0: "सच्चाई-पन्ना" - before the models answer, the two status files of BOT KING are read from GitHub, so system state (simulator off, token renewal, which rules are live)
        // comes from the files and not from the models' guesses. Without this the four models answered with 0 files read and invented problems.
        var truthNote = ""
        if (bkQ && ghTok.isNotBlank()) {
            val sb = StringBuilder()
            try { val fn = RepoTools.freshNote(ghTok); if (fn.isNotEmpty()) sb.append(fn.take(12000)).append("\n\n") } catch (e: Exception) { }   // 2.47.0: the newest log part, not lines 1-300
            for (path in listOf("docs/BOT_KING_DECISIONS_20261209.md")) {
                val t = try { RepoTools.run("read_file", JSONObject().put("repo", "vaishnavi596/volume-king").put("path", path).put("start", 1).put("end", 300).toString(), ghTok) } catch (e: Exception) { "" }
                if (t.isNotBlank() && !t.startsWith("फ़ाइल नहीं")) sb.append(t.take(9000)).append("\n\n")
            }
            if (sb.isNotBlank()) {
                truthNote = "सच्चाई-पन्ना (GitHub से अभी पढ़ा; सिमुलेटर/टोकन/नियम/सुधारों की स्थिति सिर्फ़ इन्हीं से बताएँ। जो इनमें और रिपोर्ट में नहीं है उसे 'पक्का नहीं' लिखें, अपनी तरफ़ से समस्या न गढ़ें):\n" + sb
                hist.add(maxOf(0, hist.size - 1), ChatTurn("user", truthNote))
            }
        }
        val runs = try { AiClient.nvidiaAll(nvKey, hist, "आप AppForge AI हैं। सरल हिंदी में सीधा और सटीक जवाब दें। जो पता नहीं उसे अनुमान न बताएँ। कोड/कमांड सुझाएँ तो बताएँ वह क्या करेगा। BOT KING के बारे में सिमुलेटर, टोकन और लागू नियमों की स्थिति सिर्फ़ दिए गए सच्चाई-पन्ने/रिपोर्ट से लें; जो दी गई सामग्री में नहीं है उसे 'पक्का नहीं' कहें और नई समस्याएँ न गढ़ें।") } catch (e: Exception) { emptyList() }
        if (myGen != gen) return@Thread
        val ok = runs.filter { it.answer.error == null }
        runOnUiThread { if (myGen == gen) stage("जवाब आए: " + ok.size + "/4 — सार बन रहा है") }
        val judged = if (ok.size >= 2) AiClient.nvidiaJudge(nvKey, question, ok) else null
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false
            finishWork(ok.isNotEmpty())
            val sb = StringBuilder("🔀 चारों से पूछा:\n")
            runs.forEach { r -> sb.append("• ").append(r.model.substringAfter('/')).append(" — ").append(if (r.answer.error == null) String.format("%.1f से ✓", r.sec) else "✗ " + r.answer.error.take(60)).append("\n") }
            val missing = AiClient.NV_CHOICES.filter { m -> runs.none { it.model == m } }
            if (missing.isNotEmpty()) sb.append("• समय में नहीं आए: ").append(missing.joinToString { it.substringAfter('/') }).append("\n")
            add(Msg("model", sb.toString().trim(), "info"))
            if (ok.isEmpty()) { add(Msg("model", "⚠ किसी मॉडल से जवाब नहीं मिला। चाबी/नेट देखें।", "info")); return@runOnUiThread }
            if (judged != null && judged.error == null) add(Msg("model", "🧭 सार और सबसे अच्छा रास्ता:\n" + judged.text, "ai", question))
            else ok.forEach { add(Msg("model", "🔹 " + it.model.substringAfter('/') + ":\n" + it.answer.text.take(3000), "ai", question)) }
            ok.forEach { add(Msg("model", "▸ " + it.model.substringAfter('/') + " का पूरा जवाब:\n" + it.answer.text.take(3000), "info")) }
        }
    }.start()
}

/** 2.21.0: language correction. Voice-typing / spelling variants of the owner's own names are mapped to the real names BEFORE the question goes anywhere,
 *  so "वोट किंग / voting king / बोट किंग" means BOT KING V3 (repo volume-king), not some other app. Returns the corrected text. */
internal fun AppCore.fixLang(q: String): String {
    var t = q
    val rules = listOf(
        Regex("(वोटिंग|वोटिन|वोट|बोट|बॉट|बाट|bot|vote|voting)\\s*[- ]?(किंग|किन्ग|कींग|king)(\\s*(वर्ज़न|वर्जन|version|v)\\s*[- ]?(3|३|तीन))?", RegexOption.IGNORE_CASE) to "BOT KING V3",
        Regex("(फोर|4)\\s*जी\\s*(एआई|ए आई|ai)", RegexOption.IGNORE_CASE) to "4G AI",
        Regex("(टोकन|token)\\s*(रिनुअल|रिन्यूअल|रिन्यू|renewal)", RegexOption.IGNORE_CASE) to "टोकन रिन्यूअल")
    rules.forEach { (r, to) -> t = r.replace(t, to) }
    return t
}

/** 2.23.0 / 2.49.0: names and numbers the answer uses that are NOT in what was really given or read = probably invented. Files must have been read by the tools (a mention in a log is not reading), or be written by the owner himself. */
internal fun AppCore.unverifiedNames(answer: String, history: List<ChatTurn>): List<String> {
    val ctx = history.joinToString("\n") { it.text }
    val ownerText = history.filter { it.role == "user" && !it.text.startsWith("आधार-नियम") && !it.text.startsWith("पिछले संदेश") }.joinToString("\n") { it.text }
    val read = RepoTools.readFileNames()
    val evid = RepoTools.evidenceText()
    val out = LinkedHashSet<String>()
    Regex("`([A-Za-z_][A-Za-z0-9_]{3,})\\(\\)`").findAll(answer).forEach { val n = it.groupValues[1]; if (!ctx.contains(n) && !evid.contains(n)) out.add(n + "()") }
    Regex("\\b([A-Za-z_][A-Za-z0-9_]{2,}\\.(?:py|kt|sh))\\b").findAll(answer).forEach { val n = it.groupValues[1]; if (n !in read && !ownerText.contains(n)) out.add(n + " (पढ़ी नहीं)") }
    // numbers: 3+ digits or a number with %, मिनट, MB, सेकंड, बार, ₹ that appears nowhere in the report/facts/files given
    val src = (ctx + "\n" + evid).replace(",", "")
    val clean = answer.lines().filter { !it.trim().startsWith("भरोसा") }.joinToString("\n").replace(",", "")
    val numRe = Regex("(?<![\\w.:/-])(\\d{3,}(?:\\.\\d+)?|\\d+(?:\\.\\d+)?(?=\\s*(?:%|मिनट|MB|सेकंड|बार|रुपये|₹)))")
    val bad = LinkedHashSet<String>()
    numRe.findAll(clean).forEach { m ->
        val n = m.groupValues[1]
        val asYear = n.length == 4 && n.startsWith("20")
        if (!asYear && !Regex("(?<![\\d.])" + Regex.escape(n) + "(?![\\d])").containsMatchIn(src)) bad.add(n)
    }
    if (bad.size >= 2) out.add("संख्याएँ रिपोर्ट/फ़ाइल में नहीं मिलीं: " + bad.take(6).joinToString(" "))
    return out.take(8).toList()
}

internal fun AppCore.askAi(rawQuestion: String, forceAi: Boolean = false) {
    if (busy) return
    val question = fixLang(rawQuestion)
    if (Cmd.askAllEmpty(question)) { askAllNext = true; add(Msg("model", "कौन सा सवाल पूछूँ? अगला संदेश चारों AI मॉडलों से पूछूँगा।", "info", question)); return }   // 2.46.2
    val allPre = Cmd.askAllPrefix(question)   // 2.42.0: "चारों से", "charon se", "ask all:"
    if (allPre > 0) { askAll(question.substring(allPre).trim()); return }
    if (!forceAi && Slip.detect(question) && !Slip.hasOwnWords(question)) {   // 2.47.1: a pasted server status slip is read by the app itself; the AI only when something is wrong
        val r = Slip.read(question, java.time.LocalDateTime.now())
        if (r.problems.isEmpty() || ((secrets.get("nvidia") ?: "").isBlank() && (secrets.get("gemini") ?: "").isBlank())) { add(Msg("model", r.text, "calc", question)); return }
    }
    notePhoneState()
    if (prefs.getString("ai_mode", "auto") == "all" && (secrets.get("nvidia") ?: "").isNotBlank()) { askAll(question); return }   // 2.44.0: chat set to "चारों से"
    val langFixed = question != rawQuestion
    val key = secrets.get("gemini") ?: ""
    val nvKey = secrets.get("nvidia") ?: ""
    if (key.isBlank() && nvKey.isBlank()) {
        add(Msg("model", "AI के लिए पहले सेटिंग → चाबियाँ में Gemini या NVIDIA चाबी सेव करें।", "info"))
        return
    }
    busy = true
    val waiting = View(this)
    startWork(question)
    val myGen = ++gen
    chatScroll?.post { chatScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
    val model = prefs.getString("ai_model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
    val web = prefs.getBoolean("ai_web", true)
    val repHere0 = (question.length > 150 || Slip.detect(question)) && Bk1.pasted(question)   // 2.79.0 (#45): a report pasted now is answered on its own, without the earlier talk
    val history = (if (repHere0) mutableListOf() else chat.filter { it.role == "user" || it.src in setOf("ai", "rules", "memory", "calc", "web", "img", "cam") || (it.role == "model" && it.text.length < 6000 && Lists.extract(it.text) != null) })   // 2.45.0: the app's own answers too
        .map { ChatTurn(if (it.role == "user") "user" else "model", it.text) }.toMutableList()
    if (history.lastOrNull()?.text != question) history.add(ChatTurn("user", question))
    val chatCount = history.size - 1   // 2.41.0: turns before this index are the talk; after it (before the question) the evidence
    history.add(history.size - 1, ChatTurn("user", "भाषा-नियम: मालिक बोलकर/जल्दी में लिखते हैं, इसलिए वर्तनी या नाम बिगड़ सकते हैं। उनका असली मतलब समझें (BOT KING V3 = रेपो volume-king; 4G AI = AppForge-AI; Dhan = ब्रोकर)" + (if (langFixed) " (ऐप ने सवाल में नाम सुधारे: \"" + rawQuestion.take(80) + "\" → \"" + question.take(80) + "\")" else "") + "। जवाब सीधे काम की बात से शुरू करें (कोई भूमिका नहीं, 'मैंने समझा' नहीं), सरल हिंदी में।"))
    val hereRep = (question.length > 150 || Slip.detect(question)) && Bk1.pasted(question)
    // 2.47.5: a report pasted (or attached) just before this follow-up question is the base too, not "no report"
    var prevDoc = false
    val prevRep = if (hereRep || !Bk1.FOLLOW.containsMatchIn(question)) "" else run {
        val recent = chat.takeLast(10).filter { it.role == "user" && it.text != question }
        var found = ""
        for (m in recent.reversed()) {
            if ((m.text.length > 150 || Slip.detect(m.text)) && Bk1.pasted(m.text)) { found = m.text; break }
            if (m.text.startsWith("📎")) {
                val d = lastDoc()
                if (d != null && System.currentTimeMillis() - lastDocFile().lastModified() < 3 * 3600_000L && Bk1.pasted(d.second)) { found = d.second; prevDoc = true; break }
            }
        }
        found
    }
    // 2.73.6: an earlier report that is some hours old is not the base of a new answer
    val prevAge = if (prevRep.isEmpty()) -1L else Bk1.reportAge(prevRep, java.time.LocalDateTime.now())
    val prevOld = prevAge > Bk1.OLD_MIN
    if (prevOld) history.add(history.size - 1, ChatTurn("user", "ध्यान: पहले चिपकाई गई रिपोर्ट " + (prevAge / 60) + " घंटे पुरानी है। उसे आधार न बनाएँ और उसकी गड़बड़ को अभी की न कहें; अभी का हाल चाहिए तो नई रिपोर्ट माँगें।"))
    val repText = if (hereRep) question else if (prevOld) "" else prevRep
    val bkRows = Bk1.parse(repText)   // 2.47.0: a report pasted in this question is the base, not the old saved one
    val pastedRep = repText.isNotEmpty()
    if (pastedRep) {
        val at = Bk1.baseTime(repText)
        if (hereRep) prefs.edit().putString("bk_report", question).putLong("bk_report_at", System.currentTimeMillis()).apply()
        if (prevDoc && !prevOld) history.add(history.size - 1, ChatTurn("user", "पिछले संदेश में जोड़ी गई रिपोर्ट-फ़ाइल (BK1 लाइनें और शुरुआत):\n" + Bk1.keyLines(repText)))
        val where = if (hereRep) "इसी सवाल में" else "ठीक पिछले संदेश में"
        history.add(history.size - 1, ChatTurn("user", "आधार-नियम: मालिक ने $where BOT KING रिपोर्ट चिपकाई है (समय: $at)। यही आधार है; GitHub पर रखी या ऐप में पहले सेव पुरानी रिपोर्ट से आँकड़े न लें। सिर्फ़ इसी रिपोर्ट पर बोलें: पहले की चैट के विषय (जैसे कोई पुराना बदलाव) न उठाएँ, और 'ऐप बदलो:' या 'बॉट बदलो:' जैसी आदेश-पंक्ति तभी लिखें जब मालिक ने बदलाव माँगा हो। जवाब की पहली लाइन ठीक ऐसे लिखें: 'आधार: चिपकाई रिपोर्ट, $at'। मालिक ने अलग से सवाल न लिखा हो तो उल्टा सवाल न पूछें: रिपोर्ट पढ़कर बताएँ क्या ठीक है, क्या गड़बड़ है और क्या करना है।"))
        if (Slip.detect(repText)) history.add(history.size - 1, ChatTurn("user", "ऐप ने सर्वर-स्थिति पर्ची ख़ुद पढ़ी (पक्का):\n" + Slip.read(repText, java.time.LocalDateTime.now()).text))
        if (bkRows.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", Bk1.summary(bkRows)))
        Bk1.cLegend(repText).takeIf { it.isNotEmpty() }?.let { history.add(history.size - 1, ChatTurn("user", it)) }   // 2.66.0
        try { Shadow.math(repText).takeIf { it.isNotEmpty() }?.let { history.add(history.size - 1, ChatTurn("user", it)) } } catch (e: Exception) { }   // 2.71.0: the app does the shadow-block maths itself
        try { Err429.note(repText).takeIf { it.isNotEmpty() }?.let { history.add(history.size - 1, ChatTurn("user", it)) } } catch (e: Exception) { }   // 2.71.0: 429 from every line (BK1 and Q4)
        try { Trades.note(repText).takeIf { it.isNotEmpty() }?.let { history.add(history.size - 1, ChatTurn("user", it)) } } catch (e: Exception) { }   // 2.72.0: the app adds up the trades itself
    }
    Bk1.cryptoLegend(question + "\n" + repText).takeIf { it.isNotEmpty() }?.let { history.add(history.size - 1, ChatTurn("user", it)) }   // 2.69.0 / 2.70.0: also with no pasted report
    if (Regex("बॉट|बोट|bot|वोट|voting|किंग|king|सर्वर|टोकन|सिम्युलेटर", RegexOption.IGNORE_CASE).containsMatchIn(question)) {
        history.add(history.size - 1, ChatTurn("user", Bk1.DECISIONS))   // 2.67.0: decided items are not suggested again
        val ctx = botKingContext()   // 1.4: the watched BOT KING state goes with the question
        if (ctx.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", ctx))
    }
    try { Lists.resolveText(question, savedLists())?.let { history.add(history.size - 1, ChatTurn("user", it)) } } catch (e: Exception) { }   // 2.45.0
    val learnOn = prefs.getBoolean("learn", true)
    if (learnOn) {   // 2.2: what the app learned earlier goes with the question
        val mem = notebook.relevant(question, 8).filter { !Bk1.staleNote(it.q + "\n" + it.a) }.take(4)   // 2.68.0: a remembered note about an already decided item is not sent
        if (mem.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", "आपकी याद (पहले की बातों से सीखा), ज़रूरी लगे तो ही काम में लें:\n" + mem.joinToString("\n") { "• " + it.a.take(220) }))
    }
    try { val kc = Knowledge.contextFor(question); if (kc.isNotEmpty()) history.add(history.size - 1, ChatTurn("user", kc)) } catch (e: Exception) { }   // 2.37.0: the AI is asked last, with the best knowledge entries as context
    if (!prefs.getBoolean("gem_primary_set", false)) prefs.edit().putBoolean("primary_nv", false).putBoolean("gem_primary_set", true).apply()   // 2.48.0 (owner 15 Dec): Gemini is the main AI, NVIDIA the second
    val nvPrimary = prefs.getBoolean("primary_nv", true) && nvKey.isNotBlank()
    val fresh = Regex("आज|ताज़ा|ताजा|न्यूज़|समाचार|भाव|कीमत|latest|news|price|today", RegexOption.IGNORE_CASE).containsMatchIn(question)
    val codeQ = pastedRep || Regex("बॉट|बोट|\\bbot|किंग|king|वर्किंग|वर्जन ?3|\\bv3\\b|सिम्युलेटर|सिम |कैंडल|गेटवे|रनर", RegexOption.IGNORE_CASE).containsMatchIn(question)
    val askWords = if (hereRep) LongRead.ask(question) else question.take(400)
    val plainRep = pastedRep && !Regex("कोड|\\bcode\\b|फ़ाइल|फाइल|\\.py|\\.kt|बग|\\bbug|लॉजिक|logic|फ़ंक्शन|फंक्शन|function|कमिट|commit|B\\d{2,4}|क्या करता|कैसे काम|किस लाइन|GitHub|गिटहब", RegexOption.IGNORE_CASE).containsMatchIn(askWords)   // 2.71.0: a plain pasted report is read from the report, not from the BOT KING code (one answer took 156 s, 14 steps)
    var logRead = false
    var codeRead = false
    val tvQ = Regex("टीवी|\\btv\\b|ग्लोबल|हब|\\bhub\\b|smartlink|स्मार्टलिंक|check_links|catalog", RegexOption.IGNORE_CASE).containsMatchIn(question) && !codeQ
    var ciQ = Regex("गिटहब|गिट हब|github|वर्कफ़्लो|वर्कफ्लो|workflow|\\bci\\b|actions|एक्शन|रिपॉजिटरी|रिपोजिटरी|रेपो|\\brepo\\b|जाँच सक|रिस्पॉन्सिबल|एरर|\\berror\\b|फेल|\\bfail|बिल्ड|\\bbuild\\b|ऐप बदलो|सुधार|कमी|दिक्कत", RegexOption.IGNORE_CASE).containsMatchIn(question)
    val memQ = Regex("मेमोरी|याद|नोटबुक|बैकअप|memory", RegexOption.IGNORE_CASE).containsMatchIn(question)
    if (history.isNotEmpty() && AiList.mentions(history.takeLast(4).map { it.text })) history.add(history.size - 1, ChatTurn("user", AiList.answer { !(secrets.get(it) ?: "").isBlank() } +
        "\n(यही सच है। पुराने जवाब या चिपके पाठ में 'OpenRouter/प्लगइन जुड़ा नहीं' लिखा हो तो वह ग़लत है, उसे मत दोहराओ।)"))   // 2.73.4
    if (memQ) history.add(history.size - 1, ChatTurn("user", "ऐप की अपनी याद (असली, अभी की): नोटबुक में ${notebook.all().size} बातें • " + MemorySync.status + " • बैकअप निजी GitHub रेपो ${MemorySync.REPO} में होता है" + (if (review.lastList().isNotEmpty()) " • ऐप की ताज़ा सुधार-सूची:\n" + review.lastList() else "") + "\nइसी के आधार पर जवाब दो; यह मत कहना कि याद/मेमोरी नहीं है।"))
    stage("स्रोत पढ़ रहा (याद / GitHub / कोड)")
    val journalQ = ciQ || codeQ || Regex("जर्नल|journal|लॉग|काम-लॉग", RegexOption.IGNORE_CASE).containsMatchIn(question)
    val clKey = secrets.get("claude") ?: ""
    val clPrimary = clKey.isNotBlank() && prefs.getBoolean("primary_claude", false)
    AiClient.gemKey = key; AiClient.gemModel = model; AiClient.geminiFirst = !nvPrimary && key.isNotBlank() && !clPrimary; AiClient.gemSkip = false   // 2.48.0
    Thread {
        try {   // 2.46.0: the phone's own small AI first picks the right tool / source; the app runs it and adds the result
            if (phoneAiReady()) {
                stage("📱 फ़ोन का AI सवाल समझ रहा")
                val pr = phoneRoute(question)
                if (pr != null) {
                    stage("📱 फ़ोन के AI ने चुना: " + PhoneAi.hindi(pr.first) + " (" + String.format("%.1f", pr.second / 1000.0) + " से)")
                    when (pr.first) {
                        "clock", "phone", "list", "memory", "file" -> {
                            val r = toolRun(pr.first, question)
                            synchronized(history) { history.add(history.size - 1, ChatTurn("user", "फ़ोन के AI ने इस सवाल के लिए टूल '" + pr.first + "' चुना; ऐप ने उसे चलाया। नतीजा (ज़रूरी लगे तो काम में लें):\n" + r.take(3000))) }
                        }
                        "github" -> if (!ciQ && !codeQ && !tvQ) ciQ = true
                    }
                }
            }
        } catch (e: Throwable) { }
        if (question.length > LongRead.LONG && nvKey.isNotBlank()) {   // 2.41.0: long text in pieces, nothing cut silently
            try {
                val ask = LongRead.ask(question)
                val ev = if (Bk1.pasted(question)) {   // 2.63.0: a pasted report: the app picks the lines itself, one AI call later instead of one per piece
                    stage("रिपोर्ट: ऐप ने ज़रूरी लाइनें ख़ुद चुनीं (टुकड़ा-टुकड़ा AI पढ़ाई नहीं)")
                    LongRead.reportDigest(question)
                } else LongRead.read(nvKey, question, ask) { m -> runOnUiThread { stage(m) } }
                synchronized(history) { history[history.size - 1] = ChatTurn("user", ask); history.add(history.size - 1, ChatTurn("user", ev)) }
            } catch (e: Exception) { }
        }
        if (journalQ) { try { val jc = journalContext(); if (jc.isNotBlank()) synchronized(history) { history.add(history.size - 1, ChatTurn("user", jc)) } } catch (e: Exception) { } }
        val readers = ArrayList<Thread>()   // 2.41.0: GitHub, TV and BOT KING code are read at the same time
        if (ciQ) readers.add(Thread {   // 2.9.1: GitHub questions get the REAL CI status + workflow files, so the AI never says "I cannot see GitHub"
            try {
                val tok = secrets.get("github") ?: ""
                stage("GitHub से CI और फ़ाइलें पढ़ रहा")
                val ci = try { CiStatus.report(tok) } catch (e: Exception) { "CI नहीं मिला" }
                synchronized(history) { history.add(history.size - 1, ChatTurn("user", "GitHub की असली जानकारी (ऐप ने अभी GitHub से पढ़ी — इसलिए यह मत कहना कि GitHub नहीं देख सकते; इसी पर जवाब दो):\n" + ci)) }
                val repo = if (Regex("बॉट|बोट|bot|king|किंग|volume|वॉल्यूम|सर्वर", RegexOption.IGNORE_CASE).containsMatchIn(question)) "vaishnavi596/volume-king" else if (tvQ) RepoReader.TV else "vaishnavi596/AppForge-AI"
                val wf = RepoReader.read(repo, question + " workflow ci", tok)
                if (wf.isNotEmpty()) { synchronized(history) { history.add(history.size - 1, ChatTurn("user", wf)) }; codeRead = true }
            } catch (e: Exception) {
            }
        })
        if (tvQ) readers.add(Thread {   stage("TV ऐप का कोड (GitHub) पढ़ रहा")   // 2.6.1: the TV hub app's own repo
            try {
                val code = RepoReader.read(RepoReader.TV, question, secrets.get("github") ?: "")
                if (code.isNotEmpty()) { synchronized(history) { history.add(history.size - 1, ChatTurn("user", code)) }; codeRead = true }
                val st = RepoReader.status
                if (st.isNotEmpty()) runOnUiThread { add(Msg("model", st, "info")) }
            } catch (e: Exception) {
            }
        })
        if (codeQ && !plainRep) readers.add(Thread {   CodeReader.token = secrets.get("github") ?: ""; stage("BOT KING का कोड (GitHub) पढ़ रहा")   // 2.3: read the real BOT KING code that the question is about
            try {
                val code = CodeReader.read(question + " " + (prefs.getString("bk_report", "") ?: "").lines().filter { it.startsWith("सिम") || it.startsWith("कैंडल") }.joinToString(" "))
                if (code.isNotEmpty()) { synchronized(history) { history.add(history.size - 1, ChatTurn("user", code)) }; codeRead = true }
                val rat = prefs.getLong("bk_report_at", 0L)
                if (rat > 0) synchronized(history) { history.add(history.size - 1, ChatTurn("user", "ध्यान: जो BOT KING रिपोर्ट ऐप में सेव है वह " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(rat)) + " की है। उसके आँकड़ों को 'उस समय के' कहें, 'अभी के' नहीं।")) }
                val st = CodeReader.status
                if (st.isNotEmpty()) runOnUiThread { add(Msg("model", st, "info")) }
            } catch (e: Exception) {
            }
        })
        if (codeQ && (secrets.get("github") ?: "").isNotBlank()) readers.add(Thread {   // 2.47.0: the newest builds and the pending list, so done work is not suggested again
            try {
                stage("BOT KING का ताज़ा काम-लॉग और बाक़ी सुधार पढ़ रहा")
                val fn = RepoTools.freshNote(secrets.get("github") ?: "")
                if (fn.isNotEmpty()) { synchronized(history) { history.add(history.size - 1, ChatTurn("user", fn)) }; logRead = true }
            } catch (e: Exception) {
            }
        })
        RepoTools.resetCoverage(); RepoTools.preserve = true   // 2.47.1: what the app reads before the AI counts too
        readers.forEach { it.start() }
        val readEnd = System.currentTimeMillis() + 120_000L   // 2.71.0: one 120 s limit for all readers together, not 120 s each
        readers.forEach { try { it.join(maxOf(1L, readEnd - System.currentTimeMillis())) } catch (e: Exception) { } }
        val toolQ = (codeQ && !plainRep) || tvQ || ciQ   // 2.71.0: a plain pasted report gets one AI call, no code-reading tool steps
        fun packed(): List<ChatTurn> = synchronized(history) { packHistory(ArrayList(history), chatCount) }
        fun viaClaude(): AiAnswer {
            stage("Claude से पूछ रहा")
            val ghTok = secrets.get("github") ?: ""
            if (toolQ && ghTok.isNotBlank() && prefs.getBoolean("agent_on", true)) {
                val ar = Agent.runClaude(clKey, packed(), ghTok) { m -> runOnUiThread { stage(m) } }
                if (ar.error == null) { usedSource = "Claude (टूल)"; return AiAnswer(ar.text + "\n\n📚 " + ar.coverage, emptyList()) }
            }
            val r = AiClient.claude(clKey, packed())
            if (r.error == null) usedSource = "Claude " + AiClient.claudeModelId
            return r
        }
        fun viaNv(): AiAnswer {
            AiClient.gemSkip = true   // 2.48.0: this is the NVIDIA route (main, or the second try after Gemini failed)
            val fastOk = !(codeQ || tvQ || ciQ) && AiClient.nvModel == AiClient.NVIDIA_MODEL
            stage("NVIDIA • " + (if (fastOk) AiClient.NV_FAST else AiClient.nvModel).substringAfter('/') + " से पूछ रहा" + (if (fastOk) " (तेज़ मॉडल)" else ""))
            val ghTok = secrets.get("github") ?: ""
            if (toolQ && ghTok.isNotBlank() && nvKey.isNotBlank() && prefs.getBoolean("agent_on", true)) {   // 2.17.0: the AI reads the repos itself through read-only tools (the token stays on the phone)
                stage("AI ख़ुद कोड पढ़ेगा (टूल-रास्ता)")
                val rep = (prefs.getString("bk_report", "") ?: "")
                val histA = ArrayList(packed())
                if (rep.length > 200 && codeQ && !pastedRep && System.currentTimeMillis() - prefs.getLong("bk_report_at", 0L) < Bk1.OLD_MIN * 60_000L && Bk1.reportAge(rep, java.time.LocalDateTime.now()) <= Bk1.OLD_MIN) histA.add(maxOf(0, histA.size - 1), ChatTurn("user", "सर्वर की BOT KING रिपोर्ट (ऐप में सेव; जीते-हारे सौदे, निकलने के कारण, फ़िल्टर यहीं देखें; समय: " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(prefs.getLong("bk_report_at", 0L))) + "):\n" + rep.take(9000)))
                val ar = Agent.runLane(nvKey, histA, ghTok) { m -> runOnUiThread { stage(m) } }
                if (ar.error == null) {
                    bump("nv_ok"); usedSource = "NVIDIA " + ar.model.substringAfter('/') + " (टूल)"
                    return AiAnswer(ar.text + "\n\n📚 " + ar.coverage, emptyList())
                }
                stage("टूल-रास्ता नहीं चला (" + ar.error.take(160) + ") — पुराना रास्ता")
            }
            AiClient.nvNote = { m -> runOnUiThread { stage(m) } }
            if (prefs.getBoolean("stream_on", true)) AiClient.nvStream = { sofar -> runOnUiThread { if (myGen == gen) stage("✍ " + sofar.replace("\n", " ").takeLast(150)) } }
            val r = try { AiClient.nvidiaDirect(nvKey, packed(), fastOk) } finally { AiClient.nvNote = null; AiClient.nvStream = null }
            bump(if (r.error == null) "nv_ok" else "nv_err")
            if (r.error == null) usedSource = "NVIDIA " + (AiClient.nvUsed.ifBlank { AiClient.nvModel }).substringAfter('/')
            return r
        }
        fun viaGem(): AiAnswer {
            stage("Gemini • " + model + (if (web) " + Google खोज" else "") + " से पूछ रहा")
            var r = AiClient.ask(key, model, packed(), web)
            if (AiClient.gemTryOther(r.error)) for (m2 in AiClient.gemQuotaFallback(model)) {   // 2.61.0: each Gemini model has its own free limit
                stage("Gemini $model नहीं चला (" + (r.error ?: "").take(60) + ") — $m2 आज़मा रहा")
                val r2 = AiClient.ask(key, m2, packed(), web)
                if (r2.error == null) { usedSource = "Gemini " + m2; bump("gemini_ok"); return AiAnswer(r2.text + "\n\n($model नहीं चला, जवाब $m2 से)", r2.sources) }
                r = r2
                if (!AiClient.gemTryOther(r2.error)) break
            }
            bump(if (r.error == null) "gemini_ok" else "gemini_err")
            if (r.error == null) usedSource = "Gemini " + model
            return r
        }
        val agentEligible = toolQ && (secrets.get("github") ?: "").isNotBlank() && nvKey.isNotBlank() && prefs.getBoolean("agent_on", true)   // 2.25.0: code/CI questions always go the strict NVIDIA reading way, even when they mention "today"
        fun compute(): AiAnswer {
        var ans: AiAnswer
        if (nvPrimary) {
            // NVIDIA first. Questions that need today's facts try Gemini first (it can search Google), when its key is there.
            if (fresh && key.isNotBlank() && !agentEligible) {
                ans = viaGem()
                if (ans.error != null) { val r = viaNv(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(Gemini रुका था: जवाब NVIDIA से)", emptyList()) }
            } else {
                ans = viaNv()
                if (ans.error != null && key.isNotBlank()) { val r = viaGem(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(NVIDIA रुका था: जवाब Gemini से)", r.sources) }
            }
        } else {
            var agG: AiAnswer? = null
            val ghG = secrets.get("github") ?: ""
            if (agentEligible) {   // 2.65.0: reading code/reports takes up to 15 calls: NVIDIA does it, so Gemini's free per-minute limit is kept for plain questions
                val rN = viaNv()
                if (rN.error == null) agG = AiAnswer(rN.text, rN.sources) else stage("NVIDIA से कोड-पढ़ाई नहीं हुई (" + (rN.error ?: "").take(60) + ") — Gemini से")
            }
            if (agG == null && !agentEligible && key.isNotBlank() && toolQ && ghG.isNotBlank() && prefs.getBoolean("agent_on", true)) {   // 2.48.0: Gemini reads the repos through the tools (only when there is no NVIDIA key)
                stage("Gemini ख़ुद कोड पढ़ेगा (टूल-रास्ता)")
                val repG = (prefs.getString("bk_report", "") ?: "")
                val histG = ArrayList(packed())
                if (repG.length > 200 && codeQ && !pastedRep && System.currentTimeMillis() - prefs.getLong("bk_report_at", 0L) < Bk1.OLD_MIN * 60_000L && Bk1.reportAge(repG, java.time.LocalDateTime.now()) <= Bk1.OLD_MIN) histG.add(maxOf(0, histG.size - 1), ChatTurn("user", "सर्वर की BOT KING रिपोर्ट (ऐप में सेव; समय: " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date(prefs.getLong("bk_report_at", 0L))) + "):\n" + repG.take(9000)))
                val arG = Agent.runGemini(key, model, histG, ghG) { m -> runOnUiThread { stage(m) } }
                if (arG.error == null) { bump("gemini_ok"); usedSource = "Gemini " + arG.model + " (टूल)"; agG = AiAnswer(arG.text + "\n\n📚 " + arG.coverage, emptyList()) }
                else stage("Gemini टूल-रास्ता नहीं चला (" + (arG.error ?: "").take(40) + ") — सीधा सवाल")
            }
            if (agG != null) { ans = agG } else {
                ans = if (key.isNotBlank()) viaGem() else AiAnswer("", emptyList(), "Gemini चाबी नहीं")
                if (ans.error != null && nvKey.isNotBlank() && !agentEligible) { val r = viaNv(); if (r.error == null) ans = AiAnswer(r.text + "\n\n(" + (ans.error ?: "Gemini रुका था").take(90) + ": जवाब NVIDIA से)", emptyList()) }   // 2.65.0: on a Gemini limit NVIDIA answers
            }
        }
        AiClient.gemSkip = false
        return ans
        }
        var ans = if (clPrimary) viaClaude().let { c -> if (c.error == null) c else compute().let { r -> if (r.error == null) AiAnswer(r.text + "\n\n(Claude रुका था: " + c.error.take(60) + ")", r.sources) else r } } else compute()
        var tries = 0
        while (ans.error != null && isNetErr(ans.error) && tries < 5) {   // 2.10.0: net lost -> wait and try again by itself
            tries++
            val wait = 5 * tries
            stage("नेट नहीं मिला — " + wait + " सेकंड में फिर कोशिश (" + tries + "/5)")
            try { Thread.sleep(wait * 1000L) } catch (e: Exception) { }
            stage("फिर कोशिश " + tries + "/5")
            ans = compute()
        }
        val groqKey = secrets.get("groq") ?: ""
        if (ans.error != null && !isNetErr(ans.error) && groqKey.isNotBlank()) {   // 2.72.0: Gemini and NVIDIA both failed -> Groq, the third online AI
            stage("Gemini और NVIDIA नहीं चले — Groq से पूछ रहा")
            val g = try { AiClient.groq(groqKey, packed()) } catch (e: Exception) { AiAnswer("", emptyList(), "Groq: " + e.javaClass.simpleName) }
            if (g.error == null) { usedSource = "Groq " + Groq.used; ans = AiAnswer(g.text + "\n\n(" + (ans.error ?: "").take(80) + ": जवाब Groq " + Groq.used.substringAfter('/') + " से)", emptyList()) }
            else ans = AiAnswer("", emptyList(), (ans.error ?: "") + " • " + (g.error ?: ""))
        }
        val orKey = secrets.get("openrouter") ?: ""
        if (ans.error != null && !isNetErr(ans.error) && orKey.isNotBlank()) {   // 2.72.4: the spare after Gemini, NVIDIA and Groq; free models only, key-like text scrubbed
            stage("बाक़ी AI नहीं चले — OpenRouter (मुफ़्त मॉडल) से पूछ रहा")
            val o = try { AiClient.openRouter(orKey, packed()) } catch (e: Exception) { AiAnswer("", emptyList(), "OpenRouter: " + e.javaClass.simpleName) }
            if (o.error == null) { usedSource = "OpenRouter " + OpenRouter.used; ans = AiAnswer(o.text + "\n\n(" + (ans.error ?: "").take(80) + ": जवाब OpenRouter " + OpenRouter.used.substringAfter('/') + " से)", emptyList()) }
            else ans = AiAnswer("", emptyList(), (ans.error ?: "") + " • " + (o.error ?: ""))
        }
        if (ans.error == null && Notebook.isDenial(ans.text)) {   // 2.13.0: the AI said "I have no access / paste it" -> the APP reads everything itself and asks again, with the real data
            stage("AI ने 'एक्सेस नहीं' कहा — ऐप खुद GitHub/याद/सर्वर पढ़कर दोबारा पूछ रहा")
            try {
                val tok = secrets.get("github") ?: ""
                val ci = try { CiStatus.report(tok) } catch (e: Exception) { "CI नहीं मिला" }
                val own = RepoReader.read("vaishnavi596/AppForge-AI", question + " workflow ci", tok)
                val bk = RepoReader.read("vaishnavi596/volume-king", question + " workflow ci", tok)
                val mem = "ऐप की याद: ${notebook.all().size} बातें • " + MemorySync.status + " • बैकअप निजी रेपो ${MemorySync.REPO}" + (if (review.lastList().isNotEmpty()) "\nसुधार-सूची:\n" + review.lastList() else "")
                val bkc = try { botKingContext() } catch (e: Exception) { "" }
                history.add(history.size - 1, ChatTurn("user", "ऐप ने अभी खुद ये असली जानकारी पढ़ी है (इसलिए 'एक्सेस नहीं है / पेस्ट करो' मत कहना — इसी के आधार पर सीधा जवाब या हल दो; जो इसमें नहीं है उसे 'इसमें नहीं मिला' कहो):\nGITHUB CI:\n" + ci + "\n\n" + mem + (if (bkc.isNotEmpty()) "\n\nBOT KING निगरानी:\n" + bkc else "") + "\n\n" + own.take(9000) + "\n\n" + bk.take(9000)))
                codeRead = true
                val again = compute()
                if (again.error == null && !Notebook.isDenial(again.text)) ans = AiAnswer(again.text + "\n\n(✔ पहले AI ने 'एक्सेस नहीं' कहा था; ऐप ने खुद पढ़कर दोबारा पूछा)", again.sources)
                else if (again.error == null) ans = AiAnswer("ऐप ने GitHub, याद और सर्वर खुद पढ़ लिए, पर AI फिर भी बिना पढ़े जवाब दे रहा है। इसलिए सीधा असली डेटा:\n\n" + ci + "\n\n" + mem, ans.sources)
            } catch (e: Exception) {
            }
        }
        val serious = codeQ || tvQ || ciQ
        var twice = false
        var unver = false
        if (ans.error == null && serious && codeRead && nvKey.isNotBlank() && ans.text.length > 400 && RepoTools.readCount() > 0) {   // 2.4/2.9: second NVIDIA pass cross-checks the draft against the real code and states its confidence
            stage("NVIDIA • " + AiClient.nvModel.substringAfter('/') + " से कोड-मिलान (दूसरी जाँच)")
            try {
                val h2 = ArrayList(packed())
                h2.add(ChatTurn("model", ans.text))
                h2.add(ChatTurn("user", "ऊपर के जवाब को जाँचो। पहले देखो कि मालिक ने असल में क्या पूछा था और जवाब ठीक उसी का है या नहीं; सवाल कोड का न हो तो कोड की बातें हटाकर सीधा जवाब दो। जो फ़ाइल या फ़ंक्शन ऊपर दिए कोड और सूची में नहीं मिलता उसे हटाओ। अंतिम जवाब सरल बोलचाल की हिंदी में, छोटा, बिना तालिका और बिना भारी चिह्नों के लिखो। कोड के बदलाव की बात हो तभी फ़ाइल, फ़ंक्शन और क्या बदलना है बताओ। जो पक्का नहीं उसे साफ़ कहो। सबसे आख़िर में अलग पंक्ति में सिर्फ़ यह लिखो: 'भरोसा: ऊँचा' या 'भरोसा: मध्यम' या 'भरोसा: कम', फिर ' — ' और 5-8 शब्दों में आधार (जैसे 'कोड की फ़ाइल से मिलान हुआ' या 'सिर्फ़ अंदाज़ा')।"))
                val r2 = AiClient.nvidiaDirect(nvKey, h2)
                bump(if (r2.error == null) "nv_ok" else "nv_err")
                if (r2.error == null && r2.text.length > 30) { ans = AiAnswer(r2.text.trim() + "\n(✔ कोड से दो बार जाँचा)", ans.sources); twice = true }
            } catch (e: Exception) {
            }
        } else if (ans.error == null && serious && !codeRead && !plainRep) {
            ans = AiAnswer(ans.text + "\n\nभरोसा: कम — कोड पढ़ नहीं पाया, यह सिर्फ़ अंदाज़ा है", ans.sources)
        }
        if (ans.error == null && serious && codeRead) {   // 2.23.0: names that were not in the code the AI was given are flagged, and the confidence is lowered
            val miss = try { unverifiedNames(ans.text, history) } catch (e: Exception) { emptyList() }
            if (ans.text.contains("⚠ अनजाँचे नाम")) unver = true   // 2.47.5: already marked by the agent; no second list
            else if (miss.isNotEmpty()) {
                unver = true
                val body = ans.text.lines().filter { !it.trim().startsWith("भरोसा:") && !it.contains("कोड से दो बार जाँचा") }.joinToString("\n").trimEnd()
                ans = AiAnswer(body + "\n\n⚠ अनजाँचे नाम (पढ़े गए कोड में नहीं मिले, ग़लत हो सकते हैं): " + miss.joinToString(", ") + "\nभरोसा: कम — ऊपर के कुछ नाम पढ़े कोड से मेल नहीं खाए", ans.sources)
            }
        }
        if (ans.error == null) {   // 2.41.0: the app checks the answer: every part answered, sums right, AI's calculation code run on the phone
            stage("ऐप जवाब जाँच रहा (हिस्से, हिसाब)")
            val pk = packed()
            ans = AiAnswer(checkAnswer(ans.text, pk, question) { h -> if (clPrimary) AiClient.claude(clKey, h) else if (nvKey.isNotBlank()) AiClient.nvidiaDirect(nvKey, h, false) else AiClient.ask(key, model, h, false) }, ans.sources)
            brainPlan = null
        }
        if (ans.error == null && (codeQ || Bk1.CRYPTO.containsMatchIn(question.take(400))) && !ans.text.trimStart().startsWith("❓")) {   // 2.70.0: crypto questions get the same checks   // 2.47.4: a question back carries no confidence line; 2.47.0: BOT KING answers: the app's own count is matched, commands need evidence, confidence comes from what was really read
            try {
                val (cleanT, dropped) = Bk1.dropStale(ans.text, repText)   // 2.68.0: a stale line is taken out of the answer, not only warned about
                if (dropped.isNotEmpty()) ans = AiAnswer(cleanT + "\n\n✂ ऐप ने पुरानी सलाह वाली लाइन हटाई: " + dropped.joinToString("; "), ans.sources)
                val cryptoQ = Bk1.CRYPTO.containsMatchIn(question.take(400))   // 2.69.0: the 429 check is for BOT KING market questions, not crypto ones
                val mism = Bk1.check(ans.text, bkRows).filter { !(cryptoQ && it.contains("429")) } + (if (cryptoQ) emptyList() else Err429.check(ans.text, repText)) + Shadow.slips(ans.text, repText) + Trades.check(ans.text, repText) + Bk1.unitAndNameSlips(ans.text, repText) + (if (pastedRep) Bk1.cMisread(ans.text) else emptyList()) + (if (pastedRep) Slip.check(ans.text, repText) else emptyList()) + (if (Brain.falseDoneClaim(ans.text)) listOf("AI ने काम \"कर दिया/चला दिया\" लिखा, जबकि वह कुछ चला या बदल नहीं सकता") else emptyList())
                val t1 = Evidence.gateCommands(ans.text, pastedRep || bkRows.isNotEmpty())
                val lock = if (plainRep) null else Evidence.lockedAnswer(question, t1, codeRead || RepoTools.readCount() > 0)
                ans = if (lock != null) AiAnswer(lock, emptyList())
                else AiAnswer(Evidence.finish(t1, pastedRep, logRead, codeRead || plainRep || RepoTools.readCount() > 0, twice, unver, mism), ans.sources)
            } catch (e: Exception) { }
        }
        if (ans.error == null) ans = AiAnswer(AiList.clean(ans.text, !(secrets.get("openrouter") ?: "").isBlank(), !(secrets.get("github") ?: "").isBlank()), ans.sources)   // 2.73.5
        val ghFix = secrets.get("github") ?: ""
        if (ans.error == null && ghFix.isNotBlank() && AppliedFix.needs(ans.text)) ans = AiAnswer(AppliedFix.clean(ans.text, AppliedFix.commits(ghFix)), ans.sources)   // 2.73.6
        if (ans.error == null && serious) {   // 2.9: every serious answer is logged with its confidence for the daily self-review
            val cl = ans.text.lines().lastOrNull { it.contains("भरोसा:") } ?: ""
            review.log(question, ans.text, if (cl.contains("ऊँचा")) "ऊँचा" else if (cl.contains("कम")) "कम" else if (cl.contains("मध्यम")) "मध्यम" else "अज्ञात")
        }
        if (ans.error == null && learnOn && nvKey.isNotBlank() && ans.text.length > 30 && !pastedRep && System.currentTimeMillis() - prefs.getLong("learn_at", 0L) > 600_000L) {   // 2.71.0: one extra AI call at most every 10 minutes, none for a pasted report
            prefs.edit().putLong("learn_at", System.currentTimeMillis()).apply()   // learn from this exchange (background, never blocks the answer)
            Thread {
                try {
                    AiClient.learn(nvKey, question, ans.text).forEach { notebook.addLearned(it, topicOf(question)) }
                } catch (e: Exception) {
                    ShellInfo.note("सीखना: " + e.javaClass.simpleName)
                }
            }.start()
        }
        if (ans.error == null && !pastedRep && ans.text.length > 60 && ans.sources.isNotEmpty() && ans.text.contains("भरोसा: ऊँचा") && !question.contains(Regex("सुधार|कोड|ऐप|app|workflow|सर्वर|server|timeout|सेटिंग|फ़ाइल|बग|गड़बड़|बॉट|BOT", RegexOption.IGNORE_CASE)) && !question.contains(Regex("आज|अभी|कल|अब |भाव|रेट|price|today|now|मौसम|स्कोर|ख़बर|खबर")) && !Notebook.isDenial(ans.text)) {
            try { if (notebook.all().none { it.q.trim() == question.trim() }) notebook.add(question, ans.text.take(900)) } catch (e: Exception) { }   // 2.56.0: a confident, not time-bound online answer is kept so next time the app answers it itself
        }
        if (ans.error != null) {   // 2.46.0: no online AI answered -> a short answer from the phone's own AI, clearly marked
            val why = ans.error ?: ""
            try {
                if (phoneAiReady()) {
                    stage("📱 ऑनलाइन AI नहीं मिला — फ़ोन का AI छोटा जवाब दे रहा")
                    val t = phoneAnswer(question)
                    if (t != null) { ans = AiAnswer("📱 फ़ोन के AI का छोटा जवाब (बिना नेट, जाँचा हुआ नहीं):\n\n" + t.trim() + "\n\n(ऑनलाइन AI नहीं मिला: " + why.take(80) + ")", emptyList()); usedSource = "फ़ोन का AI" }
                }
            } catch (e: Throwable) { }
        }
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread   // a newer 'फिर कोशिश' run owns the screen now
            busy = false
            finishWork(ans.error == null)
            chatBox?.removeView(waiting)
            if (ans.error != null) {
                add(Msg("model", "⚠ " + ans.error, "info"))
            } else {
                val src = if (ans.sources.isEmpty()) "" else "\n\nस्रोत:\n" + ans.sources.joinToString("\n") { "• " + it.first + " — " + it.second }
                add(Msg("model", ans.text + src, "ai", question))
            }
        }
    }.start()
}

/** 2.44.0: the chat's AI choice "सिर्फ़ ऐप" stops the automatic AI step (the answer keeps its "AI से पूछें" button). */
internal fun AppCore.autoAiOn(): Boolean = prefs.getBoolean("auto_ai", true) && prefs.getString("ai_mode", "auto") != "app"

/** 2.73.0: is there any AI key for the intent step? */
internal fun AppCore.intentKeys(): Boolean = listOf("gemini", "nvidia", "groq", "openrouter").any { !(secrets.get(it) ?: "").isBlank() }

/** 2.73.0: read the job from plain words (code search + one AI call), then show what was understood. Nothing is changed here. */
internal fun AppCore.runIntent(text: String, original: String, voice: List<String>? = null, direct: Boolean = false) {
    if (busy) return
    busy = true
    val myGen = ++gen
    startWork(original)
    Samjho.load(prefs)
    val gh = secrets.get("github") ?: ""
    val gem = secrets.get("gemini") ?: ""; val nv = secrets.get("nvidia") ?: ""; val gq = secrets.get("groq") ?: ""; val orK = secrets.get("openrouter") ?: ""
    Thread {
        val r0 = try { Samjho.understand(gh, gem, nv, gq, orK, text, voice) { m -> runOnUiThread { if (myGen == gen && m.startsWith("⏱")) stage(m.removePrefix("⏱").trim()) } } }
                catch (e: Exception) { Samjho.Result(null, "", e.javaClass.simpleName) }
        var r = r0
        if (r0.got?.kind == "change") {   // 2.73.2: look at an old waiting change BEFORE the card, not after the owner's yes
            SelfEdit.restore(prefs)
            val old = SelfEdit.pending
            if (old != null) r = if (try { SelfEdit.alreadyIn(gh, old) } catch (e: Exception) { false }) {
                SelfEdit.pending = null; SelfEdit.saveJobPublic(null)
                r0.copy(oldNote = "\n✓ पहले का बदलाव (" + old.summary.lines().first().take(60) + ") लग चुका था, उसे बंद कर दिया।")
            } else r0.copy(oldNote = "\n⚠ पहले का एक बदलाव (" + old.summary.lines().first().take(60) + ") अभी बाक़ी है; 'हाँ' दबाने पर मैं पूछूँगा कि उसे लगाएँ या हटाएँ, फिर यह काम अपने आप चलेगा।")
        }
        runOnUiThread {
            if (myGen != gen) return@runOnUiThread
            busy = false; finishWork(r.got != null)
            val g = r.got
            when {
                g == null -> {   // no AI answered: the old way (plain-words card, or the question path)
                    val wa = Cmd.workAsk(original)
                    if (wa != null) {
                        pendingWork = wa.first to wa.second
                        add(Msg("model", Plain.ask(Plain.more("🛠 यह काम लगता है (" + Samjho.appName(wa.first) + "):\n" + wa.second.take(300) + "\n\nअभी समझने वाला AI जवाब नहीं दे पाया, इसलिए आपके शब्द वैसे ही जाएँगे। शुरू करूँ?", (r.error ?: "").take(200)), "✅ हाँ, शुरू करो" to "हाँ", "✋ नहीं" to "नहीं"), "info"))
                    } else askRest(original)
                }
                g.kind == "change" && direct && r.oldNote.isEmpty() && GhJob.on(prefs) && (secrets.get("github") ?: "").isNotBlank() -> {   // 2.80.0: clear words, GitHub on: sent at once, no second yes (the change still waits for 'लगाओ')
                    add(Msg("model", "🛠 मैंने यह समझा (" + Samjho.appName(g.app) + "): " + g.want.ifBlank { g.request }.lines().first().take(200) + "\nयह अभी GitHub को भेज रहा हूँ। असली ऐप 'लगाओ' दबाने पर ही बदलेगा; ग़लत समझा हो तो 'रोक दो' कहें।", "info"))
                    startIntentWork(g)
                }
                g.kind == "change" -> {
                    pendingIntent = Triple(g.heard.ifBlank { original }, g, "card")
                    val oldNote = r.oldNote
                    add(Msg("model", Plain.ask(Samjho.card(g) + oldNote, "✅ हाँ, शुरू करो" to "हाँ", "✋ नहीं" to "नहीं"), "intent"))
                }
                g.kind == "ask" -> { pendingIntent = Triple(g.heard.ifBlank { original }, g, "ask"); add(Msg("model", Plain.ask("❓ " + g.question.ifBlank { "थोड़ा और बताइए: कौन सा पेज या कौन सी लाइन, और वहाँ क्या दिखना चाहिए?" } + "\n(जवाब लिखें या बोलें)", "✋ छोड़ दो" to "रहने दो"), "info")) }
                g.kind == "locked" -> add(Msg("model", Samjho.lockText(g, original), "info"))
                g.route == "ci" -> Thread { val c = try { CiStatus.report(gh) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }; runOnUiThread { add(Msg("model", c, "info")) } }.start()
                else -> askRest(g.heard.ifBlank { original })
            }
        }
    }.start()
}

/** 2.73.0: the owner said हाँ to "मैंने यह समझा": the rewritten job goes to the code writer (own branch, CI, 'लगाओ' as always). */
internal fun AppCore.startIntentWork(g: Samjho.Got) {
    val ghTok = secrets.get("github") ?: ""
    if (ghTok.isBlank()) { add(Msg("model", "यह बदलाव करने के लिए GitHub चाबी चाहिए: सेटिंग → चाबियाँ → GitHub।", "info")); return }
    SelfEdit.restore(prefs)
    SelfEdit.groqKey = secrets.get("groq") ?: ""
    SelfEdit.orKey = secrets.get("openrouter") ?: ""
    val tgt = when (g.app) { "BK" -> SelfEdit.BK; "TV" -> SelfEdit.TV; else -> SelfEdit.APP }
    if (GhJob.on(prefs)) { ghJobStart(ghTok, g.request, g.file, g.seen, g.want, if (tgt === SelfEdit.BK) "BK" else if (tgt === SelfEdit.TV) "TV" else "APP"); return }   // 2.74.0 BOT KING, 2.80.0 all three: the whole job on GitHub
    SelfEdit.hintFile = g.file
    runSelfJob(g.request) { say -> SelfEdit.auto(ghTok, secrets.get("nvidia") ?: "", g.request, tgt) { m -> say(m); if (m.startsWith("✅") || m.startsWith("↩") || m.contains("मर्ज")) journalNote(m.lines().first().take(160)) } }
}


/** 2.74.0: hand a BOT KING job to GitHub, then look every 30 s while the app is open (the job does not need the phone). */
internal fun AppCore.ghJobStart(gh: String, request: String, file: String, seen: String = "", want: String = "", t: String = "BK") {
    Thread {
        val r = try { GhJob.handOver(gh, request, file, prefs, seen, want, t) } catch (e: Exception) { "⚠ " + e.javaClass.simpleName }
        runOnUiThread { add(Msg("model", r, "info")); ghStripRefresh() }
        if (r.startsWith("☁") || r.startsWith("⚠ अभी नेट")) ghJobWatch(gh)   // 2.80.0: a job kept for the net is watched too
    }.start()
}

@Volatile private var ghWatching = false
internal fun AppCore.ghJobWatch(gh: String) {
    if (ghWatching) return
    ghWatching = true
    Thread {
        try {
            for (i in 1..120) {   // up to an hour while the app stays open; after that the next opening looks again
                if (GhJob.current(prefs) == null && prefs.getString(GhJob.KCHK, null) == null) break
                Thread.sleep(if (GhJob.current(prefs) == null) 15_000L else 30_000L)
                if (!Agent.inForeground) continue   // 2.75.0: no reads while the screen is off; the return reads at once
                val k = try { GhJob.keyCheckLook(gh, prefs) } catch (e: Exception) { null }
                if (k != null) runOnUiThread { add(Msg("model", k, "info")) }
                if (GhJob.current(prefs) == null) continue
                val ms = try { GhJob.lookAll(gh, prefs) } catch (e: Exception) { emptyList() }
                ms.forEach { m -> runOnUiThread { add(Msg("model", m, "info")) } }
                runOnUiThread { ghStripRefresh() }
            }
        } finally { ghWatching = false }
    }.start()
}


// ---------------- 2.75.0: the strip at the top of the chat and home: what the GitHub job is doing, read afresh ----------------
@Volatile private var stripReading = false
internal var ghStripViews: MutableList<LinearLayout> = mutableListOf()

/** A strip card (empty until read). Shown when a job runs or ended in the last 2 hours. */
internal fun AppCore.ghStripView(): LinearLayout {
    val c = LinearLayout(this)
    c.orientation = LinearLayout.VERTICAL
    c.background = Look.raised(this, Look.BLUE_BG, Look.BLUE)
    c.setPadding(dp(12), dp(8), dp(12), dp(8))
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.setMargins(dp(6), dp(6), dp(6), dp(4))
    c.layoutParams = lp
    c.visibility = View.GONE
    ghStripViews.removeAll { it.parent == null && it !== c }
    ghStripViews.add(c)
    return c
}

internal fun AppCore.ghStripFill(s: GhJob.Strip?, readAgo: String) {
    ghStripViews.forEach { c ->
        c.removeAllViews()
        if (s == null) { c.visibility = View.GONE; return@forEach }
        c.visibility = View.VISIBLE
        val headCol = when (s.state) { "done" -> Look.PASS; "stop" -> Look.FAIL; "nonet" -> Look.AMBER; else -> Look.BLUE }
        c.background = Look.raised(this, if (s.state == "stop") Look.RED_BG else if (s.state == "done") Look.GREEN_BG else Look.BLUE_BG, headCol)
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
        if (s.state == "run") r.addView(ProgressBar(this).apply { layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) })
        r.addView(label(s.head, 13f, Look.INK, true).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f); setPadding(dp(6), 0, 0, 0) })
        c.addView(r)
        if (s.state == "run" && s.lines.size == 5) {   // five segments: done, now, to come
            val bar = LinearLayout(this); bar.orientation = LinearLayout.HORIZONTAL
            s.lines.forEach { ln ->
                val seg = View(this)
                seg.background = rounded(if (ln.startsWith("✔")) Look.BLUE else if (ln.startsWith("↻")) Look.BLUE_SOFT else Look.GREY, null, 6)
                seg.layoutParams = LinearLayout.LayoutParams(0, dp(8), 1f).apply { setMargins(dp(2), dp(6), dp(2), dp(4)) }
                bar.addView(seg)
            }
            c.addView(bar)
        }
        c.addView(label(s.lines.joinToString(if (s.state == "run") "  " else "\n"), 12f, Look.INK2))
        val btns = LinearLayout(this); btns.orientation = LinearLayout.HORIZONTAL
        when (s.state) {
            "run", "nonet" -> btns.addView(action("⏹ रोक दो") { quickSend("रोक दो") })
            "stop" -> { btns.addView(action("↻ फिर करो") { quickSend("GitHub काम फिर करो") }); btns.addView(action("🔑 चाबी जाँचो") { quickSend("GitHub चाबी जाँचो") }) }
        }
        btns.addView(action("🕑 पिछले काम") { quickSend("GitHub काम सूची") })
        if (s.state == "stop" || s.state == "done") btns.addView(action("✕") { GhJob.hideEnded(prefs); ghStripFill(null, "") })   // 2.77.0: close a finished strip
        c.addView(btns)
        if (readAgo.isNotBlank()) c.addView(label(readAgo, 10f, Look.INK2))
    }
}

/** Reads afresh (2 GETs) and fills every strip on screen; from opening, return, a new job and the 30 s loop. */
internal fun AppCore.ghStripRefresh() {
    if (stripReading) return
    val gh = secrets.get("github") ?: ""
    if (gh.isBlank()) { ghStripFill(GhJob.endedStrip(prefs), ""); return }
    if (GhJob.current(prefs) == null) { ghStripFill(GhJob.endedStrip(prefs), ""); return }
    stripReading = true
    Thread {
        val s = try { GhJob.stripNow(gh, prefs) } catch (e: Exception) { null }
        val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        runOnUiThread { stripReading = false; ghStripFill(s ?: GhJob.endedStrip(prefs), if (s != null) "GitHub से पढ़ा: $at" else "") }
    }.start()
}

/** 2.75.0: on every return to the app: the strip is read afresh, a finished job's result or a key check's answer is shown. */
internal fun AppCore.ghOnResume() {
    val gh = secrets.get("github") ?: ""
    if (gh.isBlank()) return
    ghStripRefresh()
    val job = GhJob.current(prefs) != null
    val chk = prefs.getString(GhJob.KCHK, null) != null
    if (!job && !chk) return
    Thread {
        val k = if (chk) try { GhJob.keyCheckLook(gh, prefs) } catch (e: Exception) { null } else null
        val m = if (job) try { GhJob.look(gh, prefs) } catch (e: Exception) { null } else null
        runOnUiThread { k?.let { add(Msg("model", it, "info")) }; m?.let { add(Msg("model", it, "info")) }; if (m != null) ghStripRefresh() }
        if (GhJob.current(prefs) != null || prefs.getString(GhJob.KCHK, null) != null) ghJobWatch(gh)
    }.start()
}

/** 2.75.0: for pictures of the screens on the test phone only. Works only in a debuggable build (never on the owner's phone's
 *  release APK): `am start ... --es demo strip_run|strip_stop|strip_done --es look light|dark`. The sample is marked "नमूना". */
internal fun AppCore.screenDemo() {
    if (act.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
    val demo = act.intent?.getStringExtra("demo") ?: return
    act.intent?.getStringExtra("look")?.let { prefs.edit().putString("home_look", if (it == "light") "light" else "dark").apply(); renderHome() }
    val j = GhJob.Job("20261230-115302", "VIX लाइन ठीक करो", "backend/server_report.py", "sent", System.currentTimeMillis() - 12 * 60_000L,
        "India VIX लाइन में 'बदलाव None%' छपता है", "बदलाव न मिले तो None की जगह - दिखे")
    when (demo) {
        "strip_run" -> ui.postDelayed({
            val s = GhJob.strip(j, org.json.JSONObject().put("done", 3).put("try", 1), null, System.currentTimeMillis(), true)
            ghStripFill(s.copy(head = "नमूना: " + s.head), "GitHub से पढ़ा: अभी")
        }, 400)
        "strip_stop" -> { GhJob.keepLast(prefs, j.copy(at = System.currentTimeMillis() - 2 * 60_000L), "stopped", "चाबी को निजी रेपो 4g-ai-memory नहीं दिखता"); renderHome() }
        "strip_done" -> { GhJob.keepLast(prefs, j.copy(at = System.currentTimeMillis() - 9 * 60_000L), "ready", ""); renderHome() }
        "memory", "taken", "memhome" -> {   // 2.76.0: a sample memory (marked नमूना) to picture the याद screen, its filter and "हटाई हुई याद"
            val now = System.currentTimeMillis(); val d = 86_400_000L
            val sample = listOf(
                Triple("सीखा: नमूना टाइमआउट 1", "[4G AI • 12 दिस॰] नमूना: सर्वर टाइमआउट 90 से 45 सेकंड घटाया गया AiClient.kt", 18),
                Triple("सीखा: नमूना टाइमआउट 2", "[4G AI • 13 दिस॰] नमूना: सर्वर टाइमआउट 90 से 45 सेकंड घटाया गया (AiClient.kt)", 17),
                Triple("सीखा: नमूना पहुँच", "नमूना: सहायक GitHub खाता एक्सेस नहीं कर सकता", 16),
                Triple("सीखा: नमूना घाटा", "[BOT KING • 17 दिस॰] नमूना: बोट किंग V3 में आज ₹2,510 का नेट नुकसान हुआ है।", 13),
                Triple("सीखा: नमूना चारों", "[4G AI • 12 दिस॰] नमूना: \"चारों से:\" कमांड Commands.kt में नहीं — जोड़ना होगा", 18),
                Triple("सीखा: नमूना छूना", "नमूना: TV और BOT KING को नहीं छूना।", 18),
                Triple("सीखा: नमूना टोकन", "[BOT KING • 15 दिस॰] नमूना: धन टोकन रोज़ एक्सपायर होता है, सुबह 7 बजे ऑटो-रिन्यूअल", 15),
                Triple("BOT KING सुधार: नमूना B688", "नमूना B688: the five a day come from every share with clean data (2026-12-24, f999560)", 6))
            if (notebook.all().none { it.q.contains("नमूना") }) notebook.mergeFrom(sample.map { (q, a, ago) -> Notebook.Entry(q, a, now - ago * d) })
            if (demo == "taken") { MemFilter.apply(notebook, now); notebook.remove("BOT KING सुधार: नमूना B688") }
            when (demo) { "memory" -> renderNotebook(); "taken" -> renderTakenMemory(); else -> renderHome() }
        }
    }
}
