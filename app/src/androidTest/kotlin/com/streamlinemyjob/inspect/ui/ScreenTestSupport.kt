package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.MainActivity
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.data.AppDatabase
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.data.read
import com.streamlinemyjob.inspect.testdata.Snapshot
import java.util.Random

/**
 * Helpers for the instrumented screen tests (designs/stage-1-foundation.md 4.16). Items are found
 * by test tag only, never by their text.
 */
object ScreenTestSupport {
    const val WAIT_MS = 15_000L

    /** The run's device seed (`smjSeed`, from the commit, 4.5) mixed with the test's name. */
    fun random(test: String): Random {
        val seed = InstrumentationRegistry.getArguments().getString("smjSeed")?.toLongOrNull()
            ?: System.currentTimeMillis().also { println("smjSeed not set; using $it") }
        println("device seed $seed for $test")
        return Random(seed + test.hashCode().toLong())
    }

    val container: AppContainer get() = CoordinatorApp.current.container

    fun db(): AppDatabase = container.database()

    fun snapshot(): Snapshot = Snapshot.read(db())

    /** Resets the database to the confirmed seed (read from the app's own asset) and launches the app. */
    fun resetAndLaunch(): ActivityScenario<MainActivity> {
        reset()
        return launch()
    }

    /** Resets the database to the confirmed seed, read from the app's own asset. */
    fun reset() {
        TestHooks.reset(SeedLoader.bundledSeed(InstrumentationRegistry.getInstrumentation().targetContext))
    }

    /**
     * Launches the app on the database as it is and lands on the car list (designs/stage-4-home-and-theme.md 4.10): the app starts through the
     * launch screen (0 ms in tests) on the home menu, then the car list opens as the Cars button opens it (`navigate(vehicles)`, so Back
     * goes to home). The helper has no compose rule to tap with, so it uses the navigation hook; `HomeMenuTest` taps the real button.
     */
    fun launch(): ActivityScenario<MainActivity> {
        val scenario = launchHome()
        val nav = homeNav()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { nav.navigate(Routes.VEHICLES) }
        return scenario
    }

    /** Launches the app and stops on the home menu (4.10). */
    fun launchHome(): ActivityScenario<MainActivity> {
        // The classic way to add a finding from the inspection screen stays on for every test (stage 6 design 4.8); fast mode's tests turn it off.
        container.classicAddFinding = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        homeNav()
        return scenario
    }

    /** Waits until the app's navigation is on the home menu and returns it. */
    private fun homeNav(): androidx.navigation.NavHostController {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = System.nanoTime() + WAIT_MS * 1_000_000
        while (System.nanoTime() < deadline) {
            instrumentation.waitForIdleSync()
            val nav = TestHooks.nav()
            var route: String? = null
            if (nav != null) instrumentation.runOnMainSync { route = nav.currentDestination?.route }
            if (nav != null && route == Routes.HOME) return nav
        }
        throw AssertionError("timed out waiting for the home menu")
    }

    /**
     * Opens the home menu's button [item] (`settings` or `people`), as a test does that was on the car list or on the home menu: the phone's
     * Back from the car list goes home, then the button is tapped (4.10: the tests' only change is how they reach a screen).
     */
    fun ComposeTestRule.openFromHome(item: String) {
        if (onAllNodes(androidx.compose.ui.test.hasTestTag("home-tile:$item")).fetchSemanticsNodes().isEmpty()) {
            val nav = TestHooks.nav() ?: throw AssertionError("no navigation to go home with")
            InstrumentationRegistry.getInstrumentation().runOnMainSync { nav.popBackStack(Routes.HOME, false) }
        }
        click("home-tile:$item")
    }

    /**
     * `waitUntil` that says what it was waiting for and which test tags were on screen when it gave up (a bare
     * timeout says neither, and a device test cannot be re-run with a debugger).
     */
    fun ComposeTestRule.waitLabelled(label: String, condition: () -> Boolean) {
        try {
            waitUntil(WAIT_MS, condition)
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val tags = onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }
                .distinct().let(::shortTags).take(700)
            throw AssertionError("timed out waiting for $label; tags on screen: $tags")
        }
    }

    /**
     * The tags as one line, with a run of "name:id" tags shown once as "name:*(n)". A screen with dozens of part buttons used to fill the
     * 700 characters with them, so a dialog's tag after them was cut off and a failure could not say what was in the way.
     */
    fun shortTags(tags: List<String>): String {
        val groups = LinkedHashMap<String, MutableList<String>>()
        for (t in tags) groups.getOrPut(if (':' in t) t.substringBefore(':') + ":" else t) { mutableListOf() }.add(t)
        return groups.map { (key, list) -> if (list.size > 2 && key.endsWith(":")) "$key*(${list.size})" else list.joinToString(",") }.joinToString(",")
    }

    fun ComposeTestRule.waitForTag(tag: String): SemanticsNodeInteraction {
        waitLabelled("tag $tag") { onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
        return onNodeWithTag(tag)
    }

    /**
     * Scrolls the list [listTag] to the row [tag], retrying until it works: a lazy list's rows load a moment after the screen opens
     * (and after a write), and `performScrollToNode` fails with "No node found ... in scrollable container" while the row is not
     * there yet. Never scroll with a bare `performScrollToNode` right after opening a screen or changing a filter.
     */
    fun ComposeTestRule.scrollListTo(listTag: String, tag: String) {
        // The list can grow after the scroll (Settings' list rows load a moment after the screen opens and push every later item, such as the
        // storage report, off the screen), so the scroll counts as done only when the row is showing and the list's length has not changed for SETTLE_MS.
        var lastMax = Float.NaN
        var stableSince = 0L
        waitLabelled("to scroll $listTag to $tag") {
            try {
                onNodeWithTag(listTag).performScrollToNode(androidx.compose.ui.test.hasTestTag(tag))
            } catch (e: AssertionError) {
                stableSince = 0L
                return@waitLabelled false
            }
            waitForIdle()
            val range = onNodeWithTag(listTag).fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)
            val max = range?.maxValue?.invoke() ?: Float.NaN
            val showing = isOnScreen(tag)
            val now = System.currentTimeMillis()
            if (!showing || max != lastMax || stableSince == 0L) stableSince = now
            lastMax = max
            showing && now - stableSince >= SETTLE_MS
        }
    }

    private const val SETTLE_MS = 400L

    /**
     * True when the node tagged [tag] is laid out on screen: it has a size and sits inside the scrolling list [list] (if given). A lazy list keeps
     * rows it has scrolled away from composed but NOT placed (they stay in the tree with empty bounds, 0,0,0,0), and the list can move again after
     * `performScrollToNode` returns. A `performClick` on such a row taps the screen's corner, so nothing opens (the car note test's second Delete
     * tap, 14 Dec 2026: bounds 0,0,0,0 at the tap, a real tap did nothing, the button's own click action opened the box).
     */
    fun ComposeTestRule.isOnScreen(tag: String, list: androidx.compose.ui.test.SemanticsMatcher? = null): Boolean {
        val node = onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().singleOrNull() ?: return false
        val b = node.boundsInRoot
        if (b.width <= 0f || b.height <= 0f) return false
        val box = list?.let { onAllNodes(it).fetchSemanticsNodes().singleOrNull()?.boundsInRoot } ?: return true
        return b.top >= box.top && b.bottom <= box.bottom
    }

    /**
     * Scrolls the screen's one scrolling list until the node [tag] is laid out inside it and has stopped moving (same place twice running), so a
     * real tap lands on it. Use this, not a bare `performScrollToNode`, before `click` on a row of a lazy list.
     */
    fun ComposeTestRule.scrollIntoView(tag: String) {
        val list = androidx.compose.ui.test.hasScrollToNodeAction()
        var last: androidx.compose.ui.geometry.Rect? = null
        waitLabelled("$tag to be on screen") {
            if (onAllNodes(list).fetchSemanticsNodes().size != 1) return@waitLabelled false
            try {
                onNode(list).performScrollToNode(androidx.compose.ui.test.hasTestTag(tag))
            } catch (e: AssertionError) {
                last = null
                return@waitLabelled false
            }
            waitForIdle()
            if (!isOnScreen(tag, list)) {
                // Not placed (or moved off again after the scroll): scroll again on the next try.
                last = null
                return@waitLabelled false
            }
            val now = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val still = now == last
            last = now
            still
        }
    }

    /** Opens the "More" menu (`top-more`) unless its item [item] is already showing (stage 4: Delete moved into it, T3), and waits for the item. */
    fun ComposeTestRule.openMore(item: String) {
        if (onAllNodes(androidx.compose.ui.test.hasTestTag(item)).fetchSemanticsNodes().isEmpty()) click("top-more")
        waitForTag(item)
    }

    fun ComposeTestRule.waitForNoTag(tag: String) {
        waitLabelled("tag $tag to go") { onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
    }

    fun ComposeTestRule.click(tag: String) {
        waitForTag(tag).performClick()
    }

    /**
     * Taps an item of a scrolling screen (the finding editor) by its tag. The tap is the item's own
     * click action, so it works wherever the item has been scrolled to.
     */
    fun ComposeTestRule.activate(tag: String) {
        waitForTag(tag).performSemanticsAction(SemanticsActions.OnClick)
    }

    fun ComposeTestRule.typeInto(tag: String, text: String) {
        val node = waitForTag(tag)
        node.performTextClearance()
        node.performTextInput(text)
    }

    /** Waits until [condition] holds on the database (the screens write off the main thread). */
    fun ComposeTestRule.waitForData(condition: (Snapshot) -> Boolean) {
        waitLabelled("the data to change") { condition(snapshot()) }
    }

    fun back(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }
}
