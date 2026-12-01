package com.streamlinemyjob.inspect.core

import java.text.Normalizer
import java.util.Locale

/**
 * Person rules, search and order (designs/stage-3-phone-book.md 4.2, 4.3). The screens, the CSV
 * reader and the generators all call these; nothing else checks or compares people.
 */
object People {
    const val NAME_MAX = 60
    const val TITLE_MAX = 60
    const val DOES_MAX = 200
    const val PHONE_TYPED_MAX = 30
    const val PHONE_DIGITS_MIN = 3
    const val PHONE_DIGITS_MAX = 15
    const val EMAIL_MAX = 254
    private const val EMAIL_LOCAL_MAX = 64

    /** The cleaned fields (empty after cleaning is null; the name is never null) and what is wrong, in field order. */
    data class Checked(
        val name: String,
        val jobTitle: String?,
        val does: String?,
        val phone: String?,
        val email: String?,
        val problems: List<Problem>,
    ) {
        val ok: Boolean get() = problems.isEmpty()
    }

    /** Checks one person's raw text fields against 4.2. Nothing is cut or changed beyond `Text.clean`. */
    fun checkPerson(name: String, jobTitle: String?, does: String?, phone: String?, email: String?): Checked {
        val problems = mutableListOf<Problem>()
        val n = Text.clean(name)
        val nLen = Text.codePoints(n)
        if (nLen == 0) problems += Problem(Codes.PERSON_NAME_EMPTY)
        if (nLen > NAME_MAX) problems += Problem(Codes.PERSON_NAME_TOO_LONG, "$nLen")
        controlChars(n).forEach { problems += Problem(Codes.PERSON_NAME_BAD_CHAR, it) }

        val t = Text.clean(jobTitle ?: "")
        if (Text.codePoints(t) > TITLE_MAX) problems += Problem(Codes.PERSON_TITLE_TOO_LONG, "${Text.codePoints(t)}")
        controlChars(t).forEach { problems += Problem(Codes.PERSON_TITLE_BAD_CHAR, it) }

        val d = Text.clean(does ?: "")
        if (Text.codePoints(d) > DOES_MAX) problems += Problem(Codes.PERSON_DOES_TOO_LONG, "${Text.codePoints(d)}")
        controlChars(d).forEach { problems += Problem(Codes.PERSON_DOES_BAD_CHAR, it) }

        val p = Text.clean(phone ?: "")
        checkPhone(p)?.let { problems += it }

        val e = Text.clean(email ?: "")
        checkEmail(e)?.let { problems += it }

        return Checked(n, t.ifEmpty { null }, d.ifEmpty { null }, p.ifEmpty { null }, e.ifEmpty { null }, problems)
    }

    /** Phone rule (4.2) for an already cleaned phone; null when ok or empty. */
    fun checkPhone(cleaned: String): Problem? {
        if (cleaned.isEmpty()) return null
        var i = 0
        for (cp in cleaned.codePoints().toArray()) {
            val ch = String(Character.toChars(cp))
            val okChar = cp in '0'.code..'9'.code || cp == ' '.code || cp == '('.code || cp == ')'.code ||
                cp == '-'.code || cp == '.'.code || (cp == '+'.code && i == 0)
            if (!okChar) return Problem(Codes.PHONE_BAD_CHAR, ch)
            i++
        }
        val length = Text.codePoints(cleaned)
        if (length > PHONE_TYPED_MAX) return Problem(Codes.PHONE_TOO_LONG, "$length")
        val digits = phoneDigits(cleaned).length
        if (digits < PHONE_DIGITS_MIN) return Problem(Codes.PHONE_TOO_SHORT, "$digits")
        if (digits > PHONE_DIGITS_MAX) return Problem(Codes.PHONE_TOO_LONG, "$digits")
        return null
    }

    /** Email rule (4.2) for an already cleaned address; null when ok or empty. Reasons: space, at, local, domain, length, char. */
    fun checkEmail(cleaned: String): Problem? {
        if (cleaned.isEmpty()) return null
        if (Text.codePoints(cleaned) > EMAIL_MAX) return Problem(Codes.EMAIL_BAD, "length")
        if (cleaned.any { it == ' ' }) return Problem(Codes.EMAIL_BAD, "space")
        if (controlChars(cleaned).isNotEmpty()) return Problem(Codes.EMAIL_BAD, "char")
        if (cleaned.count { it == '@' } != 1) return Problem(Codes.EMAIL_BAD, "at")
        val at = cleaned.indexOf('@')
        val local = cleaned.substring(0, at)
        val domain = cleaned.substring(at + 1)
        val localLen = Text.codePoints(local)
        if (localLen < 1 || localLen > EMAIL_LOCAL_MAX) return Problem(Codes.EMAIL_BAD, "local")
        if (!domain.contains('.') || domain.startsWith('.') || domain.endsWith('.') || domain.contains("..")) {
            return Problem(Codes.EMAIL_BAD, "domain")
        }
        return null
    }

    /** The digits of a phone, in order. */
    fun phoneDigits(phone: String): String = phone.filter { it in '0'..'9' }

    /** `tel:` + (`+` if the phone starts with `+`) + the digits. */
    fun telUri(phone: String): String = "tel:" + plus(phone) + phoneDigits(phone)

    /** The same with `smsto:`. */
    fun smsUri(phone: String): String = "smsto:" + plus(phone) + phoneDigits(phone)

    /**
     * The number WhatsApp wants: digits only, with the country code and no `+` or leading zero. A `+` number keeps its digits, `00` is
     * dropped, and a national number starting with `0` is taken as a UK one (07700 900123 becomes 447700900123).
     */
    fun whatsappNumber(phone: String): String {
        val d = phoneDigits(phone)
        return when {
            phone.trim().startsWith("+") -> d
            d.startsWith("00") -> d.drop(2)
            d.startsWith("0") -> "44" + d.drop(1)
            else -> d
        }
    }

    private fun plus(phone: String) = if (phone.startsWith("+")) "+" else ""

    private fun controlChars(cleaned: String): List<String> =
        cleaned.codePoints().toArray()
            .filter { Character.getType(it) == Character.CONTROL.toInt() }
            .map { "U+%04X".format(it) }

    // ---- 4.3 search and order ----

    /**
     * The text used for matching: NFKD, combining marks (category Mn) removed, curly apostrophes
     * made straight, lowercase with `Locale.ROOT`, then `Text.clean`.
     */
    fun fold(s: String): String {
        val d = Normalizer.normalize(s, Normalizer.Form.NFKD)
        val out = StringBuilder(d.length)
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.getType(cp) == Character.NON_SPACING_MARK.toInt() -> {}
                cp == 0x2019 || cp == 0x2018 || cp == 0x02BC || cp == 0x00B4 || cp == 0x0060 -> out.append('\'')
                else -> out.appendCodePoint(cp)
            }
        }
        return Text.clean(out.toString().lowercase(Locale.ROOT))
    }

    /** What search needs to know about one person: [actionNames] are the names of the active actions they are linked to. */
    data class Entry(
        val id: String,
        val name: String,
        val jobTitle: String?,
        val does: String?,
        val phone: String?,
        val email: String?,
        val internal: Boolean,
        val actionNames: List<String>,
    ) {
        /** Fold of name, title, who answers, email and action names, joined with a line break. */
        val searchText: String by lazy {
            fold(listOfNotNull(name, jobTitle, does, email).plus(actionNames).joinToString("\n"))
        }
        val digits: String by lazy { phone?.let { phoneDigits(it) } ?: "" }

        /** The order key (4.3), worked out once per person: sorting asks for it on every comparison, and it folds the name each time. */
        val sortKey: SortKey by lazy { SortKey(Text.key(name), fold(name), id) }
    }

    enum class Filter { ALL, INTERNAL, EXTERNAL, CONTRACTORS }

    private val DIGIT_WORD = Regex("[0-9 +().\\-]+")

    /** 4.3: every word of the query must match; an empty query matches everyone. */
    fun matches(query: String, person: Entry): Boolean = matchesWords(queryWords(query), person)

    private fun queryWords(query: String): List<String> = fold(query).split(' ').filter { it.isNotEmpty() }

    private fun matchesWords(words: List<String>, person: Entry): Boolean = words.all { w -> wordMatches(w, person) }

    private fun wordMatches(word: String, person: Entry): Boolean {
        if (word in person.searchText) return true
        if (DIGIT_WORD.matches(word)) {
            val digits = phoneDigits(word)
            if (digits.length >= PHONE_DIGITS_MIN && digits in person.digits) return true
        }
        return false
    }

    /** 4.3 filters (choice 8). */
    fun passes(filter: Filter, person: Entry): Boolean = when (filter) {
        Filter.ALL -> true
        Filter.INTERNAL -> person.internal
        Filter.EXTERNAL -> !person.internal
        Filter.CONTRACTORS -> person.actionNames.isNotEmpty()
    }

    /** The order: name key, then fold of the name, then id (stable for equal names). */
    data class SortKey(val nameKey: String, val folded: String, val id: String) : Comparable<SortKey> {
        override fun compareTo(other: SortKey): Int =
            compareValuesBy(this, other, { it.nameKey }, { it.folded }, { it.id })
    }

    fun sortKey(person: Entry): SortKey = person.sortKey

    /** The filter and the query combined, in 4.3's order. */
    fun search(people: List<Entry>, query: String, filter: Filter): List<Entry> {
        val words = queryWords(query) // folded once, not once per person
        return people.filter { passes(filter, it) && matchesWords(words, it) }.sortedBy { it.sortKey }
    }
}
