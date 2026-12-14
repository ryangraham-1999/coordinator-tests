package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.photo.HintStore
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.back
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.util.Random
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The line under the photo strip that says photos can be moved ("Hold a photo to move it"): shown the first three times a finding with
 * two or more photos is opened, never with fewer, and no more once a photo has been moved. Items are reached by tag.
 */
@RunWith(AndroidJUnit4::class)
class PhotoHintTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Ids(val vehicle: String, val inspection: String, val finding: String)

    private fun setUp(random: Random, photos: Int): Ids {
        TestDocumentsProvider.reset(context)
        reset()
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA)[0].valueId
        val damage = repository.offeredValues(Role.DAMAGE)[0].valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        repeat(photos) {
            val img = ImageGenerator.smooth(640, 480, random.asKotlinRandom())
            val bitmap = android.graphics.Bitmap.createBitmap(img.pixels, img.width, img.height, android.graphics.Bitmap.Config.ARGB_8888)
            val e = PhotoEncoder.encode(bitmap, 0, repository.stampInfo(finding)) as PhotoEncoder.Encoded
            check(repository.addPhoto(finding, e.bytes, e.width, e.height, e.quality, e.reduced) is Ok)
        }
        return Ids(vehicle, inspection, finding)
    }

    private fun hintCount() = compose.onAllNodes(hasTestTag("photo-hint")).fetchSemanticsNodes().size

    @Test
    fun theHintShowsTheFirstThreeTimesAFindingWithTwoPhotosIsOpenedAndNotAfter() {
        val ids = setUp(random("${PhotoHintTest::class.qualifiedName}.three"), photos = 2)
        launch().use { scenario ->
            compose.click("vehicle-row:${ids.vehicle}")
            compose.click("inspection-row:${ids.inspection}")
            for (time in 1..HintStore.SHOW_TIMES) {
                compose.click("finding-row:${ids.finding}")
                compose.waitForTag("photo-hint")
                assertEquals(1, hintCount())
                assertEquals(time, container.hints.shownCount(HintStore.MOVE_PHOTO))
                back(scenario)
                compose.waitForTag("finding-add")
            }
            // The fourth time: the photos are there, the line is not, and nothing is counted.
            compose.click("finding-row:${ids.finding}")
            compose.waitForTag("photo-strip")
            compose.waitForTag("photo-take")
            assertEquals(0, hintCount())
            assertEquals(HintStore.SHOW_TIMES, container.hints.shownCount(HintStore.MOVE_PHOTO))
        }
    }

    @Test
    fun withOnePhotoThereIsNothingToMoveSoNoHintAndNothingCounted() {
        val ids = setUp(random("${PhotoHintTest::class.qualifiedName}.one"), photos = 1)
        launch().use {
            compose.click("vehicle-row:${ids.vehicle}")
            compose.click("inspection-row:${ids.inspection}")
            compose.click("finding-row:${ids.finding}")
            compose.waitForTag("photo-strip")
            compose.waitForTag("photo-take")
            assertEquals(0, hintCount())
            assertEquals(0, container.hints.shownCount(HintStore.MOVE_PHOTO))
        }
    }

    @Test
    fun movingAPhotoEndsTheHint() {
        val ids = setUp(random("${PhotoHintTest::class.qualifiedName}.moved"), photos = 3)
        launch().use { scenario ->
            compose.click("vehicle-row:${ids.vehicle}")
            compose.click("inspection-row:${ids.inspection}")
            compose.click("finding-row:${ids.finding}")
            compose.waitForTag("photo-hint")
            val first = container.repository().photosForFinding(ids.finding)[0].id
            val node = compose.onNodeWithTagFetch("photo:$first")
            val action = node.config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].first { it.label == "Move later" }
            compose.runOnUiThread { action.action() }
            compose.waitLabelled("the hint to be done with") { container.hints.shownCount(HintStore.MOVE_PHOTO) == HintStore.SHOW_TIMES }
            back(scenario)
            compose.waitForTag("finding-add")
            compose.click("finding-row:${ids.finding}")
            compose.waitForTag("photo-strip")
            compose.waitForTag("photo-take")
            assertEquals(0, hintCount())
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onNodeWithTagFetch(tag: String) =
        onNode(hasTestTag(tag)).fetchSemanticsNode()
}
