package ai.appforge.mobile.core

import java.math.BigDecimal

/** 2.41.0: 📎 now takes text, code, CSV and PDF files too (pictures as before). The parts that decide are pure Kotlin. */
object DocRead {
    const val MAX_BYTES = 300_000
    private val TEXT_EXT = setOf("txt", "md", "csv", "tsv", "json", "xml", "kt", "kts", "java", "py", "js", "ts", "html", "htm", "css", "yml", "yaml", "gradle", "sh", "log", "ini", "cfg", "conf", "toml", "sql", "properties", "env.example")

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isPdf(mime: String?, name: String) = mime == "application/pdf" || ext(name) == "pdf"
    fun isImage(mime: String?, name: String) = mime?.startsWith("image/") == true || ext(name) in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    fun isText(mime: String?, name: String) = mime?.startsWith("text/") == true || mime in setOf("application/json", "application/xml", "application/x-sh", "application/javascript") || ext(name) in TEXT_EXT
    fun isCsv(mime: String?, name: String) = mime in setOf("text/csv", "text/comma-separated-values", "text/tab-separated-values") || ext(name) in setOf("csv", "tsv")

    /** Rows, columns and, for every number column, total / average / min / max worked out by the app itself. */
    fun csvSummary(text: String): String {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return ""
        val d = listOf('\t', ';', ',').maxByOrNull { c -> lines.take(5).sumOf { l -> l.count { it == c } } } ?: ','
        fun cells(l: String) = l.split(d).map { it.trim().trim('"') }
        val head = cells(lines[0])
        val rows = lines.drop(1).map { cells(it) }
        val sb = StringBuilder("🧮 ऐप का अपना हिसाब (CSV): " + rows.size + " पंक्तियाँ, " + head.size + " कॉलम\n")
        head.forEachIndexed { i, h ->
            val vals = rows.mapNotNull { r -> r.getOrNull(i)?.replace(",", "")?.replace("₹", "")?.trim()?.toBigDecimalOrNull() }
            if (vals.size >= 2 && vals.size * 10 >= rows.size * 8) {
                val sum = vals.fold(BigDecimal.ZERO) { a, b -> a + b }
                val avg = sum.divide(BigDecimal(vals.size), java.math.MathContext.DECIMAL64)
                sb.append("• ").append(h.ifBlank { "कॉलम " + (i + 1) }).append(": जोड़ ").append(Calc.fmt(sum, 2)).append(", औसत ").append(Calc.fmt(avg, 2))
                    .append(", न्यूनतम ").append(Calc.fmt(vals.minOrNull()!!, 2)).append(", अधिकतम ").append(Calc.fmt(vals.maxOrNull()!!, 2)).append("\n")
            }
        }
        return sb.toString().trim()
    }

    /** 2.45.0: what the app knows about a file besides its text (name, type, size, date, photo details). */
    fun metaText(m: Map<String, String>): String {
        val size = m["size"]?.toLongOrNull()
        val rows = listOf(
            "नाम" to m["name"], "प्रकार" to m["mime"],
            "साइज़" to size?.let { if (it >= 1_048_576) String.format(java.util.Locale.US, "%.1f MB", it / 1_048_576.0) else if (it >= 1024) (it / 1024).toString() + " KB" else "$it बाइट" },
            "बदली गई" to m["modified"], "फ़ोटो खींची गई" to m["taken"], "कैमरा/फ़ोन" to m["camera"], "आकार (पिक्सेल)" to m["pixels"],
            "जगह (GPS)" to m["gps"], "पन्ने" to m["pages"])
            .filter { !it.second.isNullOrBlank() }
        return if (rows.isEmpty()) "" else "📋 फ़ाइल की जानकारी: " + rows.joinToString(" • ") { it.first + ": " + it.second }
    }
}
