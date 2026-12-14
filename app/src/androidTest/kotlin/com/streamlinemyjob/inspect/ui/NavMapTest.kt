package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.MainActivity
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openMore
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.back
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S4.7 `NavMapTest` (designs/stage-4-home-and-theme.md 4.8, section 6): for every route of the walk the home icon reaches home, and the back arrow and the
 * phone's Back each go to the previous screen; home's Back closes the app; the design's three worked examples; and the discard dialog on each guarded form.
 * Every press is a real tap on the real button (or the phone's Back); the walk's navigation hook only puts the app on a screen to start from.
 */
@RunWith(AndroidJUnit4::class)
class NavMapTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun world(name: String): ScreenWalk.World =
        ScreenWalk.prepare(instrumentation.targetContext, random("NavMapTest.$name"))

    private fun nav() = TestHooks.nav() ?: throw AssertionError("no navigation")

    private fun route(): String? {
        var r: String? = null
        instrumentation.runOnMainSync { r = nav().currentDestination?.route }
        return r
    }

    private fun previousRoute(): String? {
        var r: String? = null
        instrumentation.runOnMainSync { r = nav().previousBackStackEntry?.destination?.route }
        return r
    }

    private fun go(vararg steps: (androidx.navigation.NavHostController) -> Unit) {
        for (s in steps) instrumentation.runOnMainSync { s(nav()) }
        instrumentation.waitForIdleSync()
    }

    private fun waitRoute(expected: String) {
        compose.waitLabelled("route $expected (now ${route()})") { route() == expected }
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** The routes with a top bar: every route of the walk but the launch screen and home. */
    private val framed get() = ScreenWalk.routes.filter { it.route != Routes.LAUNCH && it.route != Routes.HOME }

    @Test
    fun theWalkKnowsEveryRouteOfTheGraph() {
        val w = world("graph")
        launchHome().use {
            var graph: List<String> = emptyList()
            instrumentation.runOnMainSync { graph = ScreenWalk.graphRoutes(nav()) }
            ScreenWalk.requireAll(graph)
            assertNotNull(w)
        }
    }

    @Test
    fun homeIconBackArrowAndPhoneBackWorkOnEveryRoute() {
        val w = world("routes")
        launchHome().use { scenario ->
            for (entry in framed) {
                // The home icon reaches home.
                go({ ScreenWalk.reach(entry, it, w) })
                compose.waitForTag("nav-home")
                assertEquals(entry.route, route())
                compose.click("nav-home")
                compose.waitForTag("home-banner")
                assertEquals("home icon on ${entry.name}", Routes.HOME, route())

                // The back arrow goes to the previous screen.
                go({ ScreenWalk.reach(entry, it, w) })
                compose.waitForTag("nav-back")
                val previous = previousRoute()
                assertNotNull("${entry.name} has a screen before it", previous)
                compose.click("nav-back")
                waitRoute(previous!!)

                // The phone's Back goes to the same place.
                go({ ScreenWalk.reach(entry, it, w) })
                compose.waitForTag("nav-back")
                back(scenario)
                waitRoute(previous)
            }
        }
    }

    @Test
    fun backFromHomeClosesTheApp() {
        world("close")
        launchHome().use { scenario ->
            compose.waitForTag("home-banner")
            back(scenario)
            compose.waitLabelled("the app to close") { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
    }

    /** Worked example 1: home > Cars > car > inspection > finding editor; change the damage; home asks; Keep editing; home again; Discard. */
    @Test
    fun workedExample1_discardOnTheFindingEditor() {
        val w = world("ex1")
        val before = container.repository().finding(w.findingId)!!
        val other = container.repository().offeredValues(Role.DAMAGE).first { it.valueId != before.damageValueId }
        launchHome().use {
            compose.click("home-tile:cars")
            compose.waitForTag("vehicle-search")
            go(
                { it.navigate(Routes.vehicle(w.vehicleId)) },
                { it.navigate(Routes.inspection(w.inspectionId)) },
                { it.navigate(Routes.finding(w.inspectionId, w.findingId)) },
            )
            compose.waitForTag("save")
            compose.activate("value:${other.valueId}")
            compose.click("nav-home")
            compose.waitForTag("discard-dialog")
            compose.click("cancel")
            compose.waitForNoTag("discard-dialog")
            assertEquals(Routes.FINDING, route())
            compose.click("nav-home")
            compose.waitForTag("discard-dialog")
            compose.click("confirm")
            compose.waitForTag("home-banner")
            assertEquals(Routes.HOME, route())
            assertEquals("the finding is unchanged", before.damageValueId, container.repository().finding(w.findingId)!!.damageValueId)
        }
    }

    /** Worked example 2 (choice 21): home > search > car > delete > confirm: back on home, the search still there, no result for the car. */
    @Test
    fun workedExample2_deleteGoesBackToTheSearch() {
        val w = world("ex2")
        val reg = container.repository().vehicle(w.vehicleId)!!.regDisplay
        val query = reg.replace(" ", "").lowercase()
        launchHome().use {
            compose.typeInto("home-search", query)
            compose.click("home-result:${w.vehicleId}")
            compose.openMore("vehicle-delete"); compose.click("vehicle-delete")
            compose.click("confirm")
            compose.waitForTag("home-search")
            assertEquals(Routes.HOME, route())
            compose.onNodeWithTag("home-search").assertTextContains(query)
            compose.waitForNoTag("home-result:${w.vehicleId}")
        }
    }

    /** Worked example 3: home > Settings > Theme > Back: Settings; Back: home; Back: the app closes. */
    @Test
    fun workedExample3_backThroughSettings() {
        world("ex3")
        launchHome().use { scenario ->
            compose.click("home-tile:settings")
            compose.waitForTag("settings-scroll")
            compose.scrollListTo("settings-scroll", "open-theme")
            compose.click("open-theme")
            compose.waitForTag("theme-scroll")
            back(scenario)
            compose.waitForTag("settings-scroll")
            back(scenario)
            compose.waitForTag("home-banner")
            back(scenario)
            compose.waitLabelled("the app to close") { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
    }


    /** Opens each guarded form on its own, changes one thing, and presses the home icon, the back arrow and the phone's Back. */
    @Test
    fun discardDialogOnEachGuardedForm() {
        val w = world("forms")
        val forms = listOf(
            Triple("vehicle form", { Routes.vehicleForm() }, { compose.typeInto("reg-input", "ZZ99 ZZZ") }),
            Triple("inspection form", { Routes.inspectionForm(w.vehicleId) }, { compose.typeInto("mileage-input", "123") }),
            Triple("person form", { Routes.personForm() }, { compose.typeInto("person-name", "Someone New") }),
            Triple("finding editor", { Routes.finding(w.inspectionId, w.findingId) }, {
                val before = container.repository().finding(w.findingId)!!
                val other = container.repository().offeredValues(Role.DAMAGE).first { it.valueId != before.damageValueId }
                compose.activate("value:${other.valueId}")
            }),
        )
        launchHome().use { scenario ->
            for ((name, target, change) in forms) {
                // A form with nothing changed does not ask: each of the three goes at once.
                for (press in listOf("home icon", "back arrow", "phone Back")) {
                    go({ it.navigate(Routes.VEHICLES) }, { it.navigate(target()) })
                    compose.waitForTag("nav-back")
                    waitFormReady(name)
                    val formRoute = route()
                    press(press, scenario)
                    assertEquals("$name: $press with nothing changed asks nothing", 0, count("discard-dialog"))
                    compose.waitLabelled("$name left with $press") { route() != formRoute }
                    go({ it.popBackStack(Routes.HOME, false) })
                    compose.waitForTag("home-banner")
                }
                // A form with a change asks; Keep editing stays with the change; Discard then does what was pressed.
                for (press in listOf("home icon", "back arrow", "phone Back")) {
                    go({ it.navigate(Routes.VEHICLES) }, { it.navigate(target()) })
                    compose.waitForTag("nav-back")
                    waitFormReady(name)
                    val formRoute = route()
                    val previous = previousRoute()
                    change()
                    press(press, scenario)
                    compose.waitLabelled("$name: $press with a change asks (route now ${route()})") { count("discard-dialog") > 0 }
                    compose.click("cancel")
                    compose.waitForNoTag("discard-dialog")
                    assertEquals("$name: Keep editing stays on the form", formRoute, route())
                    press(press, scenario)
                    compose.waitLabelled("$name: $press with a change asks (route now ${route()})") { count("discard-dialog") > 0 }
                    compose.click("confirm")
                    if (press == "home icon") waitRoute(Routes.HOME) else waitRoute(previous!!)
                    assertNotEquals(formRoute, route())
                    go({ it.popBackStack(Routes.HOME, false) })
                    compose.waitForTag("home-banner")
                }
            }
        }
    }

    private fun press(which: String, scenario: ActivityScenario<MainActivity>) {
        when (which) {
            "home icon" -> compose.click("nav-home")
            "back arrow" -> compose.click("nav-back")
            else -> {
                // The Back handler follows the screen's state after the next recomposition: let the change just made settle first.
                compose.waitForIdle()
                back(scenario)
            }
        }
    }

    /** Waits for the form's own fields (the edit forms load first), so a change is made after the screen has opened with its data. */
    private fun waitFormReady(name: String) {
        when (name) {
            "vehicle form" -> compose.waitForTag("reg-input")
            "inspection form" -> compose.waitForTag("mileage-input")
            "person form" -> compose.waitForTag("person-name")
            else -> compose.waitForTag("save")
        }
        instrumentation.waitForIdleSync()
    }
}
