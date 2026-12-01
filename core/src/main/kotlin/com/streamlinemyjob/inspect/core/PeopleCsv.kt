package com.streamlinemyjob.inspect.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * CSV import (designs/stage-3-phone-book.md 4.6): decoding, the RFC 4180 reader, the heading table
 * and [preview]. Writes nothing; picks neither Internal nor External for a row that does not say.
 */
object PeopleCsv {
    const val MAX_BYTES = 5_000_000
    const val MAX_ROWS = 10_000

    enum class Encoding { UTF8, WINDOWS_1252 }

    /** One person the import would add. [internal] is null when the file does not say (choice 2). */
    data class Row(
        val line: Int,
        val name: String,
        val jobTitle: String?,
        val does: String?,
        val phone: String?,
        val email: String?,
        val internal: Boolean?,
    )

    /** What a person already in the phone book looks like to the duplicate rule (choice 22). */
    data class PersonKey(val name: String, val phone: String?, val email: String?)

    data class Skipped(val line: Int, val problem: Problem)

    sealed interface Preview {
        /** The whole file is refused: `CSV_TOO_BIG`, `CSV_BAD_QUOTES <line>` or `CSV_NO_NAME_COLUMN`. */
        data class Refused(val problem: Problem) : Preview

        data class Ready(
            val toAdd: List<Row>,
            /** Lines of rows that match a person already in the phone book. */
            val alreadyLines: List<Int>,
            /** Lines of rows repeated earlier in this file. */
            val repeatedLines: List<Int>,
            val skipped: List<Skipped>,
            val unusedHeadings: List<String>,
            val encoding: Encoding,
        ) : Preview {
            val alreadyCount: Int get() = alreadyLines.size
            val repeatedCount: Int get() = repeatedLines.size
            /** Rows to add whose Internal or External is not given (the preview asks once for these). */
            val notGivenCount: Int get() = toAdd.count { it.internal == null }
        }
    }

    // ---- decoding ----

    /** The text of the file and how it was read; null when over [MAX_BYTES]. */
    fun decode(bytes: ByteArray): Pair<String, Encoding>? {
        if (bytes.size > MAX_BYTES) return null
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) start = 3
        return try {
            val d = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            d.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString() to Encoding.UTF8
        } catch (e: CharacterCodingException) {
            val sb = StringBuilder(bytes.size - start)
            for (i in start until bytes.size) {
                val b = bytes[i].toInt() and 0xFF
                sb.append(if (b in 0x80..0x9F) CP1252_HIGH[b - 0x80] else b.toChar())
            }
            sb.toString() to Encoding.WINDOWS_1252
        }
    }

    /** Windows-1252 for bytes 0x80..0x9F; the five undefined bytes stay their control code points (the row is then skipped). */
    private val CP1252_HIGH: CharArray = charArrayOf(
        '€', '\u0081', '‚', 'ƒ', '„', '…', '†', '‡',
        'ˆ', '‰', 'Š', '‹', 'Œ', '\u008D', 'Ž', '\u008F',
        '\u0090', '‘', '’', '“', '”', '•', '–', '—',
        '˜', '™', 'š', '›', 'œ', '\u009D', 'ž', 'Ÿ',
    )

    // ---- the reader ----

    class Record(val line: Int, val fields: List<String>) {
        val blank: Boolean get() = fields.all { Text.clean(it).isEmpty() }
    }

    /** Picks `;` when the first non-blank record has no `,` outside quotes and has a `;`, else `,`. */
    fun delimiter(text: String): Char {
        var inQuotes = false
        var commas = 0
        var semis = 0
        var content = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') i++ else inQuotes = false
                }
                content = true
            } else when (c) {
                '"' -> { inQuotes = true; content = true }
                ',' -> commas++
                ';' -> semis++
                '\r', '\n' -> {
                    if (content) return if (commas == 0 && semis > 0) ';' else ','
                    commas = 0; semis = 0
                }
                else -> if (!Text.isWhitespace(c.code)) content = true
            }
            i++
        }
        return if (content && commas == 0 && semis > 0) ';' else ','
    }

    /** Reads records; the second value is the line where an unclosed quote began (null when all quotes close). */
    fun read(text: String, delimiter: Char): Pair<List<Record>, Int?> {
        val records = ArrayList<Record>()
        var fields = ArrayList<String>()
        val field = StringBuilder()
        var line = 1
        var recordLine = 1
        var inQuotes = false
        var quoteLine = 0
        var fieldStart = true
        var any = false
        var i = 0
        fun endField() { fields.add(field.toString()); field.setLength(0); fieldStart = true }
        fun endRecord() {
            endField()
            records.add(Record(recordLine, fields))
            fields = ArrayList()
            any = false
        }
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else inQuotes = false
                } else {
                    if (c == '\n' || (c == '\r' && !(i + 1 < text.length && text[i + 1] == '\n'))) line++
                    field.append(c)
                }
            } else when {
                c == '"' && fieldStart -> { inQuotes = true; quoteLine = line; fieldStart = false; any = true }
                c == delimiter -> { endField(); any = true }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    endRecord()
                    line++
                    recordLine = line
                }
                else -> { field.append(c); fieldStart = false; any = true }
            }
            i++
        }
        if (inQuotes) return records to quoteLine
        if (any || field.isNotEmpty()) endRecord()
        return records to null
    }

    // ---- headings ----

    private enum class Field { NAME, FIRST, MIDDLE, LAST, TITLE, DOES, PHONE, EMAIL, INTERNAL }

    private val HEADINGS: Map<Field, Set<String>> = mapOf(
        Field.NAME to setOf("name", "full name", "display name", "contact name"),
        Field.FIRST to setOf("first name", "given name"),
        Field.MIDDLE to setOf("middle name", "additional name"),
        Field.LAST to setOf("last name", "family name", "surname"),
        Field.TITLE to setOf("job title", "organization title", "organisation title", "organization 1 - title", "company name", "company", "organization", "organisation", "organization name", "organisation name", "organization 1 - name"),
        Field.DOES to setOf("who answers"),
        Field.PHONE to setOf(
            "phone", "mobile", "mobile phone", "phone 1 - value", "primary phone", "business phone",
            "home phone", "telephone", "tel",
        ),
        Field.EMAIL to setOf(
            "email", "e-mail", "email address", "e-mail address", "email 1 - value", "e-mail 1 - value",
        ),
        Field.INTERNAL to setOf("internal", "internal or external", "internal/external", "type"),
    )

    private fun headingKey(h: String): String {
        var k = Text.key(h)
        while (k.endsWith("*") || k.endsWith(":")) k = k.dropLast(1).trimEnd()
        return k
    }

    private fun fieldOf(heading: String): Field? {
        val k = headingKey(heading)
        return HEADINGS.entries.firstOrNull { k in it.value }?.key
    }

    private fun internalOf(raw: String): Pair<Boolean?, Boolean> {
        return when (Text.key(raw)) {
            "" -> null to true
            "yes", "y", "true", "1", "internal" -> true to true
            "no", "n", "false", "0", "external" -> false to true
            else -> null to false
        }
    }

    private fun firstPart(raw: String): String = raw.substringBefore(" ::: ")

    /**
     * The duplicate rule of 4.6 (choice 22) for one person against [others] (the phone book, and in an import the earlier rows):
     * same name key and either the same phone digits (both non-empty), the same email lowercased (both non-empty), or no phone
     * and no email on both. `Repository.importPeople` calls it so a person added since the preview is still not doubled.
     * `preview` keeps its own hashed copy of this rule for speed; `PeopleCsvTest` proves the two agree.
     */
    fun isDuplicate(candidate: PersonKey, others: List<PersonKey>): Boolean {
        val key = Text.key(candidate.name)
        val digits = People.phoneDigits(candidate.phone ?: "")
        val mail = (candidate.email ?: "").lowercase()
        return others.any { o ->
            if (Text.key(o.name) != key) return@any false
            val d = People.phoneDigits(o.phone ?: "")
            val m = (o.email ?: "").lowercase()
            (digits.isNotEmpty() && d.isNotEmpty() && d == digits) ||
                (mail.isNotEmpty() && m.isNotEmpty() && m == mail) ||
                (digits.isEmpty() && mail.isEmpty() && d.isEmpty() && m.isEmpty())
        }
    }

    // ---- preview ----

    /** 4.6: what importing [bytes] would do, against the phone book as it is now ([existing]). Writes nothing. */
    fun preview(bytes: ByteArray, existing: List<PersonKey>): Preview {
        val (text, encoding) = decode(bytes) ?: return Preview.Refused(Problem(Codes.CSV_TOO_BIG))
        val (records, openQuoteLine) = read(text, delimiter(text))
        if (openQuoteLine != null) return Preview.Refused(Problem(Codes.CSV_BAD_QUOTES, "$openQuoteLine"))
        val headerIndex = records.indexOfFirst { !it.blank }
        if (headerIndex < 0) return Preview.Refused(Problem(Codes.CSV_NO_NAME_COLUMN))
        val headings = records[headerIndex].fields
        val dataRows = records.drop(headerIndex + 1).filter { !it.blank }
        if (dataRows.size > MAX_ROWS) return Preview.Refused(Problem(Codes.CSV_TOO_BIG))

        val columns = HashMap<Field, MutableList<Int>>()
        val unused = ArrayList<String>()
        headings.forEachIndexed { idx, h ->
            val f = fieldOf(h)
            val list = if (f == null) null else columns.getOrPut(f) { mutableListOf() }
            val used = f != null && (list!!.isEmpty() || f == Field.PHONE)
            if (used) list!!.add(idx)
            else if (Text.clean(h).isNotEmpty()) unused.add(Text.clean(h))
        }
        if (Field.NAME !in columns && Field.FIRST !in columns && Field.LAST !in columns) {
            return Preview.Refused(Problem(Codes.CSV_NO_NAME_COLUMN))
        }

        fun cell(r: Record, f: Field): String = columns[f]?.firstOrNull()?.let { r.fields.getOrNull(it) } ?: ""

        // The phone book as the duplicate rule sees it, keyed by name key.
        val book = HashMap<String, MutableList<Triple<String, String, Unit>>>()
        existing.forEach { p ->
            book.getOrPut(Text.key(p.name)) { mutableListOf() }
                .add(Triple(People.phoneDigits(p.phone ?: ""), (p.email ?: "").lowercase(), Unit))
        }
        val inFile = HashMap<String, MutableList<Triple<String, String, Unit>>>()

        val toAdd = ArrayList<Row>()
        val already = ArrayList<Int>()
        val repeated = ArrayList<Int>()
        val skipped = ArrayList<Skipped>()

        for (r in dataRows) {
            var name = Text.clean(cell(r, Field.NAME))
            if (name.isEmpty()) {
                name = listOf(Field.FIRST, Field.MIDDLE, Field.LAST)
                    .map { Text.clean(cell(r, it)) }.filter { it.isNotEmpty() }.joinToString(" ")
            }
            // An External row with no name but a company name: the company name stands in as the name (a shared company line).
            if (name.isEmpty() && internalOf(cell(r, Field.INTERNAL)).first == false) name = Text.clean(cell(r, Field.TITLE))
            val phoneRaw = columns[Field.PHONE].orEmpty()
                .map { Text.clean(firstPart(r.fields.getOrNull(it) ?: "")) }.firstOrNull { it.isNotEmpty() }
            val emailRaw = firstPart(cell(r, Field.EMAIL))
            val checked = People.checkPerson(name, cell(r, Field.TITLE), cell(r, Field.DOES), phoneRaw, emailRaw)
            if (!checked.ok) { skipped += Skipped(r.line, checked.problems.first()); continue }
            val (kind, kindOk) = internalOf(cell(r, Field.INTERNAL))
            if (!kindOk) { skipped += Skipped(r.line, Problem(Codes.INTERNAL_BAD, Text.clean(cell(r, Field.INTERNAL)))); continue }

            val key = Text.key(checked.name)
            val digits = People.phoneDigits(checked.phone ?: "")
            val mail = (checked.email ?: "").lowercase()
            fun same(list: List<Triple<String, String, Unit>>?) = list?.any { (d, m, _) ->
                (digits.isNotEmpty() && d.isNotEmpty() && d == digits) ||
                    (mail.isNotEmpty() && m.isNotEmpty() && m == mail) ||
                    (digits.isEmpty() && mail.isEmpty() && d.isEmpty() && m.isEmpty())
            } == true
            if (same(book[key])) { already += r.line; continue }
            if (same(inFile[key])) { repeated += r.line; continue }
            inFile.getOrPut(key) { mutableListOf() }.add(Triple(digits, mail, Unit))
            toAdd += Row(r.line, checked.name, checked.jobTitle, checked.does, checked.phone, checked.email, kind)
        }
        return Preview.Ready(toAdd, already, repeated, skipped, unused, encoding)
    }
}
