package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.photo.FakeShot
import com.streamlinemyjob.inspect.photo.PendingPhotos
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.Shot
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.io.File
import java.time.LocalDate
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6.4 (designs/stage-6-fast-mode.md 4.5, build step b): pending photos and the Photo step. With the fake camera the Photo step takes, deletes and
 * discards pending photos and keeps nothing in the database or the photo folder; a shot kept as a pending photo and encoded later matches one encoded
 * at once (same size and rotation); the start-up clean-up deletes an old session folder and keeps a new one.
 */
@RunWith(AndroidJUnit4::class)
class FastPendingPhotosTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val pendingRoot get() = File(context.cacheDir, "pending")

    private fun nav() = TestHooks.nav() ?: throw AssertionError("no navigation")

    private fun route(): String? {
        var r: String? = null
        instrumentation.runOnMainSync { r = nav().currentDestination?.route }
        return r
    }

    private fun sessions(): List<File> = pendingRoot.listFiles()?.filter { it.isDirectory }.orEmpty()

    // Only finished photos: a `.part` file is one still being written (seen on a test run as `004_180.jpg.part`).
    private fun files(): List<String> = sessions().flatMap { s -> s.listFiles().orEmpty().map { it.name } }.filter { it.endsWith(".jpg") }.sorted()

    /** A fresh app on a generated seed, the fake camera giving [count] generated pictures with turns, and the Photo step open. */
    private fun openPhotoStep(test: String, count: Int, step: String = "INTERIOR"): ScreenWalk.World {
        pendingRoot.deleteRecursively()
        val random = random("FastPendingPhotosTest.$test")
        val w = ScreenWalk.prepare(context, random)
        TestHooks.setCameraPermission(true)
        val rotations = listOf(0, 90, 270, 180)
        val images = List(count) { i -> ImageGenerator.smooth(if (i % 2 == 0) 640 else 480, if (i % 2 == 0) 480 else 640, random.asKotlinRandom()) }
        TestHooks.useFakeCamera(images.mapIndexed { i, it -> FakeShot(it.width, it.height, it.pixels, rotations[i % rotations.size]) })
        launchHome()
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, step)) }
        compose.waitForTag("pending-shutter")
        return w
    }

    private fun take(n: Int) {
        compose.activate("pending-shutter")
        compose.waitLabelled("$n pending photos") { files().size == n && compose.onAllNodes(hasTestTag("pending-count") and hasText(if (n == 1) "1 photo" else "$n photos")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun takeDeleteAndKeepNothingElsewhere() {
        val w = openPhotoStep("take", 5)
        val photosBefore = container.repository().photoCount(w.findingId)
        // The photo is optional (ryan, 12 Dec 2026): Next is on with no photos.
        compose.onNodeWithTag("pending-next").assertIsEnabled()
        for (n in 1..3) take(n)
        compose.onNodeWithTag("pending-next").assertIsEnabled()
        // In the order taken, each with the rotation the camera gave.
        assertEquals(listOf("001_0.jpg", "002_90.jpg", "003_270.jpg"), files())
        // Only in the app's cache pending folder; the database and the photo folder are not touched.
        assertEquals(photosBefore, container.repository().photoCount(w.findingId))
        // Delete the second: a long press asks; Keep it leaves it; Delete removes it.
        compose.waitForTag("pending-thumb:2").performTouchInput { longClick() }
        compose.waitForTag("pending-delete-dialog")
        compose.click("pending-delete-cancel")
        compose.waitForNoTag("pending-delete-dialog")
        assertEquals(3, files().size)
        compose.onNodeWithTag("pending-thumb:2").performTouchInput { longClick() }
        compose.waitForTag("pending-delete-dialog")
        compose.click("pending-delete-confirm")
        compose.waitLabelled("2 pending photos") { files().size == 2 }
        assertEquals(listOf("001_0.jpg", "003_270.jpg"), files())
        // The next one is not given the deleted number.
        compose.activate("pending-shutter")
        compose.waitLabelled("3 pending photos") { files().size == 3 }
        assertEquals(listOf("001_0.jpg", "003_270.jpg", "004_180.jpg"), files())
        // Deleting every photo leaves Next on.
        for (name in listOf(1, 3, 4)) {
            compose.onNodeWithTag("pending-thumb:$name").performTouchInput { longClick() }
            compose.waitForTag("pending-delete-confirm")
            compose.click("pending-delete-confirm")
            compose.waitForNoTag("pending-delete-dialog")
        }
        compose.waitLabelled("no pending photos") { files().isEmpty() }
        compose.onNodeWithTag("pending-next").assertIsEnabled()
    }

    @Test
    fun discardDeletesThePendingFolderAndKeepGoingKeepsIt() {
        openPhotoStep("discard", 3)
        take(1)
        take(2)
        val folder = sessions().single()
        // Back with photos asks; Keep going stays.
        compose.click("nav-back")
        compose.waitForTag("fast-discard-dialog")
        compose.click("fast-keep")
        compose.waitForNoTag("fast-discard-dialog")
        assertEquals(Routes.FAST_FINDING, route())
        assertTrue(folder.exists())
        // The home icon asks the same; Discard leaves and deletes the folder.
        compose.click("nav-home")
        compose.waitForTag("fast-discard-dialog")
        compose.click("fast-discard")
        compose.waitForTag("home-banner")
        compose.waitLabelled("the pending folder deleted") { !folder.exists() }
        assertTrue(sessions().isEmpty())
    }

    @Test
    fun leavingWithNoPhotosAsksNothing() {
        openPhotoStep("nothing", 1)
        compose.click("nav-back")
        compose.waitLabelled("the Photo step left") { route() != Routes.FAST_FINDING }
        assertEquals(0, compose.onAllNodes(hasTestTag("fast-discard-dialog")).fetchSemanticsNodes().size)
        assertTrue(files().isEmpty())
    }

    @Test
    fun thePhotoLimitIsTheSameAsTheCamerasAndKeepsNothingMore() {
        openPhotoStep("limit", 4)
        for (n in 1..Photos.MAX_PER_FINDING) take(n)
        compose.waitForTag("pending-limit")
        compose.onNodeWithTag("pending-shutter").assertIsNotEnabled()
        assertEquals(Photos.MAX_PER_FINDING, files().size)
    }

    /** The same shot kept as a pending photo and encoded later comes out the same size and the same way up as the shot encoded at once. */
    @Test
    fun aShotEncodedLaterMatchesOneEncodedAtOnce() {
        val random = random("FastPendingPhotosTest.later")
        val pending = PendingPhotos(File(context.cacheDir, "pending-test").also { it.deleteRecursively() })
        val session = pending.newSession()
        val stamp = PhotoEncoder.StampInfo("AB12 CDE", LocalDate.of(2026, 12, 11), "Panels", "Bonnet", "Dent", "d1")
        val rotations = listOf(0, 90, 180, 270)
        try {
            repeat(12) { i ->
                val w = 320 + random.nextInt(900)
                val h = 240 + random.nextInt(700)
                val image = if (i % 4 == 3) ImageGenerator.busy(w, h, random.asKotlinRandom()) else ImageGenerator.smooth(w, h, random.asKotlinRandom())
                val rotation = rotations[random.nextInt(4)]
                val bitmap = Bitmap.createBitmap(image.pixels, w, h, Bitmap.Config.ARGB_8888)
                val atOnce = PhotoEncoder.encode(bitmap, rotation, stamp) as PhotoEncoder.Encoded
                val kept = pending.add(session, Shot(bitmap, rotation))
                assertEquals(rotation, kept.rotationDegrees)
                val loaded = pending.load(kept) ?: throw AssertionError("pending photo ${kept.file.name} must open")
                assertEquals("size of shot $i", w to h, loaded.bitmap.width to loaded.bitmap.height)
                assertEquals(rotation, loaded.rotationDegrees)
                val later = PhotoEncoder.encode(loaded.bitmap, loaded.rotationDegrees, stamp) as PhotoEncoder.Encoded
                assertEquals("encoded size of shot $i (rotation $rotation)", atOnce.width to atOnce.height, later.width to later.height)
                // The camera's own JPEG bytes are kept as they are.
                val own = ByteArray(1000) { (it * 7).toByte() }
                val raw = pending.add(session, own, rotation)
                assertArrayEquals(own, raw.file.readBytes())
            }
        } finally {
            pending.deleteSession(session)
            File(context.cacheDir, "pending-test").deleteRecursively()
        }
    }

    @Test
    fun startUpCleanUpDeletesAnOldFolderAndKeepsANewOne() {
        val root = File(context.cacheDir, "pending-clean").also { it.deleteRecursively() }
        val pending = PendingPhotos(root)
        val now = System.currentTimeMillis()
        try {
            val old = pending.newSession()
            val fresh = pending.newSession()
            val almost = pending.newSession()
            for (s in listOf(old, fresh, almost)) pending.add(s, ByteArray(10), 0)
            File(root, old).setLastModified(now - PendingPhotos.MAX_AGE_MS - 60_000)
            File(root, almost).setLastModified(now - PendingPhotos.MAX_AGE_MS + 60_000)
            File(root, fresh).setLastModified(now - 1_000)
            assertEquals(1, pending.cleanOld(now))
            assertFalse(File(root, old).exists())
            assertTrue(File(root, fresh).exists())
            assertTrue(File(root, almost).exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
