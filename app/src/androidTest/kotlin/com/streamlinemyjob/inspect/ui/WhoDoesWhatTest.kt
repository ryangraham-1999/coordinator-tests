package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamlinemyjob.inspect.MainActivity
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.PeopleGenerator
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * S3.6's instrumented tests (designs/stage-3-phone-book.md 4.9 "Who does what", choices 12 to 17, section 6): add, remove and
 * change the default on the screen; after every change the screen, the person form and the person screen are each read and must
 * agree with the stored links. Each test runs with the confirmed seed and with a generated seed plus `Mutation.apply`. Items are
 * found by tag, never by text. The actions used are made fresh in each test (so they start with no one, whatever the seed).
 */
@RunWith(AndroidJUnit4::class)
class WhoDoesWhatTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun rnd(test: String): Random = random("${WhoDoesWhatTest::class.qualifiedName}.$test")

    private fun repo() = container.repository()

    private fun has(tag: String) = DrawingTestSupport.has(compose, tag)

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""

    private class Action(val id: String, val name: String)

    /** [n] new active actions with no one yet, added to the seed's action list. */
    private fun freshActions(n: Int, random: Random): List<Action> {
        val list = snapshot().lists.first { it.role == Role.ACTION && !it.removed }
        return List(n) {
            val name = "Test action ${random.nextInt(1_000_000)} $it"
            val id = (repo().addValue(list.id, name) as Ok).value
            Action(id, name)
        }
    }

    private fun freshPeople(n: Int, random: Random): List<String> {
        val gen = PeopleGenerator(random)
        return List(n) { Mutation.addPerson(RepositoryAdapter(db()), gen.next()) }
    }

    private fun nameOf(personId: String) = repo().person(personId)!!.name

    private fun links(actionId: String) = repo().contractorsFor(actionId)

    private fun openWhoDoesWhat() {
        compose.openFromHome("settings")
        compose.scrollListTo("settings-scroll", "open-who-does-what"); compose.click("open-who-does-what")
        compose.waitForTag("who-does-what-list")
    }

    private fun scrollToCard(actionId: String) {
        compose.scrollListTo("who-does-what-list", "action-card:$actionId")
        compose.waitForTag("action-card:$actionId")
    }

    /** Adds [personId] to [actionId] through the dialog (searching for the name first), and waits for the link to be stored. */
    private fun addOnScreen(actionId: String, personId: String) {
        val before = links(actionId).size
        scrollToCard(actionId)
        compose.click("contractor-add:$actionId")
        compose.waitForTag("contractor-picker")
        compose.typeInto("contractor-picker-search", nameOf(personId))
        compose.waitForTag("contractor-pick:$personId")
        compose.click("contractor-pick:$personId")
        compose.waitLabelled("the link to be stored") { links(actionId).size == before + 1 }
        compose.waitForNoTag("contractor-picker")
    }

    private fun removeOnScreen(actionId: String, personId: String) {
        val before = links(actionId).size
        scrollToCard(actionId)
        compose.click("contractor-remove:$actionId:$personId")
        compose.waitLabelled("the link to go") { links(actionId).size == before - 1 }
    }

    private fun defaultOnScreen(actionId: String, personId: String) {
        scrollToCard(actionId)
        compose.click("contractor-default:$actionId:$personId")
        compose.waitLabelled("the default to change") { links(actionId).first { it.isDefault }.person.id == personId }
    }

    private fun selected(tag: String): Boolean? = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)

    /**
     * The Who does what screen read against the stored links: for each of [actions] (each shown as an active card or, when
     * removed, under `removed-actions`) every person in [people] has a row iff linked, the radio is selected iff default, and
     * the count line equals `actionsWithNoContractor()`.
     */
    private fun screenAgrees(actions: List<Action>, people: List<String>) {
        compose.waitLabelled("the count line") {
            val expected = repo().actionsWithNoContractor().size
            if (expected == 0) !has("no-contractor-count")
            else has("no-contractor-count") && textOf("no-contractor-count") == (if (expected == 1) "1 action has no one yet" else "$expected actions have no one yet")
        }
        for (a in actions) {
            val stored = repo().whoDoesWhat().first { it.actionId == a.id }
            scrollToCard(a.id)
            if (stored.contractors.isEmpty() && !stored.removed) compose.waitForTag("action-none-yet:${a.id}") else assertFalse(has("action-none-yet:${a.id}"))
            for (p in people) {
                val link = stored.contractors.firstOrNull { it.person.id == p }
                if (link == null) {
                    compose.waitForNoTag("contractor:${a.id}:$p")
                } else {
                    compose.waitForTag("contractor:${a.id}:$p")
                    compose.waitLabelled("radio of $p on ${a.name}") { selected("contractor-default:${a.id}:$p") == link.isDefault }
                }
            }
            // The default is the first row of the card, then the rest by position (4.9): read from where the rows are drawn.
            val order = stored.contractors.map { it.person.id }
            val tops = order.map { compose.onNodeWithTag("contractor:${a.id}:$it").fetchSemanticsNode().boundsInRoot.top }
            assertEquals("rows of ${a.name} are drawn in order", tops.sorted(), tops)
            if (order.isNotEmpty()) assertTrue("the default is first on ${a.name}", stored.contractors.first().isDefault)
        }
    }

    private fun back(scenario: ActivityScenario<MainActivity>) = ScreenTestSupport.back(scenario)

    /**
     * Leaves the screen, opens [personId]'s person screen and form and reads both against the stored links of [actions],
     * then comes back to the Who does what screen. Active actions only are on the form; a removed one is "(removed)" on the person screen.
     */
    private fun personAndFormAgree(scenario: ActivityScenario<MainActivity>, actions: List<Action>, personId: String) {
        back(scenario); compose.scrollListTo("settings-scroll", "open-who-does-what")
        back(scenario); compose.waitForTag("home-tile:people")
        compose.openFromHome("people")
        compose.waitForTag("person-new")
        compose.typeInto("people-search", nameOf(personId))
        compose.waitForTag("person-row:$personId")
        compose.click("person-row:$personId")
        compose.waitForTag("person-view-name")
        val stored = repo().whoDoesWhat()
        for (a in actions) {
            val s = stored.first { it.actionId == a.id }
            val link = s.contractors.firstOrNull { it.person.id == personId }
            if (link == null) {
                compose.waitForNoTag("person-job:${a.id}")
            } else {
                compose.waitForTag("person-job:${a.id}")
                val text = textOf("person-job:${a.id}")
                assertEquals("on the person screen: ${a.name}", link.isDefault, text.contains(" - Default"))
                assertEquals("on the person screen: ${a.name}", s.removed, text.endsWith("(removed)"))
            }
        }
        compose.click("person-edit")
        compose.waitForTag("person-name")
        for (a in actions) {
            val s = stored.first { it.actionId == a.id }
            if (s.removed) { assertFalse(has("person-action:${a.id}")); continue }
            compose.waitForTag("person-action:${a.id}")
            val state = compose.onNodeWithTag("person-action:${a.id}").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState)
            val link = s.contractors.firstOrNull { it.person.id == personId }
            assertEquals("on the form: ${a.name}", if (link != null) ToggleableState.On else ToggleableState.Off, state)
            val default = s.contractors.firstOrNull { it.isDefault }
            if (link != null && default != null && default.person.id != personId) {
                assertEquals("Default is ${default.person.name}", textOf("person-action-default:${a.id}"))
            } else {
                assertFalse("no default line for ${a.name}", has("person-action-default:${a.id}"))
            }
        }
        back(scenario); compose.waitForTag("person-view-name")
        back(scenario); compose.waitForTag("person-new")
        back(scenario); compose.waitForTag("home-tile:settings")
        openWhoDoesWhat()
    }

    /** After a change: the screen, then the person screen and form of [personId], each read and each agreeing with the stored links. */
    private fun everyoneAgrees(scenario: ActivityScenario<MainActivity>, actions: List<Action>, people: List<String>, personId: String) {
        screenAgrees(actions, people)
        personAndFormAgree(scenario, actions, personId)
        screenAgrees(actions, people)
    }

    // ---- add, remove, change the default --------------------------------------------------------------------------------

    @Test fun addRemoveAndChangeTheDefaultWithTheConfirmedSeed() = addRemoveDefault(rnd("changes.confirmed"), false)
    @Test fun addRemoveAndChangeTheDefaultWithAGeneratedSeedAndTheMutation() = addRemoveDefault(rnd("changes.generated"), true)

    private fun addRemoveDefault(random: Random, generated: Boolean) {
        DrawingTestSupport.setUp(random, generated)
        val (a, b) = freshActions(2, random)
        val acts = listOf(a, b)
        val (p0, p1, p2) = freshPeople(3, random)
        val people = listOf(p0, p1, p2)
        launch().use { scenario ->
            compose.waitForTag("vehicle-search")
            openWhoDoesWhat()
            // Both actions start with no one: shown with "No one yet" and counted (choice 16).
            screenAgrees(acts, people)
            compose.waitForTag("action-none-yet:${a.id}")
            val startCount = repo().actionsWithNoContractor().size
            assertTrue(startCount >= 2)

            // The first person added is the default (choice 12); the count drops by one.
            addOnScreen(a.id, p0)
            assertEquals(listOf(p0), links(a.id).map { it.person.id })
            assertTrue(links(a.id).single().isDefault)
            assertEquals(startCount - 1, repo().actionsWithNoContractor().size)
            everyoneAgrees(scenario, acts, people, p0)

            // A second and third person are not the default; the list offers only people not yet on the action.
            addOnScreen(a.id, p1)
            addOnScreen(a.id, p2)
            assertEquals(listOf(p0, p1, p2), links(a.id).sortedBy { it.position }.map { it.person.id })
            assertEquals(p0, links(a.id).first { it.isDefault }.person.id)
            everyoneAgrees(scenario, acts, people, p1)

            // Changing the default with the radio: exactly one default, the one picked, positions unchanged.
            defaultOnScreen(a.id, p2)
            assertEquals(listOf(p0, p1, p2), links(a.id).sortedBy { it.position }.map { it.person.id })
            assertEquals(listOf(p2), links(a.id).filter { it.isDefault }.map { it.person.id })
            everyoneAgrees(scenario, acts, people, p2)

            // Removing the default promotes the one now first (choice 13) and the screen says so.
            removeOnScreen(a.id, p2)
            assertEquals(listOf(p0, p1), links(a.id).sortedBy { it.position }.map { it.person.id })
            assertEquals(p0, links(a.id).first { it.isDefault }.person.id)
            compose.waitForTag("note:0")
            assertEquals(PeopleText.promotion(nameOf(p0), a.name), textOf("note:0"))
            everyoneAgrees(scenario, acts, people, p2)

            // Removing a non-default person promotes no one, and the line goes.
            removeOnScreen(a.id, p1)
            compose.waitForNoTag("note:0")
            everyoneAgrees(scenario, acts, people, p1)

            // Removing the last person of an action: the count goes up by exactly one and "No one yet" is back.
            val beforeLast = repo().actionsWithNoContractor().size
            removeOnScreen(a.id, p0)
            assertEquals(beforeLast + 1, repo().actionsWithNoContractor().size)
            compose.waitForTag("action-none-yet:${a.id}")
            everyoneAgrees(scenario, acts, people, p0)

            // The same person on two actions: their default is per action.
            addOnScreen(a.id, p1)
            addOnScreen(b.id, p0)
            addOnScreen(b.id, p1)
            assertTrue(links(a.id).single().isDefault)
            assertEquals(p0, links(b.id).first { it.isDefault }.person.id)
            everyoneAgrees(scenario, acts, people, p1)
            // The generated seed's own actions with no one are counted too, not dropped.
            screenAgrees(acts, people)
        }
    }

    // ---- removed actions, restore, an empty picker ----------------------------------------------------------------------

    @Test fun removedActionsKeepTheirPeopleWithTheConfirmedSeed() = removedActions(rnd("removed.confirmed"), false)
    @Test fun removedActionsKeepTheirPeopleWithAGeneratedSeedAndTheMutation() = removedActions(rnd("removed.generated"), true)

    private fun removedActions(random: Random, generated: Boolean) {
        DrawingTestSupport.setUp(random, generated)
        val (c, d) = freshActions(2, random)
        val acts = listOf(c, d)
        val (p0, p1, p2) = freshPeople(3, random)
        val people = listOf(p0, p1, p2)
        // `c` has p0 (default) and p1; the owner then removes the action in Settings (the stored links stay, choice 17).
        repo().linkContractor(c.id, p0)
        repo().linkContractor(c.id, p1)
        // `d` has everyone in the phone book, so its add dialog has no one to offer.
        for (p in repo().people()) repo().linkContractor(d.id, p.person.id)
        launch().use { scenario ->
            compose.waitForTag("vehicle-search")
            openWhoDoesWhat()
            screenAgrees(acts, people)

            // The picker offers no one when everyone is on the action.
            scrollToCard(d.id)
            compose.click("contractor-add:${d.id}")
            compose.waitForTag("contractor-picker-empty")
            assertEquals("No one else in the phone book", textOf("contractor-picker-empty"))
            compose.click("cancel")
            compose.waitForNoTag("contractor-picker")

            // Removing the action: it moves under "Removed actions" with its people and default, with no "Add person".
            val noOneBefore = repo().actionsWithNoContractor().size
            repo().removeValue(c.id)
            back(scenario); compose.scrollListTo("settings-scroll", "open-who-does-what")
            compose.scrollListTo("settings-scroll", "open-who-does-what"); compose.click("open-who-does-what")
            // The list is lazy: scroll to the heading, and then to the card under it.
            compose.scrollListTo("who-does-what-list", "removed-actions")
            compose.waitForTag("removed-actions")
            compose.scrollListTo("who-does-what-list", "action-card:${c.id}")
            assertFalse(has("contractor-add:${c.id}"))
            assertEquals(noOneBefore, repo().actionsWithNoContractor().size)
            screenAgrees(acts, people)
            assertEquals(p0, links(c.id).first { it.isDefault }.person.id)

            // On a removed action the default can still be changed and a person taken off; the person screen says "(removed)".
            defaultOnScreen(c.id, p1)
            screenAgrees(acts, people)
            personAndFormAgree(scenario, acts, p1)
            removeOnScreen(c.id, p1)
            compose.waitForTag("note:0")
            assertEquals(PeopleText.promotion(nameOf(p0), c.name), textOf("note:0"))
            personAndFormAgree(scenario, acts, p0)

            // Restoring the action brings it back as an active card with its people and default, and "Add person" is back.
            repo().restoreValue(c.id)
            back(scenario); compose.scrollListTo("settings-scroll", "open-who-does-what")
            compose.scrollListTo("settings-scroll", "open-who-does-what"); compose.click("open-who-does-what")
            compose.waitForTag("who-does-what-list")
            assertEquals(listOf(p0), links(c.id).map { it.person.id })
            screenAgrees(acts, people)
            scrollToCard(c.id)
            compose.waitForTag("contractor-add:${c.id}")
            personAndFormAgree(scenario, acts, p0)
        }
    }
}
