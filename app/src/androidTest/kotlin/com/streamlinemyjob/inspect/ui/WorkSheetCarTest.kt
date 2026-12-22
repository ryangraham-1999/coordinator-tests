package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.WorkSheet
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S7.7 (designs/stage-7-work-sheet-export.md 4.8a, build step e): the alloy finish is set on the wheels step and changes column I. The car screen's
 * Work sheet section (photo link and photo sharing) was taken out on 18 Dec at ryan's ask; the export's Photo Link column stays, blank.
 */
@RunWith(AndroidJUnit4::class)
class WorkSheetCarTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val repo get() = container.repository()
    private fun id(r: com.streamlinemyjob.inspect.data.Result<String>) = (r as Ok).value

    /** A new car with one inspection and one finding with three photos, and the finding's area list made an alloys list. Returns the car's id. */
    private fun carWithPhotos(test: String): String {
        ScreenWalk.prepare(instrumentation.targetContext, random(test))
        val area = repo.fastConfig().let { c -> c.values.first { v -> !v.removed && c.lists.first { it.id == v.listId }.let { it.role == Role.AREA && !it.removed } } }
        repo.setExportAreaRole(area.listId, "ALLOYS")
        val v = id(repo.addVehicle("ZZ33 CCC"))
        val i = id(repo.addInspection(v, "01/12/2026", "100"))
        val f = id(repo.addFinding(i, area.id, null, ActionChoice.NotChosen, null, true))
        repeat(3) { n -> id(repo.addPhoto(f, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, n.toByte()), 10, 10, 85, false)) }
        return v
    }

    private fun openCar(v: String) {
        launchHome()
        compose.waitForTag("home-tile:cars")
        instrumentation.runOnMainSync { TestHooks.nav()!!.navigate(Routes.vehicle(v)) }
        compose.waitForTag("vehicle-scroll")
        compose.waitForIdle()
    }

    private fun scrollTo(tag: String) {
        compose.scrollListTo("vehicle-scroll", tag)
        compose.waitForTag(tag)
    }

    /** ryan, 18 Dec: the car screen's Work sheet section (photo link, Paste link, Share photos) is gone. */
    @Test
    fun theCarScreenHasNoWorkSheetSection() {
        val v = carWithPhotos("nosection")
        openCar(v)
        // The notes come straight after where the section was, so scrolling to them brings that part of the screen into view.
        scrollTo("vehicle-note-input")
        for (tag in listOf("vehicle-photo-link", "photo-link-paste", "photo-share", "photo-save-phone")) {
            assertEquals(tag, 0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun theAlloyFinishIsSetOnTheWheelsStepOfTheInspectionAnd() {
        val w = ScreenWalk.prepare(instrumentation.targetContext, random("finish"))
        val v = repo.inspection(w.inspectionId)!!.vehicleId
        assertNull(repo.vehicle(v)!!.alloyFinish)
        launchHome().use {
            instrumentation.runOnMainSync {
                TestHooks.nav()!!.navigate(Routes.inspection(w.inspectionId))
                TestHooks.nav()!!.navigate(Routes.fast(w.inspectionId, com.streamlinemyjob.inspect.core.FastTab.WHEELS))
            }
            compose.waitForTag("fast-alloy-finish")
            compose.activate("alloy-finish:DC")
            compose.waitLabelled("DC set") { repo.vehicle(v)!!.alloyFinish == "DC" }
            compose.activate("alloy-finish:SIL")
            compose.waitLabelled("SIL set") { repo.vehicle(v)!!.alloyFinish == "SIL" }
            // The second tap clears only if the screen already shows Silver picked: wait for the screen, not just the database (this raced on 17 and 18 Dec).
            compose.waitLabelled("SIL shown picked") {
                runCatching { compose.onNodeWithTag("alloy-finish:SIL").assertIsSelected(); true }.getOrDefault(false)
            }
            compose.activate("alloy-finish:SIL")
            compose.waitLabelled("finish cleared") { repo.vehicle(v)!!.alloyFinish == null }
        }
    }

    @Test
    fun theCarScreenHasNoAlloyFinishChoice() {
        val v = carWithPhotos("nofinish")
        openCar(v)
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag("alloy-finish:DC")).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag("alloy-finish:SIL")).fetchSemanticsNodes().size)
    }
}
