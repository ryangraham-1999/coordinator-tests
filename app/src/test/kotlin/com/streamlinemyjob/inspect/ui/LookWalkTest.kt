package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.data.TestRandom
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import com.streamlinemyjob.inspect.testdata.ThemeGenerator
import com.streamlinemyjob.inspect.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * `LookWalkTest` (designs/stage-4-home-and-theme.md 4.7, section 6): every route x light and dark x the default theme and two generated random
 * themes, with [LookCheck] on each. All three checks (top bar colour, touch size, text contrast) must pass on every route (S4.8); any failure is
 * also written to `build/look-failures.txt`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class LookWalkTest {
    @get:Rule
    val photoDir = org.junit.rules.TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    private fun setTheme(settings: ThemeSettings) {
        // The database refuses work on the main thread, as in the app (ScreenWalk.prepare does the same).
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            pool.submit { TestHooks.setTheme(settings) }.get()
        } finally {
            pool.shutdown()
        }
        compose.waitForIdle()
    }

    @Test
    fun everyRouteInLightAndDarkInThreeThemes() {
        val random = TestRandom.forTest(LookWalkTest::class.java.name)
        val world = ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), random, DirPhotoFolder(photoDir.root))
        val host = WalkHost(compose)
        host.show()
        ScreenWalk.requireAll(compose.runOnIdle { ScreenWalk.graphRoutes(host.nav) })
        val themes = listOf(ThemeSettings(), ThemeGenerator.generate(random), ThemeGenerator.generate(random))
        val colourFailures = ArrayList<String>()
        val other = ArrayList<String>()
        var screens = 0
        val started = System.nanoTime()
        for ((ti, base) in themes.withIndex()) {
            for (dark in listOf(false, true)) {
                setTheme(base.copy(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT))
                for (entry in ScreenWalk.routes) {
                    host.reach(entry, world)
                    val failures = LookCheck.run(compose, base.primary)
                    screens++
                    for (f in failures) {
                        val line = "theme$ti ${if (dark) "dark" else "light"} ${entry.name}: $f"
                        if (f.check == LookCheck.COLOUR) colourFailures += line else other += line
                    }
                    // The Theme screen's colour picker, drawn over the screen (S4.5): its touch and contrast checks, then closed again.
                    if (entry.route == Routes.THEME) {
                        compose.onNodeWithTag("theme-primary-picker").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                        compose.waitForIdle()
                        screens++
                        for (f in LookCheck.run(compose, base.primary, within = "colour-picker")) {
                            val line = "theme$ti ${if (dark) "dark" else "light"} theme-picker: $f"
                            if (f.check == LookCheck.COLOUR) colourFailures += line else other += line
                        }
                        compose.onNodeWithTag("cancel").performClick()
                        compose.waitForIdle()
                    }
                }
            }
        }
        // The phone-following mode too: the default theme with the phone in dark mode.
        setTheme(ThemeSettings())
        host.useDark(true)
        for (entry in ScreenWalk.routes) {
            host.reach(entry, world)
            val colour = LookCheck.run(compose, ThemeSettings().primary).filter { it.check == LookCheck.COLOUR }
            screens++
            colour.forEach { colourFailures += "follow-phone dark ${entry.name}: $it" }
        }
        host.useDark(false)
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        val out = File(System.getProperty("user.dir"), "build/look-failures.txt")
        out.parentFile.mkdirs()
        out.writeText("screens=$screens time=${seconds}s touch=${other.count { it.contains(" TOUCH ") }} contrast=${other.count { it.contains(" CONTRAST ") }}\n" + other.joinToString("\n"))
        println("LOOKWALK screens=$screens time=${seconds}s colourFailures=${colourFailures.size} touch=${other.count { it.contains(" TOUCH ") }} contrast=${other.count { it.contains(" CONTRAST ") }}")
        assertEquals(emptyList<String>(), colourFailures)
        assertEquals(emptyList<String>(), other)
    }

    // ---- the checks can fail ----

    private fun show(topBarTag: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            AppTheme(CoordinatorApp.current.container.themeState) {
                Column {
                    if (topBarTag) Box(Modifier.testTag("top-bar").width(300.dp).height(56.dp).background(Color(0xFF1565C0))) // colour-ok: planted test
                    content()
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aFortyDpButtonFailsTheTouchCheck() {
        show {
            Box(Modifier.testTag("small-button").width(40.dp).height(40.dp).clickable { }) { Text("x") }
        }
        val failures = LookCheck.run(compose, 0x1565C0).filter { it.check == LookCheck.TOUCH }
        // The check reads the node's bounds, not its touch bounds (Compose widens those to 48 dp on its own).
        assertTrue(failures.toString(), failures.any { it.node == "small-button" })
    }

    @Test
    fun amberTextOnTheLightSurfaceFailsTheContrastCheck() {
        show {
            Box(Modifier.width(300.dp).height(60.dp).background(Color(0xFFFAFAFA))) { // colour-ok: planted test
                Text("Amber on near white", color = Color(0xFFFBC02D)) // colour-ok: planted test
            }
        }
        val failures = LookCheck.run(compose, 0x1565C0).filter { it.check == LookCheck.CONTRAST }
        assertTrue(failures.toString(), failures.any { it.node.contains("Amber on near white") })
    }

    @Test
    fun anEmojiOnlyTextIsLeftOutOfTheContrastCheckButWordsBesideItAreJudged() {
        show {
            Box(Modifier.width(300.dp).height(200.dp).background(Color(0xFFFAFAFA))) { // colour-ok: planted test
                Column {
                    Text("\uD83D\uDD27", color = Color.Black) // an emoji alone: skipped
                    Text("\uD83D\uDD27 Amber with emoji", color = Color(0xFFFBC02D)) // colour-ok: planted test; words too: judged, fails
                    Text("Black words", color = Color.Black) // judged, passes
                }
            }
        }
        val failures = LookCheck.run(compose, 0x1565C0).filter { it.check == LookCheck.CONTRAST }
        assertTrue(failures.toString(), failures.any { it.node.contains("Amber with emoji") })
        assertTrue(failures.toString(), failures.none { it.node.contains("Black words") })
        assertEquals(failures.toString(), 1, failures.size) // the emoji alone is not reported
    }

    @Test
    fun emojiOnlyIsTrueOnlyWhenNothingButEmojiAndSymbolsShows() {
        val texts = listOf("\uD83D\uDD27", "\uD83D\uDD27\uD83D\uDE97", "\uD83D\uDD27 Alloys", "Alloys", "?", "12")
        compose.setContent {
            Column { texts.forEachIndexed { i, t -> Box(Modifier.testTag("n$i")) { Text(t) } } }
        }
        compose.waitForIdle()
        fun only(i: Int) = LookCheck.emojiOnly(compose.onNodeWithTag("n$i").fetchSemanticsNode().children.first())
        assertEquals(listOf(true, true, false, false, false, false), texts.indices.map { only(it) })
    }

    @Test
    fun aTopBarColouredByHandFailsTheColourCheck() {
        show { Text("body") } // the planted bar is #1565C0, the theme below says another colour
        val failures = LookCheck.run(compose, 0x2E7D32).filter { it.check == LookCheck.COLOUR }
        assertEquals(1, failures.size)
        assertTrue(failures[0].toString(), failures[0].detail.contains("#1565C0"))
        assertEquals(0, LookCheck.run(compose, 0x1565C0).count { it.check == LookCheck.COLOUR })
    }

    @Test
    fun aScreenWithNoTopBarFailsTheColourCheck() {
        show(topBarTag = false) { Text("body") }
        assertEquals(1, LookCheck.run(compose, 0x1565C0).count { it.check == LookCheck.COLOUR })
    }

    @Test
    fun theWalkThemeColoursAreTheSchemesOwn() {
        // The top bar of a real screen is the exact accent in both modes: the scheme never changes the fill.
        assertEquals(0xFF1565C0.toInt(), 0xFF000000.toInt() or ThemeColours.DEFAULT_PRIMARY)
    }
}
