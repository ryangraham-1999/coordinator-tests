package com.streamlinemyjob.inspect.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.export.AndroidFileSharer
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * OneDrive black screen fix (17 Dec): "Share photos to OneDrive" must open the share sheet on top of the app's own screens (no new screen stack),
 * and hand every photo over readable, by name, with read permission. The real [AndroidFileSharer] runs; the share sheet itself is caught before
 * it opens, so no other app is needed.
 */
@RunWith(AndroidJUnit4::class)
class SharePhotosIntentTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val closeApp = CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    /** Catches the share sheet as the app starts it, keeping the intent, and stops it opening. */
    private class SheetCatcher(private val action: String = Intent.ACTION_CHOOSER) : Instrumentation.ActivityMonitor() {
        @Volatile var caught: Intent? = null
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != action) return null
            caught = Intent(intent)
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    private fun photos(n: Int): List<File> {
        val dir = File(container.sharePhotosDir, "ZZ44DDD").apply { deleteRecursively(); mkdirs() }
        return (1..n).map { i -> File(dir, "ZZ44DDD %02d.jpg".format(i)).apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), i.toByte())) } }
    }

    private fun shareFromScreen(files: List<File>): Intent {
        val catcher = SheetCatcher()
        instrumentation.addMonitor(catcher)
        try {
            launchHome().use { scenario ->
                var opened = false
                scenario.onActivity { activity ->
                    // Compose hands screens a wrapped context; the sharer must still see the screen behind it.
                    val wrapped = android.view.ContextThemeWrapper(activity, activity.theme)
                    val sharer = AndroidFileSharer(wrapped)
                    opened = sharer.shareAll(files, "image/jpeg") {}
                    sharer.close()
                }
                assertTrue("share sheet started", opened)
            }
        } finally {
            instrumentation.removeMonitor(catcher)
        }
        assertNotNull("share sheet intent caught", catcher.caught)
        return catcher.caught!!
    }

    private fun nameOf(uri: Uri): String =
        instrumentation.targetContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use { c ->
            c.moveToFirst()
            c.getString(0)
        }

    @Test
    fun severalPhotosOpenTheSheetOnTopOfTheAppWithEveryPhotoReadable() {
        val files = photos(3)
        val chooser = shareFromScreen(files)
        assertEquals("no new screen stack (OneDrive went black in one)", 0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertEquals("image/jpeg", send.type)
        assertTrue("read permission", send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val streams = send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(3, streams.size)
        val clip = send.clipData!!
        assertEquals(3, clip.itemCount)
        assertEquals(streams, (0 until clip.itemCount).map { clip.getItemAt(it).uri })
        assertEquals(files.map { it.name }, streams.map { nameOf(it) })
        streams.zip(files).forEach { (u, f) ->
            val bytes = instrumentation.targetContext.contentResolver.openInputStream(u)!!.use { it.readBytes() }
            assertTrue(bytes.contentEquals(f.readBytes()))
        }
    }

    @Test
    fun onePhotoIsASingleSendWithItsClip() {
        val files = photos(1)
        val chooser = shareFromScreen(files)
        assertEquals(0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        val uri = send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
        assertEquals("ZZ44DDD 01.jpg", nameOf(uri))
    }

    @Test
    fun withNoScreenBehindItTheSheetGetsANewStack() {
        val ctx = instrumentation.targetContext.applicationContext
        val chooser = AndroidFileSharer.chooserIntent(ctx, photos(2), "image/jpeg", null)
        assertTrue(chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun sendToOneDriveGoesStraightToOneDriveWithEveryPhotoReadable() {
        val files = photos(3)
        val catcher = SheetCatcher(Intent.ACTION_SEND_MULTIPLE)
        instrumentation.addMonitor(catcher)
        try {
            launchHome().use { scenario ->
                var sent = false
                scenario.onActivity { activity ->
                    sent = AndroidFileSharer(android.view.ContextThemeWrapper(activity, activity.theme)).sendTo(AndroidFileSharer.ONEDRIVE, files, "image/jpeg")
                }
                assertTrue("sent", sent)
            }
        } finally {
            instrumentation.removeMonitor(catcher)
        }
        val send = catcher.caught!!
        assertEquals("com.microsoft.skydrive", send.`package`)
        assertEquals(0, send.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertEquals("image/jpeg", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val streams = send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(files.map { it.name }, streams.map { nameOf(it) })
        assertEquals(3, send.clipData!!.itemCount)
    }

    @Test
    fun sendToAnAppNotOnThePhoneSaysNoSoTheShareSheetIsUsed() {
        val files = photos(2)
        launchHome().use { scenario ->
            var sent = true
            scenario.onActivity { activity -> sent = AndroidFileSharer(activity).sendTo("com.example.not.installed", files, "image/jpeg") }
            assertEquals(false, sent)
        }
    }

    /** The car screen's button, with the real sharer: it goes straight to OneDrive with the car's photos. */
    @Test
    fun theCarScreenButtonSendsStraightToOneDrive() {
        com.streamlinemyjob.inspect.ui.ScreenWalk.prepare(instrumentation.targetContext, com.streamlinemyjob.inspect.ui.ScreenTestSupport.random("onedrive"))
        val repo = container.repository()
        val area = repo.fastConfig().let { c -> c.values.first { v -> !v.removed && c.lists.first { it.id == v.listId }.let { it.role == com.streamlinemyjob.inspect.core.Role.AREA && !it.removed } } }
        val v = (repo.addVehicle("ZZ55 EEE") as com.streamlinemyjob.inspect.data.Ok).value
        val i = (repo.addInspection(v, "01/12/2026", "100") as com.streamlinemyjob.inspect.data.Ok).value
        val f = (repo.addFinding(i, area.id, null, com.streamlinemyjob.inspect.core.ActionChoice.NotChosen, null, true) as com.streamlinemyjob.inspect.data.Ok).value
        repeat(2) { n -> repo.addPhoto(f, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), n.toByte()), 10, 10, 85, false) }
        container.sharerOverride = null
        val catcher = SheetCatcher(Intent.ACTION_SEND_MULTIPLE)
        instrumentation.addMonitor(catcher)
        try {
            launchHome()
            compose.waitForTag("home-tile:cars")
            instrumentation.runOnMainSync { com.streamlinemyjob.inspect.TestHooks.nav()!!.navigate(Routes.vehicle(v)) }
            compose.scrollListTo("vehicle-scroll", "photo-share")
            compose.waitForTag("photo-share")
            compose.activate("photo-share")
            compose.waitLabelled("sent to OneDrive") { catcher.caught != null }
        } finally {
            instrumentation.removeMonitor(catcher)
        }
        val send = catcher.caught!!
        assertEquals("com.microsoft.skydrive", send.`package`)
        val streams = send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(listOf("ZZ55EEE 01.jpg", "ZZ55EEE 02.jpg"), streams.map { nameOf(it) })
    }
}
