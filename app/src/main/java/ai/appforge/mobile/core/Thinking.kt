package ai.appforge.mobile.core

import ai.appforge.mobile.core.AppCore.Msg
import java.time.LocalDate

// 2.41.0: the order of thinking. 1 the app calculates itself, 2 splits the question and solves what it can,
// 3 lists what it could not, 4 packs only that into one clear question, 5 checks the answer (parts, sums, JS run on the phone),
// plus GitHub workflows (start / re-run) and its own journal (written after each job, read before code answers).

internal fun AppCore.solvers(): List<Pair<String, (String) -> String?>> = Router.solvers(LocalDate.now()) +
    ("पक्की याद" to { t: String -> notebook.find(t)?.takeIf { it.s >= 2 }?.a }) +
    ("फ़ोन" to { t: String -> if (Toolbox.phoneQuestion(t)) Toolbox.phoneText(phoneFacts()) else null })

/** Before rules, memory, web or AI. true = answered here, nothing else to do. */
internal fun AppCore.thinkFirst(text: String): Boolean {
    brainPlan = null
    val c = try { if (Brain.split(text).size < 2) Calc.answer(text, LocalDate.now()) else null } catch (e: Exception) { null }   // 2.42.0: a question in parts is split first
    if (c != null) { add(Msg("model", c, "calc", text)); return true }
    if (Brain.split(text).size < 2) {   // 2.45.0: the phone's own clock and state, not the AI
        Toolbox.clockAnswer(text, java.time.LocalDateTime.now())?.let { add(Msg("model", it, "calc", text)); return true }
        if (Toolbox.phoneQuestion(text)) { add(Msg("model", Toolbox.phoneText(phoneFacts()), "calc", text)); return true }
    }
    if (text.length > LongRead.LONG) return false
    val plan = try { Brain.plan(text, solvers()) } catch (e: Exception) { return false }
    if (plan.parts.size < 2) return false
    if (plan.allSolved()) { add(Msg("model", "🧩 ऐप ने सारे " + plan.parts.size + " हिस्से ख़ुद सुलझाए (बिना AI):\n\n" + plan.localAnswer(), "rules", text)); return true }
    brainPlan = plan
    if (plan.solved.isNotEmpty()) add(Msg("model", plan.note() + "\n\n" + plan.solved.joinToString("\n\n") { it.n.toString() + ". " + it.text + "\n" + it.answer }, "info"))
    else add(Msg("model", "🧩 सवाल के " + plan.parts.size + " हिस्से समझे; ऐप के अपने ज्ञान में इनका पक्का जवाब नहीं — AI से एक साफ़ सवाल-पैकेट में पूछ रहा।", "info"))
    return false
}

/** The packet that goes to the model: recent talk + one clear question (with the app's own sure parts and all evidence). */
internal fun AppCore.packHistory(history: List<ChatTurn>, chatCount: Int): List<ChatTurn> {
    if (history.isEmpty()) return history
    val q = history.last().text
    val talk = history.subList(0, minOf(chatCount, history.size - 1))
    val evidence = history.subList(minOf(chatCount, history.size - 1), history.size - 1).map { it.text }.filter { it.isNotBlank() }
    val plan = brainPlan?.takeIf { it.question == q || q.startsWith(it.question.take(60)) } ?: Brain.plan(q, solvers())
    val (old, recent) = Brain.oldTalk(talk)
    val pk = Brain.packet(plan, evidence, old)
    lastPacket = pk
    return recent + ChatTurn("user", pk)
}

/** Step 5: the answer is checked by the app. ask = the same model again (for parts it skipped). */
internal fun AppCore.checkAnswer(answer: String, history: List<ChatTurn>, userQ: String = "", ask: (List<ChatTurn>) -> AiAnswer): String {
    var text = Brain.tidyOpening(Brain.plainMath(answer))   // 2.43.1: no LaTeX on the phone • 2.46.1: no "मैंने समझा" opening, no "मालिक"
    val reqs = Toolbox.requests(text)   // 2.45.0: the AI asked for a tool: run it on the phone, then ask once more with the result
    if (reqs.isNotEmpty()) {
        stage("AI ने टूल माँगा: " + reqs.joinToString(", ") { it.first } + " — फ़ोन पर चला रहा")
        val res = reqs.joinToString("\n\n") { "[टूल " + it.first + (if (it.second.isNotBlank()) ": " + it.second.take(80) else "") + "]\n" + toolRun(it.first, it.second.ifBlank { userQ.ifBlank { history.lastOrNull()?.text.orEmpty() }.take(300) }) }
        val r = try { ask(history + ChatTurn("model", text) + ChatTurn("user", "ऐप ने आपके माँगे टूल चलाए। नतीजे:\n" + res + "\n\nअब इन्हीं नतीजों से मालिक के सवाल का पूरा जवाब दें। TOOL: दोबारा न लिखें।")) } catch (e: Exception) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
        text = if (r.error == null && r.text.isNotBlank() && Toolbox.requests(r.text).isEmpty()) Brain.tidyOpening(Brain.plainMath(r.text)) + "\n\n🔧 ऐप ने टूल चलाया: " + reqs.joinToString(", ") { it.first }
               else "🔧 टूल का नतीजा:\n" + res
    }
    // 2.46.2: parts come from the owner's own question, never from the packet (its evidence and old logs have numbered lines of their own)
    val q = userQ.ifBlank { history.lastOrNull()?.text ?: "" }
    val plan = brainPlan?.takeIf { it.parts.size >= 2 } ?: (if (Brain.split(q).size >= 2) try { Brain.plan(q, solvers()) } catch (e: Exception) { null } else null)
    if (plan == null || plan.open.size < 2) text = Brain.dropSurePerLine(text)
    if (plan != null) {
        val miss = Brain.missingParts(text, plan)
        if (miss.isNotEmpty()) {
            stage("जाँच: हिस्सा " + miss.joinToString(", ") { it.n.toString() } + " का जवाब नहीं आया — सिर्फ़ वही दोबारा पूछ रहा")
            val r = try { ask(history + ChatTurn("model", text) + ChatTurn("user", "आपने इन हिस्सों का जवाब नहीं दिया। सिर्फ़ इनका जवाब उसी नंबर से दीजिए:\n" + miss.joinToString("\n") { it.n.toString() + ". " + it.text })) } catch (e: Exception) { AiAnswer("", emptyList(), e.javaClass.simpleName) }
            text += if (r.error == null && r.text.isNotBlank() && r.text.trim() != "null") "\n\n(बाक़ी हिस्से, ऐप के दोबारा पूछने पर:)\n" + r.text.trim() else "\n\n⚠ हिस्सा " + miss.joinToString(", ") { it.n.toString() } + " का जवाब नहीं आया"
        }
    }
    val js = Brain.jsBlocks(text)
    if (js.isNotEmpty()) {
        stage("AI का हिसाब-कोड फ़ोन पर चला रहा (बिना नेट)")
        js.forEachIndexed { i, code -> text += "\n\n🧮 ऐप ने हिसाब-कोड " + (i + 1) + " ख़ुद चलाया, असली नतीजा:\n" + JsBox.run(this, code) }
    }
    if (Brain.falseDoneClaim(text) && !text.contains("⚠ झूठा दावा"))   // 2.50.0
        text += "\n\n⚠ झूठा दावा: ऊपर AI ने कोई काम \"कर दिया/चला दिया\" लिखा है — AI कोड बदल या कुछ चला नहीं सकता, असल में कुछ नहीं हुआ। असली काम ये आदेश करते हैं: \"workflow चलाओ <नाम>\", \"ऐप बदलो: …\", \"बॉट बदलो: …\"।"
    val wrong = try { Calc.checkText(text) } catch (e: Exception) { emptyList() }
    if (wrong.isNotEmpty()) text += "\n\n🧮 ऐप की हिसाब-जाँच (AI की ग़लती):\n" + wrong.joinToString("\n") { "• " + it }
    val fake = try { Brain.fakeCommands(text) } catch (e: Exception) { emptyList() }
    if (fake.isNotEmpty()) text += "\n\n⚠ ऐप में यह कमांड नहीं है: " + fake.joinToString(", ") + "\nअसली कमांड: " + Brain.COMMANDS
    return text
}

// ---------------- workflows ----------------
internal fun AppCore.workflowCommand(text: String): Boolean {
    val t = text.trim().trimEnd('।', '.', '?', '!')
    val wait = pendingWf
    if (wait != null && Cmd.yes(t)) { pendingWf = null; runWorkflow(wait.first, wait.second, true); return true }
    if (wait != null && Regex("^(?:नहीं|नही|ना|no|मत चलाओ|रहने दो|रद्द)$", RegexOption.IGNORE_CASE).matches(t)) { pendingWf = null; add(Msg("model", "ठीक है, नहीं चलाया।", "info")); return true }   // 2.73.2
    val kind = Actions.command(t) ?: return false
    pendingWf = null
    runWorkflow(kind, t, false)
    return true
}

/** 2.42.0: one repo's workflows as chat lines; a long list shows the runnable ones and a count. */
internal fun wfBlock(name: String, repo: String, tok: String, full: Boolean): String {
    val l = Actions.workflows(repo, tok)
    if (l.isEmpty()) return "⚠ " + name + " के workflow नहीं मिले (चाबी/नेट देखें)"
    val line = { w: Actions.Wf -> "• " + w.name + " (" + w.file + ")" + (if (w.dispatch) " ▶" else "") }
    if (full || l.size <= 12) return "⚙ " + name + " (" + l.size + "):\n" + l.joinToString("\n") { line(it) } + "\n▶ = आप चला सकते हैं"
    val run = l.filter { it.dispatch }
    return "⚙ " + name + ": कुल " + l.size + " workflow, इनमें " + run.size + " आप चला सकते हैं ▶:\n" + run.take(25).joinToString("\n") { line(it) } +
        (if (run.size > 25) "\n… और " + (run.size - 25) else "") + "\nपूरी सूची: '" + (if (name == "BOT KING") "bot" else name.lowercase()) + " workflow सूची'"
}

internal fun AppCore.runWorkflow(kind: String, words: String, confirmed: Boolean) {
    val tok = secrets.get("github") ?: ""
    if (tok.isBlank()) { add(Msg("model", "workflow के लिए सेटिंग → चाबियाँ में GitHub चाबी चाहिए।", "info")); return }
    val (name, repo) = Actions.repoOf(words)
    if (kind != "list" && name != "4G AI" && !confirmed) {   // BOT KING / TV can deploy: ask once
        pendingWf = Pair(kind, words)
        add(Msg("model", Plain.ask("⚠ यह " + name + " का GitHub काम (workflow) है; यह सर्वर या ऐप पर असर डाल सकता है। पक्का चलाना है?", "▶ हाँ, चलाओ" to "हाँ चलाओ", "✋ नहीं" to "नहीं"), "info"))
        return
    }
    busy = true
    startWork("workflow: " + words.take(60))
    stage("GitHub से workflow पढ़ रहा: " + name)
    Thread {
        val out = try {
            when (kind) {
                "list" -> {   // 2.42.0: straight from GitHub, no model; no repo named = all three
                    val which = Actions.named(words)?.let { listOf(it) } ?: Actions.REPOS.keys.toList()
                    val full = which.size == 1
                    val parts = java.util.concurrent.ConcurrentHashMap<String, String>()
                    which.map { n -> Thread { parts[n] = wfBlock(n, Actions.REPOS[n]!!, tok, full) }.also { it.start() } }.forEach { it.join(15000) }
                    which.joinToString("\n\n") { parts[it] ?: ("⚠ " + it + ": पढ़ नहीं पाया") } +
                        "\n\nचलाने के लिए: 'workflow चलाओ <नाम>' / 'workflow chalao <naam>'  •  फेल हिस्से दोबारा: 'CI दोबारा चलाओ' / 'ci dobara chalao'"
                }
                "rerun" -> {
                    val r = Actions.lastFailed(repo, tok)
                    if (r == null) "✅ " + name + " में ताज़ा कोई फेल रन नहीं, दोबारा चलाने को कुछ नहीं।" else Actions.rerunFailed(repo, r, tok).also { if (it.startsWith("🔁")) journalNote("CI दोबारा चलाया: " + name + " • " + r.name) }
                }
                else -> {
                    val l = Actions.workflows(repo, tok)
                    val w = Actions.pick(l, Cmd.stripWf(words))
                    if (w == null) "कौन-सा workflow? " + name + " में ये हैं:\n" + l.joinToString("\n") { "• " + it.name } + "\nफिर लिखें: 'workflow चलाओ <नाम>'"
                    else Actions.dispatch(repo, w, Actions.defaultBranch(repo, tok), tok).also { if (it.startsWith("▶")) journalNote("workflow चलाया: " + name + " • " + w.name) }
                }
            }
        } catch (e: Exception) { "⚠ गड़बड़ी: " + e.javaClass.simpleName }
        runOnUiThread { busy = false; finishWork(!out.startsWith("⚠") && !out.startsWith("⛔")); add(Msg("model", out, "info")) }
    }.start()
}

// ---------------- journal: written by the app after each job, read before code/CI answers ----------------
internal fun AppCore.journalNote(note: String) {
    if (!prefs.getBoolean("journal_auto", true)) return
    val tok = secrets.get("github") ?: ""
    if (tok.isBlank()) return
    val w = whenText()
    Thread { try { Journal.append(tok, w, "🤖 (ऐप ने ख़ुद लिखा) " + note); journalCache = null } catch (e: Exception) { } }.start()
}

/** Blocking (background thread). Own journal (last entries) + BOT KING work-log titles, cached for 10 minutes. */
internal fun AppCore.journalContext(): String {
    val c = journalCache
    if (c != null && System.currentTimeMillis() - c.first < 10 * 60_000L) return c.second
    val tok = secrets.get("github") ?: ""
    val mine = try { Journal.readMine(tok).first ?: "" } catch (e: Exception) { "" }
    val bk = try { Journal.summaryText(Journal.summarize(Journal.recentLog(), 6)) } catch (e: Exception) { "" }
    val text = (if (mine.isNotBlank()) "4G AI का अपना जर्नल (ताज़ा):\n" + mine.takeLast(2500) + "\n\n" else "") + (if (bk.isNotBlank()) "BOT KING काम-लॉग (ताज़ा शीर्षक):\n" + bk.take(2000) else "")
    journalCache = Pair(System.currentTimeMillis(), text)
    return text
}
