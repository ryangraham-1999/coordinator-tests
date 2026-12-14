package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.PersonFields
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.PeopleGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openMore
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.db
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.snapshot
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * S3.5's instrumented tests (designs/stage-3-phone-book.md 4.8, 4.9, 6): the phone book, person and person form screens. People
 * are generated (`PeopleGenerator`); each test runs with the confirmed seed and with a generated seed plus `Mutation.apply`.
 * Items are found by tag, never by text.
 */
@RunWith(AndroidJUnit4::class)
class PhoneBookTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun rnd(test: String): Random = random("${PhoneBookTest::class.qualifiedName}.$test")

    private fun setUp(random: Random, generated: Boolean) = DrawingTestSupport.setUp(random, generated)

    private fun repo() = container.repository()

    private class Action(val id: String, val name: String)

    /** The active actions, in list order; [atLeast] of them (added to the action list when the seed has fewer). */
    private fun actions(atLeast: Int, random: Random): List<Action> {
        fun now() = repo().whoDoesWhat().filter { !it.removed }.map { Action(it.actionId, it.name) }
        var list = now()
        if (list.size < atLeast) {
            val actionList = snapshot().lists.first { it.role == Role.ACTION && !it.removed }
            while (list.size < atLeast) {
                repo().addValue(actionList.id, "Test action ${random.nextInt(1_000_000)}")
                list = now()
            }
        }
        return list
    }

    private fun textOf(tag: String, unmerged: Boolean = false): String =
        compose.onNodeWithTag(tag, useUnmergedTree = unmerged).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text } ?: ""

    private fun has(tag: String) = DrawingTestSupport.has(compose, tag)

    private fun waitForText(tag: String, expected: String) =
        compose.waitLabelled("$tag to read '$expected'") {
            has(tag) && textOf(tag) == expected
        }

    private fun addGenerated(g: PeopleGenerator.Generated, actionIds: Set<String> = emptySet()): String =
        Mutation.addPerson(RepositoryAdapter(db()), g, actionIds)

    private fun fields(g: PeopleGenerator.Generated) = PersonFields(g.name, g.jobTitle, g.does, g.phone, g.email, g.internal)

    private fun openPhoneBook() {
        compose.openFromHome("people")
        compose.waitForTag("person-new")
    }

    private fun openPerson(id: String) {
        compose.scrollListTo("people-list", "person-row:$id")
        compose.click("person-row:$id")
        compose.waitForTag("person-view-name")
    }

    private fun typeIfAny(tag: String, text: String?) {
        if (!text.isNullOrEmpty()) compose.typeInto(tag, text)
    }

    /** Fills the form with [g] (without picking Internal or External). */
    private fun fillForm(g: PeopleGenerator.Generated) {
        compose.typeInto("person-name", g.name)
        typeIfAny("person-title", g.jobTitle)
        typeIfAny("person-phone", g.phone)
        typeIfAny("person-email", g.email)
    }

    private fun pickKind(internal: Boolean) = compose.activate(if (internal) "person-internal" else "person-external")

    private fun backToBook(scenario: androidx.test.core.app.ActivityScenario<com.streamlinemyjob.inspect.MainActivity>) {
        ScreenTestSupport.back(scenario)
        compose.waitForTag("person-new")
    }

    /** Adds [g] through the form with [ticks] ticked and Internal or External picked after a first Save that must be refused. */
    private fun addThroughForm(g: PeopleGenerator.Generated, ticks: List<String>): String {
        val before = snapshot().persons.size
        compose.click("person-new")
        compose.waitForTag("person-name")
        // The "What they do" box is gone and the old Job title box is the Company name box.
        assertFalse("Who answers shows only for External", has("person-does"))
        assertTrue("the title box is there", has("person-title"))
        assertEquals("Company name", PeopleText.titleLabel(null)); assertEquals("Company name", PeopleText.titleLabel(false)); assertEquals("Job title", PeopleText.titleLabel(true))
        fillForm(g)
        for (t in ticks) compose.activate("person-action:$t")
        // Neither Internal nor External is selected for a new person (choice 2): Save is refused under the buttons and saves nothing.
        compose.activate("person-save")
        compose.waitForTag("person-kind-error")
        assertEquals(before, snapshot().persons.size)
        assertEquals("Pick Internal or External.", textOf("person-kind-error"))
        // Picking Internal or External clears that error at once.
        pickKind(g.internal!!)
        assertFalse("the kind error goes when a kind is picked", has("person-kind-error"))
        compose.activate("person-save")
        compose.waitForTag("person-view-name")
        assertFalse("the person screen shows no What they do line", has("person-view-does"))
        compose.waitLabelled("the person to be saved") { snapshot().persons.size == before + 1 }
        return snapshot().persons.single { it.name == g.name && it.phone == g.phone }.id
    }

    // ---- a shared company line (External, no name) ----------------------------------------------------------------------

    @Test fun anExternalCompanyLineNeedsNoNameAndShowsTheCompanyInTheList() {
        setUp(rnd("company.line"), false)
        val company = "Bodywork " + rnd("company.line.n").nextInt(1_000_000)
        launch().use {
            openPhoneBook()
            compose.click("person-new")
            compose.waitForTag("person-name")
            assertEquals("Job title", PeopleText.titleLabel(true))
            compose.typeInto("person-title", company)
            pickKind(false)
            assertTrue("Who answers shows once External is picked", has("person-does"))
            compose.typeInto("person-does", "Debbie, Sam")
            compose.activate("person-save")
            compose.waitForTag("person-view-name")
            assertEquals(company, textOf("person-view-name"))
            assertEquals("Who answers: Debbie, Sam", textOf("person-view-does"))
            assertFalse("the company is not shown twice", has("person-view-title"))
            val saved = snapshot().persons.single { it.name == company }
            assertEquals(listOf(company, "Debbie, Sam", false), listOf(saved.jobTitle, saved.does, saved.internal))
        }
    }

    // ---- adding through the form, searching, filters --------------------------------------------------------------------

    @Test fun addingThroughTheFormAndSearchingWithTheConfirmedSeed() = addingAndSearching(rnd("add.confirmed"), false)
    @Test fun addingThroughTheFormAndSearchingWithAGeneratedSeedAndTheMutation() = addingAndSearching(rnd("add.generated"), true)

    private fun addingAndSearching(random: Random, generated: Boolean) {
        setUp(random, generated)
        val acts = actions(2, random)
        val gen = PeopleGenerator(random)
        launch().use { scenario ->
            openPhoneBook()
            compose.waitForTag("people-empty")

            // The first person goes in through the form, with the first two jobs ticked.
            val first = gen.next()
            val firstId = addThroughForm(first, acts.take(2).map { it.id })
            val saved = repo().person(firstId)!!
            assertEquals(listOf(first.name, first.jobTitle, first.does, first.phone, first.email, first.internal),
                listOf(saved.name, saved.jobTitle, saved.does, saved.phone, saved.email, saved.internal))
            assertEquals(acts.take(2).map { it.id }.toSet(), repo().actionsFor(firstId).map { it.actionId }.toSet())
            backToBook(scenario)

            // The others are made through the repository; the book then has `n` people.
            val n = 8
            val ids = mutableListOf(firstId)
            repeat(n - 1) { ids += addGenerated(gen.next(), acts.filter { random.nextInt(3) == 0 }.map { it.id }.toSet()) }
            ScreenTestSupport.back(scenario)
            compose.waitForTag("home-tile:people")
            openPhoneBook()
            waitForText("people-count", PeopleText.count(n))

            // Searching by any part of a name or company name finds the person on the screen.
            val everyone = repo().people()
            // Take a piece of one word (3 to 8 letters), so a name with spaces or short parts still gives a search.
            fun slice(s: String): String? {
                val words = s.trim().split(Regex("\\s+")).filter { w -> w.codePointCount(0, w.length) >= 3 }
                if (words.isEmpty()) return null
                val cps = words[random.nextInt(words.size)].codePoints().toArray()
                val len = 3 + random.nextInt(minOf(cps.size - 2, 6))
                val start = random.nextInt(cps.size - len + 1)
                return String(cps, start, len).takeIf { it.isNotBlank() }
            }
            var searches = 0
            for (p in everyone) {
                for (field in listOfNotNull(p.person.name, p.person.jobTitle)) {
                    val q = slice(field) ?: continue
                    compose.typeInto("people-search", q)
                    val expected = People.search(everyone.map { it.entry() }, q, People.Filter.ALL)
                    assertTrue("'$q' of '$field' must find ${p.person.name}", expected.any { it.id == p.person.id })
                    waitForText("people-count", PeopleText.count(expected.size))
                    compose.scrollListTo("people-list", "person-row:${p.person.id}")
                    compose.waitForTag("person-row:${p.person.id}")
                    searches++
                }
            }
            // Most names, titles and descriptions have a slice of 3 or more letters; the count depends on the seed.
            assertTrue("searches ran: $searches", searches >= 3)

            // A word in no field shows `people-no-match`, and clearing the search brings everyone back.
            compose.typeInto("people-search", "xqzxqzq")
            compose.waitForTag("people-no-match")
            assertFalse(has("people-count"))
            compose.typeInto("people-search", "")
            waitForText("people-count", PeopleText.count(n))
            assertFalse(has("people-no-match"))
        }
    }

    @Test fun filtersShowTheRightPeopleWithTheConfirmedSeed() = filters(rnd("filters.confirmed"), false)
    @Test fun filtersShowTheRightPeopleWithAGeneratedSeedAndTheMutation() = filters(rnd("filters.generated"), true)

    private fun filters(random: Random, generated: Boolean) {
        setUp(random, generated)
        val acts = actions(1, random)
        val gen = PeopleGenerator(random)
        // At least one person of each kind, one of them a contractor and one a non-contractor.
        val list = mutableListOf<Pair<PeopleGenerator.Generated, Set<String>>>()
        list += gen.next().copy(internal = true) to setOf(acts[0].id)
        list += gen.next().copy(internal = false) to emptySet()
        list += gen.next().copy(internal = false) to setOf(acts[0].id)
        list += gen.next().copy(internal = true) to emptySet()
        repeat(4) { list += gen.next() to (if (random.nextBoolean()) setOf(acts[0].id) else emptySet()) }
        for ((g, ticks) in list) addGenerated(g, ticks)
        // Expected figures come from the stored rows, not from the search code.
        val rows = snapshot().persons
        val contractorIds = repo().whoDoesWhat().filter { !it.removed }.flatMap { a -> a.contractors.map { it.person.id } }.toSet()
        launch().use {
            openPhoneBook()
            waitForText("people-count", PeopleText.count(list.size))
            compose.click("people-filter-internal")
            waitForText("people-count", PeopleText.count(rows.count { it.internal }))
            compose.click("people-filter-external")
            waitForText("people-count", PeopleText.count(rows.count { !it.internal }))
            compose.click("people-filter-contractors")
            waitForText("people-count", PeopleText.count(rows.count { it.id in contractorIds }))
            // The filter and the query combine: a contractor row shows its jobs, with (default) after the ones it is default for.
            val contractor = rows.first { it.id in contractorIds }
            compose.scrollListTo("people-list", "person-row:${contractor.id}")
            val jobsText = textOf("person-jobs:${contractor.id}", unmerged = true)
            val expectedJobs = repo().actionsFor(contractor.id).filter { !it.removed }
                .joinToString(", ") { if (it.isDefault) "${it.name} (default)" else it.name }
            assertEquals(expectedJobs, jobsText)
            compose.click("people-filter-all")
            waitForText("people-count", PeopleText.count(list.size))
            // The list went back to the top, so scroll to the row again before reading it.
            compose.scrollListTo("people-list", "person-row:${contractor.id}")
            assertEquals(PeopleText.kind(contractor.internal), textOf("person-kind:${contractor.id}", unmerged = true))
        }
    }

    // ---- edit, delete, same name, bad fields ----------------------------------------------------------------------------

    @Test fun editingChangesTheScreenAndTheJobsWithTheConfirmedSeed() = editing(rnd("edit.confirmed"), false)
    @Test fun editingChangesTheScreenAndTheJobsWithAGeneratedSeedAndTheMutation() = editing(rnd("edit.generated"), true)

    private fun editing(random: Random, generated: Boolean) {
        setUp(random, generated)
        val acts = actions(3, random)
        val gen = PeopleGenerator(random)
        // `other` is linked to the first and third action before `me`, so it is their default there; `me` is the default of the second.
        val otherPerson = gen.next()
        val other = addGenerated(otherPerson, setOf(acts[0].id, acts[2].id))
        // Not a same-name twin of `other` (the generator makes some), or Save would ask "Save anyway?" first.
        var g = gen.next()
        while (com.streamlinemyjob.inspect.core.Text.key(g.name) == com.streamlinemyjob.inspect.core.Text.key(otherPerson.name)) g = gen.next()
        val me = addGenerated(g, setOf(acts[0].id, acts[1].id))
        launch().use { scenario ->
            openPhoneBook()
            openPerson(me)
            assertEquals(g.name, textOf("person-view-name"))
            compose.click("person-edit")
            compose.waitForTag("person-name")
            // Under a ticked action that has a different default the form says who the default is (4.9); not under the one they are default for.
            compose.waitForTag("person-action-default:${acts[0].id}")
            assertEquals("Default is ${repo().person(other)!!.name}", textOf("person-action-default:${acts[0].id}"))
            assertFalse(has("person-action-default:${acts[1].id}"))
            assertFalse(has("person-action-default:${acts[2].id}"))
            // Change the title, untick the first action, tick the third.
            val newTitle = "Edited title ${random.nextInt(1000)}"
            compose.typeInto("person-title", newTitle)
            compose.activate("person-action:${acts[0].id}")
            compose.activate("person-action:${acts[2].id}")
            compose.activate("person-save")
            compose.waitForTag("person-view-title")
            compose.waitLabelled("the edit to be saved") { repo().person(me)?.jobTitle == newTitle }
            assertEquals(newTitle, textOf("person-view-title"))
            assertEquals(setOf(acts[1].id, acts[2].id), repo().actionsFor(me).map { it.actionId }.toSet())
            compose.waitForTag("person-job:${acts[2].id}")
            assertFalse(has("person-job:${acts[0].id}"))
            // The first of the two they did is the default only where nobody else is linked first.
            assertTrue(textOf("person-job:${acts[1].id}").contains("Default"))
            assertFalse(textOf("person-job:${acts[2].id}").contains("Default"))
            assertEquals(false, has("person-jobs-none"))
            ScreenTestSupport.back(scenario)
            compose.waitForTag("person-new")
            // A new person with no job shows "None yet".
            val loner = addGenerated(gen.next())
            ScreenTestSupport.back(scenario)
            compose.waitForTag("home-tile:people")
            openPhoneBook()
            openPerson(loner)
            compose.waitForTag("person-jobs-none")
        }
    }

    @Test fun theDeleteDialogForNoOneAndSeveralJobsWithTheConfirmedSeed() = deleting(rnd("delete.confirmed"), false)
    @Test fun theDeleteDialogForNoOneAndSeveralJobsWithAGeneratedSeedAndTheMutation() = deleting(rnd("delete.generated"), true)

    private fun deleting(random: Random, generated: Boolean) {
        setUp(random, generated)
        // Four actions made for this test, so nothing the seed or the mutation made is linked to them.
        val actionList = snapshot().lists.first { it.role == Role.ACTION && !it.removed }
        val stamp = random.nextInt(1_000_000)
        val names = listOf("Alpha $stamp", "Beta $stamp", "Gamma $stamp", "Delta $stamp")
        val ids = names.map { (repo().addValue(actionList.id, it) as Ok).value }
        val gen = PeopleGenerator(random)
        val zero = gen.next(); val one = gen.next(); val many = gen.next(); val other = gen.next()
        val zeroId = addGenerated(zero)
        // `many` is linked first to Alpha, Beta and Gamma, so it is their default; `other` comes after it on Alpha and Gamma;
        // `one` is the only person on Delta.
        val manyId = addGenerated(many, setOf(ids[0], ids[1], ids[2]))
        val otherId = addGenerated(other, setOf(ids[0], ids[2]))
        val oneId = addGenerated(one, setOf(ids[3]))
        launch().use { scenario ->
            openPhoneBook()

            // 0 jobs: the title and the warning only; Cancel changes nothing; deleting works and nothing is promoted.
            openPerson(zeroId)
            compose.openMore("person-delete"); compose.click("person-delete")
            compose.waitForTag("delete-title")
            assertEquals("Delete ${zero.name}?", textOf("delete-title"))
            assertFalse(has("delete-jobs"))
            assertFalse(has("delete-promotion:0"))
            compose.click("cancel")
            compose.waitForNoTag("delete-title")
            assertNotNull(repo().person(zeroId))
            compose.openMore("person-delete"); compose.click("person-delete")
            compose.waitForTag("confirm")
            compose.click("confirm")
            compose.waitForTag("person-new")
            compose.waitLabelled("the person to be deleted") { repo().person(zeroId) == null }
            waitForText("people-count", PeopleText.count(3))
            assertFalse(has("note:0"))

            // 1 job, nobody else on it: "1 job: Delta", no promotion.
            openPerson(oneId)
            compose.openMore("person-delete"); compose.click("person-delete")
            compose.waitForTag("delete-jobs")
            assertEquals("They will be taken off 1 job: ${names[3]}.", textOf("delete-jobs"))
            assertFalse(has("delete-promotion:0"))
            compose.click("cancel")
            compose.waitForNoTag("delete-title")
            ScreenTestSupport.back(scenario)
            compose.waitForTag("person-new")

            // Several jobs: 3 jobs, and `other` becomes the default for Alpha and Gamma (in list order), not Beta (no one else).
            openPerson(manyId)
            compose.openMore("person-delete"); compose.click("person-delete")
            compose.waitForTag("delete-jobs")
            assertEquals("They will be taken off 3 jobs: ${names.take(3).joinToString(", ")}.", textOf("delete-jobs"))
            assertEquals("${other.name} becomes the default for ${names[0]}.", textOf("delete-promotion:0"))
            assertEquals("${other.name} becomes the default for ${names[2]}.", textOf("delete-promotion:1"))
            assertFalse(has("delete-promotion:2"))
            compose.click("confirm")
            compose.waitForTag("person-new")
            // Back on the phone book, choice 13's lines show.
            compose.waitForTag("note:0")
            assertEquals("${other.name} is now the default for ${names[0]}.", textOf("note:0"))
            assertEquals("${other.name} is now the default for ${names[2]}.", textOf("note:1"))
            assertFalse(has("note:2"))
            compose.waitLabelled("the person to be deleted") { repo().person(manyId) == null }
            val defaults = repo().whoDoesWhat().associate { it.actionId to it.contractors.firstOrNull { c -> c.isDefault }?.person?.id }
            assertEquals(otherId, defaults[ids[0]])
            assertEquals(null, defaults[ids[1]])
            assertEquals(otherId, defaults[ids[2]])
            assertEquals(oneId, defaults[ids[3]])
        }
    }

    @Test fun sameNameAsksFirstWithTheConfirmedSeed() = sameName(rnd("same.confirmed"), false)
    @Test fun sameNameAsksFirstWithAGeneratedSeedAndTheMutation() = sameName(rnd("same.generated"), true)

    private fun sameName(random: Random, generated: Boolean) {
        setUp(random, generated)
        val gen = PeopleGenerator(random)
        val existing = gen.next()
        addGenerated(existing)
        val twin = gen.next().copy(name = existing.name, phone = null, email = null)
        launch().use {
            openPhoneBook()
            compose.click("person-new")
            compose.waitForTag("person-name")
            fillForm(twin)
            pickKind(twin.internal!!)
            compose.activate("person-save")
            compose.waitForTag("same-name-text")
            assertEquals("There is already someone called ${existing.name}. Save anyway?", textOf("same-name-text"))
            compose.click("cancel")
            compose.waitForNoTag("same-name-text")
            assertEquals(1, snapshot().persons.size)
            compose.activate("person-save")
            compose.waitForTag("confirm")
            compose.click("confirm")
            compose.waitForTag("person-view-name")
            compose.waitLabelled("the second person") { snapshot().persons.size == 2 }
            assertEquals(2, snapshot().persons.count { it.name == existing.name })
        }
    }

    @Test fun badFieldsAreShownUnderTheirFieldAndNothingIsSavedWithTheConfirmedSeed() = badFields(rnd("bad.confirmed"), false)
    @Test fun badFieldsAreShownUnderTheirFieldAndNothingIsSavedWithAGeneratedSeedAndTheMutation() = badFields(rnd("bad.generated"), true)

    private fun badFields(random: Random, generated: Boolean) {
        setUp(random, generated)
        val gen = PeopleGenerator(random)
        launch().use {
            openPhoneBook()
            compose.click("person-new")
            compose.waitForTag("person-name")
            pickKind(true)
            // No name: under the name field.
            compose.activate("person-save")
            compose.waitForTag("person-name-error")
            assertEquals("Type a name.", textOf("person-name-error"))
            compose.typeInto("person-name", gen.next().name)
            // A phone with letters, then one that is too short, then an email with two @.
            compose.typeInto("person-phone", "028 9649 6123 ext 5")
            compose.activate("person-save")
            compose.waitForTag("person-phone-error")
            assertEquals("A phone number can only have digits, spaces, ( ) - . and a + at the start.", textOf("person-phone-error"))
            compose.typeInto("person-phone", "12")
            compose.activate("person-save")
            compose.waitLabelled("the short-phone text") { has("person-phone-error") && textOf("person-phone-error") == "A phone number needs at least 3 digits." }
            compose.typeInto("person-phone", "07700 900123")
            compose.typeInto("person-email", "a@b@c.com")
            compose.activate("person-save")
            compose.waitForTag("person-email-error")
            assertEquals("This does not look like an email address.", textOf("person-email-error"))
            assertEquals(0, snapshot().persons.size)
            // Fixed, it saves.
            compose.typeInto("person-email", "joe.bloggs@example.co.uk")
            compose.activate("person-save")
            compose.waitForTag("person-view-name")
            assertEquals(1, snapshot().persons.size)
        }
    }

    // ---- Call, Text, Email ----------------------------------------------------------------------------------------------

    @Test fun callTextAndEmailGiveTheRecordedRequestsWithTheConfirmedSeed() = outside(rnd("outside.confirmed"), false)
    @Test fun callTextAndEmailGiveTheRecordedRequestsWithAGeneratedSeedAndTheMutation() = outside(rnd("outside.generated"), true)

    private fun outside(random: Random, generated: Boolean) {
        setUp(random, generated)
        TestHooks.recordOutside()
        val gen = PeopleGenerator(random)
        // One person with a phone and an email, one with neither (a person with no phone has no Call, Text; no email, no Email).
        var withBoth = gen.next()
        while (withBoth.phone == null || withBoth.email == null) withBoth = gen.next()
        val withNeither = gen.next()
        val bothId = addGenerated(withBoth)
        val neitherId = addGenerated(withNeither.copy(phone = null, email = null))
        launch().use { scenario ->
            openPhoneBook()
            openPerson(bothId)
            val digits = withBoth.phone!!.filter { it in '0'..'9' }
            val plus = if (withBoth.phone!!.startsWith("+")) "+" else ""
            compose.click("person-call")
            compose.waitLabelled("the call request") { TestHooks.outsideRequests().size == 1 }
            assertEquals("android.intent.action.DIAL" to "tel:$plus$digits", TestHooks.outsideRequests()[0])
            compose.click("person-text")
            compose.waitLabelled("the text request") { TestHooks.outsideRequests().size == 2 }
            assertEquals("android.intent.action.SENDTO" to "smsto:$plus$digits", TestHooks.outsideRequests()[1])
            compose.click("person-email")
            compose.waitLabelled("the email request") { TestHooks.outsideRequests().size == 3 }
            // 4.8: `Uri.fromParts("mailto", address, null)`, whose string form escapes the @ and +.
            assertEquals("android.intent.action.SENDTO" to android.net.Uri.fromParts("mailto", withBoth.email, null).toString(), TestHooks.outsideRequests()[2])
            assertFalse(has("error"))
            // No app can do it: the error text, and still nothing sent by the app itself.
            TestHooks.outsideFails(true)
            compose.click("person-call")
            compose.waitForTag("error")
            assertEquals("No app on this phone can do that.", textOf("error"))
            ScreenTestSupport.back(scenario)
            compose.waitForTag("person-new")
            openPerson(neitherId)
            assertFalse(has("person-call"))
            assertFalse(has("person-text"))
            assertFalse(has("person-email"))
            assertFalse(has("person-view-phone"))
            assertFalse(has("person-view-email"))
        }
    }

    // ---- Text via WhatsApp ------------------------------------------------------------------------------------------------

    @Test fun theWhatsappSwitchChangesWhatTheTextButtonOpens() {
        setUp(rnd("whatsapp"), false)
        TestHooks.recordOutside()
        launch().use { scenario ->
            openPhoneBook()
            val unique = "Wa Wendy " + rnd("whatsapp.n").nextInt(1_000_000)
            // Off by default, turned on through the form.
            compose.click("person-new")
            compose.waitForTag("person-name")
            compose.typeInto("person-name", unique)
            compose.typeInto("person-phone", "07700 900123")
            pickKind(true)
            compose.activate("person-whatsapp")
            compose.activate("person-save")
            compose.waitForTag("person-view-name")
            assertEquals(true, snapshot().persons.single { it.name == unique }.let { repo().person(it.id)!!.whatsapp })
            assertEquals("Text (WhatsApp)", textOf("person-text"))
            compose.click("person-text")
            compose.waitLabelled("the WhatsApp request") { TestHooks.outsideRequests().size == 1 }
            assertEquals("android.intent.action.VIEW" to "whatsapp://send?phone=447700900123", TestHooks.outsideRequests()[0])
            // WhatsApp missing: its own message, nothing else.
            TestHooks.outsideFails(true)
            compose.click("person-text")
            compose.waitForTag("error")
            assertEquals("WhatsApp is not installed on this phone.", textOf("error"))
        }
    }

    // ---- 2,000 people ---------------------------------------------------------------------------------------------------

    @Test fun twoThousandPeopleOpenAndSearchAreTimedWithTheConfirmedSeed() = bigBook(rnd("big.confirmed"), false)
    @Test fun twoThousandPeopleOpenAndSearchAreTimedWithAGeneratedSeedAndTheMutation() = bigBook(rnd("big.generated"), true)

    private fun bigBook(random: Random, generated: Boolean) {
        setUp(random, generated)
        val gen = PeopleGenerator(random)
        val rows = List(2_000) { fields(gen.next()) }
        // `importPeople` skips a row that is a duplicate by 4.6's rule (generated emails can collide), so the book holds 2,000 or a few fewer.
        val imported = (repo().importPeople(rows) as Ok).value
        val total = snapshot().persons.size
        assertEquals(imported.added, total)
        assertTrue("2,000 generated people, $total added", total >= 1_990)
        launch().use {
            compose.waitForTag("vehicle-search")
            val t0 = System.nanoTime()
            compose.openFromHome("people")
            waitForText("people-count", PeopleText.count(total))
            val openMs = (System.nanoTime() - t0) / 1_000_000
            // A search from the middle of one person's name; the count is the one 4.3's search gives for it.
            val everyone = repo().people().map { it.entry() }
            val target = everyone[random.nextInt(everyone.size)]
            val word = target.name.split(' ').firstOrNull { it.length >= 3 } ?: target.name
            val cps = word.codePoints().toArray()
            val query = String(cps, 0, minOf(4, cps.size))
            val expected = People.search(everyone, query, People.Filter.ALL).size
            val t1 = System.nanoTime()
            compose.typeInto("people-search", query)
            waitForText("people-count", PeopleText.count(expected))
            val searchMs = (System.nanoTime() - t1) / 1_000_000
            val line = "PHONE_BOOK_2000 open_ms=$openMs search_ms=$searchMs query_matches=$expected"
            println(line)
            android.util.Log.i("S3.5", line)
            // The run's report shows only a failure's message, so the times are asserted against lines a phone book of this size
            // must stay within (the list is read once and searched in memory, 4.3); a failure names the exact times.
            assertTrue("opening 2,000 people took $openMs ms (limit $OPEN_LIMIT_MS); $line", openMs <= OPEN_LIMIT_MS)
            assertTrue("a search of 2,000 people took $searchMs ms (limit $SEARCH_LIMIT_MS); $line", searchMs <= SEARCH_LIMIT_MS)
        }
    }

    private companion object {
        const val OPEN_LIMIT_MS = 5_000L
        const val SEARCH_LIMIT_MS = 2_000L
    }
}
