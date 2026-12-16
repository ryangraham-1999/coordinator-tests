package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.back
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * S4.6 `HomeMenuTest` (designs/stage-4-home-and-theme.md 4.6, section 6): every `HomeItems` button reaches its screen and is big enough to touch;
 * the reg search finds every generated car by a random part of its reg in random case with spaces, says "No car matches." for a query that matches
 * none, and offers "Add <REG>" for a valid reg that is not there.
 */
@RunWith(AndroidJUnit4::class)
class HomeMenuTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    /** The tag each home button's screen shows; a button the test does not know fails it, as 4.6 says (a new item needs a working route). */
    private fun screenTag(item: HomeItem): String = when (item.id) {
        "cars" -> "vehicle-search"
        "people" -> "person-new"
        "work-sheet" -> "sheet-scroll"
        "settings" -> "settings-scroll"
        else -> throw AssertionError("home item ${item.id} has no known screen in HomeMenuTest")
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    private fun start() {
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT))
    }

    @Test
    fun everyHomeButtonOpensItsScreenAndBackComesHome() {
        start()
        launchHome().use { scenario ->
            for (item in HomeItems) {
                compose.waitForTag("home-tile:${item.id}")
                compose.click("home-tile:${item.id}")
                compose.waitForTag(screenTag(item))
                back(scenario)
                compose.waitForTag("home-banner")
            }
        }
    }

    @Test
    fun everyHomeButtonIsAtLeast112DpTallAnd48DpWide() {
        start()
        launchHome().use {
            val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            for (item in HomeItems) {
                val b = compose.waitForTag("home-tile:${item.id}").fetchSemanticsNode().boundsInRoot
                assertTrue("${item.id} is ${b.height / density} dp tall", b.height / density >= 112f)
                assertTrue("${item.id} is ${b.width / density} dp wide", b.width / density >= 48f)
            }
        }
    }

    @Test
    fun theBannerNamesTheCompanyOrCoordinator() {
        start()
        launchHome().use {
            compose.waitForTag("home-banner")
            assertEquals("Coordinator", text("home-company"))
            TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT, company = "Shelbourne Motors"))
            compose.waitLabelled("company in the banner") { text("home-company") == "Shelbourne Motors" }
        }
    }

    private fun text(tag: String): String? =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }

    /** A random part of [key] (at least 2 characters), in random case, with spaces added at random places. */
    private fun messyPart(random: Random, key: String): String {
        val from = random.nextInt(key.length - 1)
        val to = from + 2 + random.nextInt(key.length - from - 1)
        val part = key.substring(from, to)
        return buildString {
            for ((i, c) in part.withIndex()) {
                if (i > 0 && random.nextInt(3) == 0) append(' ')
                append(if (random.nextBoolean()) c.lowercaseChar() else c.uppercaseChar())
            }
        }
    }

    @Test
    fun theRegSearchFindsEveryGeneratedCarAndSaysSoWhenNoneMatches() {
        val random = random("HomeMenuTest.search")
        start()
        val gen = RegGenerator(random)
        val repository = container.repository()
        val cars = List(100) {
            val g = gen.next()
            g.key to (repository.addVehicle(g.typed) as Ok).value
        }
        launchHome().use {
            compose.waitForTag("home-search")
            // The buttons show until there is text.
            compose.waitForTag("home-tiles")
            assertEquals(0, count("home-results"))
            for ((key, id) in cars) {
                val query = messyPart(random, key)
                compose.typeInto("home-search", query)
                compose.waitLabelled("$query to find $key") { count("home-result:$id") == 1 }
                assertEquals("the buttons are replaced by the results", 0, count("home-tiles"))
            }
            // A query that is in no reg: no match, and it is not a valid reg, so nothing is offered to add.
            val allKeys = cars.map { it.first }
            val none = "!!"
            assertTrue(allKeys.none { it.contains(none) })
            compose.typeInto("home-search", none)
            compose.waitForTag("home-no-match")
            assertEquals(0, count("home-add-from-search"))
            // The clear button empties the box and brings the buttons back.
            compose.click("home-search-clear")
            compose.waitForTag("home-tiles")
            assertEquals(0, count("home-results"))
        }
    }

    @Test
    fun aQueryOfAPartInNoRegShowsNoMatch() {
        val random = random("HomeMenuTest.nomatch")
        start()
        val gen = RegGenerator(random)
        val keys = List(20) { gen.next().key.also { key -> container.repository().addVehicle(key) } }
        // A part that is in no key: the shortest run of characters found in none of them.
        val alphabet = ('A'..'Z') + ('0'..'9')
        val part = alphabet.flatMap { a -> alphabet.map { b -> "$a$b" } }.first { p -> keys.none { it.contains(p) } }
        launchHome().use {
            compose.typeInto("home-search", part.lowercase())
            // Two characters can be a valid reg, which offers "Add"; an invalid one (a symbol) says no match. Both are checked.
            compose.waitLabelled("an answer for $part") { count("home-no-match") + count("home-add-from-search") == 1 }
            compose.typeInto("home-search", "$part!")
            compose.waitForTag("home-no-match")
        }
    }

    @Test
    fun addFromSearchAddsTheCarOpensItAndBackKeepsTheSearch() {
        val random = random("HomeMenuTest.add")
        start()
        val g = RegGenerator(random).next()
        launchHome().use { scenario ->
            compose.typeInto("home-search", g.typed)
            compose.waitForTag("home-add-from-search")
            compose.click("home-add-from-search")
            compose.waitForTag("inspection-new")
            assertEquals(1, container.repository().searchVehicles(g.key).size)
            back(scenario)
            compose.waitForTag("home-search")
            // The search still shows, now with the new car as its one result.
            compose.waitLabelled("one result") { count("home-results") == 1 && compose.onAllNodes(hasTestTag("home-result:${container.repository().searchVehicles(g.key).single().id}")).fetchSemanticsNodes().size == 1 }
            waitForNoTag()
        }
    }

    private fun waitForNoTag() = compose.waitForNoTag("home-add-from-search")

    @Test
    fun aTappedResultOpensTheCar() {
        val random = random("HomeMenuTest.open")
        start()
        val g = RegGenerator(random).next()
        val id = (container.repository().addVehicle(g.typed) as Ok).value
        launchHome().use {
            compose.typeInto("home-search", g.key)
            compose.waitForTag("home-result:$id")
            compose.click("home-result:$id")
            compose.waitForTag("inspection-new")
        }
    }
}
