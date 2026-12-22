package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.FastTab
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6.6 (designs/stage-6-fast-mode.md 4.1, 4.4, 4.8 (form), build step d): the fast mode screen and its navigation. The tests walk all the tabs in
 * order and by jumping, check Back and Finish land on the inspection screen, the tab ticks, the findings under their step, Nothing found (no undo button), the Mileage tab and the new-inspection Save. The area lists are put on steps through the repository, round robin, so the walk does not
 * depend on which lists a generated seed made.
 */
@RunWith(AndroidJUnit4::class)
class FastModeTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nav() = TestHooks.nav() ?: throw AssertionError("no navigation")

    private fun route(): String? {
        var r: String? = null
        instrumentation.runOnMainSync { r = nav().currentDestination?.route }
        return r
    }

    private fun waitRoute(expected: String) = compose.waitLabelled("route $expected (now ${route()})") { route() == expected }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** A fresh seed; every live area list on a step round robin, all switched on. Returns the world. */
    private fun setUp(test: String): ScreenWalk.World {
        val w = ScreenWalk.prepare(instrumentation.targetContext, random("FastModeTest.$test"))
        val repo = container.repository()
        val lists = repo.fastConfig().lists.filter { it.role == Role.AREA && !it.removed }.sortedBy { it.position }
        lists.forEachIndexed { i, l ->
            repo.setFastListStep(l.id, FastStep.entries[i % FastStep.entries.size].code)
            repo.setFastListOn(l.id, true)
        }
        return w
    }

    private fun stepsWithButtons(): Set<FastStep> {
        val config = container.repository().fastConfig()
        return FastStep.entries.filter { FastMode.areaOffer(it, config).buttons.isNotEmpty() }.toSet()
    }

    /** The inspection screen, then fast mode on top of it, as both ways of getting there leave the stack. */
    private fun openFast(w: ScreenWalk.World, tab: FastTab = FastTab.INTERIOR) {
        instrumentation.runOnMainSync {
            nav().navigate(Routes.inspection(w.inspectionId))
            nav().navigate(Routes.fast(w.inspectionId, tab))
        }
        compose.waitForTag("fast-mode")
        // The screen has read its data once the step's buttons (or its "nothing to check" line) are there.
        compose.waitLabelled("fast mode loaded") { count("fast-add") + count("fast-no-lists") > 0 }
    }

    private fun showing(step: FastStep) = compose.waitForTag("fast-step:${step.code}")

    private fun tickText(tab: FastTab) = if (FastMode.tabTicks(
            container.repository().fastStepsOfFindings(currentInspection).values.filterNotNull().toSet(),
            container.repository().checkedSteps(currentInspection),
        )[tab] == true) "✓ ${tab.label}" else tab.label

    private var currentInspection = ""

    private fun shownTabText(tab: FastTab): String =
        runCatching {
            compose.onAllNodes(hasTestTag("fast-tab-text:${tab.name}"), useUnmergedTree = true).fetchSemanticsNodes().first()
                .config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString("") { it.text } ?: "<no text>"
        }.getOrElse { "<error ${it.message}>" }

    private fun assertTicks() {
        for (tab in FastTab.entries) {
            val want = tickText(tab)
            compose.waitLabelled("tab ${tab.label} text '$want' (shown '${shownTabText(tab)}')") { shownTabText(tab) == want }
        }
    }

    @Test
    fun walkAllTabsInOrderAndFinishLandsOnTheInspectionScreen() {
        val w = setUp("order")
        currentInspection = w.inspectionId
        launchHome().use {
            openFast(w)
            assertEquals(Routes.FAST, route())
            // Opens on Interior; Mileage always ticks.
            showing(FastStep.INTERIOR)
            assertTicks()
            for (step in FastStep.entries) {
                showing(step)
                val hasFindings = container.repository().fastStepsOfFindings(w.inspectionId).values.any { it == step }
                if (step in stepsWithButtons() && !hasFindings) {
                    compose.waitForTag("fast-nothing").assertTextEquals("Nothing found")
                    compose.activate("fast-nothing")
                    compose.waitLabelled("${step.label} recorded") { step in container.repository().checkedSteps(w.inspectionId) }
                    // Nothing found moves straight on: to the next step, or off the screen after the last (like Finish).
                    val after = FastStep.entries.getOrNull(step.ordinal + 1)
                    if (after != null) showing(after) else { waitRoute(Routes.INSPECTION); return@use }
                    compose.click("fast-tab:${FastTab.entries.first { it.step == step }.name}")
                    showing(step)
                    compose.waitForTag("fast-nothing-line").assertTextEquals(FastMode.nothingFoundText(step))
                    compose.waitForNoTag("fast-nothing")
                }
                assertTicks()
                val next = FastStep.entries.getOrNull(step.ordinal + 1)
                if (next != null) {
                    compose.onNodeWithTag("fast-next").assertTextEquals("Next: ${next.label}")
                    compose.click("fast-next")
                } else {
                    compose.onNodeWithTag("fast-finish").assertTextEquals("Finish")
                }
            }
            compose.click("fast-finish")
            waitRoute(Routes.INSPECTION)
        }
    }

    @Test
    fun jumpingBetweenTabsIsNeverBlocked() {
        val w = setUp("jump")
        currentInspection = w.inspectionId
        launchHome().use {
            openFast(w)
            val order = listOf(FastTab.PANELS, FastTab.INTERIOR, FastTab.WHEELS, FastTab.PANELS, FastTab.WHEELS, FastTab.INTERIOR)
            for (tab in order) {
                compose.click("fast-tab:${tab.name}")
                showing(tab.step!!)
                assertEquals(Routes.FAST, route())
            }
            // Panels' button reads Finish, the others Next.
            compose.click("fast-tab:PANELS")
            compose.waitForTag("fast-finish")
            assertEquals(0, count("fast-next"))
        }
    }

    @Test
    fun backAndTheHomeIconLeaveFastMode() {
        val w = setUp("back")
        launchHome().use { scenario ->
            openFast(w)
            compose.click("fast-tab:WHEELS")
            compose.click("nav-back")
            waitRoute(Routes.INSPECTION)
            openFast(w)
            ScreenTestSupport.back(scenario)
            waitRoute(Routes.INSPECTION)
            openFast(w)
            compose.click("nav-home")
            compose.waitForTag("home-banner")
        }
    }

    @Test
    fun eachFindingShowsOnlyUnderItsOwnStepWithItsInspectionNumber() {
        val w = setUp("findings")
        currentInspection = w.inspectionId
        launchHome().use {
            openFast(w)
            val steps = container.repository().fastStepsOfFindings(w.inspectionId)
            assertTrue("the generated inspection has findings", steps.isNotEmpty())
            for (step in FastStep.entries) {
                compose.click("fast-tab:${step.name}")
                showing(step)
                for ((findingId, owner) in steps) {
                    val shown = count("fast-finding-row:$findingId")
                    assertEquals("finding $findingId (step $owner) on tab ${step.label}", if (owner == step) 1 else 0, shown)
                }
                // Nothing found is hidden while the step has a finding.
                val has = steps.values.any { it == step }
                assertEquals(if (has || step !in stepsWithButtons()) 0 else 1, count("fast-nothing"))
            }
            assertTicks()
        }
    }

    @Test
    fun nothingFoundHasNoUndoButtonAndATickFollowsIt() {
        val w = setUp("undo")
        currentInspection = w.inspectionId
        val free = FastStep.entries.firstOrNull { s ->
            s in stepsWithButtons() && container.repository().fastStepsOfFindings(w.inspectionId).values.none { it == s }
        }
        if (free == null) return // every step has a finding in this seed; the walk test covers the other cases
        launchHome().use {
            openFast(w, FastTab.entries.first { it.step == free })
            compose.activate("fast-nothing")
            compose.waitLabelled("recorded") { free in container.repository().checkedSteps(w.inspectionId) }
            val after = FastStep.entries.getOrNull(free.ordinal + 1)
            if (after != null) {
                showing(after)
                compose.click("fast-tab:${FastTab.entries.first { it.step == free }.name}")
                showing(free)
            } else waitRoute(Routes.INSPECTION)
            if (after != null) { compose.waitForTag("fast-nothing-line"); compose.waitForNoTag("fast-nothing"); assertTicks() }
        }
    }

    @Test
    fun aStepWhoseOnlyListHasNoPartsSaysSoAndOffersNoAddFinding() {
        val w = setUp("emptylist")
        val repo = container.repository()
        // Every other list goes to Interior; Wheels gets one switched-on list that has no part at all.
        for (l in repo.fastConfig().lists.filter { it.role == Role.AREA }) repo.setFastListStep(l.id, FastStep.INTERIOR.code)
        val empty = (repo.addList(Role.AREA, "Empty list") as com.streamlinemyjob.inspect.data.Ok).value
        repo.setFastListStep(empty, FastStep.WHEELS.code)
        repo.setFastListOn(empty, true)
        assertEquals(false, FastStep.WHEELS in stepsWithButtons())
        launchHome().use {
            openFast(w, FastTab.WHEELS)
            compose.waitForTag("fast-no-lists")
            assertEquals(0, count("fast-add"))
            assertEquals(0, count("fast-nothing"))
        }
    }

    @Test
    fun aStepWithNoAreaListSaysSoAndOffersOnlyNext() {
        val w = setUp("empty")
        val repo = container.repository()
        // Put every list on Interior, so Wheels and Panels have nothing.
        for (l in repo.fastConfig().lists.filter { it.role == Role.AREA }) repo.setFastListStep(l.id, FastStep.INTERIOR.code)
        launchHome().use {
            openFast(w, FastTab.WHEELS)
            compose.waitForTag("fast-no-lists")
            assertEquals(0, count("fast-add"))
            assertEquals(0, count("fast-nothing"))
            compose.waitForTag("fast-next").assertTextEquals("Next: Panels")
        }
    }

    @Test
    fun theMileageTabOpensTheFormAndSaveComesBackToTheSameTab() {
        val w = setUp("mileage")
        launchHome().use {
            openFast(w, FastTab.WHEELS)
            compose.click("fast-tab:MILEAGE")
            waitRoute(Routes.INSPECTION_FORM)
            compose.click("save")
            // Some seeds' worlds make Save ask a warning first (seen 12 Dec 2026 on one seed); Save there carries on as the owner would.
            compose.waitLabelled("save to finish or warn") {
                route() == Routes.FAST || compose.onAllNodes(hasTestTag("warning-dialog")).fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodes(hasTestTag("warning-dialog")).fetchSemanticsNodes().isNotEmpty()) compose.click("confirm")
            waitRoute(Routes.FAST)
            showing(FastStep.WHEELS)
        }
    }

    @Test
    fun addFindingOpensThePhotoStepOfThatStep() {
        val w = setUp("add")
        launchHome().use {
            val step = stepsWithButtons().first()
            openFast(w, FastTab.entries.first { it.step == step })
            compose.activate("fast-add")
            waitRoute(Routes.FAST_FINDING)
            compose.waitForTag("fast-photo")
            compose.onNodeWithTag("fast-step-text").assertTextEquals(FastMode.findingStepText(1))
        }
    }

    @Test
    fun savingANewInspectionOpensFastModeOnInteriorAndBackGoesToTheInspection() {
        val w = setUp("new")
        launchHome().use {
            instrumentation.runOnMainSync { nav().navigate(Routes.inspectionForm(w.vehicleId)) }
            compose.typeInto("mileage-input", "999999")
            compose.click("save")
            compose.waitLabelled("fast mode after the form (now ${route()})") { route() == Routes.FAST || count("warning-dialog") > 0 }
            if (count("warning-dialog") > 0) compose.click("confirm")
            waitRoute(Routes.FAST)
            showing(FastStep.INTERIOR)
            compose.click("nav-back")
            waitRoute(Routes.INSPECTION)
            // The form is not left under it: Back again goes to where the form was opened from.
            compose.click("nav-back")
            assertFalse(route() == Routes.INSPECTION_FORM)
        }
    }
}
