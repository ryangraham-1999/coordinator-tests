package com.streamlinemyjob.inspect.testdata

import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.core.People.Entry
import com.streamlinemyjob.inspect.core.People.Filter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search and order (designs/stage-3-phone-book.md 4.3): worked examples 1-5, filters, order, and a generated 2,000-person book. */
class PeopleSearchTest {
    private fun random(test: String) = TestRandom.forTest("${PeopleSearchTest::class.qualifiedName}.$test")

    private val john = Entry("1", "John Smith", "Bodyshop manager", null, "07700 900123", null, false, listOf("Alloy refurb"))
    private val zoe = Entry("2", "Zoë O’Neill", null, null, null, null, false, listOf("Dent removal"))
    private val mary = Entry("3", "Mary Kerr", null, null, null, "mary@example.com", true, emptyList())
    private val book = listOf(john, zoe, mary)

    private fun find(q: String, f: Filter = Filter.ALL) = People.search(book, q, f).map { it.name }

    @Test
    fun example1WordsAllMatch() {
        assertEquals(listOf("John Smith"), find("smi"))
        assertEquals(listOf("John Smith"), find("jo sm"))
        assertEquals(emptyList<String>(), find("jo kerr"))
    }

    @Test
    fun example2AccentsAndApostrophes() {
        assertEquals(listOf("Zoë O’Neill"), find("zoe"))
        assertEquals(listOf("Zoë O’Neill"), find("o'neill"))
        assertEquals(listOf("Zoë O’Neill"), find("o’neill"))
        assertEquals(emptyList<String>(), find("oneill"))
    }

    @Test
    fun example3PhoneDigits() {
        assertEquals(emptyList<String>(), find("0779"))
        assertEquals(listOf("John Smith"), find("900 123"))
        assertEquals(listOf("John Smith"), find("(07700) 900-123"))
        assertEquals(emptyList<String>(), find("12"))
    }

    @Test
    fun example4TitleActionAndEmail() {
        assertEquals(listOf("John Smith"), find("alloy"))
        assertEquals(listOf("Mary Kerr"), find("example"))
        assertEquals(listOf("John Smith"), find("manager"))
    }

    @Test
    fun example5AndFilters() {
        assertEquals(listOf("Mary Kerr"), find("", Filter.INTERNAL))
        assertEquals(listOf("John Smith", "Zoë O’Neill"), find("", Filter.EXTERNAL))
        assertEquals(listOf("John Smith", "Zoë O’Neill"), find("", Filter.CONTRACTORS))
        assertEquals(listOf("John Smith"), find("sm", Filter.CONTRACTORS))
        assertEquals(emptyList<String>(), find("kerr", Filter.EXTERNAL))
        assertEquals(listOf("John Smith", "Mary Kerr", "Zoë O’Neill"), find(""))
    }

    @Test
    fun orderIsNameKeyThenFoldedNameThenId() {
        val a = Entry("b", "ann", null, null, null, null, true, emptyList())
        val b = Entry("a", "Ann", null, null, null, null, true, emptyList())
        val c = Entry("c", "Anne", null, null, null, null, true, emptyList())
        assertEquals(listOf("a", "b", "c"), People.search(listOf(c, a, b), "", Filter.ALL).map { it.id })
    }

    private fun generated(test: String, n: Int): List<Entry> {
        val g = PeopleGenerator(random(test))
        val r = random("$test.actions")
        return List(n) { i ->
            val p = g.next()
            Entry("id$i", p.name, p.jobTitle, p.does, p.phone, p.email, p.internal!!,
                if (r.nextInt(3) == 0) listOf("Action ${r.nextInt(9)}") else emptyList())
        }
    }

    @Test
    fun whoAnswersIsSearched() {
        val e = Entry("x", "Kerr Dents", "Kerr Dents", "Debbie and Sam", null, null, false, emptyList())
        assertTrue(People.matches("debbie", e))
        assertTrue(!People.matches("zebrapaint", e))
    }

    @Test
    fun generatedBookFindsEachPersonByASubstringOfEachField() {
        val people = generated("book", 2_000)
        val r = random("book.queries")
        fun slice(s: String): String? {
            val cps = s.codePoints().toArray()
            if (cps.size < 3) return null
            val len = 3 + r.nextInt(minOf(cps.size - 2, 8))
            val start = r.nextInt(cps.size - len + 1)
            return String(cps, start, len).trim().takeIf { it.length >= 3 && ' ' !in it }
        }
        var checked = 0
        for (p in people) {
            for (field in listOfNotNull(p.name, p.jobTitle, p.email)) {
                val q = slice(field) ?: continue
                assertTrue("'$q' of '$field' must find ${p.name}", People.matches(q, p)); checked++
            }
            val d = People.phoneDigits(p.phone ?: "")
            if (d.length >= 3) {
                val len = 3 + r.nextInt(d.length - 2)
                val start = r.nextInt(d.length - len + 1)
                assertTrue("digits ${d.substring(start, start + len)} of ${p.phone}", People.matches(d.substring(start, start + len), p)); checked++
            }
        }
        assertTrue("many checks ran: $checked", checked > 4_000)
        // a word in no field empties the result; a two-digit query finds nobody by digits
        assertEquals(emptyList<Entry>(), People.search(people, "qqqzzzxxx", Filter.ALL))
        assertFalse(people.any { People.matches("12", it) && !it.searchText.contains("12") })
        val t0 = System.nanoTime()
        repeat(20) { People.search(people, "jo sm", Filter.ALL) }
        println("PeopleSearch 2,000 people: ${(System.nanoTime() - t0) / 20 / 1_000_000} ms per search (first: includes fold of every person)")
        val sorted = People.search(people, "", Filter.ALL)
        assertEquals(2_000, sorted.size)
        assertEquals(sorted.map { People.sortKey(it) }.sorted(), sorted.map { People.sortKey(it) })
    }
}
