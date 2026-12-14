package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Seed
import com.streamlinemyjob.inspect.core.ActionChoice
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
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2.5's screen tests (designs/stage-2-camera.md 4.7, 4.8, 4.12): with no photo folder set, `photo-take` opens `photo-folder`;
 * with one set (by the test hook, since the system picker is not driven) it does not; Settings shows the folder line and its
 * "Change". Each scenario runs with the confirmed seed and with a generated seed plus the standard mutation. Items are
 * reached by tag only.
 */
@RunWith(AndroidJUnit4::class)
class PhotoFolderScreenTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private enum class Seeds { CONFIRMED, GENERATED }

    private fun both(test: String, body: (Random) -> Unit) {
        for (seeds in Seeds.entries) {
            val random = random("${PhotoFolderScreenTest::class.qualifiedName}.$test.$seeds")
            TestDocumentsProvider.reset(InstrumentationRegistry.getInstrumentation().targetContext)
            when (seeds) {
                Seeds.CONFIRMED -> reset()
                Seeds.GENERATED -> {
                    val bundled = SeedLoader.bundledSeed(InstrumentationRegistry.getInstrumentation().targetContext)
                    val confirmedNames = (Seed.parse(bundled) as Seed.Valid).seed.lists.map { it.name }
                    TestHooks.reset(SeedGenerator.generate(random, confirmedNames))
                    Mutation.apply(random, RepositoryAdapter(db()))
                }
            }
            body(random)
        }
    }

    private fun <T> List<T>.pick(random: Random): T = this[random.nextInt(size)]

    /** A vehicle, inspection and one finding through the repository; returns the three ids. */
    private fun findingToEdit(random: Random): Triple<String, String, String> {
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "01/10/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA).pick(random).valueId
        val damage = repository.offeredValues(Role.DAMAGE).pick(random).valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        return Triple(vehicle, inspection, finding)
    }

    @Test
    fun takePhotoOpensTheFolderScreenWhenNoFolderIsSetAndNotOtherwise() = both("take") { random ->
        val (vehicle, inspection, finding) = findingToEdit(random)
        assertNull(container.repository().photoFolder())
        launch().use { scenario ->
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-row:$finding")
            compose.activate("photo-take")
            compose.waitForTag("photo-folder")
            compose.waitForTag("photo-folder-pick")
            // The plain case has no "Change" line.
            assertEquals(0, compose.onAllNodesWithTagCount("photo-folder-change-note"))
            back(scenario)
            compose.waitForNoTag("photo-folder")

            // With a folder set by the hook, "Take photo" does not open the folder screen but the camera (S2.6; the fake source and
            // the permission hook keep the system out of it).
            TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(InstrumentationRegistry.getInstrumentation().targetContext, sub = "Photos/Coordinator"))
            TestHooks.setCameraPermission(true)
            TestHooks.useFakeCamera(listOf(FakeShot(64, 48, IntArray(64 * 48))))
            compose.activate("photo-take")
            compose.waitForTag("camera-shutter")
            assertEquals(0, compose.onAllNodesWithTagCount("photo-folder"))
            compose.activate("camera-done")
            compose.waitForTag("photo-take")

            // After the folder is cleared it opens again.
            TestHooks.clearPhotoFolder()
            compose.activate("photo-take")
            compose.waitForTag("photo-folder")
        }
    }

    @Test
    fun settingsShowsTheFolderLineAndChangeOpensTheFolderScreen() = both("settings") { _ ->
        launch().use { scenario ->
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "storage-report")
            compose.waitForTag("storage-folder")
            compose.onNodeWithTag("storage-folder").assertTextEquals("No photo folder picked yet")
            compose.onNodeWithTag("storage-folder-change").assertTextContains("Pick folder")
            back(scenario)
            compose.waitForTag("home-tile:settings")
            TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(InstrumentationRegistry.getInstrumentation().targetContext, sub = "Photos/Coordinator"))
            compose.openFromHome("settings")
            compose.scrollListTo("settings-scroll", "storage-report")
            compose.waitForTag("storage-folder")
            compose.waitUntilText("storage-folder", "rw/Photos/Coordinator")
            compose.onNodeWithTag("storage-folder-change").assertTextContains("Change")
            compose.click("storage-folder-change")
            compose.waitForTag("photo-folder")
            compose.waitForTag("photo-folder-change-note")
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.waitUntilText(tag: String, text: String) {
        waitUntil(ScreenTestSupport.WAIT_MS) {
            onAllNodes(androidx.compose.ui.test.hasTestTag(tag) and androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
