package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Seed
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.photo.FakeShot
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.testdata.SeedGenerator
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.6's camera tests (designs/stage-2-camera.md 4.7, 4.9, section 6): photos through the camera screen with the fake camera source,
 * saved to the photo folder (a `TestDocumentsProvider` tree), stamped, in order, kept across a reopen; reordering by press-hold-drag;
 * missing files; "Take photo" on a new finding (saved first, same-area question); permission refused; low space; the Inspection screen's
 * photo count. Each scenario runs with the confirmed seed and with a generated seed plus the standard mutation. Items are reached by tag.
 */
@RunWith(AndroidJUnit4::class)
class PhotoAttachTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private enum class Seeds { CONFIRMED, GENERATED }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun both(test: String, body: (Random) -> Unit) {
        for (seeds in Seeds.entries) {
            val random = random("${PhotoAttachTest::class.qualifiedName}.$test.$seeds")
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
            TestHooks.setCameraPermission(true)
            body(random)
        }
    }

    private fun <T> List<T>.pick(random: Random): T = this[random.nextInt(size)]

    /** Generated pictures for the fake camera: smooth ones (the stamp check needs an even picture), one busy, with turns. */
    private fun shots(random: Random, count: Int): List<ImageGenerator.Image> =
        List(count) { i -> if (i % 7 == 3) ImageGenerator.busy(1280, 960, random.asKotlinRandom()) else ImageGenerator.smooth(if (i % 2 == 0) 2048 else 1280, if (i % 2 == 0) 1536 else 960, random.asKotlinRandom()) }

    private fun useCamera(images: List<ImageGenerator.Image>, rotations: List<Int> = listOf(0, 90, 270, 180)) {
        TestHooks.useFakeCamera(images.mapIndexed { i, it -> FakeShot(it.width, it.height, it.pixels, rotations[i % rotations.size]) })
    }

    private class Ids(val vehicle: String, val inspection: String, val finding: String, val area: String)

    /** A vehicle, an inspection and one finding through the repository. */
    private fun makeFinding(random: Random, areaValue: String? = null): Ids {
        val repository = container.repository()
        val reg = RegGenerator(random).next().typed
        val vehicle = (repository.addVehicle(reg) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = areaValue ?: repository.offeredValues(Role.AREA).pick(random).valueId
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        return Ids(vehicle, inspection, finding, area)
    }

    private fun ComposeTestRule.openFinding(ids: Ids) {
        click("vehicle-row:${ids.vehicle}")
        click("inspection-row:${ids.inspection}")
        click("finding-row:${ids.finding}")
        waitForTag("photo-take")
    }

    private fun ComposeTestRule.waitUntilText(tag: String, text: String) {
        waitLabelled("$tag to say \"$text\"") { onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun count(tag: String): Int = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    private fun brightness(c: Int): Int = (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3

    private fun rows(b: Bitmap, from: Int, to: Int): IntArray {
        val out = IntArray(b.width * (to - from))
        b.getPixels(out, 0, b.width, 0, from, b.width, to - from)
        return out
    }

    /** Reads a saved photo from the folder: it must exist, open, be under the cap, within the size rule and stamped. */
    private fun assertSavedPhoto(photo: com.streamlinemyjob.inspect.data.Photo, source: ImageGenerator.Image, rotation: Int, smoothSource: Boolean) {
        val folder = container.photoFolder
        assertTrue("${photo.relPath} exists", folder.exists(photo.relPath))
        val bytes = folder.open(photo.relPath).use { it.readBytes() }
        assertEquals(photo.bytes, bytes.size)
        assertTrue("${photo.relPath} is ${bytes.size} bytes", bytes.size <= 1_000_000)
        val img = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("${photo.relPath} must open")
        assertEquals(photo.width to photo.height, img.width to img.height)
        assertTrue("long side", maxOf(img.width, img.height) <= 2000)
        // Upright: a shot turned 90 or 270 degrees is taller than wide when its source was wider than tall.
        assertEquals("orientation of rotation $rotation", rotation % 180 == 0, img.width > img.height)
        if (smoothSource) {
            // The same picture encoded without a stamp: the bottom strip must be darker and hold white text pixels.
            val src = Bitmap.createBitmap(source.pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
            val plain = PhotoEncoder.encode(src, rotation, null) as PhotoEncoder.Encoded
            val p = BitmapFactory.decodeByteArray(plain.bytes, 0, plain.bytes.size)
            val band = com.streamlinemyjob.inspect.core.Photos.stampBandHeight(minOf(img.width, img.height))
            val top = img.height - band
            val stamped = rows(img, top, img.height)
            val unstamped = rows(p, top, p.height)
            val darker = unstamped.map { brightness(it) }.average() - stamped.map { brightness(it) }.average()
            assertTrue("strip of ${photo.relPath} darker by $darker", darker >= 40)
            assertTrue("strip holds white text", stamped.any { (it and 0xFF) >= 240 && ((it shr 8) and 0xFF) >= 240 && ((it shr 16) and 0xFF) >= 240 })
        }
    }

    private fun shoot(times: Int, startingAt: Int) {
        for (i in 1..times) {
            compose.waitForNoTag("camera-saving")
            compose.activate("camera-shutter")
            val n = startingAt + i
            compose.waitUntilText("camera-count", if (n == 1) "1 photo" else "$n photos")
        }
    }

    private fun photosThrough(n: Int, test: String) = both("$test.$n") { random ->
        val ids = makeFinding(random)
        val images = shots(random, 5)
        val rotations = listOf(0, 90, 270, 180)
        useCamera(images, rotations)
        launch().use {
            compose.openFinding(ids)
            assertEquals(0, count("photo-count"))
            compose.activate("photo-take")
            compose.waitForTag("camera-shutter")
            shoot(n, 0)
            val saved = container.repository().photosForFinding(ids.finding)
            assertEquals(n, saved.size)
            assertEquals((0 until n).toList(), saved.map { it.position })
            saved.forEachIndexed { i, photo ->
                val source = i % images.size
                assertSavedPhoto(photo, images[source], rotations[source % rotations.size], smoothSource = source % 7 != 3)
            }
            if (n == 20) {
                // The 21st: the shutter is off with the limit's text, and the Repository refuses it too.
                compose.waitForTag("camera-limit")
                compose.onNodeWithTag("camera-shutter").assertIsNotEnabled()
                val jpeg = container.photoFolder.open(saved[0].relPath).use { it.readBytes() }
                val refused = container.repository().addPhoto(ids.finding, jpeg, saved[0].width, saved[0].height, saved[0].quality, saved[0].reduced)
                assertEquals(RepoCodes.PHOTO_LIMIT, (refused as Refused).code)
                assertEquals(20, container.repository().photoCount(ids.finding))
            }
            // Back on the finding: the strip shows them in order and says how many.
            compose.click("camera-done")
            compose.waitForTag("photo-count")
            compose.waitUntilText("photo-count", if (n == 1) "1 photo" else "$n photos")
            compose.waitLabelled("$n photos in the strip") { compose.onAllNodes(hasTestTag("photo-strip")).fetchSemanticsNodes().isNotEmpty() }
            saved.forEach { compose.waitForTag("photo:${it.id}") }
            val xs = saved.map { compose.onNodeWithTag("photo:${it.id}").fetchSemanticsNode().positionInRoot.x }
            if (n <= 4) assertEquals("strip order", xs.sorted(), xs) // later ones are scrolled off screen when many
            // They are still there after the database is closed and opened again, and so are the files.
            TestHooks.reopen()
            assertEquals(saved.map { it.id }, container.repository().photosForFinding(ids.finding).map { it.id })
            saved.forEach { assertTrue(container.photoFolder.exists(it.relPath)) }
        }
    }

    @Test
    fun onePhotoThroughTheCameraIsSavedStampedAndShown() = photosThrough(1, "one")

    @Test
    fun fivePhotosThroughTheCameraAreSavedStampedInOrderAndKept() = photosThrough(5, "five")

    @Test
    fun twentyPhotosFillAFindingAndTheTwentyFirstIsRefused() = photosThrough(20, "twenty")

    /** Real encoded photos through the repository (the strip decodes them, so a fake JPEG will not do). */
    private fun addRealPhotos(findingId: String, random: Random, n: Int) {
        val repository = container.repository()
        repeat(n) {
            val img = ImageGenerator.smooth(640, 480, random.asKotlinRandom())
            val bitmap = Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888)
            val e = PhotoEncoder.encode(bitmap, 0, repository.stampInfo(findingId)) as PhotoEncoder.Encoded
            assertTrue(repository.addPhoto(findingId, e.bytes, e.width, e.height, e.quality, e.reduced) is Ok)
        }
    }

    @Test
    fun movingAPhotoLaterReordersAndTheOrderSurvivesAReopen() = both("drag") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 4)
        val before = container.repository().photosForFinding(ids.finding).map { it.id }
        launch().use {
            compose.openFinding(ids)
            before.forEach { compose.waitForTag("photo:$it") }
            // Touch input is injected at the node's place on the screen, so the strip must be scrolled into view first. The strip is
            // itself a scroller, so scrolling to one of its photos would not move the screen; "Take photo" just below it does.
            // The strip's "Move later" action (the same call as the finger drag): A B C D -> B A C D -> B C A D. The finger gesture itself
            // hung the phone test harness (see DECISION-S2.6-drag-test.md), so it is exercised by hand on the phone.
            // The move is saved in the background and the strip redrawn after it, so each step waits for the saved order and the redrawn strip.
            listOf(listOf(before[1], before[0], before[2], before[3]), listOf(before[1], before[2], before[0], before[3])).forEach { step ->
                val node = compose.onNodeWithTag("photo:${before[0]}").fetchSemanticsNode()
                val action = node.config[SemanticsActions.CustomActions].first { it.label == "Move later" }
                compose.runOnUiThread { action.action() }
                compose.waitLabelled("the order after this move") { container.repository().photosForFinding(ids.finding).map { it.id } == step }
                // ... and for the strip itself to show that order (left to right), which lags the saved order.
                compose.waitLabelled("the strip showing this order") {
                    step.sortedBy { compose.onNodeWithTag("photo:$it").fetchSemanticsNode().positionInRoot.x } == step
                }
                compose.waitForIdle()
            }
            val expected = listOf(before[1], before[2], before[0], before[3])
            try {
                compose.waitLabelled("the new order") { container.repository().photosForFinding(ids.finding).map { it.id } == expected }
            } catch (e: AssertionError) {
                val now = container.repository().photosForFinding(ids.finding).map { before.indexOf(it.id) }
                val errors = compose.onAllNodes(hasTestTag("error")).fetchSemanticsNodes().size
                throw AssertionError("order is now $now (wanted [1, 2, 0, 3]); error nodes $errors")
            }
            TestHooks.reopen()
            assertEquals(expected, container.repository().photosForFinding(ids.finding).map { it.id })
            assertEquals(listOf(0, 1, 2, 3), container.repository().photosForFinding(ids.finding).map { it.position })
        }
    }

    @Test
    fun aFileDeletedBehindTheAppsBackShowsAsMissing() = both("missing") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 2)
        val photos = container.repository().photosForFinding(ids.finding)
        container.photoFolder.delete(photos[1].relPath)
        launch().use {
            compose.openFinding(ids)
            compose.waitForTag("photo-missing:${photos[1].id}")
            assertEquals(0, count("photo-missing:${photos[0].id}"))
            compose.waitForTag("photo:${photos[0].id}")
        }
    }

    /**
     * S4.8b: "Take photo" on a new finding waits for the area only. The finding is saved first with no damage type ("Damage not picked
     * yet") and the photo is stamped without one; once the damage type is picked and saved, ` · <damage>` is added to the end of the
     * stamp: the strip left of where the old text ended is unchanged and new white text appears right of it.
     */
    @Test
    fun takePhotoOnANewFindingNeedsOnlyTheAreaAndSaveAddsTheDamageToTheLabel() = both("new") { random ->
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random)
        val damage = repository.offeredValues(Role.DAMAGE).pick(random)
        // Smooth pictures only, with no turn, so the strip can be compared before and after.
        useCamera(List(2) { ImageGenerator.smooth(2048, 1536, random.asKotlinRandom()) }, listOf(0))
        launch().use {
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-add")
            compose.waitForTag("photo-take")
            compose.onNodeWithTag("photo-take").assertIsNotEnabled()
            compose.waitForTag("photo-needs")
            compose.activate("area-list-tab:${area.listId}")
            compose.activate("value:${area.valueId}")
            compose.onNodeWithTag("photo-take").assertIsEnabled() // the damage type is not needed for photos
            assertEquals(0, count("photo-needs"))
            assertEquals(0, repository.findingsForInspection(inspection).size)
            compose.activate("photo-take")
            compose.waitForTag("camera-shutter")
            // Saved before the camera opened, with no damage type yet.
            val finding = repository.findingsForInspection(inspection).single()
            assertEquals(area.valueId, finding.areaValueId)
            assertEquals(null, finding.damageValueId)
            shoot(1, 0)
            val before = repository.photosForFinding(finding.id).single()
            assertEquals(null, before.stampDamageId)
            val end = before.stampEndPx ?: error("the stamp's end is kept")
            val oldBytes = container.photoFolder.open(before.relPath).use { it.readBytes() }
            compose.click("camera-done")
            // The editor is now that finding's edit screen.
            compose.waitForTag("top-more")
            compose.waitForTag("photo:${before.id}")
            // Save without a damage type is still refused.
            compose.click("save")
            compose.waitLabelled("the damage type is asked for") { compose.onAllNodes(hasText("Pick a damage type.")).fetchSemanticsNodes().isNotEmpty() }
            compose.activate("value:${damage.valueId}")
            compose.click("save")
            compose.waitForTag("finding-add")
            val after = repository.photosForFinding(finding.id).single()
            assertEquals(damage.valueId, after.stampDamageId)
            assertEquals(before.id, after.id)
            assertTrue("the old file is gone", !container.photoFolder.exists(before.relPath) || before.relPath == after.relPath)
            assertEquals("the damage section starts where it did", end, after.stampEndPx)
            val old = BitmapFactory.decodeByteArray(oldBytes, 0, oldBytes.size)
            val bytes = container.photoFolder.open(after.relPath).use { it.readBytes() }
            assertEquals(after.bytes, bytes.size)
            val img = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(old.width to old.height, img.width to img.height)
            val band = com.streamlinemyjob.inspect.core.Photos.stampBandHeight(minOf(img.width, img.height))
            fun white(c: Int) = (c and 0xFF) >= 240 && ((c shr 8) and 0xFF) >= 240 && ((c shr 16) and 0xFF) >= 240
            var oldWhiteRight = 0
            var newWhiteRight = 0
            var diffLeft = 0L
            var nLeft = 0
            for (y in img.height - band until img.height) for (x in 0 until img.width) {
                val n = img.getPixel(x, y)
                val o = old.getPixel(x, y)
                if (x > end + 2) {
                    if (white(o)) oldWhiteRight++
                    if (white(n)) newWhiteRight++
                } else if (x < end - 2) {
                    diffLeft += Math.abs(brightness(n) - brightness(o))
                    nLeft++
                }
            }
            assertEquals("no text right of the old end before", 0, oldWhiteRight)
            // A long area name can fill the label to the padding: then not even `…` fits after it and the damage is not shown (the
            // damage is cut first, design S4.8b). Seen at device seed 16#33e9305c11f68ff6: a 40-character generated area name left 3 px.
            val pad = com.streamlinemyjob.inspect.core.Photos.stampPadding(band)
            val font = before.stampFontPx ?: error("the stamp's font size is kept")
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.SANS_SERIF
                textSize = font.toFloat()
            }
            val shown = com.streamlinemyjob.inspect.core.Photos.cutToFit(com.streamlinemyjob.inspect.core.Photos.SEP + damage.name, (img.width - pad - end).toFloat()) { paint.measureText(it) }
            if (shown.isEmpty()) {
                assertEquals("no room after the area name: nothing is added", 0, newWhiteRight)
            } else {
                assertTrue("the damage is written right of the old end ($newWhiteRight white pixels)", newWhiteRight > 0)
            }
            val mad = diffLeft.toDouble() / nLeft
            assertTrue("the old part of the label is unchanged (differs by $mad)", mad < 6)
            // S4.8c: the damage type changed later: only the damage section is drawn again, with the new one.
            val other = repository.offeredValues(Role.DAMAGE).firstOrNull { it.valueId != damage.valueId }
            if (other != null) {
                compose.click("finding-row:${finding.id}")
                compose.waitForTag("photo:${after.id}")
                compose.activate("value:${other.valueId}")
                compose.click("save")
                compose.waitForTag("finding-add")
                val changed = repository.photosForFinding(finding.id).single()
                assertEquals(other.valueId, changed.stampDamageId)
                assertEquals(end, changed.stampEndPx)
                assertTrue("the file was replaced", changed.relPath != after.relPath && !container.photoFolder.exists(after.relPath))
                val again = container.photoFolder.open(changed.relPath).use { BitmapFactory.decodeStream(it) }
                var left = 0L
                var n = 0
                for (y in again.height - band until again.height) for (x in 0 until end - 2) {
                    left += Math.abs(brightness(again.getPixel(x, y)) - brightness(img.getPixel(x, y))); n++
                }
                assertTrue("left of the damage section unchanged (differs by ${left.toDouble() / n})", left.toDouble() / n < 6)
            }
        }
    }

    @Test
    fun takePhotoOnANewFindingInAnAreaThatHasOneAsksTheSameAreaQuestionFirst() = both("same-area") { random ->
        val ids = makeFinding(random)
        val repository = container.repository()
        val damage = repository.offeredValues(Role.DAMAGE).pick(random)
        useCamera(shots(random, 2))
        launch().use {
            compose.click("vehicle-row:${ids.vehicle}")
            compose.click("inspection-row:${ids.inspection}")
            compose.click("finding-add")
            compose.waitForTag("photo-take")
            val list = repository.offeredValues(Role.AREA).first { it.valueId == ids.area }
            compose.activate("area-list-tab:${list.listId}")
            compose.activate("value:${list.valueId}")
            compose.activate("value:${damage.valueId}")
            compose.activate("photo-take")
            compose.waitForTag("warning-dialog")
            assertEquals(0, count("camera-shutter"))
            assertEquals(1, repository.findingsForInspection(ids.inspection).size) // nothing saved yet
            compose.click("confirm")
            compose.waitForTag("camera-shutter")
            assertEquals(2, repository.findingsForInspection(ids.inspection).size)
        }
    }

    @Test
    fun withThePermissionRefusedTheCameraSaysSoAndNothingIsSaved() = both("denied") { random ->
        val ids = makeFinding(random)
        useCamera(shots(random, 1))
        TestHooks.setCameraPermission(false)
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-take")
            compose.waitForTag("camera-denied")
            compose.waitForTag("camera-open-settings")
            assertEquals(0, count("camera-shutter"))
            assertEquals(0, container.repository().photoCount(ids.finding))
            assertEquals(0, container.photoFolder.list().count { !it.relPath.endsWith(".nomedia") && !it.relPath.endsWith(".coordinator-test") })
        }
    }

    @Test
    fun belowHalfAGigabyteFreeTheCameraWarnsAndStillTakesTheShot() = both("low-space") { random ->
        val ids = makeFinding(random)
        useCamera(shots(random, 2))
        TestHooks.setFreeBytes(499_999_999)
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-take")
            compose.waitForTag("camera-low-space")
            shoot(1, 0)
            assertEquals(1, container.repository().photoCount(ids.finding))
            compose.click("camera-done")
            compose.waitForNoTag("camera-low-space")
            TestHooks.setFreeBytes(500_000_000)
            compose.activate("photo-take")
            compose.waitForTag("camera-shutter")
            assertEquals(0, count("camera-low-space"))
            shoot(1, 1)
            assertEquals(2, container.repository().photoCount(ids.finding))
        }
    }

    @Test
    fun theInspectionScreenCountsPhotosOnExactlyTheFindingsThatHaveThem() = both("counts") { random ->
        val repository = container.repository()
        val ids = makeFinding(random)
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        val areas = repository.offeredValues(Role.AREA).filter { it.valueId != ids.area }.shuffled(random).take(2)
        val others = areas.map { (repository.addFinding(ids.inspection, it.valueId, damage, ActionChoice.NoAction, null, true) as Ok).value }
        addRealPhotos(ids.finding, random, 3)
        addRealPhotos(others[1], random, 1)
        launch().use {
            compose.click("vehicle-row:${ids.vehicle}")
            compose.click("inspection-row:${ids.inspection}")
            // The list is lazy (the drawing is its first item): scroll to each row, then look for its mark (a row merges its children, so
            // the mark is looked up in the unmerged tree).
            val expected = mapOf(ids.finding to 3, others[0] to 0, others[1] to 1)
            for ((id, n) in expected) {
                compose.waitForTag("finding-add")
                // The bottom button shows before the screen has read its data; the drawing (the list's first item) shows only after.
                compose.waitForTag("car-drawing")
                compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("finding-row:$id"))
                compose.waitForTag("finding-row:$id")
                val marks = compose.onAllNodes(hasTestTag("finding-photos:$id"), useUnmergedTree = true).fetchSemanticsNodes()
                assertEquals("mark on $id", if (n == 0) 0 else 1, marks.size)
                if (n > 0) {
                    val shown = compose.onNodeWithTag("finding-photos:$id", useUnmergedTree = true).fetchSemanticsNode()
                        .config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                    assertTrue("mark on $id says \"$shown\", expected $n photos (db says ${container.repository().photoCount(id)})", shown?.endsWith(" $n") == true)
                }
            }
            // The drawing shows no photo mark: the finding editor has the strip and the count, and no `finding-photos` mark.
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("finding-row:${ids.finding}"))
            compose.click("finding-row:${ids.finding}")
            compose.waitForTag("photo-count")
            assertEquals(0, compose.onAllNodes(SemanticsMatcher("finding-photos") { n ->
                n.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("finding-photos:") == true
            }).fetchSemanticsNodes().size)
        }
    }
}
