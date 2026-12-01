package com.streamlinemyjob.inspect.core

import com.streamlinemyjob.inspect.core.PeopleCsv.PersonKey
import com.streamlinemyjob.inspect.core.PeopleCsv.Preview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CSV reader (designs/stage-3-phone-book.md 4.6): worked examples 1-4, every refusal code, line breaks, BOM, delimiter, size and timing. */
class PeopleCsvTest {
    private fun ready(bytes: ByteArray, existing: List<PersonKey> = emptyList()): Preview.Ready =
        PeopleCsv.preview(bytes, existing) as? Preview.Ready ?: error("refused: ${PeopleCsv.preview(bytes, existing)}")

    private fun ready(text: String, existing: List<PersonKey> = emptyList()) = ready(text.toByteArray(Charsets.UTF_8), existing)

    private fun refused(bytes: ByteArray): Problem = (PeopleCsv.preview(bytes, emptyList()) as? Preview.Refused ?: error("not refused")).problem
    private fun refused(text: String) = refused(text.toByteArray(Charsets.UTF_8))

    @Test
    fun example1AppHeadingsUtf8() {
        val text = "Name,Company name,Phone,Email,Internal\n" +
            "\"Smith, John\",Kerr Dents,07700 900123,john@example.co.uk,no\n" +
            "Zoë O’Neill,,+44 7700 900456,,yes\n" +
            ",Valeter Co,07700 900789,,no\n" +
            "\n" +
            "Pat Doyle,,,,maybe\n"
        val p = ready(text)
        assertEquals(2, p.toAdd.size)
        val a = p.toAdd[0]
        assertEquals(2, a.line); assertEquals("Smith, John", a.name); assertNull(a.does)
        assertEquals(false, a.internal); assertEquals("Kerr Dents", a.jobTitle)
        val b = p.toAdd[1]
        assertEquals(3, b.line); assertEquals("Zoë O’Neill", b.name); assertEquals(true, b.internal); assertNull(b.jobTitle)
        assertEquals(0, p.notGivenCount)
        assertEquals(listOf(4 to Codes.PERSON_NAME_EMPTY, 6 to Codes.INTERNAL_BAD), p.skipped.map { it.line to it.problem.code })
        assertEquals("maybe", p.skipped[1].problem.detail)
        assertEquals(emptyList<String>(), p.unusedHeadings)
        assertEquals(PeopleCsv.Encoding.UTF8, p.encoding)
    }

    @Test
    fun example2GoogleExportAsksForInternalOrExternal() {
        val text = "First Name,Middle Name,Last Name,Organization Name,Organization Title,E-mail 1 - Label,E-mail 1 - Value,Phone 1 - Label,Phone 1 - Value\n" +
            "Mary,,Kerr,Kerr Dents,Dent technician,* Work,mary@example.com,Mobile,07700 900111 ::: 028 9649 6000\n"
        val p = ready(text)
        assertEquals(1, p.toAdd.size)
        val r = p.toAdd[0]
        assertEquals("Mary Kerr", r.name); assertEquals("Dent technician", r.jobTitle)
        assertEquals("07700 900111", r.phone); assertEquals("mary@example.com", r.email)
        assertNull(r.internal)
        assertEquals(1, p.notGivenCount)
        assertEquals(listOf("Organization Name", "E-mail 1 - Label", "Phone 1 - Label"), p.unusedHeadings)
    }

    @Test
    fun example3SemicolonAndWindows1252() {
        val bytes = "Name;Phone\r\nRen".toByteArray(Charsets.US_ASCII) + byteArrayOf(0xE9.toByte()) +
            "e Dupont;07700 900222\r\n".toByteArray(Charsets.US_ASCII)
        val p = ready(bytes)
        assertEquals(PeopleCsv.Encoding.WINDOWS_1252, p.encoding)
        assertEquals(1, p.toAdd.size)
        assertEquals("Renée Dupont", p.toAdd[0].name)
        assertEquals("07700 900222", p.toAdd[0].phone)
        assertNull(p.toAdd[0].internal)
    }

    @Test
    fun windows1252SpecialsMapAndUndefinedByteSkipsTheRow() {
        val bytes = "Name\r\n".toByteArray() + byteArrayOf(0x93.toByte()) + "Q".toByteArray() + byteArrayOf(0x94.toByte()) + "\r\nBad".toByteArray() + byteArrayOf(0x81.toByte()) + "\r\n".toByteArray()
        val p = ready(bytes)
        assertEquals("“Q”", p.toAdd.single().name)
        assertEquals(listOf(Codes.PERSON_NAME_BAD_CHAR), p.skipped.map { it.problem.code })
        assertEquals(3, p.skipped.single().line)
    }

    @Test
    fun example4Duplicates() {
        val existing = listOf(PersonKey("John Smith", "07700 900123", null))
        val text = "Name,Phone\n" +
            "john  smith,07700 900 123\n" +
            "John Smith,07700 900999\n" +
            "John Smith,07700 900999\n"
        val p = ready(text, existing)
        assertEquals(listOf(3), p.toAdd.map { it.line })
        assertEquals(listOf(2), p.alreadyLines)
        assertEquals(listOf(4), p.repeatedLines)
    }

    @Test
    fun duplicateRuleOnEmailAndOnBothBlank() {
        val existing = listOf(PersonKey("Ann", null, "ANN@x.com"), PersonKey("Bob", null, null))
        val p = ready("Name,Phone,Email\nAnn,,ann@X.com\nAnn,07700 900111,\nBob,,\nBob,07700 900222,\n", existing)
        assertEquals(listOf(2, 4), p.alreadyLines)
        assertEquals(listOf(3, 5), p.toAdd.map { it.line })
    }

    @Test
    fun noNameColumnIsRefused() {
        assertEquals(Codes.CSV_NO_NAME_COLUMN, refused("Phone,Email\n07700 900111,a@b.co\n").code)
        assertEquals(Codes.CSV_NO_NAME_COLUMN, refused("").code)
        assertEquals(Codes.CSV_NO_NAME_COLUMN, refused("\n\n,,\n").code)
        // a last-name column alone is a name column
        assertEquals("Kerr", ready("Surname\nKerr\n").toAdd.single().name)
    }

    @Test
    fun anOpenQuoteIsRefusedWithItsLine() {
        assertEquals(Problem(Codes.CSV_BAD_QUOTES, "3"), refused("Name,Phone\nAnn,\n\"Bob,07700 900111\nmore\n"))
    }

    @Test
    fun aQuoteInTheMiddleOfAnUnquotedFieldIsKept() {
        assertEquals("5\" Ann", ready("Name\n5\" Ann\n").toAdd.single().name)
    }

    @Test
    fun lineBreakStylesAndLineNumbers() {
        for (nl in listOf("\r\n", "\n", "\r")) {
            val p = ready("Name,Phone${nl}Ann,07700 900111${nl}\"Bo${nl}b\",${nl}${nl}Cy,${nl}")
            assertEquals(nl.encodeToByteArray().toList().toString(), listOf("Ann", "Bo b", "Cy"), p.toAdd.map { it.name })
            // Bob's name holds a line break; its row starts on line 3, Cy is on line 6
            assertEquals(listOf(2, 3, 6), p.toAdd.map { it.line })
        }
    }

    @Test
    fun byteOrderMarkIsDroppedAndBlankRowsAreNotCounted() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Name\n,\n\nAnn\n".toByteArray()
        val p = ready(bytes)
        assertEquals(listOf("Ann"), p.toAdd.map { it.name })
        assertEquals(PeopleCsv.Encoding.UTF8, p.encoding)
        assertTrue(p.skipped.isEmpty())
    }

    @Test
    fun delimiterIsSemicolonOnlyWhenTheHeadingHasNoCommaOutsideQuotes() {
        assertEquals(';', PeopleCsv.delimiter("Name;Phone\nA;1\n"))
        assertEquals(',', PeopleCsv.delimiter("Name,Phone;x\nA,1\n"))
    }

    @Test
    fun quotedCommaInHeadingDoesNotCountAsADelimiter() {
        assertEquals(';', PeopleCsv.delimiter("\"Name, full\";Phone\nA;1\n"))
    }

    @Test
    fun headingsAreMatchedByNameNotPositionAndStarsAreIgnored() {
        val p = ready("Phone *,EMAIL:,Display Name,Mystery\n07700 900111,a@b.co,Ann,zzz\n")
        val r = p.toAdd.single()
        assertEquals("Ann", r.name); assertEquals("07700 900111", r.phone); assertEquals("a@b.co", r.email)
        assertEquals(listOf("Mystery"), p.unusedHeadings)
    }

    @Test
    fun firstNonEmptyPhoneColumnWins() {
        val p = ready("Name,Mobile,Business Phone\nAnn,,028 9649 6000\nBob,07700 900111,028 9649 6001\n")
        assertEquals(listOf("028 9649 6000", "07700 900111"), p.toAdd.map { it.phone })
    }

    @Test
    fun aRowWithABadPhoneIsSkippedNotAddedWithThePhoneDropped() {
        val p = ready("Name,Phone\nAnn,07700 abc\nBob,07700 900111\n")
        assertEquals(listOf("Bob"), p.toAdd.map { it.name })
        assertEquals(Skipped(2, Codes.PHONE_BAD_CHAR, "a"), p.skipped.single().let { Skipped(it.line, it.problem.code, it.problem.detail) })
    }

    private data class Skipped(val line: Int, val code: String, val detail: String)

    @Test
    fun aNameOverTheLimitIsSkippedNeverCut() {
        val p = ready("Name\n" + "A".repeat(61) + "\n" + "B".repeat(60) + "\n")
        assertEquals(listOf("B".repeat(60)), p.toAdd.map { it.name })
        assertEquals("PERSON_NAME_TOO_LONG 61", p.skipped.single().problem.toString())
    }

    @Test
    fun internalWordsAndNotGiven() {
        val rows = listOf("yes" to true, "Y" to true, "TRUE" to true, "1" to true, "Internal" to true,
            "no" to false, "n" to false, "false" to false, "0" to false, "external" to false, "" to null)
        val text = "Name,Type\n" + rows.mapIndexed { i, (w, _) -> "P$i,$w" }.joinToString("\n") + "\n"
        val p = ready(text)
        assertEquals(rows.map { it.second }, p.toAdd.map { it.internal })
        assertEquals(1, p.notGivenCount)
    }

    @Test
    fun theFileSizeLimit() {
        val ok = ByteArray(5_000_000) { ' '.code.toByte() }
        "Name\nAnn\n".toByteArray().copyInto(ok)
        assertEquals(1, ready(ok).toAdd.size)
        assertEquals(Codes.CSV_TOO_BIG, refused(ByteArray(5_000_001) { 'a'.code.toByte() }).code)
    }

    @Test
    fun theRowLimitIs10000() {
        fun file(n: Int) = "Name\n" + (1..n).joinToString("") { "P$it\n" }
        assertEquals(10_000, ready(file(10_000)).toAdd.size)
        assertEquals(Codes.CSV_TOO_BIG, refused(file(10_001)).code)
        // blank rows do not count
        assertEquals(10_000, ready(file(10_000) + "\n\n,\n").toAdd.size)
    }

    @Test
    fun anOldFileWithAWhatTheyDoColumnIgnoresItAndNamesItUnused() {
        val p = ready("Name,Job title,What they do,Phone,Email,Internal\nAnn Lee,Fitter,Paint,07700 900123,,yes\n")
        assertEquals(1, p.toAdd.size)
        assertNull(p.toAdd[0].does); assertEquals("Fitter", p.toAdd[0].jobTitle)
        assertEquals(1, p.unusedHeadings.size)
    }

    @Test
    fun anExternalRowWithNoNameTakesTheCompanyNameAsItsNameAndAnInternalOneIsSkipped() {
        val p = ready("Name,Company name,Who answers,Phone,Email,Internal\n,Bodywork (Newry),\"Debbie, Sam\",02838324013,,no\n,Kerr Dents,,07700 900123,,yes\n")
        assertEquals(1, p.toAdd.size)
        assertEquals("Bodywork (Newry)", p.toAdd[0].name); assertEquals("Bodywork (Newry)", p.toAdd[0].jobTitle); assertEquals("Debbie, Sam", p.toAdd[0].does)
        assertEquals(listOf(3 to Codes.PERSON_NAME_EMPTY), p.skipped.map { it.line to it.problem.code })
    }

    @Test
    fun companyHeadingsFromGoogleAndOutlookFillTheCompanyName() {
        for (h in listOf("Job title", "Company name", "Company", "Organization Name", "Organization 1 - Name")) {
            val p = ready("Name,$h,Phone,Email,Internal\nAnn Lee,Kerr Dents,07700 900123,,yes\n")
            assertEquals(h, "Kerr Dents", p.toAdd.single().jobTitle)
        }
    }

    @Test
    fun aTenThousandRowFileIsTimed() {
        val sb = StringBuilder("Name,Company name,Phone,Email,Internal\n")
        for (i in 1..10_000) sb.append("\"Person, $i\",Title $i,07700 ${900000 + i},p$i@example.com,${if (i % 2 == 0) "yes" else "no"}\n")
        val bytes = sb.toString().toByteArray()
        val existing = (1..2_000).map { PersonKey("Person, ${it * 3}", "07700 ${900000 + it * 3}", null) }
        val t0 = System.nanoTime()
        val p = ready(bytes, existing)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("PeopleCsv 10,000 rows (${bytes.size} bytes): preview took $ms ms; to add ${p.toAdd.size}, already ${p.alreadyCount}")
        assertEquals(10_000 - 2_000, p.toAdd.size)
        assertEquals(2_000, p.alreadyCount)
        assertTrue("preview took $ms ms", ms < 5_000)
    }

    /**
     * `isDuplicate` (used by `Repository.importPeople`) and `preview`'s own hashed copy of the rule (S3.3) must agree: for random phone
     * books and one-row files built from awkward spellings of a few names, phones and emails, the row is "already in the phone book"
     * in `preview` exactly when `isDuplicate` says so.
     */
    @Test
    fun theDuplicateRuleOfImportPeopleAgreesWithPreview() {
        val random = java.util.Random(20261130)
        val names = listOf("John Smith", "john  SMITH", "Zoë O’Neill", "zoë o’neill", "Pat Doyle", "Mary")
        val phones = listOf(null, "07700 900123", "07700900123", "+44 7700 900 123", "(028) 9649 6123", "028-9649-6123")
        val emails = listOf(null, "joe@example.com", "JOE@Example.com", "pat@example.org")
        var already = 0
        var notAlready = 0
        repeat(400) {
            val book = List(random.nextInt(5)) { PersonKey(names[random.nextInt(names.size)], phones[random.nextInt(phones.size)], emails[random.nextInt(emails.size)]) }
            val c = PersonKey(names[random.nextInt(names.size)], phones[random.nextInt(phones.size)], emails[random.nextInt(emails.size)])
            val line = "Name,Phone,Email\n\"${c.name}\",${c.phone ?: ""},${c.email ?: ""}\n"
            val p = ready(line, book)
            val viaPreview = p.alreadyLines.isNotEmpty()
            val cleaned = People.checkPerson(c.name, null, null, c.phone, c.email)
            val viaRule = PeopleCsv.isDuplicate(PersonKey(cleaned.name, cleaned.phone, cleaned.email), book)
            assertEquals("book=$book candidate=$c", viaPreview, viaRule)
            if (viaRule) already++ else notAlready++
        }
        assertTrue("both outcomes were exercised ($already already, $notAlready not)", already >= 20 && notAlready >= 20)
    }
}
