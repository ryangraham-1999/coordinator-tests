package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.up
import androidx.compose.ui.test.performTouchInput
import com.streamlinemyjob.inspect.core.ColourPickerModel
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.ui.theme.AppTheme
import com.streamlinemyjob.inspect.ui.theme.ColourPickerPanel
import com.streamlinemyjob.inspect.ui.theme.ThemeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** designs/stage-4-home-and-theme.md 4.2 "The colour picker" and section 6 `ColourPickerTest`: taps on the real square and hue bar, the round trip, a typed code. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class ColourPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private var used: Int? = null
    private var cancelled = false

    private fun open(initial: Int) {
        used = null
        cancelled = false
        compose.setContent { AppTheme(ThemeState()) { ColourPickerPanel(initial, onUse = { used = it }, onCancel = { cancelled = true }) } }
        compose.waitForIdle()
    }

    private fun value(): String =
        compose.onNodeWithTag("colour-picker-value").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text }.substringBefore(" ")

    private fun sizePx(tag: String): Pair<Int, Int> = compose.onNodeWithTag(tag).fetchSemanticsNode().size.let { it.width to it.height }

    private fun tapSquare(fx: Double, fy: Double) {
        val (w, h) = sizePx("colour-picker-square")
        compose.onNodeWithTag("colour-picker-square").performTouchInput { click(Offset(((w - 1) * fx).toFloat(), ((h - 1) * fy).toFloat())) }
        compose.waitForIdle()
    }

    /** The pixel of the hue bar nearest to [fraction] of its width. */
    private fun tapHue(fraction: Double) {
        val (w, _) = sizePx("colour-picker-hue")
        compose.onNodeWithTag("colour-picker-hue").performTouchInput { click(Offset(Math.round((w - 1) * fraction).toFloat(), 5f)) }
        compose.waitForIdle()
    }

    @Test fun cornersAndTheHueThirdGiveTheListedColours() {
        open(0x1565C0)
        tapHue(0.0)
        tapSquare(1.0, 0.0)
        assertEquals("#FF0000", value())
        tapSquare(0.0, 0.0)
        assertEquals("#FFFFFF", value())
        tapHue(1.0 / 3.0)
        tapSquare(1.0, 0.0)
        assertEquals("#00FF00", value())
    }

    @Test fun theBottomEdgeIsBlackWhateverTheHue() {
        open(0x1565C0)
        for (f in listOf(0.0, 0.17, 0.5, 0.83, 1.0)) {
            tapHue(f)
            tapSquare(0.3, 1.0)
            assertEquals("hue at $f", "#000000", value())
            tapSquare(1.0, 1.0)
            assertEquals("#000000", value())
        }
    }

    @Test fun openingAndUsingWithoutMovingGivesTheSameHex() {
        open(0x1565C0)
        assertEquals("#1565C0", value())
        compose.onNodeWithTag("confirm").performClick()
        assertEquals(0x1565C0, used)
    }

    @Test fun aTypedCodeMovesThePicker() {
        open(0x1565C0)
        compose.onNodeWithTag("colour-picker-input").performTextClearance()
        compose.onNodeWithTag("colour-picker-input").performTextInput("46, 125, 50")
        compose.waitForIdle()
        assertEquals("#2E7D32", value())
        compose.onNodeWithTag("colour-picker-value").assertTextEquals("#2E7D32 · RGB 46, 125, 50")
        compose.onNodeWithTag("confirm").performClick()
        assertEquals(0x2E7D32, used)
    }

    @Test fun cancelUsesNothing() {
        open(0x1565C0)
        compose.onNodeWithTag("cancel").performClick()
        assertTrue(cancelled)
        assertEquals(null, used)
    }

    @Test fun aDragOnTheSquareFollowsTheFinger() {
        open(0x1565C0)
        tapHue(0.0)
        val (w, h) = sizePx("colour-picker-square")
        compose.onNodeWithTag("colour-picker-square").performTouchInput {
            down(Offset(0f, 0f))
            moveTo(Offset((w - 1).toFloat(), 0f))
            up()
        }
        compose.waitForIdle()
        assertEquals("#FF0000", value())
        assertEquals(ThemeColours.fromHsv(0.0, 1.0, 1.0), ThemeColours.parseColour(value()))
        assertTrue(ColourPickerModel.fraction((w - 1).toFloat(), w.toFloat()) == 1.0 && h > 0)
    }

    @Test fun anAdjustedColourSaysSoInTheDialog() {
        open(0xFBC02D) // Amber: darker text shade in light mode only
        compose.onNodeWithTag("colour-picker-adjusted-light").assertExists()
        assertEquals(0, compose.onAllNodesWithTagCount("colour-picker-adjusted-dark"))
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}
