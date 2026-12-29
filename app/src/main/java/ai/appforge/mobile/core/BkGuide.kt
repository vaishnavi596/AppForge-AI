package ai.appforge.mobile.core

/**
 * 2.72.4: what 4G AI reads before every BOT KING change, and the hard file lock of step 1 (display fixes only).
 * The lock is an ALLOW-list in the app's own code: a file that is not named here cannot be changed, whatever the AI writes,
 * so a new file is locked by default. Trade rules, Demo/Delta, records and the server updater stay out of reach.
 * No keys, addresses or account details here: both repos are public.
 */
object BkGuide {
    /** Step 1: display and report text only. Exact paths. */
    val ALLOW = listOf(
        "backend/server_report.py",
        "src/v3_morning_page.py",
        "src/crypto_page.py",
        "src/v3_server_desk.py",
        "src/i18n.py",
    )

    /** Exact match only: no "..", no "./", no backslash, no leading "/", no case trick, no other file. */
    fun allowed(path: String, list: List<String> = ALLOW): Boolean {
        if (path.isEmpty() || path.contains("..") || path.contains('\\') || path.startsWith("/") || path.contains("//") || path.startsWith("./") || path.contains("/./")) return false
        if (path.any { it.isWhitespace() || it.code < 32 }) return false
        return path in list
    }

    const val TEXT = """BOT KING (volume-king) के लिए 4G AI की किताब • पहला चरण: सिर्फ़ दिखने वाले सुधार
- सर्वर की "पूरी रिपोर्ट" की हर लाइन backend/server_report.py में बनती है। हर लाइन का अपना फ़ंक्शन है: WS लाइन = _ws2_line, W3 = _w3_line, NT = _nt_line, CV = _cv_line, GP = _gp_line, DH = _dh_line। लाइन का पहला शब्द (WS|, W3| …) फ़ाइल में खोजो।
- रिपोर्ट में "None" छपे तो अक्सर वजह x.get("k", 0) है: key मौजूद हो पर उसका मान None हो, तो 0 नहीं आता। गिनती के लिए सही: (x.get("k") or 0)। दिखाने के लिए "-" चाहिए तो (v if v is not None else "-") लिखो, (v or "-") नहीं: उससे असली 0 भी "-" बन जाता है (29 दिसंबर की परख में VIX का बदलाव 0.0 होता तो "-" दिखता)। जहाँ "%s" में None जाता है, वहीं सुधारो।
- फ़ोन की होम के कार्ड: src/v3_morning_page.py • क्रिप्टो पेज: src/crypto_page.py • सर्वर-डेस्क: src/v3_server_desk.py • अनुवाद: src/i18n.py।
- बाकी हर फ़ाइल पर ताला है (सौदों के नियम, Demo/Delta, रिकॉर्ड, सर्वर अपडेटर, ops/, src/main.py भी)। वहाँ का बदलाव ऐप ख़ुद रोक देगा।
- दूसरी जगहें (ताले में; सिर्फ़ यह जानने को कि बात कहाँ बनती है, ताकि हर शिकायत रिपोर्ट-फ़ाइल में न ढूँढी जाए): Demo/Delta पेज का दिखना src/delta_demo_page.py और src/delta_rules_page.py, उनके पीछे का हिसाब backend/delta_demo.py और backend/delta_rules.py • क्रिप्टो paper इंजन backend/crypto_engine.py • सौदे का बोट backend/auto_bot.py, paper सौदे backend/server_paper_positions.py, शेयर-मोमेंटम backend/momentum_paper.py • फ़ोन से सर्वर के पते src/clone_v2_gateway.py, सर्वर के रास्ते backend/clone_v2_gateway.py • ऑप्शन src/option_ticket.py, src/v3_option_position.py • वॉचलिस्ट src/watchlist_policy.py। पेज पर लिखा शब्द जिस फ़ाइल में है, वह अक्सर सिर्फ़ दिखाती है; ग़लत आँकड़ा उसके पीछे वाली फ़ाइल में बनता है।
- Python 3.9: f-string के अंदर बैकस्लैश नहीं, match/case नहीं, "X | None" वाला type नहीं।
- हिंदी वाक्य के अंत में "।" (चीनी "。" नहीं)।
- पुरानी ग़लती (25 दिसंबर): "hटाNone" के लिए ऐसी लाइन बदली गई जहाँ वह शब्द बनता ही नहीं था; जाँच हरी हुई, गड़बड़ी वहीं रही। पहले वह असली लाइन ढूँढो जो ग़लत शब्द छापती है, और बदलाव उसी लाइन पर करो।"""
}
