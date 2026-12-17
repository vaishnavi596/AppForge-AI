package ai.appforge.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 2.45.0: lists kept whole, "N नंबर", work requests, the tool box, the clock and file details. */
class AssistTest {
    private val fixes = "सबसे ज़रूरी 5 सुधार:\n1. **टूल-बक्सा:** हर सवाल पर AI ख़ुद टूल चुनेगा।\n2. **घड़ी:** समय और तारीख़।\n" +
        "3. **मेटाडेटा:** फ़ाइल और फ़ोटो।\n4. **लंबी फ़ाइल:** टुकड़े।\n5. **जाँच-बेंच:** टूल सही चुना या नहीं।\n\nक्या बनाऊँ?"

    @Test fun listIsKeptWhole() {
        val l = Lists.extract(fixes)!!
        assertEquals(5, l.items.size)
        assertTrue(l.title.contains("5 सुधार"))
        assertTrue(l.items[4].contains("जाँच-बेंच"))
        assertNull(Lists.extract("बस एक लाइन, कोई सूची नहीं"))
        val back = Lists.fromJson(Lists.toJson(listOf(l)))
        assertEquals(l.items, back.single().items)
    }

    @Test fun numberReference() {
        assertEquals(5, Lists.ref("आपने 5 नंबर जो सुधार थे वो लगा दे"))
        assertEquals(5, Lists.ref("नंबर 5 वाला"))
        assertEquals(5, Lists.ref("पाँचवाँ सुधार लगाओ"))
        assertEquals(3, Lists.ref("तीसरा वाला ठीक करो"))
        assertEquals(2, Lists.ref("point 2 lagao"))
        assertEquals(4, Lists.ref("चार नंबर"))
        assertNull(Lists.ref("मुझे दो सेब चाहिए"))
        assertNull(Lists.ref("पहले की बात याद करो"))
        val r = Lists.resolveText("5 नंबर लगा दो", listOf(Lists.extract(fixes)!!))!!
        assertTrue(r.contains("5. **जाँच-बेंच") || r.contains("5. जाँच-बेंच"))
    }

    @Test fun oldTalkKeepsListItems() {
        val turns = listOf(ChatTurn("model", fixes)) + (1..9).map { ChatTurn(if (it % 2 == 0) "model" else "user", "बात $it") }   // 2.50.0: the last 8 stay in full, so 9 turns push the list into the old lines
        val (old, _) = Brain.oldTalk(turns)
        assertTrue(old, old.contains("5. जाँच-बेंच"))
    }

    @Test fun workRequests() {
        assertEquals("APP", Cmd.workAsk("आपने 5 नंबर जो सुधार थे वो लगा दे")?.first)
        assertEquals("APP", Cmd.workAsk("ऐप में डार्क मोड जोड़ दो")?.first)
        assertEquals("BK", Cmd.workAsk("बॉट किंग का स्टॉप-लॉस वाला बग ठीक कर दो")?.first)
        assertNull(Cmd.workAsk("BOT KING में स्टॉप-लॉस कैसे लगाते हैं?"))
        assertNull(Cmd.workAsk("ऐप बदलो: बटन बड़ा करो"))   // the old exact command keeps its own way
        assertNull(Cmd.workAsk("लगाओ"))
        assertNull(Cmd.workAsk("CI दोबारा चलाओ"))
    }

    @Test fun toolBox() {
        assertEquals(listOf("phone" to "बैटरी"), Toolbox.requests("TOOL: phone | बैटरी"))
        assertEquals("clock", Toolbox.requests("कुछ बात\n**TOOL: clock**")[0].first)
        assertTrue(Toolbox.requests("TOOL: rm_rf | सब").isEmpty())
        assertTrue(Toolbox.onlyRequests("TOOL: list | 5 नंबर"))
        val now = LocalDateTime.of(2026, 12, 13, 19, 25)
        val c = Toolbox.clockAnswer("अभी कितने बजे हैं", now)!!
        assertTrue(c, c.contains("7:25") && c.contains("रविवार") && c.contains("दिसंबर"))
        assertNotNull(Toolbox.clockAnswer("आज कौन सा दिन है?", now))
        assertNull(Toolbox.clockAnswer("10 दिन बाद कौन सा दिन होगा", now))
        assertTrue(Toolbox.phoneQuestion("बैटरी कितनी है"))
        assertTrue(!Toolbox.phoneQuestion("बैटरी जल्दी क्यों ख़त्म होती है"))
        assertTrue(Brain.packet(Brain.plan("Kotlin क्या है", emptyList()), emptyList(), "").contains("TOOL:"))
        assertEquals("clock", Router.route("अभी कितने बजे हैं?", LocalDate.of(2026, 12, 13)).path)
        assertEquals("command:work", Router.route("5 नंबर वाला सुधार लगा दो", LocalDate.of(2026, 12, 13)).path)
    }

    @Test fun fileDetailsAndSearch() {
        val m = DocRead.metaText(mapOf("name" to "bill.jpg", "size" to "2097152", "taken" to "2026:12:01 10:00:00", "gps" to "26.1, 85.3"))
        assertTrue(m, m.contains("2.0 MB") && m.contains("bill.jpg") && m.contains("GPS"))
        assertEquals("", DocRead.metaText(emptyMap()))
        val text = (1..40).joinToString("\n\n") { if (it == 33) "गोदाम का किराया 18000 रुपये महीना है।" else "पैराग्राफ़ $it में सामान्य बातें लिखी हैं, कुछ ख़ास नहीं।" }
        val f = Toolbox.fileSearch("notes.txt", text, "गोदाम का किराया कितना है")
        assertTrue(f, f.contains("18000"))
    }
}
