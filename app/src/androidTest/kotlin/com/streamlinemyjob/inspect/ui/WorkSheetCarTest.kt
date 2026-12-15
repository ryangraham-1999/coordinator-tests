package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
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
 * S7.7 (designs/stage-7-work-sheet-export.md 4.8, 4.8a, build step e): the car screen's Work sheet block. A good and a bad link are pasted, the photos go to a
 * test share sheet (every photo file), the export row carries the link, and the alloy finish changes column I.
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
        scrollTo("vehicle-photo-link")
    }

    private fun scrollTo(tag: String) {
        compose.scrollListTo("vehicle-scroll", tag)
        compose.waitForTag(tag)
    }

    @Test
    fun aGoodLinkIsKeptABadOneRefusedAndTheRowCarriesTheLink() {
        val v = carWithPhotos("link")
        openCar(v)
        for (bad in listOf("ftp://x", "hello")) {
            TestHooks.setClipboard(bad)
            scrollTo("photo-link-paste")
            compose.activate("photo-link-paste")
            compose.waitLabelled("refused $bad") { runCatching { compose.onNodeWithTag("vehicle-sheet-message").assertTextContains("Not a web link"); true }.getOrDefault(false) }
            assertNull(repo.vehicle(v)!!.photoLink)
        }
        TestHooks.setClipboard("https://1drv.ms/f/s!AbCdEf")
        scrollTo("photo-link-paste")
        compose.activate("photo-link-paste")
        compose.waitLabelled("link kept") { repo.vehicle(v)!!.photoLink == "https://1drv.ms/f/s!AbCdEf" }
        compose.onNodeWithTag("vehicle-photo-link").assertTextContains("https://1drv.ms/f/s!AbCdEf", substring = true)
        val row = WorkSheet.buildRow(repo.sheetCar(v)!!, repo.workSheetRules())
        assertEquals("https://1drv.ms/f/s!AbCdEf", row.cells[WorkSheet.PHOTO_LINK_INDEX])
        scrollTo("photo-link-clear")
        compose.activate("photo-link-clear")
        compose.waitLabelled("link cleared") { repo.vehicle(v)!!.photoLink == null }
    }

    @Test
    fun sharePhotosGivesTheShareSheetEveryPhotoFile() {
        val v = carWithPhotos("share")
        TestHooks.recordShare(picks = true)
        openCar(v)
        scrollTo("photo-share")
        compose.activate("photo-share")
        compose.waitLabelled("photos shared") { TestHooks.sharedFiles().size == 3 }
        val names = TestHooks.sharedFiles().map { it.name }
        assertEquals(listOf("ZZ33CCC 01.jpg", "ZZ33CCC 02.jpg", "ZZ33CCC 03.jpg"), names)
        assertTrue(TestHooks.sharedFiles().all { it.length() > 0 })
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
