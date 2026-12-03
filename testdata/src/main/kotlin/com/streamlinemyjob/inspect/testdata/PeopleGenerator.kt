package com.streamlinemyjob.inspect.testdata

import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.core.Text
import java.util.Random

/**
 * Generated people (designs/stage-3-phone-book.md 4.10): fields already clean and valid, drawn to be
 * awkward: commas, quotes, straight and curly apostrophes, accents, a code point outside the BMP,
 * names at exactly 60 code points, empty optional fields, every phone form, emails with dots and
 * plus signs, both Internal and External, and about 1 in 10 same-name pairs with different phones.
 */
class PeopleGenerator(private val random: Random, private val allowNotGiven: Boolean = false) {
    data class Generated(
        val name: String,
        val jobTitle: String?,
        val does: String?,
        val phone: String?,
        val email: String?,
        /** null = not given (only when the generator allows it). */
        val internal: Boolean?,
    )

    private val usedKeys = HashSet<String>()
    private var twinOf: Generated? = null

    private val first = listOf("John", "Zoë", "Renée", "Ó", "Mary", "Pat", "Dave", "Siobhán", "Łukasz", "Chloé", "Sam", "Anne-Marie", "Al", "Joe", "Ng")
    private val last = listOf("Smith", "O'Neill", "O’Neill", "Ó Briain", "Kerr", "Doyle", "Dupont", "Nguyen", "McAllister", "de la Cruz", "Müller", "Smith-Jones", "Zhang")
    private val titles = listOf("Bodyshop manager", "Valeter", "Dent technician", "Smith's Mobile Alloy Wheel Repairs Ltd", "Paint, body & trim", "Sales; used cars", "Fitter \"senior\"")
    private val does = listOf(
        "Alloy refurb", "Paint, \"SMART\" repairs", "Dent removal (PDR)", "Valet; interior", "Windscreen, chips and cracks",
        "Trims — door cards", "Tyres: fit & balance", "Café run, naïve test",
    )
    private val domains = listOf("example.com", "example.co.uk", "mail.example.org", "x-y.example.net")

    private fun pick(list: List<String>) = list[random.nextInt(list.size)]
    private fun digits(n: Int) = String(CharArray(n) { '0' + random.nextInt(10) })
    private fun maybe(p: Double) = random.nextDouble() < p

    /** The next person. Never the same name key as an earlier one, except a deliberate same-name twin with a different phone. */
    fun next(): Generated {
        twinOf?.let { prev ->
            twinOf = null
            repeat(100) {
                val phone = phone()
                if (People.phoneDigits(phone) != People.phoneDigits(prev.phone!!)) {
                    return build(prev.name, phone).also { assertValid(it) }
                }
            }
        }
        repeat(1000) {
            val name = name()
            if (usedKeys.add(Text.key(name))) {
                val g = build(name, if (maybe(0.8)) phone() else null)
                assertValid(g)
                if (g.phone != null && maybe(0.1)) twinOf = g
                return g
            }
        }
        error("PeopleGenerator found no new name")
    }

    private fun build(name: String, phone: String?): Generated = Generated(
        name = name,
        jobTitle = if (maybe(0.6)) pick(titles) else null,
        does = null, // the "What they do" box is gone (S4 phone book tidy): new people have none
        phone = phone,
        email = if (maybe(0.6)) email() else null,
        internal = if (allowNotGiven && maybe(0.3)) null else random.nextBoolean(),
    )

    private fun name(): String = when (random.nextInt(10)) {
        0 -> "${pick(last)}, ${pick(first)}"
        1 -> "${pick(first)} \"${pick(listOf("Dazza", "Bo", "T"))}\" ${pick(last)}"
        2 -> padTo60()
        3 -> "${pick(first)} 😀 ${pick(last)}"
        4 -> pick(first)
        else -> "${pick(first)} ${pick(last)}${if (maybe(0.3)) " ${random.nextInt(1000)}" else ""}"
    }

    /** Exactly 60 code points, ending in an emoji sometimes. */
    private fun padTo60(): String {
        val sb = StringBuilder("${pick(first)} ${pick(last)} ")
        while (Text.codePoints(sb.toString()) < 59) sb.append(('a' + random.nextInt(26)))
        sb.append(if (maybe(0.5)) "😀" else "é")
        return Text.clean(sb.toString()).let { s -> if (Text.codePoints(s) == 60) s else s + "x".repeat(60 - Text.codePoints(s)) }
    }

    private fun phone(): String = when (random.nextInt(7)) {
        0 -> "07${digits(3)} ${digits(6)}"
        1 -> "+44 7${digits(3)} ${digits(6)}"
        2 -> "+44 (0)28 ${digits(4)} ${digits(4)}"
        3 -> "028-${digits(4)}-${digits(4)}"
        4 -> "(028) ${digits(4)} ${digits(4)}"
        5 -> "028.${digits(4)}.${digits(4)}"
        else -> digits(3 + random.nextInt(13))
    }

    private fun email(): String {
        val local = pick(listOf("joe", "mary.kerr", "zoe+work", "pat_doyle", "a.b.c", "o'neill"))
        return "$local${random.nextInt(100)}@${pick(domains)}".let { if (maybe(0.3)) it.replaceFirstChar { c -> c.uppercaseChar() } else it }
    }

    private fun assertValid(g: Generated) {
        val c = People.checkPerson(g.name, g.jobTitle, g.does, g.phone, g.email)
        check(c.ok && c.name == g.name && c.phone == g.phone) { "PeopleGenerator made an invalid or unclean person: $g ${c.problems}" }
    }
}
