package ai.appforge.mobile.core

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 2.37.0 — the app's own knowledge ("ज्ञान-पन्ना"): study notes (class 6-12), architecture / interior / construction, app-building and GitHub.
 * Packs are plain text files kept in the repo folder kb/ and published with the OTA (branch ota, folder kb/); the phone downloads them once, keeps them in its
 * own storage and searches them OFFLINE. Order of an answer: rule book -> THIS -> saved memory -> web -> AI (asked last, with the best entries as context).
 * Pack format: one entry per block, a block starts with a line  "## Title | keyword, keyword, ..."  and the body follows until the next "## ".
 */
object Knowledge {
    data class Entry(val pack: String, val title: String, val words: List<String>, val body: String)
    data class Hit(val entry: Entry, val score: Double)

    private const val BASE = "https://raw.githubusercontent.com/vaishnavi596/AppForge-AI/ota/kb/"
    @Volatile private var dir: File? = null
    @Volatile private var entries: List<Entry> = emptyList()
    @Volatile var status: String = "ज्ञान-पन्ना: अभी नहीं उतरा"

    private val stop = setOf("का", "की", "के", "है", "हैं", "में", "से", "को", "और", "या", "यह", "वह", "क्या", "कैसे", "कौन", "कौन-सा", "कितना", "कितने", "बताओ", "बताइए", "बताएँ", "समझाओ", "दो", "एक", "पर", "ही", "भी", "तो", "the", "is", "of", "and", "a", "to", "how", "what")

    fun init(filesDir: File) { dir = File(filesDir, "kb").also { it.mkdirs() }; load() }

    private fun norm(s: String): String = s.lowercase().replace('ँ', 'ं').replace("़", "")
    private fun tokens(q: String): List<String> = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(norm(q)).map { it.value }.filter { it.length >= 2 && it !in stop }.toList()

    // 2.40.0: Hindi word endings ("भिन्नों", "जोड़ते", "बनाते") - the stem is matched too, so an inflected word still finds its entry
    private val endings = listOf("ियों", "ाओं", "ाएँ", "ाएं", "ाते", "ाती", "ाता", "ाना", "ाने", "ों", "ें", "ते", "ती", "ता", "ना", "ने", "कर", "ी", "े")
    fun stem(t: String): String {
        for (e in endings) if (t.endsWith(e) && t.length - e.length >= 3) return t.substring(0, t.length - e.length)
        return t
    }

    fun load() {
        val d = dir ?: return
        val out = ArrayList<Entry>()
        d.listFiles { f -> f.name.endsWith(".txt") }?.sortedBy { it.name }?.forEach { f ->
            try { out.addAll(parse(f.name.removeSuffix(".txt"), f.readText(Charsets.UTF_8))) } catch (e: Exception) { }
        }
        entries = out
        status = if (out.isEmpty()) "ज्ञान-पन्ना: अभी नहीं उतरा" else "ज्ञान-पन्ना: ${out.size} बातें तैयार"
    }

    fun parse(pack: String, text: String): List<Entry> {
        val out = ArrayList<Entry>()
        var title: String? = null; var kw = emptyList<String>(); val body = StringBuilder()
        fun flush() { if (title != null && body.isNotBlank()) out.add(Entry(pack, title!!, kw, body.toString().trim())) }
        for (line in text.lines()) {
            if (line.startsWith("## ")) {
                flush(); body.setLength(0)
                val parts = line.substring(3).split("|", limit = 2)
                title = parts[0].trim()
                kw = if (parts.size > 1) parts[1].split(",").map { norm(it.trim()) }.filter { it.isNotEmpty() } else emptyList()
            } else body.append(line).append('\n')
        }
        flush()
        return out
    }

    /** Best entries for a question. Title/keyword hits weigh more than body hits; one weak word never matches. */
    fun search(question: String, max: Int = 3): List<Hit> {
        val es = entries
        if (es.isEmpty()) return emptyList()
        val qt = tokens(question).distinct()
        if (qt.isEmpty()) return emptyList()
        val qn = norm(question)
        val hits = ArrayList<Hit>()
        for (e in es) {
            var s = 0.0; var kwHit = 0
            val tn = norm(e.title)
            for (k in e.words) if (qn.contains(k)) { s += 3.0 + k.length / 6.0; kwHit++ }
            val bn = norm(e.body)
            for (t in qt) {
                val st = stem(t)
                if (tn.contains(t) || (st != t && tn.contains(st))) s += 2.0
                else if (t.length >= 3 && (bn.contains(t) || (st != t && bn.contains(st)))) s += 0.5
            }
            if (kwHit >= 1 && s >= 4.0 || s >= 7.0) hits.add(Hit(e, s))
        }
        return hits.sortedByDescending { it.score }.take(max)
    }

    /** A direct answer when one entry clearly wins, else null (the entries then go to the AI as context). */
    fun direct(question: String): Pair<String, String>? {
        val h = search(question, 2)
        val top = h.firstOrNull() ?: return null
        if (top.score < 8.0) return null
        if (h.size > 1 && h[1].score > top.score * 0.8) return null   // two close entries: let the AI combine them
        return "📚 " + top.entry.title to top.entry.body + "\n\n(ज्ञान-पन्ना: " + top.entry.pack + " • पक्का न लगे तो किताब/जानकार से मिलाएँ)"
    }

    fun contextFor(question: String): String {
        val h = search(question, 3)
        if (h.isEmpty()) return ""
        return "ऐप का अपना ज्ञान-पन्ना (इसे पहले आधार मानें; इसमें जो नहीं है उसे अपनी जानकारी से जोड़ें पर बताएँ कि यह अलग से है):\n" +
            h.joinToString("\n\n") { "• " + it.entry.title + "\n" + it.entry.body.take(1800) }
    }

    fun count(): Int = entries.size

    /** 2.40.0: entries given directly (unit tests / exam without the phone's files). */
    fun use(list: List<Entry>) { entries = list }

    /** Downloads kb/index.json and every pack whose hash changed. Silent on any problem; returns true when something new arrived. */
    fun refresh(): Boolean {
        val d = dir ?: return false
        return try {
            val idx = JSONObject(get(BASE + "index.json") ?: return false)
            val arr = idx.optJSONArray("packs") ?: return false
            var changed = false
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("file"); val sha = o.optString("sha256")
                if (name.isEmpty() || name.contains("/") || !name.endsWith(".txt")) continue
                val f = File(d, name)
                if (f.exists() && sha256(f.readBytes()) == sha) continue
                val body = get(BASE + name) ?: continue
                if (sha.isNotEmpty() && sha256(body.toByteArray(Charsets.UTF_8)) != sha) continue
                f.writeText(body, Charsets.UTF_8); changed = true
            }
            if (changed) load()
            changed
        } catch (e: Exception) { false }
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000; c.readTimeout = 40000
            if (c.responseCode != 200) null else c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) { null } finally { c.disconnect() }
    }

    private fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
