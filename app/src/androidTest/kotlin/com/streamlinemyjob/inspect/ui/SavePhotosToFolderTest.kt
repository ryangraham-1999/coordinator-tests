package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * "Save photos to folder" (17 Dec OneDrive fix): the first tap opens the folder picker (the test documents provider stands in for it), the
 * car's photos land in `<folder>/<REG>/<REG> 01.jpg`..., later taps save there again without asking, replacing same-named photos, and
 * "Change folder" picks another one. A folder that can't be written gives a message.
 */
@RunWith(AndroidJUnit4::class)
class SavePhotosToFolderTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val closeApp = CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val repo get() = container.repository()
    private fun id(r: com.streamlinemyjob.inspect.data.Result<String>) = (r as Ok).value

    private var finding = ""

    private fun carWithPhotos(test: String, count: Int): String {
        ScreenWalk.prepare(context, random(test))
        val area = repo.fastConfig().let { c -> c.values.first { v -> !v.removed && c.lists.first { it.id == v.listId }.let { it.role == Role.AREA && !it.removed } } }
        val v = id(repo.addVehicle("ZZ66 FFF"))
        val i = id(repo.addInspection(v, "01/12/2026", "100"))
        finding = id(repo.addFinding(i, area.id, null, ActionChoice.NotChosen, null, true))
        repeat(count) { addPhoto(it) }
        return v
    }

    private fun addPhoto(n: Int) = id(repo.addPhoto(finding, bytes(n), 10, 10, 85, false))

    private fun bytes(n: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 7, n.toByte())

    private fun openCar(v: String) {
        launchHome()
        compose.waitForTag("home-tile:cars")
        instrumentation.runOnMainSync { TestHooks.nav()!!.navigate(Routes.vehicle(v)) }
        scrollTo("photo-save")
    }

    private fun scrollTo(tag: String) {
        compose.scrollListTo("vehicle-scroll", tag)
        compose.waitForTag(tag)
    }

    private fun dir(sub: String) = File(TestDocumentsProvider.baseDir(context), "${TestDocumentsProvider.RW}/$sub")

    private fun names(d: File) = d.listFiles().orEmpty().map { it.name }.sorted()

    @Test
    fun firstTapPicksAFolderThenPhotosGoIntoTheRegFolderAndLaterTapsReuseIt() {
        val v = carWithPhotos("save", 2)
        var picks = 0
        val tree = TestDocumentsProvider.treeUri(context, sub = "OneDrive/Car photos")
        container.folderPickOverride = { picks++; tree }
        openCar(v)
        compose.activate("photo-save")
        val car = File(dir("OneDrive/Car photos"), "ZZ66FFF")
        compose.waitLabelled("2 saved") { names(car) == listOf("ZZ66FFF 01.jpg", "ZZ66FFF 02.jpg") }
        assertEquals(1, picks)
        assertTrue(File(car, "ZZ66FFF 02.jpg").readBytes().contentEquals(bytes(1)))
        scrollTo("photo-save-message")
        compose.onNodeWithTag("photo-save-message").assertTextContains("Saved 2 photos to ZZ66FFF", substring = true)
        compose.onNodeWithTag("photo-save-folder").assertTextContains("Car photos", substring = true)

        // A third photo, then save again: no picker, same folder, the two old names replaced (not doubled) and the new one added.
        addPhoto(2)
        scrollTo("photo-save")
        compose.activate("photo-save")
        compose.waitLabelled("3 saved") { names(car) == listOf("ZZ66FFF 01.jpg", "ZZ66FFF 02.jpg", "ZZ66FFF 03.jpg") }
        assertEquals(1, picks)
        compose.waitLabelled("message 3") { runCatching { compose.onNodeWithTag("photo-save-message").assertTextContains("Saved 3 photos", substring = true); true }.getOrDefault(false) }
    }

    @Test
    fun changeFolderPicksAnotherOneAndSavesThere() {
        val v = carWithPhotos("change", 1)
        container.photoSaveFolder = TestDocumentsProvider.treeUri(context, sub = "First").toString()
        container.folderPickOverride = { TestDocumentsProvider.treeUri(context, sub = "Second") }
        openCar(v)
        scrollTo("photo-save-change")
        compose.activate("photo-save-change")
        compose.waitLabelled("saved in Second") { names(File(dir("Second"), "ZZ66FFF")) == listOf("ZZ66FFF 01.jpg") }
        assertEquals(emptyList<String>(), names(dir("First")))
        assertEquals(TestDocumentsProvider.treeUri(context, sub = "Second").toString(), container.photoSaveFolder)
    }

    @Test
    fun aFolderThatCantBeWrittenSaysSo() {
        val v = carWithPhotos("readonly", 1)
        container.photoSaveFolder = TestDocumentsProvider.treeUri(context, root = TestDocumentsProvider.RO).toString()
        openCar(v)
        compose.activate("photo-save")
        compose.waitLabelled("refused") {
            runCatching { compose.onNodeWithTag("vehicle-sheet-message").assertTextContains("Couldn't save to that folder", substring = true); true }.getOrDefault(false)
        }
    }
}
