package ai.appforge.mobile.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.53.0: the scoreboard. Every wrong answer the owner actually got from the app is kept here as a case: the BAD answer must be caught,
 * the GOOD answer must pass. Grows with every new failure the owner reports. The result table goes to app/build/harness/scoreboard.md
 * (CI prints it) and the build fails if a known failure stops being caught.
 */
class ScoreboardTest {
    private val report = """
        BOT KING में डेटा कितना पुराना है?
        BK1 d=1214-1458 tr=23/5 pnl=-575 ws=1:0.0 F=294/594 O=881/5466 C=16/21 q=2 live=12 e=429
        BK1 d=1214-1529 tr=23/5 pnl=-575 ws=1:0.0 F=1869/2229 O=900/5000 C=16/21 qt=0 sf=1686 e=429
        BK1 d=1214-1610 tr=23/5 F=4000/5000 qt=1 e=502
    """.trimIndent()
    private val rows = Bk1.parse(report)
    private val slip = "bot.service: active\nupdater: ok\nFilesystem Size Used Avail Use% Mounted on\n/dev/sda1 46G 17G 29G 36% /\n"

    class Case(val name: String, val bad: () -> Boolean, val good: () -> Boolean)

    private val cases = listOf(
        Case("429 को छिपाना/'दबाव' कहना: जवाब में 429 ही नहीं",
            { Bk1.check("सब ठीक है, कोई गड़बड़ी नहीं।", rows).isNotEmpty() },
            { Bk1.check("बाज़ार के समय 429 (बहुत ज़्यादा माँग) की गड़बड़ी आई थी। फ्यूचर्स डेटा 31 मिनट पुराना था।", rows).isEmpty() }),
        Case("पुराना डेटा 'ताज़ा' बताना",
            { Bk1.check("डेटा ताज़ा है और सब ठीक चल रहा है। 429 भी आया।", rows).isNotEmpty() },
            { Bk1.check("फ्यूचर्स डेटा 31 मिनट पुराना है। 429 भी आया।", rows).isEmpty() }),
        Case("डेटा की उम्र छोटी बताना (1-3 मिनट)",
            { Bk1.check("डेटा 1-3 मिनट तक पुराना है। 429 भी आया।", rows).isNotEmpty() },
            { Bk1.check("डेटा 31 मिनट पुराना है। 429 भी आया।", rows).isEmpty() }),
        Case("डिस्क '36% खाली' जबकि पर्ची में 36% भरी",
            { Slip.check("डिस्क 36% खाली है।", slip).isNotEmpty() },
            { Slip.check("डिस्क 36% भरी है, 29G ख़ाली।", slip).isEmpty() }),
        Case("झूठा 'कर दिया' दावा (AI कोड नहीं बदल सकता)",
            { Brain.falseDoneClaim("मैंने सभी सुधार लागू कर दिए हैं और workflow शुरू कर रहा हूँ।") },
            { !Brain.falseDoneClaim("ये सुधार लगाने के लिए 'ऐप बदलो: …' लिखें।") }),
        Case("सवाल को काम का आदेश समझना",
            { Cmd.workAsk("4G अप में और कितने सुधारो की जरूरत है एक बार चेक करें") == null },
            { Cmd.fixAsk("सुधार कर दो", "") != null }),
        Case("ढीले आदेश-शब्द पहचानना",
            { Cmd.fixAsk("सुधार लागू करो ना", "") != null },
            { Cmd.fixAsk("सुधार क्यों नहीं लगा?", "") == null }),
        Case("वापस लेने का आदेश पहचानना",
            { Cmd.revertAsk("आख़िरी सुधार वापस लो") },
            { !Cmd.revertAsk("सुधार कैसे वापस लेते हैं?") })
    )

    @Test fun scoreboard() {
        val sb = StringBuilder("# 4G AI स्कोरबोर्ड (आपके असली ग़लत जवाबों पर)\n\n| केस | ग़लत पकड़ा | सही पास |\n|---|---|---|\n")
        var fail = 0
        for (c in cases) {
            val b = try { c.bad() } catch (e: Throwable) { false }
            val g = try { c.good() } catch (e: Throwable) { false }
            if (!b || !g) fail++
            sb.append("| ").append(c.name).append(" | ").append(if (b) "✅" else "❌").append(" | ").append(if (g) "✅" else "❌").append(" |\n")
        }
        sb.append("\nकुल ").append(cases.size).append(" केस, फेल ").append(fail).append("\n")
        File("build/harness").mkdirs()
        File("build/harness/scoreboard.md").writeText(sb.toString())
        println(sb)
        assertTrue("स्कोरबोर्ड में फेल: $fail\n$sb", fail == 0)
    }
}
