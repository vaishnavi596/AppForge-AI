package ai.appforge.mobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 2.17.0: one AI + read-only repo tools in a loop (the AI asks, the app fetches on the phone, the AI continues).
 *  Provider-agnostic: NVIDIA models are one Provider; a Claude/other provider is one more small class with the same step(). */
object Agent {
    class ToolCall(val id: String, val name: String, val args: String)
    class Turn(val text: String, val calls: List<ToolCall>, val raw: JSONObject?, val error: String?)
    class Result(val text: String, val coverage: String, val error: String?, val model: String)

    interface Provider {
        val label: String
        /** msgs are OpenAI-style (user / assistant / tool). tools empty = final answer round. */
        fun step(system: String, msgs: JSONArray, tools: JSONArray, toolChoice: String): Turn
    }

    /** 2.47.0: one AI step may take at most 90 s; then the fast model is asked once. */
    /** 2.47.5: names the answer uses that no read text holds get a mark where they stand, plus one line at the end. */
    fun markUnread(text: String, names: List<String>): String {
        var t = text
        for (n in names) t = Regex("(?<![A-Za-z0-9_])" + Regex.escape(n) + "(?![A-Za-z0-9_])(\\(\\))?`?").replace(t) { m -> m.value + " (⚠ अनपढ़ा)" }
        return t + "\n\n⚠ अनजाँचे नाम (पढ़े पाठ में नहीं मिले, ग़लत हो सकते हैं): " + names.joinToString(", ")
    }

    const val STEP_MS = 90000
    class NvidiaProvider(val key: String, val model: String) : Provider {
        override val label: String get() = model.substringAfter('/')
        override fun step(system: String, msgs: JSONArray, tools: JSONArray, toolChoice: String): Turn {
            val all = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            for (i in 0 until msgs.length()) all.put(msgs.get(i))
            val body = JSONObject().put("model", model).put("messages", all).put("max_tokens", 3500).put("temperature", 0.2)
            if (tools.length() > 0) body.put("tools", tools).put("tool_choice", toolChoice)
            val k = AiClient.cleanKey(key)
            if (k.length < 20) return Turn("", emptyList(), null, "NVIDIA चाबी ख़ाली या अधूरी (चाबी)")
            val conn = URL(AiClient.NVIDIA_URL).openConnection() as HttpURLConnection
            return try {
                conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = STEP_MS; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Authorization", "Bearer $k")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) return Turn("", emptyList(), null, (if (code == 410 || code == 404) "मॉडल बंद ($code)" else "HTTP $code") + " " + raw.take(240))   // 2.61.0: the whole reason, not 80 chars
                val msg = JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return Turn("", emptyList(), null, "ख़ाली जवाब")
                val tc = msg.optJSONArray("tool_calls")
                val calls = ArrayList<ToolCall>()
                if (tc != null) for (i in 0 until tc.length()) {
                    val f = tc.getJSONObject(i).optJSONObject("function") ?: continue
                    calls.add(ToolCall(tc.getJSONObject(i).optString("id", "call$i"), f.optString("name"), f.optString("arguments", "{}")))
                }
                Turn(msg.optString("content", "").let { if (it == "null") "" else it }.trim(), calls, msg, null)
            } catch (e: java.net.SocketTimeoutException) {
                Turn("", emptyList(), null, "टाइमआउट: मॉडल " + (STEP_MS / 1000) + " सेकंड में नहीं बोला (धीमा/भारी)")
            } catch (e: Exception) {
                Turn("", emptyList(), null, "नेटवर्क: " + e.javaClass.simpleName + " " + (e.message ?: "").take(50))
            } finally {
                conn.disconnect()
            }
        }
    }

    /** 2.41.0: Claude with the same read-only tools. OpenAI-style msgs are turned into Anthropic tool_use / tool_result blocks. */
    class ClaudeProvider(private val key: String) : Provider {
        override val label: String get() = AiClient.claudeModelId.ifBlank { "claude" }
        override fun step(system: String, msgs: JSONArray, tools: JSONArray, toolChoice: String): Turn {
            val model = AiClient.claudeModel(key)
            if (model.isBlank()) return Turn("", emptyList(), null, "Claude: मॉडल-सूची नहीं मिली (चाबी)")
            val out = JSONArray()
            fun add(role: String, block: JSONObject) {
                val last = if (out.length() > 0) out.getJSONObject(out.length() - 1) else null
                if (last != null && last.optString("role") == role) last.getJSONArray("content").put(block)
                else out.put(JSONObject().put("role", role).put("content", JSONArray().put(block)))
            }
            for (i in 0 until msgs.length()) {
                val m = msgs.getJSONObject(i)
                when (m.optString("role")) {
                    "tool" -> add("user", JSONObject().put("type", "tool_result").put("tool_use_id", m.optString("tool_call_id")).put("content", m.optString("content").ifBlank { "(ख़ाली)" }))
                    "assistant" -> {
                        val t = m.optString("content", "").let { if (it == "null") "" else it }
                        if (t.isNotBlank()) add("assistant", JSONObject().put("type", "text").put("text", t))
                        val tc = m.optJSONArray("tool_calls")
                        if (tc != null) for (k in 0 until tc.length()) {
                            val f = tc.getJSONObject(k).getJSONObject("function")
                            val input = try { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                            add("assistant", JSONObject().put("type", "tool_use").put("id", tc.getJSONObject(k).optString("id")).put("name", f.optString("name")).put("input", input))
                        }
                    }
                    else -> add("user", JSONObject().put("type", "text").put("text", m.optString("content").ifBlank { "…" }))
                }
            }
            val tl = if (tools.length() > 0) tools else RepoTools.schema()
            val ct = JSONArray()
            for (i in 0 until tl.length()) { val f = tl.getJSONObject(i).getJSONObject("function"); ct.put(JSONObject().put("name", f.getString("name")).put("description", f.optString("description")).put("input_schema", f.getJSONObject("parameters"))) }
            val body = JSONObject().put("model", model).put("max_tokens", 4000).put("system", system).put("messages", out).put("tools", ct)
                .put("tool_choice", JSONObject().put("type", if (toolChoice == "none" || tools.length() == 0) "none" else "auto"))
            val (code, raw) = AiClient.claudeHttp(AiClient.CLAUDE_URL, key, body.toString())
            if (code == -1) return Turn("", emptyList(), null, raw)
            if (code !in 200..299) return Turn("", emptyList(), null, "Claude HTTP $code " + raw.take(100))
            val content = JSONObject(raw).optJSONArray("content") ?: return Turn("", emptyList(), null, "ख़ाली जवाब")
            val sb = StringBuilder(); val calls = ArrayList<ToolCall>(); val tcs = JSONArray()
            for (i in 0 until content.length()) {
                val b = content.getJSONObject(i)
                when (b.optString("type")) {
                    "text" -> sb.append(b.optString("text"))
                    "tool_use" -> {
                        val args = (b.optJSONObject("input") ?: JSONObject()).toString()
                        calls.add(ToolCall(b.optString("id"), b.optString("name"), args))
                        tcs.put(JSONObject().put("id", b.optString("id")).put("type", "function").put("function", JSONObject().put("name", b.optString("name")).put("arguments", args)))
                    }
                }
            }
            val rawMsg = JSONObject().put("role", "assistant").put("content", sb.toString())
            if (tcs.length() > 0) rawMsg.put("tool_calls", tcs)
            return Turn(sb.toString().trim(), calls, rawMsg, null)
        }
    }

    /** 2.48.0: Gemini through Google's OpenAI-compatible endpoint (same tool loop as NVIDIA). */
    class GeminiProvider(private val key: String, private val model: String) : Provider {
        override val label: String get() = model.trim().ifEmpty { AiClient.DEFAULT_MODEL }
        override fun step(system: String, msgs: JSONArray, tools: JSONArray, toolChoice: String): Turn {
            val all = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            for (i in 0 until msgs.length()) all.put(msgs.get(i))
            val body = JSONObject().put("model", label).put("messages", all).put("max_tokens", 3500).put("temperature", 0.2)
            if (tools.length() > 0) body.put("tools", tools).put("tool_choice", toolChoice)
            val k = AiClient.cleanKey(key)
            if (k.length < 20) return Turn("", emptyList(), null, "Gemini चाबी ख़ाली या अधूरी (चाबी)")
            val conn = URL("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions").openConnection() as HttpURLConnection
            return try {
                conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 240000; conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Authorization", "Bearer $k")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) return Turn("", emptyList(), null, "HTTP $code " + raw.take(80))
                val msg = JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return Turn("", emptyList(), null, "ख़ाली जवाब")
                val tc = msg.optJSONArray("tool_calls")
                val calls = ArrayList<ToolCall>()
                if (tc != null) for (i in 0 until tc.length()) {
                    val f = tc.getJSONObject(i).optJSONObject("function") ?: continue
                    calls.add(ToolCall(tc.getJSONObject(i).optString("id", "call$i"), f.optString("name"), f.optString("arguments", "{}")))
                }
                Turn(msg.optString("content", "").let { if (it == "null") "" else it }.trim(), calls, msg, null)
            } catch (e: java.net.SocketTimeoutException) {
                Turn("", emptyList(), null, "टाइमआउट: Gemini 240 सेकंड में नहीं बोला")
            } catch (e: Exception) {
                Turn("", emptyList(), null, "नेटवर्क: " + e.javaClass.simpleName + " " + (e.message ?: "").take(50))
            } finally {
                conn.disconnect()
            }
        }
    }

    fun runGemini(key: String, model: String, history: List<ChatTurn>, token: String, say: (String) -> Unit): Result {
        carry = null
        return run(GeminiProvider(key, model), history, token, say, 14, false)
    }

    fun runClaude(key: String, history: List<ChatTurn>, token: String, say: (String) -> Unit): Result {
        carry = null
        return run(ClaudeProvider(key), history, token, say, 14, false)
    }

    /** Set by the chat screen: false while the app is in the background. The loop waits for the app to come back instead of failing on the cut network. */
    @Volatile var inForeground: Boolean = true

    private fun awaitForeground(say: (String) -> Unit) {
        if (inForeground) return
        say("⏸ ऐप पीछे है — लौटते ही वहीं से जारी रखूँगा (10 मिनट तक रुकूँगा)")
        var left = 600
        while (!inForeground && left > 0) { try { Thread.sleep(1000L) } catch (e: Exception) { }; left-- }
        if (inForeground) { say("▶ ऐप लौट आया — जारी"); try { Thread.sleep(1500L) } catch (e: Exception) { } }   // let the network wake up
    }

    private const val SYSTEM = "आप AppForge AI हैं, मालिक के निजी इंजीनियर-सहायक। मालिक के ऐप/रेपो (4G AI, TV, BOT KING, और जोड़े गए) कोड आप टूल्स से ख़ुद पढ़ सकते हैं। " +
        "नियम: (0-ख) आप कोड नहीं बदल सकते और कोई workflow/काम चला नहीं सकते; कभी न लिखें 'लागू कर दिया/चला दिया/शुरू कर रहा हूँ'। सिर्फ़ सुझाएँ और मालिक को सही आदेश बताएँ (workflow चलाओ <नाम>, ऐप बदलो: …, बॉट बदलो: …)। (0-क) संख्या सिर्फ़ मालिक की रिपोर्ट, ऐप के 'पक्का' खाने या पढ़ी फ़ाइल से लें; अपनी गिनती/अंदाज़ी संख्या न बनाएँ। जिस फ़ाइल को read_file से पूरा नहीं पढ़ा, उसमें बदलाव का सुझाव न दें। (1) कोड, CI या ऐप के बारे में जवाब देने से पहले असली फ़ाइलें पढ़ें: पहले tree, फिर grep/read_file। कोई लाइन या शब्द कहाँ बनता है (जैसे 'BK1 ' या 'छोटी रिपोर्ट') यह ढूँढना हो तो search टूल एक बार चलाएँ (वह पूरी repo की सब फ़ाइलें देखता है), फ़ाइल-दर-फ़ाइल grep नहीं। (2) अंदाज़ा पक्की बात बनाकर न कहें; जो नहीं पढ़ा वह साफ़ कहें। " +
        "(3) जवाब में फ़ाइल:लाइन का हवाला दें। (4) सरल हिंदी में, छोटा और साफ़। (5) ज़्यादा से ज़्यादा 10 बार टूल चलाएँ, पर 5-6 बार के भीतर जवाब देने की कोशिश करें; सवाल से जुड़ी फ़ाइलें ही पढ़ें (जैसे फ़िल्टर पर सवाल हो तो filter_lab.py / auto_bot.py, बाक़ी नहीं)। (6) आप रेपो में ख़ुद फ़ाइल नहीं बदलते, पर कोड लिख सकते हैं: पूरा चलने-लायक़ कोड कोड-ब्लॉक में दें (फ़ाइल का नाम और जगह बताकर); ऐप का अपना कोड बदलने का काम 'ऐप बदलो: …' से होता है। (B) BOT KING के सवाल पर: पहले repo volume-king की docs/BOT_KING_DECISIONS_20261209.md और docs/BOT_KING_WORK_LOG.md का सबसे नया हिस्सा पढ़ें (सबसे बड़े B-नंबर वाला छोर; ऐप ने ताज़ा हिस्सा और बाक़ी सुधारों की सूची साथ भेजी है; जो बन चुका उसे दोबारा सुझाव न बनाएँ); मालिक ने इसी या ठीक पिछले संदेश में रिपोर्ट/BK1 लाइनें चिपकाई हों तो वही आधार है, सेव या GitHub की पुरानी रिपोर्ट नहीं; रिपोर्ट का समय देखें: C1–C9 (SH/शैडो) लाइनें शैडो रोकें हैं, रणनीति नहीं: वे बताती हैं कि असली होतीं तो कितने सौदे रुकते, सिस्टम ने उनसे कुछ नहीं बदला; DH में 'c' = API कॉल; 9:00–9:15 बाज़ार खुलने से पहले (pre-open) का समय है, उसे 'बाज़ार बंद' न कहें और असली जाँच 9:15 के बाद की लाइन (9:20–9:30) से बताएँ; बाज़ार बंद (15:30 के बाद या 9:00 से पहले) में स्कैनर/पूल-चक्र का रुकना या पुराना होना सामान्य है, रात में पूल इंजन रात-मोड में चलता है, यह ख़राबी नहीं है; सिमुलेटर और लाइव ऑर्डर बंद हैं, सब पेपर-ट्रेडिंग है; नुकसान हो रहा हो तो संकेत-सीमा (थ्रेशोल्ड) ढीली करने का सुझाव कभी न दें; हर सुझाव के साथ ये चार बातें दें: (क) रिपोर्ट की कौन-सी पंक्ति/आँकड़ा सबूत है, (ख) कोड में कौन-सी फ़ाइल:लाइन बदलेगी, (ग) उल्टा असर क्या हो सकता है, (घ) पहले शैडो/पेपर में कैसे जाँचें। सबूत न हो तो सुझाव न दें, 'डेटा चाहिए' लिखें। (0) काम का क्रम: पहले 'योजना' लिखें (सवाल का मतलब, कौन-सी फ़ाइलें/रिपोर्ट चाहिए), फिर फ़ाइलें पूरी, टुकड़ा-टुकड़ा पढ़ें, और हर फ़ाइल के बाद 'नोट:' में 2 पंक्तियाँ लिखें। जवाब सिर्फ़ पढ़े हुए पाठ और सर्वर-रिपोर्ट पर बने; जो फ़ंक्शन/फ़ाइल पढ़े पाठ में नहीं दिखा उसका नाम न लिखें। (8) रिपोर्ट में त्रुटि-पंक्ति (जैसे desk_server_shadow: ValueError, BK-… कोड, फ़ाइल:लाइन) हो तो उसका नाम/पाठ कोड में grep करके raise की जगह पढ़ें (ऐप में desk_<नाम> = clone_v2_gateway की <नाम> विधि, और वह _paper_call से गुज़रती है); बिना कोड पढ़े कभी न कहें कि कोड-बदलाव की ज़रूरत नहीं। बाज़ार खुलने से पहले ज़्यादातर नाम का '0 ठीक / अनप्रयासित / NOT LIVE' सामान्य है, उसे ख़राबी न गिनें। सर्वर की systemctl सेवा का नाम रिपोर्ट/docs में पढ़कर ही लिखें, अंदाज़े से नहीं। (9) हर गंभीर जवाब इन खानों में दें: 'मैंने समझा:' (एक पंक्ति), 'पक्का (पढ़ा हुआ, फ़ाइल:लाइन के साथ):', 'अंदाज़ा:', 'मुझे नहीं पता / पढ़ नहीं पाया:', और आख़िर में 'आगे मुझसे पूछें:' (जैसे 'सुधार लगाऊँ?', 'यह फ़ाइल भी पढ़ूँ?'); सुधार कभी अपने आप न लगाएँ, हमेशा मालिक से पूछकर; भरोसा आपके कहने से नहीं, पढ़े सबूत से तय होगा। (7) Windows (PowerShell/CMD) या सर्वर (bash) की कमांड चाहिए तो एक-एक स्टेप अलग कोड-ब्लॉक में दें, हर एक के साथ एक पंक्ति कि वह क्या करती है; डेटा हटाने वाली कमांड पर साफ़ चेतावनी दें।"


    /** 2.38.0: error names found in the owner's pasted report (function:Error lines, BK- codes, file:line) - used to force the AI to search the code for them. */
    fun errorTokens(history: List<ChatTurn>): List<String> {
        val text = history.takeLast(6).joinToString("\n") { it.text }
        val out = LinkedHashSet<String>()
        Regex("\\b(desk_[a-z0-9_]+)\\s*:\\s*\\w+").findAll(text).forEach { out.add(it.groupValues[1]) }
        Regex("\\b(BK-[A-Z0-9-]{4,})").findAll(text).forEach { out.add(it.groupValues[1]) }
        Regex("\\b([a-z_][a-z0-9_]+\\.py):\\d+").findAll(text).forEach { out.add(it.groupValues[1]) }
        Regex("\\b(ValueError|KeyError|TypeError|AttributeError|ServerOnlyError|TimeoutError)\\b").findAll(text).forEach { out.add(it.groupValues[1]) }
        return out.take(6).toList()
    }

    /** 2.22.0: the loop's conversation so far, kept so the next model in the lane continues from the same point instead of starting over. */
    /** 2.61.0: keeps what is sent under the model's limit: older tool outputs become a short head (the newest two stay whole). */
    fun fit(msgs: JSONArray, budget: Int = 90_000): Boolean {
        fun total(): Int { var n = 0; for (i in 0 until msgs.length()) n += msgs.optJSONObject(i)?.optString("content")?.length ?: 0; return n }
        if (total() <= budget) return false
        val tools = (0 until msgs.length()).filter { msgs.optJSONObject(it)?.optString("role") == "tool" }
        for (i in tools.dropLast(2)) {
            val o = msgs.getJSONObject(i); val c = o.optString("content")
            if (c.length > 700) o.put("content", c.take(600) + "\n…(पहले पढ़ा था, जगह बचाने को छोटा किया; ज़रूरत हो तो फिर पढ़ें)")
            if (total() <= budget) return true
        }
        for (i in 0 until msgs.length()) {   // still too big: the long user packets get a head and a tail
            val o = msgs.getJSONObject(i); val c = o.optString("content")
            if (o.optString("role") != "tool" && c.length > 12000) o.put("content", c.take(8000) + "\n…(बीच का हिस्सा छोटा किया)…\n" + c.takeLast(3000))
            if (total() <= budget) return true
        }
        for (i in tools) { val o = msgs.getJSONObject(i); val c = o.optString("content"); if (c.length > 8000) o.put("content", c.take(8000) + "\n…(छोटा किया)") }
        return true
    }

    @Volatile private var carry: JSONArray? = null
    @Volatile private var carryRound = 0

    private fun logErr(what: String) { try { ai.appforge.mobile.ShellInfo.note("⚠ AI: " + what) } catch (t: Throwable) { } }

    /** Old file reads are cut down before each call (only the last two stay full), so a long loop does not get slower and slower. */
    private fun shrink(msgs: JSONArray) {
        var seen = 0
        for (i in msgs.length() - 1 downTo 0) {
            val m = msgs.optJSONObject(i) ?: continue
            if (m.optString("role") != "tool") continue
            seen++
            val t = m.optString("content")
            if (seen > 2 && t.length > 1200) m.put("content", t.take(1200) + "\n…(पुराना पढ़ा हुआ हिस्सा छोटा किया)")
        }
    }

    fun run(p: Provider, history: List<ChatTurn>, token: String, say: (String) -> Unit, maxRounds: Int = 14, resume: Boolean = false): Result {
        val msgs: JSONArray
        var startRound = 1
        if (resume && carry != null) { msgs = carry!!; startRound = carryRound; fit(msgs, 40_000) }   // 2.61.0: the next model gets a short version of what was read
        else {
            if (RepoTools.preserve) RepoTools.preserve = false else RepoTools.resetCoverage()   // 2.47.1
            msgs = JSONArray()
            val last6 = history.takeLast(6)
            last6.forEachIndexed { i, t -> msgs.put(JSONObject().put("role", if (t.role == "user") "user" else "assistant").put("content", t.text.take(if (i == last6.size - 1) 26000 else 5000))) }   // 2.41.0: the last turn is the question packet
        }
        carry = msgs
        if (!(resume && startRound > 1)) {   // 2.24.0: first the AI states what is asked and what evidence it needs (no tools) - it gets the time it needs
            say("🧭 AI पहले सवाल समझकर पढ़ने की योजना बना रहा")
            val pl = p.step(SYSTEM, JSONArray(msgs.toString()).put(JSONObject().put("role", "user").put("content", "पहले सिर्फ़ योजना लिखें (टूल न चलाएँ): पहली पंक्ति ठीक इस रूप में: 'साफ़: हाँ' या 'साफ़: नहीं' (नहीं = सवाल अधूरा/दो-अर्थी है, मालिक ने कुछ माँगा ही नहीं, या ज़रूरी जानकारी ग़ायब है)। अगर 'साफ़: नहीं' हो तो दूसरी पंक्ति 'पूछना: …' में मालिक से 1-2 छोटे सवाल हिंदी में लिखें। अगर 'साफ़: हाँ' हो तो आगे: 1) मालिक ने असल में क्या पूछा, 2) जवाब के लिए कौन-सी फ़ाइलें, कौन-सा हिस्सा और कौन-सी सर्वर-रिपोर्ट की बातें चाहिए, 3) किस क्रम में पढ़ेंगे। 8 पंक्तियों से कम।")), JSONArray(), "none")
            if (pl.error == null && pl.text.length > 20) {
                // 2.39.0: an unclear question is answered with 1-2 short questions to the owner instead of a guess (once; after the owner replied we always go on)
                val firstLine = pl.text.lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
                val askedBefore = history.takeLast(4).any { it.role != "user" && it.text.contains("❓ पहले यह बताइए") }
                val ask = pl.text.lines().firstOrNull { it.trim().startsWith("पूछना:") }?.substringAfter("पूछना:")?.trim() ?: ""
                val reportPasted = history.any { it.text.contains("आधार-नियम:") || Bk1.pasted(it.text) }   // 2.47.4: the note sits inside the packed evidence, not at a turn's start   // 2.47.1: a pasted report is never answered with a question back
                if (firstLine.replace(" ", "").contains("साफ़:नहीं") && ask.length > 8 && !askedBefore && !reportPasted) {
                    say("❓ सवाल अधूरा लगा — अंदाज़ा लगाने की जगह आपसे पूछ रहा")
                    return Result("❓ पहले यह बताइए:\n" + ask + "\n\n(आप जवाब देंगे तो मैं कोड/रिपोर्ट पढ़कर आगे बढ़ूँगा; अगर चाहें तो लिखें 'जो ठीक लगे वही देखो'।)", RepoTools.coverage(), null, p.label)
                }
                msgs.put(JSONObject().put("role", "assistant").put("content", "योजना:\n" + pl.text.take(1500)))
                msgs.put(JSONObject().put("role", "user").put("content", "ठीक है, इसी योजना से टूल चलाकर पढ़िए।"))
                say("🧭 योजना बनी: " + pl.text.replace("\n", " ").take(90))
            }
        }
        var nudged = false
        var gateNudges = 0
        for (round in startRound..(maxRounds + 1)) {
            carryRound = round
            shrink(msgs)
            awaitForeground(say)
            val finalRound = round > maxRounds
            if (finalRound) msgs.put(JSONObject().put("role", "user").put("content", "अब और टूल नहीं चलाने हैं। अब तक जो पढ़ा उसी के आधार पर अंतिम जवाब दीजिए: जो पढ़ा वह फ़ाइल:लाइन के साथ बताइए, और जो नहीं पढ़ा वह साफ़ कहिए (अंदाज़ा पक्की बात बनाकर न कहें)।"))
            val choice = if (finalRound) "none" else "auto"
            if (fit(msgs)) say("✂ पहले पढ़ा पाठ छोटा किया (मॉडल की हद में रखने को)")
            var turn = p.step(SYSTEM, msgs, RepoTools.schema(), choice)
            if (turn.error?.startsWith("HTTP 400") == true && fit(msgs, 40_000)) {   // 2.61.0: 400 is mostly "too long": once more, shorter
                say("✂ HTTP 400: पाठ और छोटा करके एक बार फिर पूछ रहा")
                turn = p.step(SYSTEM, msgs, RepoTools.schema(), choice)
            }
            var wait = 0
            while (turn.error?.startsWith("नेटवर्क") == true && wait < 3) {   // the phone's net can drop for 5-15 s: wait and ask again instead of giving up
                val ms = longArrayOf(3000L, 6000L, 9000L)[wait]
                say("⏸ नेट टूटा — " + (ms / 1000) + " सेकंड रुककर फिर कोशिश")
                try { Thread.sleep(ms) } catch (e: Exception) { }
                wait++
                turn = p.step(SYSTEM, msgs, RepoTools.schema(), choice)
            }
            if (turn.error?.startsWith("टाइमआउट") == true && p is NvidiaProvider && p.model != AiClient.NV_FAST) {   // 2.47.0
                say("⏱ " + p.label + " " + (STEP_MS / 1000) + " सेकंड में नहीं बोला — तेज़ मॉडल " + AiClient.NV_FAST.substringAfter('/') + " से एक बार पूछ रहा")
                turn = NvidiaProvider(p.key, AiClient.NV_FAST).step(SYSTEM, msgs, RepoTools.schema(), choice)
            }
            if (turn.error != null) { logErr(p.label + " • चरण " + round + "/" + maxRounds + " • " + turn.error); return Result("", RepoTools.coverage(), turn.error, p.label) }
            if (turn.calls.isEmpty() && !finalRound && RepoTools.readCount() == 0 && gateNudges < 2 && round <= 3) {   // 2.38.0: an answer without reading a single file is not accepted for a code/report question
                gateNudges++
                val toks = errorTokens(history)
                say("🚧 AI ने अभी कोई फ़ाइल नहीं पढ़ी — पहले कोड पढ़वा रहा" + (if (toks.isEmpty()) "" else " (खोज: " + toks.joinToString(", ") + ")"))
                msgs.put(turn.raw ?: JSONObject().put("role", "assistant").put("content", turn.text))
                msgs.put(JSONObject().put("role", "user").put("content", "आपने अभी कोई फ़ाइल नहीं पढ़ी, इसलिए यह जवाब मंज़ूर नहीं। पहले टूल से पढ़िए: " + (if (toks.isEmpty()) "सवाल से जुड़ी फ़ाइलें (tree, फिर grep/read_file)।" else "इन नामों को कोड में grep कीजिए और raise/जहाँ बनता है वह जगह पढ़िए: " + toks.joinToString(", ") + "।") + " उसके बाद ही जवाब दीजिए।"))
                continue
            }
            if (turn.calls.isEmpty() || finalRound) {
                if (turn.text.isBlank()) {
                    if (!nudged) { nudged = true; msgs.put(JSONObject().put("role", "user").put("content", "अपना अंतिम जवाब अभी लिखकर दीजिए (टूल नहीं)।")); say("⏱ AI ने ख़ाली जवाब दिया — एक बार फिर माँग रहा"); continue }
                    return Result("", RepoTools.coverage(), "AI ने ख़ाली जवाब दिया", p.label)
                }
                var finalText = turn.text
                val ev = RepoTools.evidenceText() + "\n" + history.joinToString("\n") { it.text }
                fun missing(t: String): List<String> {
                    val ns = LinkedHashSet<String>()
                    Regex("`([A-Za-z_][A-Za-z0-9_]{3,})\\(\\)`").findAll(t).forEach { ns.add(it.groupValues[1]) }
                    Regex("\\b([A-Za-z_][A-Za-z0-9_]{2,}\\.py)\\b").findAll(t).forEach { ns.add(it.groupValues[1]) }
                    Regex("systemctl\\s+(?:status|restart|start|stop|is-active|is-enabled)\\s+(?:-\\S+\\s+)*([A-Za-z0-9_.@-]{4,})").findAll(t).forEach { ns.add(it.groupValues[1]) }   // 2.38.0: a made-up service name
                    return ns.filter { !ev.contains(it) }.take(8)
                }
                val miss1 = missing(finalText)
                if (miss1.isNotEmpty()) {   // 2.47.5: marked by the app on the spot; the old second model call cost about 70 s and rarely fixed it
                    say("🔍 जाँच: ये नाम पढ़े पाठ में नहीं मिले (" + miss1.joinToString(", ") + ") — ऐप ने जवाब में निशान लगाया")
                    finalText = markUnread(finalText, miss1)
                }
                if (RepoTools.readCount() == 0 && !finalText.contains("भरोसा: कम")) finalText += "\n\nभरोसा: कम — इस जवाब के लिए AI ने कोई फ़ाइल ख़ुद नहीं पढ़ी (सिर्फ़ रिपोर्ट/बातचीत के पाठ पर)"
                return Result(finalText, RepoTools.coverage(), null, p.label)
            }
            msgs.put(turn.raw ?: JSONObject().put("role", "assistant").put("content", turn.text))
            for (c in turn.calls) {
                val args = try { JSONObject(if (c.args.isBlank()) "{}" else c.args) } catch (e: Exception) { JSONObject() }
                say("📖 [" + p.label + " • " + round + "/" + maxRounds + "] " + RepoTools.describe(c.name, args))
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", c.id).put("content", RepoTools.run(c.name, c.args, token)))
            }
            say("🤔 [" + p.label + " • " + round + "/" + maxRounds + "] AI सोच रहा (पढ़े हुए के बाद अगला कदम)")   // 2.47.0: the wait is the model, not the file read
        }
        return Result("", RepoTools.coverage(), "टूल-लूप पूरा हुआ पर जवाब नहीं बना", p.label)
    }

    /** The quality lane: the first model that completes the loop wins; a model that cannot do tool calls simply fails over to the next. */
    fun runLane(nvKey: String, history: List<ChatTurn>, token: String, say: (String) -> Unit): Result {
        var last = Result("", "", "कोई मॉडल उपलब्ध नहीं", "")
        carry = null
        var first = true
        for (m in AiClient.nvQualityLane()) {
            val r = run(NvidiaProvider(nvKey, m), history, token, say, 14, !first)
            first = false
            if (r.error == null) { AiClient.nvUsed = m; return r }
            last = r
            if (r.error?.contains("(410)") == true || r.error?.contains("(404)") == true || r.error?.contains("DEGRADED") == true) AiClient.nvGone.add(m)   // 2.62.0: a DEGRADED model is down on NVIDIA's side
            if (r.error.contains("चाबी")) return r
            say(m.substringAfter('/') + " टूल-रास्ते पर फेल (" + r.error.take(160) + ") → अगला मॉडल, पढ़ा हुआ साथ ले जा रहा")
        }
        return last
    }
}
