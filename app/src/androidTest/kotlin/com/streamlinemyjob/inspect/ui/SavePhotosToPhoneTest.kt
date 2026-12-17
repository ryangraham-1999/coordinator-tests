package com.streamlinemyjob.inspect.ui

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Save photos to phone" (17 Dec): the car's photos go into the phone's `Pictures/Coordinator/<REG>/` as `<REG> 01.jpg`..., with the right
 * bytes, and saving again after another photo replaces the old ones (no doubles) and adds the new one.
 */
@RunWith(AndroidJUnit4::class)
class SavePhotosToPhoneTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val closeApp = CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val resolver get() = instrumentation.targetContext.contentResolver
    private val repo get() = container.repository()
    private fun id(r: com.streamlinemyjob.inspect.data.Result<String>) = (r as Ok).value
    private val path = "Pictures/Coordinator/ZZ77GGG/"
    private val images: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private var finding = ""

    /** The app's own images in [path]: name to Uri, sorted by name. */
    private fun saved(): List<Pair<String, Uri>> =
        resolver.query(images, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME), "${MediaStore.Images.Media.RELATIVE_PATH} = ?", arrayOf(path), null)!!
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(1) to ContentUris.withAppendedId(images, c.getLong(0))) } }
            .sortedBy { it.first }

    private fun clear() = saved().forEach { resolver.delete(it.second, null, null) }

    @After
    fun tidy() = clear()

    private fun bytes(n: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9, n.toByte())

    @Test
    fun photosGoIntoTheRegFolderAndSavingAgainReplacesThem() {
        ScreenWalk.prepare(instrumentation.targetContext, random("phone"))
        clear()
        val area = repo.fastConfig().let { c -> c.values.first { v -> !v.removed && c.lists.first { it.id == v.listId }.let { it.role == Role.AREA && !it.removed } } }
        val v = id(repo.addVehicle("ZZ77 GGG"))
        val i = id(repo.addInspection(v, "01/12/2026", "100"))
        finding = id(repo.addFinding(i, area.id, null, ActionChoice.NotChosen, null, true))
        repeat(2) { id(repo.addPhoto(finding, bytes(it), 10, 10, 85, false)) }

        launchHome()
        compose.waitForTag("home-tile:cars")
        instrumentation.runOnMainSync { TestHooks.nav()!!.navigate(Routes.vehicle(v)) }
        compose.scrollListTo("vehicle-scroll", "photo-save-phone")
        compose.waitForTag("photo-save-phone")
        compose.activate("photo-save-phone")
        compose.waitLabelled("2 saved") { saved().map { it.first } == listOf("ZZ77GGG 01.jpg", "ZZ77GGG 02.jpg") }
        val second = saved()[1].second
        assertTrue(resolver.openInputStream(second)!!.use { it.readBytes() }.contentEquals(bytes(1)))
        compose.waitLabelled("message") {
            runCatching { compose.onNodeWithTag("photo-save-message").assertTextContains("Saved 2 photos to Pictures/Coordinator/ZZ77GGG"); true }.getOrDefault(false)
        }

        id(repo.addPhoto(finding, bytes(2), 10, 10, 85, false))
        compose.scrollListTo("vehicle-scroll", "photo-save-phone")
        compose.activate("photo-save-phone")
        compose.waitLabelled("3 saved") { saved().map { it.first } == listOf("ZZ77GGG 01.jpg", "ZZ77GGG 02.jpg", "ZZ77GGG 03.jpg") }
        assertEquals("the old photo was replaced, not doubled", second, saved()[1].second)
        assertTrue(resolver.openInputStream(saved()[2].second)!!.use { it.readBytes() }.contentEquals(bytes(2)))
    }
}
