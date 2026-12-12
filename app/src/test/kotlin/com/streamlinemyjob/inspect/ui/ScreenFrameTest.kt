package com.streamlinemyjob.inspect.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `ScreenFrame` on its own (designs/stage-4-home-and-theme.md 4.8): the back arrow and home icon on a screen of any kind, the "More" menu
 * slot and the bottom action slot that S4.8 uses, and the discard guard's dialog. The real screens are walked by `NavMapTest` on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class ScreenFrameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private var changed by mutableStateOf(false)
    private val log = mutableListOf<String>()

    /** Home, then "a", then "b" (the screen under test, with the frame's slots filled), as `CoordinatorNav` provides the controller. */
    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            AppTheme(CoordinatorApp.current.container.themeState) {
                androidx.compose.runtime.CompositionLocalProvider(LocalNav provides nav) {
                    NavHost(nav, startDestination = Routes.HOME) {
                        composable(Routes.HOME) { Text("home") }
                        composable("a") { ScreenFrame(title = "A") { Text("a") } }
                        composable("b") {
                            ScreenFrame(
                                title = "B",
                                menu = listOf(
                                    MenuItem("item-one", "One") { log += "one" },
                                    MenuItem("item-delete", "Delete", destructive = true) { log += "delete" },
                                ),
                                bottomAction = BottomAction("main-action", "Do it") { log += "action" },
                                guard = DiscardGuard { changed },
                            ) { Text("b") }
                        }
                    }
                }
            }
        }
        compose.runOnIdle { nav.navigate("a"); nav.navigate("b") }
        compose.waitForIdle()
    }

    private fun route() = compose.runOnIdle { nav.currentDestination?.route }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun backArrowGoesOneStepAndHomeIconGoesHome() {
        show()
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        assertEquals("a", route())
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        assertEquals(Routes.HOME, route())
        compose.runOnIdle { nav.navigate("a"); nav.navigate("b") }; compose.waitForIdle()
        compose.onNodeWithTag("nav-home").performClick(); compose.waitForIdle()
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun homeIconNavigatesToHomeWhenHomeIsNotOnTheStack() {
        show()
        compose.runOnIdle { nav.popBackStack(Routes.HOME, true); nav.navigate("a"); nav.navigate("b") }
        compose.waitForIdle()
        compose.onNodeWithTag("nav-home").performClick(); compose.waitForIdle()
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun phoneBackIsTheBackArrowsTwin() {
        show()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals("a", route())
    }

    @Test
    fun theMoreMenuListsItsItemsAndAScreenWithoutOneHasNoMoreIcon() {
        show()
        assertEquals(0, count("item-one"))
        compose.onNodeWithTag("top-more").performClick()
        compose.onNodeWithTag("item-delete").assertIsDisplayed()
        compose.onNodeWithTag("item-one").performClick(); compose.waitForIdle()
        assertEquals(listOf("one"), log)
        assertEquals(0, count("item-one"))
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        assertEquals("a", route())
        assertEquals(0, count("top-more"))
    }

    @Test
    fun theBottomActionIsFullWidthFiftySixDpTallAndClicks() {
        show()
        compose.onNodeWithTag("main-action").assertHeightIsEqualTo(56.dp).assertWidthIsAtLeast(300.dp).performClick()
        assertEquals(listOf("action"), log)
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        assertEquals(0, count("main-action"))
    }

    @Test
    fun withUnsavedChangesEachWayOutAsksAndKeepEditingStays() {
        show()
        changed = true
        compose.waitForIdle()
        val ways = listOf<() -> Unit>(
            { compose.onNodeWithTag("nav-back").performClick() },
            { compose.onNodeWithTag("nav-home").performClick() },
            { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() } },
        )
        for (way in ways) {
            way()
            compose.waitForIdle()
            compose.onNodeWithTag("discard-dialog").assertIsDisplayed()
            compose.onNodeWithTag("cancel").performClick(); compose.waitForIdle()
            assertEquals(0, count("discard-dialog"))
            assertEquals("b", route())
        }
    }

    @Test
    fun discardDoesWhatWasPressed() {
        show()
        changed = true
        compose.waitForIdle()
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("confirm").performClick(); compose.waitForIdle()
        assertEquals("a", route())
        compose.runOnIdle { nav.navigate("b") }; compose.waitForIdle()
        compose.onNodeWithTag("nav-home").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("confirm").performClick(); compose.waitForIdle()
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun withNothingChangedNothingIsAsked() {
        show()
        compose.onNodeWithTag("nav-back").performClick(); compose.waitForIdle()
        assertEquals(0, count("discard-dialog"))
        assertEquals("a", route())
    }

    @Test
    fun aChangeTrackerSaysChangedOnlyAfterItOpenedAndOnlyWhenTheFieldsDiffer() {
        var field = "x"
        val t = ChangeTracker { listOf(field) }
        assertEquals("a tracker that has not opened is not changed", false, t.changed)
        t.markOpened()
        assertEquals(false, t.changed)
        field = "y"
        assertEquals(true, t.changed)
        field = "x"
        assertEquals("putting it back is no change", false, t.changed)
        field = "z"; t.markOpened()
        assertEquals("a save re-opens it", false, t.changed)
    }

    /** With the keyboard up, the bottom action must sit wholly above it (ryan 12 Dec: Save was hidden behind the keyboard). */
    @Test
    fun bottomActionStaysAboveTheKeyboard() {
        show()
        val keyboardPx = 800
        compose.runOnIdle {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false)
            val view = (compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0)
            val insets = androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.ime(), androidx.core.graphics.Insets.of(0, 0, 0, keyboardPx))
                .setVisible(androidx.core.view.WindowInsetsCompat.Type.ime(), true)
                .build()
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()
        val bottom = compose.onNodeWithTag("main-action").fetchSemanticsNode().boundsInRoot.bottom
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        org.junit.Assert.assertTrue("action bottom $bottom must be above keyboard top ${screen - keyboardPx}", bottom <= screen - keyboardPx + 1)
    }
}
