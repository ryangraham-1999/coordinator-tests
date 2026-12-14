package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.MainActivity
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.testdata.ThemeGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/**
 * S4.6 `LaunchScreenTest` (designs/stage-4-home-and-theme.md 4.4, section 6): the launch screen shows the owner's logo (or the default logo) and the
 * company name for `launchScreenMs`, then the home menu; a tap skips it; it shows only on a fresh start, not after a recreate or a second
 * activity in the same run; a missing or broken logo file never crashes it; the theme set before a restart is the theme after it.
 */
@RunWith(AndroidJUnit4::class)
class LaunchScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** A fresh start of the app (the process is the test's, so "fresh" is made: the launch screen has not been shown yet) with the launch screen set to [ms]. */
    private fun freshStart(ms: Long): ActivityScenario<MainActivity> {
        CoordinatorApp.launchShown = false
        TestHooks.launchScreenMs(ms)
        return ActivityScenario.launch(MainActivity::class.java)
    }

    /** Taps the launch screen away and waits for home. */
    private fun leave() {
        compose.click("launch")
        compose.waitForTag("home-banner")
        assertEquals(0, count("launch"))
    }

    /** The launch screen's own time is 1.5 s, too short for a slow phone to be watched: the content checks keep it up this long and tap it away. */
    private val SHOWN_LONG_MS = 30_000L

    @Test
    fun theLaunchScreenLastsItsTimeAndThenGoesToHomeByItself() {
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT))
        val t0 = System.nanoTime()
        freshStart(1_500).use {
            compose.waitForTag("home-banner")
            val ms = (System.nanoTime() - t0) / 1_000_000
            // From the start of the launch to home: at least the launch screen's 1.5 s, and not stuck.
            assertTrue("home came after $ms ms, under the launch screen's 1,500", ms >= 1_500)
            assertTrue("home came after $ms ms", ms < 20_000)
            assertEquals(0, count("launch"))
        }
    }

    /** Picks a generated logo (a random size and colour) through the Theme screen, as the owner does, and returns the stored file's name. */
    private fun pickGeneratedLogo(random: Random): String {
        launch().use {
            compose.openFromHome("settings")
            compose.onNodeWithTag("settings-scroll").performScrollToNode(hasTestTag("open-theme"))
            compose.click("open-theme")
            compose.waitForTag("theme-preview")
            val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "launch-logo-${random.nextInt()}.png")
            val bitmap = Bitmap.createBitmap(64 + random.nextInt(300), 64 + random.nextInt(300), Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF000000.toInt() or random.nextInt(0x1000000)) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            TestHooks.useLogoPick(Uri.fromFile(file))
            compose.activate("theme-logo-pick")
            compose.waitLabelled("logo set") { container.themeState.settings.logo != null }
        }
        return container.themeState.settings.logo!!
    }

    @Test
    fun aPickedLogoShowsOnTheLaunchScreenAndTheThemeSurvivesTheRestart() {
        val random = random("LaunchScreenTest.picked")
        reset()
        val theme = ThemeGenerator.generate(random).copy(mode = ThemeMode.LIGHT, logo = null, company = "Shelbourne Motors")
        TestHooks.setTheme(theme)
        val name = pickGeneratedLogo(random)
        assertTrue(File(container.themeDir, name).isFile)
        freshStart(SHOWN_LONG_MS).use {
            compose.waitForTag("launch-logo")
            assertEquals("the default logo must not show over a picked one", 0, count("launch-logo-default"))
            compose.waitForTag("launch-company")
            leave()
            // The theme set before the restart is the theme after it: the banner's colour, and the picked logo in it.
            compose.waitForTag("home-logo")
            compose.waitLabelled("banner colour") { LookCheck.run(compose, theme.primary).none { it.check == LookCheck.COLOUR } }
            assertEquals("Shelbourne Motors", container.themeState.settings.company)
        }
    }

    @Test
    fun withNoLogoTheDefaultLogoShowsWithTheCompanyNameWhenThereIsOne() {
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT, company = null))
        freshStart(SHOWN_LONG_MS).use {
            compose.waitForTag("launch-logo-default")
            assertEquals(0, count("launch-logo"))
            assertEquals("no company name set, none shown", 0, count("launch-company"))
            leave()
            compose.waitForTag("home-logo-default")
        }
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT, company = "Ó Briain Motors"))
        freshStart(SHOWN_LONG_MS).use {
            compose.waitForTag("launch-company")
            leave()
        }
    }

    @Test
    fun aStoredLogoReplacedByBrokenBytesShowsTheDefaultLogoAndDoesNotCrash() {
        val random = random("LaunchScreenTest.broken")
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT))
        val name = pickGeneratedLogo(random)
        File(container.themeDir, name).writeBytes(ByteArray(3_000) { (it * 31).toByte() })
        freshStart(SHOWN_LONG_MS).use {
            compose.waitForTag("launch-logo-default")
            assertEquals("a broken file must not show as a logo", 0, count("launch-logo"))
            leave()
            compose.waitForTag("home-logo-default")
        }
    }

    @Test
    fun aTapSkipsTheLaunchScreenAtOnce() {
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT))
        freshStart(60_000).use {
            compose.waitForTag("launch")
            val t0 = System.nanoTime()
            compose.click("launch")
            compose.waitForTag("home-banner")
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("the tap took $ms ms to reach home", ms < 3_000)
            assertEquals(0, count("launch"))
        }
    }

    @Test
    fun theLaunchScreenShowsOnlyOnAFreshStart() {
        reset()
        TestHooks.setTheme(ThemeSettings(mode = ThemeMode.LIGHT))
        freshStart(1_500).use { scenario ->
            compose.waitForTag("home-banner")
            // A recreate (rotation, a return from the camera) goes straight on: no launch screen, and still on home.
            scenario.recreate()
            compose.waitForTag("home-banner")
            assertEquals("the launch screen came back after a recreate", 0, count("launch"))
        }
        // A second activity in the same run of the app (a return from another app) does not show it again either.
        TestHooks.launchScreenMs(60_000)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag("home-banner")
            assertFalse(count("launch") > 0)
        }
    }

    @Test
    fun aZeroMillisecondLaunchScreenStillGoesThroughTheLaunchRouteToHome() {
        reset()
        CoordinatorApp.launchShown = false
        TestHooks.launchScreenMs(0)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag("home-banner")
            assertTrue("the launch screen was not run", CoordinatorApp.launchShown)
        }
    }
}
