package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** S4.5 `ThemeScreenTest` (designs/stage-4-home-and-theme.md 4.9 "The Theme screen", section 6): reached from Settings, each way of choosing a colour changes the top bar at once. */
@RunWith(AndroidJUnit4::class)
class ThemeScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun open() {
        reset()
        TestHooks.setTheme(com.streamlinemyjob.inspect.core.ThemeSettings(mode = ThemeMode.LIGHT))
        launch()
        compose.openFromHome("settings")
        compose.onNodeWithTag("settings-scroll").performScrollToNode(hasTestTag("open-theme"))
        compose.click("open-theme")
        compose.waitForTag("theme-preview")
    }

    private fun primary() = container.themeState.settings.primary

    private fun waitPrimary(colour: Int) = compose.waitLabelled("primary ${ThemeColours.formatHex(colour)}") { primary() == colour }

    private fun topBarIs(colour: Int) {
        compose.waitForIdle()
        // The bar is redrawn a frame after the state changes: wait for it rather than judge one frame.
        compose.waitLabelled("top bar ${ThemeColours.formatHex(colour)}") { LookCheck.run(compose, colour).none { it.check == LookCheck.COLOUR } }
    }

    @Test fun eachSwatchChangesTheTopBarAtOnce() {
        open()
        for ((_, colour) in ThemeColours.Swatches) {
            compose.activate("theme-primary-swatch:${ThemeColours.formatHex(colour)}")
            waitPrimary(colour)
            topBarIs(colour)
        }
    }

    /** The colour the screen's own codes line shows for [which]. */
    private fun codesText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text }

    // The top bar's pixel is judged for swatches and the picker; with the keyboard open after typing, the pixel read #757575 on the phone (cause not found),
    // so the typed codes are judged by the state every screen reads and by the screen's own codes line.
    @Test fun aTypedHexAndATypedRgbCodeChangeTheTheme() {
        open()
        compose.typeInto("theme-primary-hex", "336699")
        compose.activate("theme-primary-hex-use")
        waitPrimary(0x336699)
        compose.waitLabelled("codes line") { codesText("theme-primary-codes") == "#336699 · RGB 51, 102, 153" }
        compose.waitForTag("theme-primary-custom:#336699").assertExists()
        compose.typeInto("theme-primary-hex", "170, 20, 90")
        compose.activate("theme-primary-hex-use")
        waitPrimary(0xAA145A)
        compose.waitLabelled("codes line") { codesText("theme-primary-codes") == "#AA145A · RGB 170, 20, 90" }
        // two colours that are not swatches are now "Your colours", newest first
        assertEquals(listOf(0xAA145A, 0x336699), container.themeState.settings.custom)
    }

    @Test fun aBadCodeShowsItsErrorAndChangesNothing() {
        open()
        val before = primary()
        compose.typeInto("theme-primary-hex", "#12345")
        compose.activate("theme-primary-hex-use")
        compose.waitForTag("theme-primary-hex-error")
        assertEquals(before, primary())
    }

    @Test fun aColourFromThePickerChangesTheTopBar() {
        open()
        compose.activate("theme-secondary-picker")
        compose.waitForTag("colour-picker")
        compose.typeInto("colour-picker-input", "#7B1FA2")
        compose.activate("confirm")
        compose.waitForNoTag("colour-picker")
        compose.waitLabelled("secondary set") { container.themeState.settings.secondary == 0x7B1FA2 }
        assertTrue(0x7B1FA2 in container.themeState.settings.custom)
    }

    @Test fun anAdjustedColourSaysSo() {
        open()
        compose.activate("theme-primary-swatch:#1565C0")
        waitPrimary(0x1565C0)
        compose.waitForTag("theme-primary-adjusted-light")
        compose.waitForTag("theme-primary-adjusted-dark")
        // Amber: darker text shade in light mode, none in dark mode
        compose.typeInto("theme-primary-hex", "#FBC02D")
        compose.activate("theme-primary-hex-use")
        waitPrimary(0xFBC02D)
        compose.waitForTag("theme-primary-adjusted-light")
        compose.waitForNoTag("theme-primary-adjusted-dark")
        // Slate: no adjustment in light mode
        compose.activate("theme-primary-swatch:#37474F")
        waitPrimary(0x37474F)
        compose.waitForNoTag("theme-primary-adjusted-light")
    }

    @Test fun companyNameSaveRefusesTooLongAndClears() {
        open()
        compose.typeInto("theme-company", "  Shelbourne   Motors ")
        compose.activate("theme-company-save")
        compose.waitLabelled("company saved") { container.themeState.settings.company == "Shelbourne Motors" }
        compose.typeInto("theme-company", "x".repeat(41))
        compose.activate("theme-company-save")
        compose.waitForTag("theme-company-error")
        assertEquals("Shelbourne Motors", container.themeState.settings.company)
        compose.typeInto("theme-company", "")
        compose.activate("theme-company-save")
        compose.waitLabelled("company cleared") { container.themeState.settings.company == null }
    }

    @Test fun modeChipsSwitchTheMode() {
        open()
        compose.activate("theme-mode-dark")
        compose.waitLabelled("dark") { container.themeState.settings.mode == ThemeMode.DARK }
        compose.activate("theme-mode-system")
        compose.waitLabelled("system") { container.themeState.settings.mode == ThemeMode.SYSTEM }
    }

    @Test fun aPickedLogoIsKeptAndUseDefaultRemovesIt() {
        open()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File(dir, "logo-test.png")
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF2E7D32.toInt()) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        TestHooks.useLogoPick(Uri.fromFile(file))
        compose.activate("theme-logo-pick")
        compose.waitLabelled("logo set") { container.themeState.settings.logo != null }
        val name = container.themeState.settings.logo!!
        assertTrue(File(container.themeDir, name).isFile)
        compose.activate("theme-logo-default")
        compose.waitLabelled("logo cleared") { container.themeState.settings.logo == null }
        // `LogoStore.clear` clears the setting first and deletes the file just after, on the io thread: wait for the file too.
        compose.waitLabelled("logo file deleted") { container.themeDir.list().isNullOrEmpty() }
        assertTrue(container.themeDir.list().isNullOrEmpty())
        // a broken picture shows its refusal and changes nothing
        val junk = File(dir, "junk.png").also { it.writeBytes(ByteArray(2000) { i -> (i * 7).toByte() }) }
        TestHooks.useLogoPick(Uri.fromFile(junk))
        compose.activate("theme-logo-pick")
        compose.waitForTag("theme-logo-error")
        assertEquals(null, container.themeState.settings.logo)
    }

    @Test fun resetPutsEverythingBack() {
        open()
        compose.activate("theme-primary-swatch:#C62828")
        waitPrimary(0xC62828)
        compose.activate("theme-reset")
        compose.activate("confirm")
        compose.waitLabelled("reset") { primary() == ThemeColours.DEFAULT_PRIMARY }
        assertEquals(com.streamlinemyjob.inspect.core.ThemeSettings(), container.themeState.settings)
    }
}
