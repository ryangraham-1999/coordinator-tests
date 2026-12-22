package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.ExportState
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S7.6 (designs/stage-7-work-sheet-export.md 4.1, 4.6, 6, build step d): the Work sheet screen. Two cars are ticked and "Make file" hands the file to a test
 * share sheet that picks an app (both cars get marked) or is backed out of (nothing is marked); "Tick changed" after a new finding ticks only that car.
 */
@RunWith(AndroidJUnit4::class)
class WorkSheetScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val repo get() = container.repository()

    private fun id(r: com.streamlinemyjob.inspect.data.Result<String>) = (r as Ok).value

    /** Two new cars, each with an inspection; every area list is made "By damage" so a finding always shows on the row. */
    private fun twoCars(test: String): Pair<String, String> {
        ScreenWalk.prepare(instrumentation.targetContext, random(test))
        repo.fastConfig().lists.filter { it.role == Role.AREA }.forEach { repo.setExportAreaRole(it.id, null) }
        val a = id(repo.addVehicle("ZZ11 AAA"))
        val b = id(repo.addVehicle("ZZ22 BBB"))
        id(repo.addInspection(a, "01/12/2026", "100"))
        id(repo.addInspection(b, "02/12/2026", "200"))
        return a to b
    }

    private fun openScreen() {
        launchHome()
        compose.openFromHome("work-sheet")
        compose.waitForTag("sheet-scroll")
    }

    private fun states(): Map<String, ExportState> = repo.workSheetEntries().associate { it.vehicleId to it.state }

    @Test
    fun tickingTwoCarsMakesAFileAndMarksBothOnlyWhenAnAppIsPicked() {
        val (a, b) = twoCars("pick")
        TestHooks.recordShare(picks = true)
        openScreen()
        compose.onNodeWithTag("sheet-make").assertIsNotEnabled()
        compose.activate("sheet-tick:$a")
        compose.activate("sheet-tick:$b")
        compose.onNodeWithTag("sheet-make").assertIsEnabled()
        compose.activate("sheet-make")
        compose.waitLabelled("both marked") { states()[a] is ExportState.Exported && states()[b] is ExportState.Exported }
        val files = TestHooks.sharedFiles()
        assertEquals(1, files.size)
        assertTrue(files[0].name.matches(Regex("Work sheet \\d\\d-[A-Z][a-z]{2} \\d\\d-\\d\\d\\.xlsx")))
        assertTrue(files[0].length() > 0)
        compose.waitForTag("sheet-message")
    }

    @Test
    fun openInExcelOpensTheFileInExcelAndMarksTheCars() {
        val (a, b) = twoCars("excel")
        TestHooks.recordShare(picks = true)
        openScreen()
        compose.onNodeWithTag("sheet-excel").assertIsNotEnabled()
        compose.activate("sheet-tick:$a")
        compose.activate("sheet-tick:$b")
        compose.onNodeWithTag("sheet-excel").assertIsEnabled()
        compose.activate("sheet-excel")
        compose.waitLabelled("both marked") { states()[a] is ExportState.Exported && states()[b] is ExportState.Exported }
        val opened = TestHooks.openedFiles()
        assertEquals(1, opened.size)
        assertEquals("com.microsoft.office.excel", opened[0].first)
        assertTrue(opened[0].second.name.endsWith(".xlsx") && opened[0].second.length() > 0)
        assertEquals(0, TestHooks.sharedFiles().size)
    }

    @Test
    fun openInExcelWithNoAppMarksNothingAndSaysSo() {
        val (a, _) = twoCars("noexcel")
        TestHooks.recordShare(picks = false)
        openScreen()
        compose.activate("sheet-tick:$a")
        compose.activate("sheet-excel")
        compose.waitLabelled("message") {
            runCatching { compose.onNodeWithTag("sheet-message").assertTextContains("Install Excel", substring = true); true }.getOrDefault(false)
        }
        assertTrue(states()[a] == ExportState.NotExported)
    }

    @Test
    fun backingOutOfTheShareSheetMarksNothing() {
        val (a, b) = twoCars("backout")
        TestHooks.recordShare(picks = false)
        openScreen()
        compose.activate("sheet-tick:$a")
        compose.activate("sheet-tick:$b")
        compose.activate("sheet-make")
        compose.waitLabelled("the file was handed over") { TestHooks.sharedFiles().size == 1 }
        // give a wrongly written mark time to show
        Thread.sleep(1500)
        assertTrue(states()[a] == ExportState.NotExported && states()[b] == ExportState.NotExported)
    }

    @Test
    fun tickChangedTicksOnlyTheCarWhoseRowChanged() {
        val (a, b) = twoCars("changed")
        TestHooks.recordShare(picks = true)
        openScreen()
        compose.activate("sheet-tick-changed")
        compose.activate("sheet-make")
        compose.waitLabelled("both exported") { states().values.all { it is ExportState.Exported } }
        // a new finding on car a only
        val inspection = repo.inspectionsForVehicle(a).first().id
        val area = repo.fastConfig().let { c -> c.values.first { v -> !v.removed && c.lists.first { it.id == v.listId }.let { it.role == Role.AREA && !it.removed } } }
        id(repo.addFinding(inspection, area.id, null, ActionChoice.NotChosen, null, true))
        // reopen the screen so it reads the data again
        TestHooks.nav()?.let { nav -> instrumentation.runOnMainSync { nav.popBackStack(Routes.HOME, false) } }
        compose.openFromHome("work-sheet")
        compose.waitForTag("sheet-scroll")
        compose.activate("sheet-clear")
        compose.activate("sheet-tick-changed")
        compose.waitLabelled("only a ticked") { repo.workSheetEntries().let { e -> e.single { it.vehicleId == a }.state is ExportState.Changed && e.single { it.vehicleId == b }.state is ExportState.Exported } }
        compose.activate("sheet-make")
        compose.waitLabelled("only a exported again") { TestHooks.sharedFiles().size == 2 && states()[a] is ExportState.Exported }
        // the file of the second Make file holds one data row
        val sheetXml = java.util.zip.ZipFile(TestHooks.sharedFiles()[1]).use { z -> z.getInputStream(z.getEntry("xl/worksheets/sheet1.xml")).readBytes().toString(Charsets.UTF_8) }
        assertEquals(2, Regex("<row ").findAll(sheetXml).count()) // the heading row and the one car
        assertTrue(sheetXml.contains("ZZ11AAA") && !sheetXml.contains("ZZ22BBB"))
    }
}
