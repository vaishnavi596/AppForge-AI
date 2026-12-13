package ai.appforge.mobile.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 2.42.0: which way a chat message goes, in the same order as send(): a command, the app's own
 * calculator, the question split and solved part by part, the rule book, the knowledge pages,
 * and only then the outside AI. Pure Kotlin: the GitHub test bench runs real questions through it.
 */
object Router {
    data class Route(val path: String, val answer: String? = null, val plan: Brain.Plan? = null)

    /** The app's own solvers that need no phone (memory is added on the phone). */
    fun solvers(today: LocalDate): List<Pair<String, (String) -> String?>> = listOf(
        "कैलकुलेटर" to { t: String -> Calc.answer(t, today) },
        "घड़ी" to { t: String -> Toolbox.clockAnswer(t, today.atTime(LocalTime.now())) },
        "हल-किताब" to { t: String -> Playbook.answer(t)?.let { it.first + "\n" + it.second } },
        "ज्ञान-पन्ना" to { t: String -> Knowledge.direct(t)?.let { it.first + "\n" + it.second } })

    /** path: draw, command:ci, command:help, command:wf-list/run/rerun, command:self, command:work, clock, report, calc, plan-local, rules, knowledge, model, longread. */
    fun route(text: String, today: LocalDate, extra: List<Pair<String, (String) -> String?>> = emptyList(), now: LocalDateTime = today.atTime(LocalTime.NOON)): Route {
        val wf = Cmd.wf(text)
        if (wf == null && Cmd.drawAsk(text)) return Route("draw")
        val t0 = text.trim('।', '.', ' ', '?')
        if (Cmd.ciView(t0)) return Route("command:ci")
        if (Cmd.helpPack(t0)) return Route("command:help")
        if (wf != null) return Route("command:wf-$wf")
        if (Cmd.selfEdit(text) != null) return Route("command:self")
        if (Cmd.workAsk(text) != null) return Route("command:work")   // 2.45.0: plain-words change request, starts on the owner's yes
        if (Playbook.isBotKingReport(text)) return Route("report")
        if (Brain.split(text).size < 2) Toolbox.clockAnswer(text, now)?.let { return Route("clock", it) }   // 2.45.0: the phone clock, not the AI
        if (Brain.split(text).size < 2) Calc.answer(text, today)?.let { return Route("calc", it) }
        val all = solvers(today) + extra
        if (text.length <= LongRead.LONG) {
            val plan = Brain.plan(text, all)
            if (plan.parts.size >= 2) return if (plan.allSolved()) Route("plan-local", plan.localAnswer(), plan) else Route("model", null, plan)
        }
        Playbook.answer(text)?.let { return Route("rules", it.first + "\n" + it.second) }
        Knowledge.direct(text)?.let { return Route("knowledge", it.first + "\n" + it.second) }
        if (text.length > LongRead.LONG) return Route("longread")
        return Route("model", null, Brain.plan(text, all))
    }

    /** How complete the question to the AI is, 0..6: the question, the parts to answer, the checks, the answer shape, the real command list, and no part lost. */
    fun packetScore(plan: Brain.Plan, packet: String): Pair<Int, List<String>> {
        val miss = ArrayList<String>()
        if (!packet.contains("मालिक का सवाल")) miss.add("सवाल नहीं")
        if (!packet.contains("आपको क्या बताना है")) miss.add("क्या बताना है नहीं")
        if (!packet.contains("क्या जाँचना है")) miss.add("जाँच-सूची नहीं")
        if (!packet.contains("जवाब का ढाँचा")) miss.add("ढाँचा नहीं")
        if (!packet.contains(Brain.COMMANDS)) miss.add("असली कमांड-सूची नहीं")
        val lost = plan.open.filter { !packet.contains(it.text.take(40)) } + plan.solved.filter { !packet.contains("हिस्सा " + it.n) }
        if (lost.isNotEmpty()) miss.add("हिस्से छूटे: " + lost.joinToString(",") { it.n.toString() })
        return (6 - miss.size).coerceAtLeast(0) to miss
    }
}
