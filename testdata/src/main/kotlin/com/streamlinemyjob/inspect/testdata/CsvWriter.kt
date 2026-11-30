package com.streamlinemyjob.inspect.testdata

import java.nio.charset.Charset

/**
 * Writes generated people as CSV for tests only (designs/stage-3-phone-book.md 4.10); the app has
 * no CSV export in stage 3. [quoteInnerQuotes] false is the deliberately broken writer.
 */
object CsvWriter {
    enum class Headings(val carriesDoes: Boolean, val carriesInternal: Boolean) {
        APP(true, true), GOOGLE(false, false), OUTLOOK(false, false)
    }

    enum class Encoding { UTF8, UTF8_BOM, WINDOWS_1252 }

    data class Style(
        val headings: Headings,
        val encoding: Encoding,
        val delimiter: Char,
        val lineBreak: String,
        val quoteInnerQuotes: Boolean = true,
    ) {
        override fun toString() = "$headings/$encoding/'$delimiter'/${if (lineBreak == "\r\n") "CRLF" else "LF"}${if (quoteInnerQuotes) "" else "/BROKEN"}"
    }

    val allStyles: List<Style> = Headings.entries.flatMap { h ->
        Encoding.entries.flatMap { e ->
            listOf(',', ';').flatMap { d -> listOf("\r\n", "\n").map { nl -> Style(h, e, d, nl) } }
        }
    }

    private val cp1252: Charset = Charset.forName("windows-1252")

    /** True when every text of [p] can be written in Windows-1252. */
    fun encodable(p: PeopleGenerator.Generated): Boolean =
        listOfNotNull(p.name, p.jobTitle, p.does, p.phone, p.email).all { cp1252.newEncoder().canEncode(it) }

    private fun field(v: String?, s: Style): String {
        val t = v ?: ""
        val needs = t.any { it == ',' || it == '"' || it == ';' || it == '\r' || it == '\n' }
        if (!needs) return t
        val inner = if (s.quoteInnerQuotes) t.replace("\"", "\"\"") else t
        return "\"$inner\""
    }

    fun write(people: List<PeopleGenerator.Generated>, s: Style): ByteArray {
        val rows = ArrayList<List<String?>>()
        when (s.headings) {
            Headings.APP -> {
                rows += listOf("Name", "Job title", "What they do", "Phone", "Email", "Internal")
                people.forEach { rows += listOf(it.name, it.jobTitle, it.does, it.phone, it.email, when (it.internal) { true -> "yes"; false -> "no"; null -> "" }) }
            }
            Headings.GOOGLE -> {
                rows += listOf("First Name", "Middle Name", "Last Name", "Organization Name", "Organization Title", "E-mail 1 - Label", "E-mail 1 - Value", "Phone 1 - Label", "Phone 1 - Value")
                people.forEach { rows += listOf(first(it.name), "", rest(it.name), "Kerr Dents", it.jobTitle, "* Work", it.email, "Mobile", it.phone) }
            }
            Headings.OUTLOOK -> {
                rows += listOf("First Name", "Last Name", "Job Title", "E-mail Address", "Mobile Phone")
                people.forEach { rows += listOf(first(it.name), rest(it.name), it.jobTitle, it.email, it.phone) }
            }
        }
        val text = rows.joinToString("") { r -> r.joinToString(s.delimiter.toString()) { field(it, s) } + s.lineBreak }
        return when (s.encoding) {
            Encoding.UTF8 -> text.toByteArray(Charsets.UTF_8)
            Encoding.UTF8_BOM -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
            Encoding.WINDOWS_1252 -> text.toByteArray(cp1252)
        }
    }

    private fun first(name: String) = name.substringBefore(' ')
    private fun rest(name: String) = if (' ' in name) name.substringAfter(' ') else ""
}
