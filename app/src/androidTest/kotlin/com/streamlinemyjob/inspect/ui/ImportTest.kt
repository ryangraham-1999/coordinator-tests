package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.PersonFields
import com.streamlinemyjob.inspect.people.TestImportProvider
import com.streamlinemyjob.inspect.testdata.CsvWriter
import com.streamlinemyjob.inspect.testdata.PeopleGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.snapshot
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * S3.7's instrumented tests (designs/stage-3-phone-book.md 4.6, 4.7, 4.9, 4.10, 6): the import menu, the CSV import preview and the
 * contact pick. The system pickers are not driven (as S2.8's gallery test does): a debug hook hands the screen the Uri a picker would
 * return, served by `TestImportProvider`. Each test runs with the confirmed seed and with a generated seed plus `Mutation.apply`.
 * Items are found by tag, never by text.
 */
@RunWith(AndroidJUnit4::class)
class ImportTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun rnd(test: String): Random = random("${ImportTest::class.qualifiedName}.$test")

    private fun setUp(random: Random, generated: Boolean) = DrawingTestSupport.setUp(random, generated)

    private fun repo() = container.repository()

    private fun has(tag: String) = DrawingTestSupport.has(compose, tag)

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text } ?: ""

    private fun selected(tag: String): Boolean? = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)

    private fun enabled(tag: String): Boolean =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) == null

    private fun openPhoneBook() {
        compose.openFromHome("people")
        compose.waitForTag("person-new")
    }

    /** Registers [bytes] as a file, "picks" it and waits for the preview to be worked out. */
    private fun openPreview(bytes: ByteArray, name: String = "people.csv") {
        TestHooks.useCsvPick(TestImportProvider.putFile(name, bytes))
        compose.click("people-import")
        compose.click("people-import-csv")
        compose.waitForTag("import-cancel")
        compose.waitLabelled("the preview or a refusal") { has("import-add") || has("error") }
    }

    private fun addedCount(): Int = textOf("import-add").substringBefore(' ').toInt()

    private fun people() = snapshot().persons

    /** Presses Import and waits for the phone book to say how many were added. */
    private fun importNow(expected: Int) {
        compose.waitLabelled("Import to be enabled") { enabled("import-confirm") }
        compose.click("import-confirm")
        compose.waitForTag("people-imported")
        assertEquals(ImportText.added(expected), textOf("people-imported"))
    }

    private fun csv(vararg lines: String, newline: String = "\r\n") = (lines.joinToString(newline) + newline).toByteArray(Charsets.UTF_8)

    // ---- worked examples 1 and 4: the app's own headings, then duplicates ------------------------------------------------

    @Test fun theAppsOwnFileAndDuplicatesWithTheConfirmedSeed() = ownFileAndDuplicates(rnd("own.confirmed"), false)
    @Test fun theAppsOwnFileAndDuplicatesWithAGeneratedSeedAndTheMutation() = ownFileAndDuplicates(rnd("own.generated"), true)

    private fun ownFileAndDuplicates(random: Random, generated: Boolean) {
        setUp(random, generated)
        val tag = random.nextInt(1_000_000)
        // Worked example 1, with a name part made unique to this run so a generated phone book cannot already hold the people.
        val file = csv(
            "Name,Company name,Phone,Email,Internal",
            "\"Smith$tag, John\",Kerr Dents,07700 900123,john$tag@example.co.uk,no",
            "Zoë O’Neill $tag,,+44 7700 900456,,yes",
            ",Valeter Co,07700 900789,,yes",
            "",
            "Pat Doyle $tag,,,,maybe",
        )
        val before = people().size
        launch().use {
            openPhoneBook()
            openPreview(file)
            assertEquals("2 people to add", textOf("import-add"))
            assertFalse("every row says Internal or External, so nothing is asked", has("import-kind"))
            assertFalse(has("import-already")); assertFalse(has("import-repeated"))
            assertEquals("2 rows skipped", textOf("import-skipped"))
            assertEquals("Line 4: no name", textOf("import-skip-row:4"))
            assertEquals("Line 6: Internal must be yes or no (maybe)", textOf("import-skip-row:6"))
            assertFalse("line 5 is blank and not counted", has("import-skip-row:5"))
            assertFalse(has("import-unused"))
            assertEquals("Read as UTF-8", textOf("import-encoding"))
            assertEquals("Smith$tag, John", textOf("import-person:2"))
            assertEquals("Zoë O’Neill $tag", textOf("import-person:3"))
            assertEquals("Previewing writes nothing", before, people().size)

            // Cancel adds nobody.
            compose.click("import-cancel")
            compose.waitForTag("person-new")
            assertEquals(before, people().size)
            assertFalse(has("people-imported"))

            // Import adds exactly the previewed people, with every field as the file has it.
            openPreview(file)
            importNow(2)
            assertEquals(before + 2, people().size)
            val john = people().single { it.name == "Smith$tag, John" }
            assertEquals(listOf("Kerr Dents", null, "07700 900123", "john$tag@example.co.uk", false),
                listOf(john.jobTitle, john.does, john.phone, john.email, john.internal))
            val zoe = people().single { it.name == "Zoë O’Neill $tag" }
            assertEquals(listOf(null, null, "+44 7700 900456", null, true), listOf(zoe.jobTitle, zoe.does, zoe.phone, zoe.email, zoe.internal))

            // The same file again adds nobody (the screen says both are already there; Import is off).
            openPreview(file)
            assertEquals("0 people to add", textOf("import-add"))
            assertEquals("2 already in the phone book", textOf("import-already"))
            assertFalse(enabled("import-confirm"))
            compose.click("import-cancel")
            compose.waitForTag("person-new")
            assertEquals(before + 2, people().size)

            // Worked example 4: a same-name person with the same digits is already there; the same name with another number is added;
            // a repeat of that row is repeated in this file.
            val dupFile = csv(
                "Name,Phone",
                "john  smith $tag,07700 900 555",
                "John Smith $tag,07700 900999",
                "John Smith $tag,07700 900999",
            )
            assertTrue(repo().addPerson(PersonFields("John Smith $tag", null, null, "07700 900555", null, true), emptySet(), false) is Ok)
            openPreview(dupFile)
            assertEquals("1 person to add", textOf("import-add"))
            assertEquals("1 already in the phone book", textOf("import-already"))
            assertEquals("1 repeated in this file", textOf("import-repeated"))
            // No Internal column at all: the preview asks, and Import waits for the answer (choice 2).
            assertEquals("Mark these 1 person as:", textOf("import-kind"))
            assertFalse(enabled("import-confirm"))
            compose.click("import-cancel")
            compose.waitForTag("person-new")
        }
    }

    // ---- worked examples 2 and 3: one answer for the rows with none; Windows text and ';' ------------------------------

    @Test fun rowsWithNoAnswerAreAskedOnceWithTheConfirmedSeed() = askedOnce(rnd("ask.confirmed"), false)
    @Test fun rowsWithNoAnswerAreAskedOnceWithAGeneratedSeedAndTheMutation() = askedOnce(rnd("ask.generated"), true)

    private fun askedOnce(random: Random, generated: Boolean) {
        setUp(random, generated)
        val tag = random.nextInt(1_000_000)
        val before = people().size
        launch().use {
            openPhoneBook()
            // Worked example 2: a Google Contacts export has no Internal column.
            openPreview(csv(
                "First Name,Middle Name,Last Name,Organization Name,Organization Title,E-mail 1 - Label,E-mail 1 - Value,Phone 1 - Label,Phone 1 - Value",
                "Mary,,Kerr$tag,Kerr Dents,Dent technician,* Work,mary$tag@example.com,Mobile,07700 900111 ::: 028 9649 6000",
            ))
            assertEquals("1 person to add", textOf("import-add"))
            assertEquals("Mark these 1 person as:", textOf("import-kind"))
            assertEquals("Columns not used: Organization Name, E-mail 1 - Label, Phone 1 - Label", textOf("import-unused"))
            // Neither chip is selected and Import waits (choice 2).
            assertEquals(false, selected("import-kind-internal")); assertEquals(false, selected("import-kind-external"))
            assertFalse(enabled("import-confirm"))
            compose.click("import-confirm")
            assertEquals("A press on a disabled Import does nothing", before, people().size)
            compose.activate("import-kind-external")
            compose.waitLabelled("Import to be enabled") { enabled("import-confirm") }
            importNow(1)
            val mary = people().single { it.name == "Mary Kerr$tag" }
            assertEquals(listOf("Dent technician", "07700 900111", "mary$tag@example.com", false), listOf(mary.jobTitle, mary.phone, mary.email, mary.internal))

            // Rows that carry the column keep their own answer; the chip is for the rows that have none.
            openPreview(csv(
                "Name,Internal",
                "Given Yes $tag,yes",
                "Given No $tag,no",
                "Blank One $tag,",
                "Blank Two $tag,",
            ))
            assertEquals("4 people to add", textOf("import-add"))
            assertEquals("Mark these 2 people as:", textOf("import-kind"))
            compose.activate("import-kind-internal")
            importNow(4)
            val byName = people().associateBy { it.name }
            assertEquals(true, byName.getValue("Given Yes $tag").internal)
            assertEquals(false, byName.getValue("Given No $tag").internal)
            assertEquals(true, byName.getValue("Blank One $tag").internal)
            assertEquals(true, byName.getValue("Blank Two $tag").internal)

            // Worked example 3: Windows text (é is the single byte E9) with ';' between the columns.
            val windows = "Name;Phone;Internal\r\nRenée Dupont $tag;07700 900222;yes\r\n".toByteArray(charset("windows-1252"))
            openPreview(windows)
            assertEquals("Read as Windows (Excel) text", textOf("import-encoding"))
            assertEquals("Renée Dupont $tag", textOf("import-person:2"))
            importNow(1)
            assertEquals("07700 900222", people().single { it.name == "Renée Dupont $tag" }.phone)
        }
    }

    // ---- a file the app refuses, a file that cannot be read -------------------------------------------------------------

    @Test fun refusedFilesShowTheirTextAndWriteNothingWithTheConfirmedSeed() = refused(rnd("refuse.confirmed"), false)
    @Test fun refusedFilesShowTheirTextAndWriteNothingWithAGeneratedSeedAndTheMutation() = refused(rnd("refuse.generated"), true)

    private fun refused(random: Random, generated: Boolean) {
        setUp(random, generated)
        val before = people().size
        launch().use { scenario ->
            openPhoneBook()
            fun refusal(bytes: ByteArray, expected: String) {
                openPreview(bytes)
                compose.waitForTag("error")
                assertEquals(expected, textOf("error"))
                assertFalse(has("import-add"))
                assertFalse(enabled("import-confirm"))
                ScreenTestSupport.back(scenario)
                compose.waitForTag("person-new")
                assertEquals(before, people().size)
            }
            refusal(ByteArray(5_000_001) { 'a'.code.toByte() }, "This file is too big to import (over 5 MB or 10,000 rows).")
            refusal(csv("Phone,Email", "07700 900123,a@example.com"), "This file has no Name column.")
            refusal("Name,Phone\r\n\"Open,07700 900123\r\n".toByteArray(), "This file has a quote that is never closed (line 2).")
            // A file the phone cannot open.
            TestHooks.useCsvPick(TestImportProvider.fileUri("does-not-exist.csv"))
            compose.click("people-import")
            compose.click("people-import-csv")
            compose.waitForTag("error")
            assertEquals("That file could not be read.", textOf("error"))
        }
    }

    // ---- generated people written by CsvWriter come through the screen intact ------------------------------------------

    @Test fun generatedPeopleFromEveryKindOfFileComeThroughWithTheConfirmedSeed() = generatedFiles(rnd("files.confirmed"), false)
    @Test fun generatedPeopleFromEveryKindOfFileComeThroughWithAGeneratedSeedAndTheMutation() = generatedFiles(rnd("files.generated"), true)

    private fun generatedFiles(random: Random, generated: Boolean) {
        setUp(random, generated)
        val gen = PeopleGenerator(random)
        launch().use {
            openPhoneBook()
            for (headings in CsvWriter.Headings.entries) {
                val people = List(10) { gen.next() }.filter { CsvWriter.encodable(it) }
                val style = CsvWriter.allStyles.filter { it.headings == headings && it.encoding != CsvWriter.Encoding.WINDOWS_1252 }.let { it[random.nextInt(it.size)] }
                val before = people().map { it.id }.toSet()
                openPreview(CsvWriter.write(people, style), "gen-${headings.name}.csv")
                val toAdd = addedCount()
                assertEquals("$style: every row is added, already there or repeated", people.size,
                    toAdd + (if (has("import-already")) textOf("import-already").substringBefore(' ').toInt() else 0) +
                        (if (has("import-repeated")) textOf("import-repeated").substringBefore(' ').toInt() else 0) + (if (has("import-skipped")) textOf("import-skipped").substringBefore(' ').toInt() else 0))
                val answer = random.nextBoolean()
                if (has("import-kind")) compose.activate(if (answer) "import-kind-internal" else "import-kind-external")
                if (toAdd == 0) { compose.click("import-cancel"); compose.waitForTag("person-new"); continue }
                importNow(toAdd)
                val fresh = people().filter { it.id !in before }
                assertEquals(toAdd, fresh.size)
                // Each new person is one of the generated people, field for field, as far as the file's headings carry them.
                for (p in fresh) {
                    val match = people.any { g ->
                        g.name == p.name && g.jobTitle == p.jobTitle && g.phone == p.phone && g.email == p.email &&
                            (if (headings.carriesDoes) g.does else null) == p.does &&
                            p.internal == (if (headings.carriesInternal) g.internal else answer)
                    }
                    assertTrue("$style: ${p.name} is not what the file held", match)
                }
            }
        }
    }

    // ---- the contact pick ---------------------------------------------------------------------------------------------

    @Test fun aPickedContactFillsTheFormAndSavesNothingUntilSaveWithTheConfirmedSeed() = contactPick(rnd("contact.confirmed"), false)
    @Test fun aPickedContactFillsTheFormAndSavesNothingUntilSaveWithAGeneratedSeedAndTheMutation() = contactPick(rnd("contact.generated"), true)

    private fun contactPick(random: Random, generated: Boolean) {
        setUp(random, generated)
        val tag = random.nextInt(1_000_000)
        val before = people().size
        launch().use { scenario ->
            openPhoneBook()
            // A row that cannot be read shows its text, asks for no permission and opens no form.
            TestHooks.useContactPick(TestImportProvider.putBrokenContact())
            compose.click("people-import"); compose.click("people-import-contact")
            compose.waitForTag("error")
            assertEquals("Your phone did not let Coordinator read that contact.", textOf("error"))
            assertFalse(has("person-name"))
            // A pick with no row behind it.
            TestHooks.useContactPick(TestImportProvider.missingContact())
            compose.click("people-import"); compose.click("people-import-contact")
            compose.waitLabelled("the unreadable text") { has("error") && textOf("error") == "That contact could not be read." }
            assertEquals(before, people().size)

            // A readable contact opens the form as a new person with its name and number, and neither Internal nor External picked.
            TestHooks.useContactPick(TestImportProvider.putContact("Zoë Ó Briain $tag", "07700 900321"))
            compose.click("people-import"); compose.click("people-import-contact")
            compose.waitForTag("person-name")
            compose.waitLabelled("the name and number to be filled in") { textOfField("person-name") == "Zoë Ó Briain $tag" }
            assertEquals("07700 900321", textOfField("person-phone"))
            assertEquals(false, selected("person-internal")); assertEquals(false, selected("person-external"))
            assertEquals("Nothing is saved before Save", before, people().size)
            compose.activate("person-save")
            compose.waitForTag("person-kind-error")
            assertEquals(before, people().size)
            compose.activate("person-external")
            compose.activate("person-save")
            compose.waitForTag("person-view-name")
            compose.waitLabelled("the person to be saved") { people().size == before + 1 }
            val saved = people().single { it.name == "Zoë Ó Briain $tag" }
            assertEquals(listOf("07700 900321", false), listOf(saved.phone, saved.internal))
            ScreenTestSupport.back(scenario)
            compose.waitForTag("person-new")
        }
    }

    private fun textOfField(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text ?: ""
}
