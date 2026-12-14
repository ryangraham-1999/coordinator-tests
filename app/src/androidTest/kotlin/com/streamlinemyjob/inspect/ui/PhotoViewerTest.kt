package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.click as touchClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Seed
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openMore
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.db
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.util.Random
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.7's viewer and delete-dialog tests (designs/stage-2-camera.md 4.7, section 6): the photo viewer (tap a small photo; swipe through the
 * finding's photos in position order; Delete removes the row and the file and renumbers the rest; the last one goes back to the finding; a
 * missing file shows its own text and can still be deleted) and the three delete dialogs' counts for 0, 1 and several photos. Each scenario
 * runs with the confirmed seed and with a generated seed plus the standard mutation. Items are reached by tag; dialog texts are read from the
 * dialog node, as the stage 1 delete tests do.
 */
@RunWith(AndroidJUnit4::class)
class PhotoViewerTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private enum class Seeds { CONFIRMED, GENERATED }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun both(test: String, body: (Random) -> Unit) {
        for (seeds in Seeds.entries) {
            val random = random("${PhotoViewerTest::class.qualifiedName}.$test.$seeds")
            TestDocumentsProvider.reset(context)
            when (seeds) {
                Seeds.CONFIRMED -> reset()
                Seeds.GENERATED -> {
                    val confirmedNames = (Seed.parse(SeedLoader.bundledSeed(context)) as Seed.Valid).seed.lists.map { it.name }
                    TestHooks.reset(SeedGenerator.generate(random, confirmedNames))
                    Mutation.apply(random, RepositoryAdapter(db()))
                }
            }
            TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
            body(random)
        }
    }

    private fun <T> List<T>.pick(random: Random): T = this[random.nextInt(size)]

    private class Ids(val vehicle: String, val inspection: String, val finding: String)

    private fun makeFinding(random: Random, vehicle: String? = null, inspection: String? = null): Ids {
        val repository = container.repository()
        val v = vehicle ?: (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val i = inspection ?: (repository.addInspection(v, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random).valueId
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        return Ids(v, i, (repository.addFinding(i, area, damage, ActionChoice.NotChosen, null, true) as Ok).value)
    }

    /** Real encoded photos through the repository (the viewer decodes them, so a stand-in JPEG will not do). */
    private fun addRealPhotos(findingId: String, random: Random, n: Int) {
        val repository = container.repository()
        repeat(n) {
            val img = ImageGenerator.smooth(640, 480, random.asKotlinRandom())
            val bitmap = Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888)
            val e = PhotoEncoder.encode(bitmap, 0, repository.stampInfo(findingId)) as PhotoEncoder.Encoded
            assertTrue(repository.addPhoto(findingId, e.bytes, e.width, e.height, e.quality, e.reduced) is Ok)
        }
    }

    private fun ComposeTestRule.openFinding(ids: Ids) {
        click("vehicle-row:${ids.vehicle}")
        click("inspection-row:${ids.inspection}")
        click("finding-row:${ids.finding}")
        waitForTag("photo-take")
    }

    private fun ComposeTestRule.openViewerOn(photoId: String) {
        waitForTag("photo:$photoId")
        activate("photo:$photoId")
        waitForTag("photo-viewer")
        waitForTag("photo-page:$photoId")
    }

    private fun ComposeTestRule.waitUntilText(tag: String, text: String) {
        waitLabelled("$tag to say \"$text\"") { onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun count(tag: String): Int = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun deletingFromTheViewerRemovesTheRowAndFileRenumbersAndTheLastOneGoesBackToTheFinding() = both("delete") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 4)
        val all = container.repository().photosForFinding(ids.finding)
        launch().use {
            compose.openFinding(ids)
            compose.openViewerOn(all[1].id)
            compose.waitUntilText("photo-position", "2 of 4")

            // Cancel deletes nothing.
            compose.openMore("photo-delete"); compose.activate("photo-delete")
            compose.waitForTag("confirm")
            compose.click("cancel")
            compose.waitForNoTag("confirm")
            assertEquals(4, container.repository().photoCount(ids.finding))

            // Delete the second photo: its row and file go, the rest are renumbered, the viewer shows the one that followed it.
            compose.openMore("photo-delete"); compose.activate("photo-delete")
            compose.click("confirm")
            compose.waitLabelled("the row to go") { container.repository().photoCount(ids.finding) == 3 }
            var rest = container.repository().photosForFinding(ids.finding)
            assertEquals(listOf(all[0].id, all[2].id, all[3].id), rest.map { it.id })
            assertEquals(listOf(0, 1, 2), rest.map { it.position })
            compose.waitLabelled("the file to go") { !container.photoFolder.exists(all[1].relPath) } // deleted just after the row's commit
            assertTrue(rest.all { container.photoFolder.exists(it.relPath) })
            compose.waitForTag("photo-page:${all[2].id}")
            compose.waitUntilText("photo-position", "2 of 3")

            // Delete again, then the last page: the viewer steps back to the one before it.
            compose.openMore("photo-delete"); compose.activate("photo-delete"); compose.click("confirm")
            compose.waitLabelled("the second row to go") { container.repository().photoCount(ids.finding) == 2 }
            compose.waitForTag("photo-page:${all[3].id}")
            compose.waitUntilText("photo-position", "2 of 2")
            compose.openMore("photo-delete"); compose.activate("photo-delete"); compose.click("confirm")
            compose.waitLabelled("the third row to go") { container.repository().photoCount(ids.finding) == 1 }
            compose.waitForTag("photo-page:${all[0].id}")
            compose.waitUntilText("photo-position", "1 of 1")
            rest = container.repository().photosForFinding(ids.finding)
            assertEquals(listOf(0), rest.map { it.position })

            // Deleting the only photo goes back to the finding.
            compose.openMore("photo-delete"); compose.activate("photo-delete"); compose.click("confirm")
            compose.waitForTag("photo-take")
            assertEquals(0, container.repository().photoCount(ids.finding))
            assertEquals(0, count("photo-viewer"))
            compose.waitLabelled("the last file to go") { !container.photoFolder.exists(all[0].relPath) }
        }
    }

    @Test
    fun swipingShowsTheFindingsPhotosInPositionOrderFromTheOneOpened() = both("swipe") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 5)
        val all = container.repository().photosForFinding(ids.finding)
        // Reorder first so position order differs from the order they were taken: the last goes to the front.
        assertTrue(container.repository().movePhoto(all[4].id, 0) is Ok)
        val ordered = container.repository().photosForFinding(ids.finding).map { it.id }
        assertEquals(listOf(all[4].id, all[0].id, all[1].id, all[2].id, all[3].id), ordered)
        launch().use {
            compose.openFinding(ids)
            compose.openViewerOn(ordered[0])
            for (i in 1 until ordered.size) {
                compose.onNodeWithTag("photo-viewer").performTouchInput { swipeLeft() }
                compose.waitForTag("photo-page:${ordered[i]}")
                compose.waitUntilText("photo-position", "${i + 1} of 5")
            }
            // And back again.
            for (i in ordered.size - 2 downTo 0) {
                compose.onNodeWithTag("photo-viewer").performTouchInput { swipeRight() }
                compose.waitForTag("photo-page:${ordered[i]}")
                compose.waitUntilText("photo-position", "${i + 1} of 5")
            }
        }
    }

    @Test
    fun aPhotoOpenedFromTheMiddleStartsThereAndAMissingFileShowsItsTextAndCanStillBeDeleted() = both("missing") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 3)
        val all = container.repository().photosForFinding(ids.finding)
        container.photoFolder.delete(all[1].relPath)
        launch().use {
            compose.openFinding(ids)
            compose.waitForTag("photo-missing:${all[1].id}")
            compose.openViewerOn(all[1].id)
            compose.waitUntilText("photo-position", "2 of 3")
            compose.waitForTag("photo-viewer-missing")
            // Delete is still offered, and removes the row (there is no file to remove).
            compose.openMore("photo-delete"); compose.activate("photo-delete"); compose.click("confirm")
            compose.waitLabelled("the row to go") { container.repository().photoCount(ids.finding) == 2 }
            assertEquals(listOf(all[0].id, all[2].id), container.repository().photosForFinding(ids.finding).map { it.id })
            assertEquals(listOf(0, 1), container.repository().photosForFinding(ids.finding).map { it.position })
            compose.waitForTag("photo-page:${all[2].id}")
            assertEquals(0, count("photo-viewer-missing"))
            assertTrue(container.photoFolder.exists(all[0].relPath) && container.photoFolder.exists(all[2].relPath))
        }
    }

    @Test
    fun aFingerTapOnASmallPhotoOpensTheViewerOnIt() = both("tap") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 3)
        val all = container.repository().photosForFinding(ids.finding)
        launch().use {
            compose.openFinding(ids)
            compose.waitForTag("photo:${all[0].id}")
            compose.onNodeWithTag("photo-take").performScrollTo()
            // A real touch (down, up, no long press), not the semantic click the other tests use.
            compose.onNodeWithTag("photo:${all[0].id}").performTouchInput { touchClick() }
            compose.waitForTag("photo-viewer")
            compose.waitForTag("photo-page:${all[0].id}")
        }
    }

    private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

    /** Expected words, written out here on their own (4.7, C8), not taken from the app's helper. */
    private fun vehicleText(i: Int, f: Int, p: Int) =
        if (p == 0) "This deletes ${plural(i, "inspection", "inspections")} and ${plural(f, "finding", "findings")}."
        else "This deletes ${plural(i, "inspection", "inspections")}, ${plural(f, "finding", "findings")} and ${plural(p, "photo", "photos")}."

    private fun inspectionText(f: Int, p: Int) =
        if (p == 0) "This deletes ${plural(f, "finding", "findings")}." else "This deletes ${plural(f, "finding", "findings")} and ${plural(p, "photo", "photos")}."

    private fun ComposeTestRule.assertDeleteText(expected: String) {
        waitForTag("confirm")
        onNode(isDialog()).assert(hasAnyDescendant(hasTestTag("delete-text") and hasText(expected)))
        assertEquals("only the expected words", 1, count("delete-text"))
        onNodeWithTag("delete-text").assertTextEquals(expected)
        click("cancel")
        waitForNoTag("confirm")
    }

    @Test
    fun theThreeDeleteDialogsSayHowManyPhotosGoForZeroOneAndSeveral() = both("dialogs") { random ->
        val repository = container.repository()
        for (photos in listOf(0, 1, 2 + random.nextInt(4))) {
            // A vehicle with 1 to 3 inspections of 1 to 3 findings each; the photos are put on random findings.
            val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
            val inspectionIds = List(1 + random.nextInt(3)) { k ->
                (repository.addInspection(vehicle, "0${k + 1}/10/2026", "${1000 * (k + 1)}") as Ok).value
            }
            val findingsOf = inspectionIds.associateWith { i -> List(1 + random.nextInt(3)) { makeFinding(random, vehicle, i).finding } }
            val everyFinding = findingsOf.values.flatten()
            val photosOf = everyFinding.associateWith { 0 }.toMutableMap()
            repeat(photos) { photosOf.merge(everyFinding.pick(random), 1, Int::plus) }
            for ((finding, n) in photosOf) addRealPhotos(finding, random, n)
            launch().use { scenario ->
                // The vehicle's dialog.
                compose.click("vehicle-row:$vehicle")
                compose.openMore("vehicle-delete"); compose.click("vehicle-delete")
                compose.assertDeleteText(vehicleText(inspectionIds.size, everyFinding.size, photos))
                // One inspection's dialog (the first), then one finding's (the first of it).
                val inspection = inspectionIds.first()
                val inspectionFindings = findingsOf.getValue(inspection)
                compose.click("inspection-row:$inspection")
                compose.openMore("inspection-delete"); compose.click("inspection-delete")
                compose.assertDeleteText(inspectionText(inspectionFindings.size, inspectionFindings.sumOf { photosOf.getValue(it) }))
                val finding = inspectionFindings.first()
                // The list is lazy (the drawing is its first item): scroll to the row first.
                compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasTestTag("finding-row:$finding"))
                compose.click("finding-row:$finding")
                compose.waitForTag("photo-take")
                compose.openMore("finding-delete"); compose.click("finding-delete")
                val own = photosOf.getValue(finding)
                compose.waitForTag("confirm")
                compose.onNode(isDialog()).assert(hasAnyDescendant(hasText("Delete this finding?")))
                if (own == 0) {
                    assertEquals("no photo clause", 0, count("delete-text"))
                } else {
                    compose.onNodeWithTag("delete-text").assertTextEquals(if (own == 1) "This deletes 1 photo." else "This deletes $own photos.")
                }
                compose.click("cancel")
                compose.waitForNoTag("confirm")
                assertEquals("nothing deleted by any Cancel", everyFinding.size, inspectionIds.sumOf { repository.findingsForInspection(it).size })
                assertEquals(photos, everyFinding.sumOf { repository.photoCount(it) })
            }
        }
    }
}
