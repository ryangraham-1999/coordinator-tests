package com.streamlinemyjob.inspect.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Person rules (designs/stage-3-phone-book.md 4.2): worked examples 1-5, and each code at its limit and one over. */
class PeopleRulesTest {
    private fun check(name: String = "Joe", title: String? = null, does: String? = null, phone: String? = null, email: String? = null) =
        People.checkPerson(name, title, does, phone, email)

    private fun codes(c: People.Checked) = c.problems.map { it.toString() }

    @Test
    fun example1PhoneKeptAsTypedDialsDigits() {
        val c = check(phone = "07700 900123")
        assertEquals("07700 900123", c.phone)
        assertEquals("07700900123", People.phoneDigits(c.phone!!))
        assertEquals("tel:07700900123", People.telUri(c.phone!!))
        assertEquals("smsto:07700900123", People.smsUri(c.phone!!))
        assertTrue(c.ok)
    }

    @Test
    fun example2PlusAndBracketsAreKeptAndDialledAsTyped() {
        val c = check(phone = " +44 (0)28  9649 6123 ")
        assertEquals("+44 (0)28 9649 6123", c.phone)
        assertEquals("4402896496123", People.phoneDigits(c.phone!!))
        assertEquals("tel:+4402896496123", People.telUri(c.phone!!))
        assertEquals("smsto:+4402896496123", People.smsUri(c.phone!!))
    }

    @Test
    fun example3BadPhones() {
        assertEquals(listOf("PHONE_BAD_CHAR e"), codes(check(phone = "028 9649 6123 ext 5")))
        assertEquals(listOf("PHONE_BAD_CHAR +"), codes(check(phone = "+44+7700")))
        assertEquals(listOf("PHONE_TOO_SHORT 2"), codes(check(phone = "12")))
        // design example 3 says 16 but this phone has 17 digits (recorded under Found in the step note)
        assertEquals(listOf("PHONE_TOO_LONG 17"), codes(check(phone = "0044 7700 900 123 456")))
    }

    @Test
    fun phoneDigitLimits() {
        assertTrue(check(phone = "999").ok)
        assertEquals(listOf("PHONE_TOO_SHORT 2"), codes(check(phone = "99")))
        assertTrue(check(phone = "123456789012345").ok)
        assertEquals(listOf("PHONE_TOO_LONG 16"), codes(check(phone = "1234567890123456")))
        assertTrue(check(phone = "+123456789012345").ok)
        assertEquals(listOf("PHONE_BAD_CHAR +"), codes(check(phone = "1+23")))
    }

    @Test
    fun phoneTypedLengthLimitIs30() {
        val ok = "1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 "  // 30 chars incl trailing space; cleaned 29
        assertTrue(check(phone = ok).ok)
        val thirty = "(1)(2)(3)(4)(5)(6)(7)(8)(9)(0)"
        assertEquals(30, thirty.length)
        assertTrue(check(phone = thirty).ok)
        val thirtyOne = "$thirty."
        assertEquals(listOf("PHONE_TOO_LONG 31"), codes(check(phone = thirtyOne)))
    }

    @Test
    fun example4Emails() {
        assertEquals("Joe.Bloggs@Example.co.uk", check(email = "Joe.Bloggs@Example.co.uk").email)
        assertEquals(listOf("EMAIL_BAD domain"), codes(check(email = "joe@localhost")))
        assertEquals(listOf("EMAIL_BAD space"), codes(check(email = "joe bloggs@x.com")))
        assertEquals(listOf("EMAIL_BAD at"), codes(check(email = "a@b@c.com")))
        assertEquals(listOf("EMAIL_BAD at"), codes(check(email = "abc")))
    }

    @Test
    fun emailLimits() {
        assertEquals(listOf("EMAIL_BAD local"), codes(check(email = "@x.com")))
        assertTrue(check(email = "a".repeat(64) + "@x.com").ok)
        assertEquals(listOf("EMAIL_BAD local"), codes(check(email = "a".repeat(65) + "@x.com")))
        for (d in listOf(".com", "x.", "x..com", "")) {
            assertEquals("domain '$d'", listOf("EMAIL_BAD domain"), codes(check(email = "a@$d")))
        }
        val domain = "d".repeat(254 - 2 - 4) + ".com" // "a@" + ... = 254
        assertTrue(check(email = "a@$domain").ok)
        assertEquals(listOf("EMAIL_BAD length"), codes(check(email = "a@x$domain")))
        assertEquals(listOf("EMAIL_BAD char"), codes(check(email = "a\u0001@x.com")))
    }

    @Test
    fun example5NamesAreCleanedAndLimited() {
        val c = check(name = "  Zoë   O’Neill ")
        assertEquals("Zoë O’Neill", c.name)
        assertEquals("zoë o’neill", Text.key(c.name))
        assertEquals(listOf("PERSON_NAME_TOO_LONG 61"), codes(check(name = "A".repeat(60) + "😀")))
        assertTrue(check(name = "A".repeat(59) + "😀").ok)
        assertEquals(60, Text.codePoints("A".repeat(59) + "😀"))
        assertEquals(listOf("PERSON_NAME_EMPTY"), codes(check(name = "   ")))
        assertEquals(listOf("PERSON_NAME_BAD_CHAR U+0007"), codes(check(name = "Jo\u0007e")))
    }

    @Test
    fun titleAndDoesLimitsAndEmptyBecomesNull() {
        assertTrue(check(title = "t".repeat(60), does = "d".repeat(200)).ok)
        assertEquals(listOf("PERSON_TITLE_TOO_LONG 61"), codes(check(title = "t".repeat(61))))
        assertEquals(listOf("PERSON_DOES_TOO_LONG 201"), codes(check(does = "d".repeat(201))))
        assertEquals(listOf("PERSON_TITLE_BAD_CHAR U+0001"), codes(check(title = "a\u0001")))
        assertEquals(listOf("PERSON_DOES_BAD_CHAR U+0001"), codes(check(does = "a\u0001")))
        val c = check(title = "  ", does = "", phone = " ", email = "")
        assertNull(c.jobTitle); assertNull(c.does); assertNull(c.phone); assertNull(c.email)
        assertTrue(c.ok)
    }

    @Test
    fun problemsComeInFieldOrder() {
        val c = People.checkPerson("", "t".repeat(61), null, "ab", "x")
        assertEquals(listOf("PERSON_NAME_EMPTY", "PERSON_TITLE_TOO_LONG 61", "PHONE_BAD_CHAR a", "EMAIL_BAD at"), codes(c))
    }

    @Test
    fun whatsappNumberTurnsAUkNumberIntoTheInternationalForm() {
        assertEquals("447700900123", People.whatsappNumber("07700 900123"))
        assertEquals("447700900123", People.whatsappNumber("+44 7700 900123"))
        assertEquals("447700900123", People.whatsappNumber("0044 7700 900123"))
        assertEquals("447700900123", People.whatsappNumber("(07700) 900-123"))
        assertEquals("353871234567", People.whatsappNumber("+353 87 123 4567"))
        assertEquals("447700900123", People.whatsappNumber("447700900123"))
    }
}
