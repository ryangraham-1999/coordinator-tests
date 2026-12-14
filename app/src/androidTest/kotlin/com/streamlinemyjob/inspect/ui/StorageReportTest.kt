package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextEquals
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
import com.streamlinemyjob.inspect.data.RepositoryAdapter
import com.streamlinemyjob.inspect.data.SeedLoader
import com.streamlinemyjob.inspect.photo.FakeShot
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.back
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.db
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.7's storage report tests (designs/stage-2-camera.md 4.8, section 6): the numbers on Settings equal a count and a sum worked out from
 * the folder's known files for 0, 1 and 25 photos; the missing, unknown, free and saved-smaller lines; the low-space warning at the edge on
 * the camera screen. Each scenario runs with the confirmed seed and with a generated seed plus the standard mutation. Items are reached by tag.
 */
@RunWith(AndroidJUnit4::class)
class StorageReportTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private enum class Seeds { CONFIRMED, GENERATED }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun both(test: String, body: (Random) -> Unit) {
        for (seeds in Seeds.entries) {
            val random = random("${StorageReportTest::class.qualifiedName}.$test.$seeds")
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

    private class Ids(val vehicle: String, val inspection: String, val finding: String)

    /** A vehicle, an inspection and one finding through the repository. */
    private fun makeFinding(random: Random, inspection: String? = null, vehicle: String? = null): Ids {
        val repository = container.repository()
        val v = vehicle ?: (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val i = inspection ?: (repository.addInspection(v, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random).valueId
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        return Ids(v, i, (repository.addFinding(i, area, damage, ActionChoice.NotChosen, null, true) as Ok).value)
    }

    /** A photo through the repository: a stand-in JPEG (it starts `FF D8`) of [size] bytes; the report reads lengths, never pictures. */
    private fun addPhoto(findingId: String, size: Int, reduced: Boolean = false) {
        val bytes = ByteArray(size).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        assertTrue(container.repository().addPhoto(findingId, bytes, 640, 480, 80, reduced) is Ok)
    }

    private fun openSettings() {
        compose.openFromHome("settings")
        scrollToStorage("storage-photos")
    }

    /**
     * Scrolls Settings to the storage report until [tag] shows. The lists load after the screen opens and push the report further down,
     * so one scroll made before they arrive can leave the report off the screen (and, being in a lazy list, not there to find): scroll
     * again until [tag] is there.
     */
    private fun scrollToStorage(tag: String) {
        compose.waitLabelled("the storage report's $tag in view") {
            compose.scrollListTo("settings-scroll", "storage-report")
            count(tag) > 0
        }
    }

    private fun ComposeTestRule.waitUntilText(tag: String, text: String) {
        waitLabelled("$tag to say \"$text\"") { onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun count(tag: String): Int = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun theNumbersEqualTheCountAndSumOfTheKnownFilesForZeroOneAndTwentyFivePhotos() = both("numbers") { random ->
        val first = makeFinding(random)
        val second = makeFinding(random, inspection = first.inspection, vehicle = first.vehicle) // 25 photos need two findings (20 at most each)
        val findings = listOf(first.finding, second.finding)
        launch().use { scenario ->
            var have = 0
            for (n in listOf(0, 1, 25)) {
                while (have < n) {
                    addPhoto(if (have < 20) findings[0] else findings[1], 1_000 + random.nextInt(900_000))
                    have++
                }
                openSettings()
                val rows = findings.flatMap { container.repository().photosForFinding(it) }
                assertEquals("rows", n, rows.size)
                // The sum is worked out here from the files themselves, not from the rows' own byte counts.
                val sum = rows.sumOf { container.photoFolder.length(it.relPath) }
                compose.onNodeWithTag("storage-photos").assertTextEquals(if (n == 0) "No photos yet" else Photos.storagePhotosText(n, sum))
                assertEquals("no missing line", 0, count("storage-missing"))
                assertEquals("no unknown line", 0, count("storage-unknown"))
                assertEquals("no reduced line", 0, count("storage-reduced"))
                compose.waitForTag("storage-free")
                back(scenario)
                compose.waitForTag("home-tile:settings")
            }
        }
    }

    @Test
    fun missingUnknownFreeAndSmallerLinesAppearOnlyWhenTheyHaveSomethingToSay() = both("lines") { random ->
        val finding = makeFinding(random).finding
        addPhoto(finding, 40_000)
        addPhoto(finding, 70_000, reduced = true)
        addPhoto(finding, 90_000, reduced = true)
        val rows = container.repository().photosForFinding(finding)
        launch().use { scenario ->
            openSettings()
            compose.onNodeWithTag("storage-photos").assertTextEquals("3 photos, 0.2 MB")
            assertEquals(0, count("storage-missing"))
            assertEquals(0, count("storage-unknown"))
            compose.onNodeWithTag("storage-reduced").assertTextEquals("2 saved smaller to fit")
            back(scenario)
            compose.waitForTag("home-tile:settings")
            // One file removed behind the app's back, two unknown files put in (one in a reg subfolder, one loose).
            container.photoFolder.delete(rows[1].relPath)
            container.photoFolder.write("ZZ99XYZ/other one.jpg", ByteArray(10) { 1 })
            container.photoFolder.write("loose.jpg", ByteArray(10) { 1 })
            TestHooks.setFreeBytes(41_204_000_000)
            openSettings()
            compose.waitUntilText("storage-missing", "1 missing")
            compose.waitUntilText("storage-unknown", "2 other files in the folder")
            compose.onNodeWithTag("storage-photos").assertTextEquals("2 photos, 0.1 MB") // the unknown files add nothing here
            compose.onNodeWithTag("storage-free").assertTextEquals("41.20 GB free on the phone")
            compose.onNodeWithTag("storage-reduced").assertTextEquals("2 saved smaller to fit") // a row counts even when its file is missing
        }
    }

    @Test
    fun aPlantedUnknownFileRaisesUnknownByOneAndLeavesThePhotosLineAlone() = both("planted") { random ->
        val finding = makeFinding(random).finding
        addPhoto(finding, 123_456)
        launch().use { scenario ->
            openSettings()
            compose.onNodeWithTag("storage-photos").assertTextEquals("1 photo, 0.1 MB")
            assertEquals(0, count("storage-unknown"))
            back(scenario)
            compose.waitForTag("home-tile:settings")
            container.photoFolder.write("AB12CDE/planted.jpg", ByteArray(777_777) { 7 })
            openSettings()
            compose.waitUntilText("storage-unknown", "1 other file in the folder")
            compose.onNodeWithTag("storage-photos").assertTextEquals("1 photo, 0.1 MB")
        }
    }

    @Test
    fun withNoFolderPickedSettingsShowsNoFiguresAtAll() = both("nofolder") { _ ->
        TestHooks.clearPhotoFolder()
        launch().use {
            compose.openFromHome("settings")
            scrollToStorage("storage-folder")
            compose.onNodeWithTag("storage-folder").assertTextEquals("No photo folder picked yet")
            assertEquals(0, count("storage-photos"))
            assertEquals(0, count("storage-free"))
        }
    }

    @Test
    fun theLowSpaceWarningShowsAt499999999AndNotAt500000000AndTheShutterWorksInBoth() = both("low") { random ->
        val ids = makeFinding(random)
        TestHooks.useFakeCamera(List(2) { FakeShot(64, 48, IntArray(64 * 48) { 0xFF808080.toInt() }) })
        for ((free, warned) in listOf(499_999_999L to true, 500_000_000L to false)) {
            TestHooks.setFreeBytes(free)
            val before = container.repository().photoCount(ids.finding)
            launch().use {
                compose.click("vehicle-row:${ids.vehicle}")
                compose.click("inspection-row:${ids.inspection}")
                compose.click("finding-row:${ids.finding}")
                compose.waitForTag("photo-take")
                compose.activate("photo-take")
                compose.waitForTag("camera-shutter")
                if (warned) compose.waitForTag("camera-low-space") else assertEquals(0, count("camera-low-space"))
                compose.activate("camera-shutter")
                compose.waitLabelled("a photo to be saved") { container.repository().photoCount(ids.finding) == before + 1 }
                compose.waitForNoTag("camera-saving")
            }
        }
    }
}
