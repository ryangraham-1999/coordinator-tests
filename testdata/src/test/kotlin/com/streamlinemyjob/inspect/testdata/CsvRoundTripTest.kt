package com.streamlinemyjob.inspect.testdata

import com.streamlinemyjob.inspect.core.PeopleCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan task 3.3 (designs/stage-3-phone-book.md 6): generated people written in every style and read back come back exactly. */
class CsvRoundTripTest {
    private fun random(test: String) = TestRandom.forTest("${CsvRoundTripTest::class.qualifiedName}.$test")

    private fun people(test: String, n: Int = 300): List<PeopleGenerator.Generated> {
        val g = PeopleGenerator(random(test), allowNotGiven = true)
        return List(n) { g.next() }
    }

    /** What reading back must give, for the fields this heading set carries. */
    private fun expected(p: PeopleGenerator.Generated, h: CsvWriter.Headings) = PeopleCsv.Row(
        line = 0, name = p.name, jobTitle = p.jobTitle, does = if (h.carriesDoes) p.does else null, phone = p.phone, email = p.email,
        internal = if (h.carriesInternal) p.internal else null,
    )

    private fun readBack(all: List<PeopleGenerator.Generated>, style: CsvWriter.Style): PeopleCsv.Preview.Ready {
        val bytes = CsvWriter.write(all, style)
        return PeopleCsv.preview(bytes, emptyList()) as? PeopleCsv.Preview.Ready ?: error("refused for $style")
    }

    @Test
    fun everyStyleReadsBackExactly() {
        val all = people("everyStyleReadsBackExactly")
        assertTrue("generator must include awkward values", all.any { ',' in it.name } && all.any { '"' in it.name || (it.does ?: "").contains('"') } &&
            all.any { "’" in it.name } && all.any { it.name.codePoints().anyMatch { c -> c > 0xFFFF } } && all.any { it.name.codePointCount(0, it.name.length) == 60 })
        for (style in CsvWriter.allStyles) {
            val people = if (style.encoding == CsvWriter.Encoding.WINDOWS_1252) all.filter { CsvWriter.encodable(it) } else all
            assertTrue("$style: some people", people.size > 100)
            val p = readBack(people, style)
            assertEquals("$style skipped ${p.skipped.take(3)}", emptyList<Any>(), p.skipped)
            assertEquals("$style already/repeated", 0, p.alreadyCount + p.repeatedCount)
            assertEquals("$style count", people.size, p.toAdd.size)
            assertEquals(style.toString(), people.map { expected(it, style.headings) }, p.toAdd.map { it.copy(line = 0) })
        }
    }

    @Test
    fun theWindowsEncodingIsReadAsWindowsAndTheOthersAsUtf8() {
        val all = people("enc").filter { CsvWriter.encodable(it) }
        val accented = all.any { p -> p.name.any { it.code > 127 } }
        assertTrue(accented)
        for (style in CsvWriter.allStyles) {
            val p = readBack(all, style)
            val want = if (style.encoding == CsvWriter.Encoding.WINDOWS_1252) PeopleCsv.Encoding.WINDOWS_1252 else PeopleCsv.Encoding.UTF8
            assertEquals(style.toString(), want, p.encoding)
        }
    }

    @Test
    fun aWriterThatDoesNotDoubleInnerQuotesDoesNotRoundTrip() {
        val all = people("broken")
        assertTrue(all.any { '"' in it.name || (it.does ?: "").contains('"') || (it.jobTitle ?: "").contains('"') })
        val broken = CsvWriter.Style(CsvWriter.Headings.APP, CsvWriter.Encoding.UTF8, ',', "\r\n", quoteInnerQuotes = false)
        val bytes = CsvWriter.write(all, broken)
        val result = PeopleCsv.preview(bytes, emptyList())
        val same = result is PeopleCsv.Preview.Ready &&
            all.map { expected(it, CsvWriter.Headings.APP) } == result.toAdd.map { it.copy(line = 0) }
        assertNotEquals("the broken writer must make the round trip fail", true, same)
        // and the good writer on the same people passes, so the failure is the writer's
        assertEquals(all.map { expected(it, CsvWriter.Headings.APP) }, readBack(all, broken.copy(quoteInnerQuotes = true)).toAdd.map { it.copy(line = 0) })
    }
}
