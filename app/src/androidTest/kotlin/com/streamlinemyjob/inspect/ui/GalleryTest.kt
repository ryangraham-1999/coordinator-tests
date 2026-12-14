package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Seed
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Photo
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.photo.TestImageProvider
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
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.8's gallery tests (designs/stage-2-camera.md 4.7a, section 6): the system picker is not driven. The tests give "Add from gallery" the
 * `Uri`s the picker would return (`TestHooks.useGalleryPicks`), served by the debug build's `TestImageProvider`, and the real code
 * under test (`ImageDecoder`, stamp, encode, `addPhoto`) does the rest. Each scenario runs with the confirmed seed and with a generated
 * seed plus the standard mutation. Items are reached by tag.
 */
@RunWith(AndroidJUnit4::class)
class GalleryTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private enum class Seeds { CONFIRMED, GENERATED }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun both(test: String, body: (Random) -> Unit) {
        for (seeds in Seeds.entries) {
            val random = random("${GalleryTest::class.qualifiedName}.$test.$seeds")
            TestDocumentsProvider.reset(context)
            TestImageProvider.reset(context)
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

    private fun makeFinding(random: Random): Ids {
        val repository = container.repository()
        val reg = RegGenerator(random).next().typed
        val vehicle = (repository.addVehicle(reg) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random).valueId
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        return Ids(vehicle, inspection, finding)
    }

    private fun ComposeTestRule.openFinding(ids: Ids) {
        click("vehicle-row:${ids.vehicle}")
        click("inspection-row:${ids.inspection}")
        click("finding-row:${ids.finding}")
        waitForTag("photo-gallery")
    }

    private fun ComposeTestRule.waitUntilText(tag: String, text: String) {
        waitLabelled("$tag to say \"$text\"") { onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun bitmap(img: ImageGenerator.Image): Bitmap = Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888)

    /** The generated picture as a JPEG file the provider serves (a gallery photo as the phone would hold it). */
    private fun serve(name: String, img: ImageGenerator.Image, quality: Int = 95): Uri {
        val out = ByteArrayOutputStream()
        check(bitmap(img).compress(Bitmap.CompressFormat.JPEG, quality, out))
        return TestImageProvider.put(context, name, out.toByteArray())
    }

    private fun mean(b: Bitmap, from: Int, to: Int): Double {
        val px = IntArray(b.width * (to - from))
        b.getPixels(px, 0, b.width, 0, from, b.width, to - from)
        return px.map { (((it shr 16) and 0xFF) + ((it shr 8) and 0xFF) + (it and 0xFF)) / 3.0 }.average()
    }

    private fun stripMean(b: Bitmap): Double =
        mean(b, b.height - Photos.stampBandHeight(minOf(b.width, b.height)), b.height)

    /** A saved photo must open, be under the cap, within the size rule, stamped (its strip is much darker than the same picture unstamped) and hold no EXIF. */
    private fun assertStoredPhoto(photo: Photo, source: ImageGenerator.Image, turn: Int) {
        val bytes = container.photoFolder.open(photo.relPath).use { it.readBytes() }
        assertEquals(photo.bytes, bytes.size)
        assertTrue("${photo.relPath} is ${bytes.size} bytes", bytes.size <= 1_000_000)
        val stored = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("${photo.relPath} must open")
        assertEquals(photo.width to photo.height, stored.width to stored.height)
        assertTrue("long side ${maxOf(stored.width, stored.height)}", maxOf(stored.width, stored.height) <= 2000)
        val plain = PhotoEncoder.encode(bitmap(source), turn, null) as PhotoEncoder.Encoded
        val reference = BitmapFactory.decodeByteArray(plain.bytes, 0, plain.bytes.size)
        val stamped = stripMean(stored)
        val unstamped = stripMean(reference)
        assertTrue("strip of ${photo.relPath}: $stamped against $unstamped unstamped", stamped <= unstamped * 0.8)
        assertNoExif(photo.relPath, bytes)
    }

    /** Walks the JPEG's segments up to the picture data and says where an APP1 segment (0xFFE1, where EXIF lives) is, or null. */
    private fun exifSegmentAt(bytes: ByteArray): Int? {
        var at = 2
        while (at + 4 <= bytes.size && bytes[at] == 0xFF.toByte()) {
            val marker = bytes[at + 1].toInt() and 0xFF
            if (marker == 0xDA) return null // start of the picture data: no more headers
            if (marker == 0xE1) return at
            at += 2 + (((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF))
        }
        return null
    }

    private fun assertNoExif(name: String, bytes: ByteArray) {
        assertTrue("$name must start FF D8", bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())
        assertNull("$name must hold no EXIF", exifSegmentAt(bytes))
    }

    private fun addRealPhotos(findingId: String, random: Random, n: Int) {
        val repository = container.repository()
        repeat(n) {
            val e = PhotoEncoder.encode(bitmap(ImageGenerator.smooth(640, 480, random.asKotlinRandom())), 0, repository.stampInfo(findingId)) as PhotoEncoder.Encoded
            assertTrue(repository.addPhoto(findingId, e.bytes, e.width, e.height, e.quality, e.reduced) is Ok)
        }
    }

    @Test
    fun threeImagesAreSavedUnderTheCapStampedUprightAndWithNoExif() = both("three") { random ->
        val ids = makeFinding(random)
        val busy = ImageGenerator.busy(4032, 3024, random.asKotlinRandom())
        val smooth = ImageGenerator.smooth(1280, 960, random.asKotlinRandom())
        val marker = ImageGenerator.marker(64, 48)
        val uris = listOf(serve("busy.jpg", busy), serve("smooth.jpg", smooth), serve("marker.jpg", marker, quality = 100))
        // The marker's JPEG says "turn 90 degrees clockwise" (EXIF orientation 6): ImageDecoder must apply it.
        ExifInterface(TestImageProvider.file(context, "marker.jpg").absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        // The check below can see EXIF: the source file has it.
        assertTrue("the marker source must carry EXIF", exifSegmentAt(TestImageProvider.file(context, "marker.jpg").readBytes()) != null)
        TestHooks.useGalleryPicks(uris)
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-gallery")
            compose.waitUntilText("photo-count", "3 photos")
            compose.waitForNoTag("gallery-saving")
            assertEquals(0, compose.onAllNodes(hasTestTag("error")).fetchSemanticsNodes().size)
            val saved = container.repository().photosForFinding(ids.finding)
            assertEquals(listOf(0, 1, 2), saved.map { it.position })
            assertStoredPhoto(saved[0], busy, 0)
            assertStoredPhoto(saved[1], smooth, 0)
            assertStoredPhoto(saved[2], marker, 90)
            // The marker is upright: 64 x 48 turned 90 degrees clockwise is 48 x 64, and its red pixel (0, 0) is now at (47, 0).
            assertEquals(48 to 64, saved[2].width to saved[2].height)
            val bytes = container.photoFolder.open(saved[2].relPath).use { it.readBytes() }
            val img = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            var best = 0
            var bx = 0
            var by = 0
            for (y in 0 until img.height - Photos.stampBandHeight(48)) for (x in 0 until img.width) {
                val c = img.getPixel(x, y)
                val red = ((c shr 16) and 0xFF) - (((c shr 8) and 0xFF) + (c and 0xFF)) / 2
                if (red > best) { best = red; bx = x; by = y }
            }
            assertTrue("red strength $best", best >= 3) // one pixel, through two JPEG passes and chroma subsampling at 64 x 48: 5 on the phone run; the place is what is checked
            assertTrue("the marker is at ($bx, $by), expected near (47, 0)", bx >= 45 && by <= 2)
            // The originals were not touched.
            assertTrue(TestImageProvider.file(context, "busy.jpg").length() > 0)
        }
    }

    @Test
    fun twentyOneImagesOfferedToAFindingWithEighteenSaveTwoAndSayTheLimit() = both("limit") { random ->
        val ids = makeFinding(random)
        addRealPhotos(ids.finding, random, 18)
        val uris = (0 until 21).map { serve("p$it.jpg", ImageGenerator.smooth(640, 480, random.asKotlinRandom())) }
        TestHooks.useGalleryPicks(uris)
        launch().use {
            compose.openFinding(ids)
            compose.waitUntilText("photo-count", "18 photos")
            compose.activate("photo-gallery")
            compose.waitUntilText("error", "This finding has 20 photos, the most it can hold.")
            assertEquals(20, container.repository().photoCount(ids.finding))
            compose.waitUntilText("photo-count", "20 photos")
            // The two that fitted are the first two offered, in order, after the 18.
            assertEquals((0 until 20).toList(), container.repository().photosForFinding(ids.finding).map { it.position })
            // Tapping again on a full finding saves nothing and says the same.
            compose.activate("photo-gallery")
            compose.waitUntilText("error", "This finding has 20 photos, the most it can hold.")
            assertEquals(20, container.repository().photoCount(ids.finding))
        }
    }

    @Test
    fun oneImageThatCannotBeReadIsReportedAndTheOthersAreSaved() = both("undecodable") { random ->
        val ids = makeFinding(random)
        val good1 = serve("good1.jpg", ImageGenerator.smooth(1280, 960, random.asKotlinRandom()))
        val bad = TestImageProvider.put(context, "bad.jpg", ByteArray(5000) { random.nextInt(256).toByte() })
        val missing = TestImageProvider.uri(context, "no-such-file.jpg")
        val good2 = serve("good2.jpg", ImageGenerator.busy(2048, 1536, random.asKotlinRandom()))
        TestHooks.useGalleryPicks(listOf(good1, bad, good2))
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-gallery")
            compose.waitUntilText("error", "One photo could not be added.")
            compose.waitUntilText("photo-count", "2 photos")
            assertEquals(2, container.repository().photoCount(ids.finding))
        }
        // A picture that is not there at all counts the same way.
        TestHooks.useGalleryPicks(listOf(missing))
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-gallery")
            compose.waitUntilText("error", "One photo could not be added.")
            assertEquals(2, container.repository().photoCount(ids.finding))
        }
    }

    /** S4.8b: the button needs only the area; the finding is saved with no damage type yet and the photos are stamped without one. */
    @Test
    fun onANewFindingTheButtonWaitsForTheAreaOnlyThenSavesTheFindingAndAddsThePhotos() = both("new") { random ->
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random)
        TestHooks.useGalleryPicks(listOf(serve("n1.jpg", ImageGenerator.smooth(1280, 960, random.asKotlinRandom())), serve("n2.jpg", ImageGenerator.smooth(640, 480, random.asKotlinRandom()))))
        launch().use {
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-add")
            compose.waitForTag("photo-gallery")
            compose.onNodeWithTag("photo-gallery").assertIsNotEnabled()
            compose.activate("area-list-tab:${area.listId}")
            compose.activate("value:${area.valueId}")
            compose.onNodeWithTag("photo-gallery").assertIsEnabled() // the damage type is not needed for photos
            assertEquals(0, repository.findingsForInspection(inspection).size)
            compose.activate("photo-gallery")
            // The finding is saved first, the editor is now its edit screen (Delete is there), and the photos are added.
            compose.waitForTag("top-more")
            compose.waitUntilText("photo-count", "2 photos")
            val finding = repository.findingsForInspection(inspection).single()
            assertEquals(area.valueId, finding.areaValueId)
            assertEquals(null, finding.damageValueId)
            assertEquals(2, repository.photoCount(finding.id))
            repository.photosForFinding(finding.id).forEach {
                assertEquals(null, it.stampDamageId)
                assertTrue("where the stamp ends is kept", it.stampEndPx != null && it.stampFontPx != null)
            }
        }
    }

    @Test
    fun withNoFolderSetTheFolderScreenComesFirstAndTheGalleryOpensByItselfAfterThePick() = both("no-folder") { random ->
        val ids = makeFinding(random)
        TestHooks.clearPhotoFolder()
        TestHooks.useFolderPick(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        TestHooks.useGalleryPicks(listOf(serve("f1.jpg", ImageGenerator.smooth(1280, 960, random.asKotlinRandom())), serve("f2.jpg", ImageGenerator.smooth(640, 480, random.asKotlinRandom()))))
        launch().use {
            compose.openFinding(ids)
            compose.activate("photo-gallery")
            compose.waitForTag("photo-folder")
            assertEquals(0, container.repository().photoCount(ids.finding))
            compose.activate("photo-folder-pick")
            // Back on the finding with no second tap: the picker's pictures are added.
            compose.waitUntilText("photo-count", "2 photos")
            assertEquals(2, container.repository().photoCount(ids.finding))
            assertEquals(0, compose.onAllNodes(hasTestTag("photo-folder")).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun onANewFindingWithNoFolderTheFindingIsSavedThenTheFolderScreenThenTheGallery() = both("new-no-folder") { random ->
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random)
        val damage = repository.offeredValues(Role.DAMAGE).pick(random)
        TestHooks.clearPhotoFolder()
        TestHooks.useFolderPick(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        TestHooks.useGalleryPicks(listOf(serve("g1.jpg", ImageGenerator.smooth(1280, 960, random.asKotlinRandom()))))
        launch().use {
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-add")
            compose.waitForTag("photo-gallery")
            compose.activate("area-list-tab:${area.listId}")
            compose.activate("value:${area.valueId}")
            compose.activate("value:${damage.valueId}")
            compose.activate("photo-gallery")
            compose.waitForTag("photo-folder")
            val finding = repository.findingsForInspection(inspection).single() // saved before the folder screen
            compose.activate("photo-folder-pick")
            compose.waitUntilText("photo-count", "1 photo")
            assertEquals(1, repository.photoCount(finding.id))
        }
    }
}
