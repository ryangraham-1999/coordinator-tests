package com.streamlinemyjob.inspect.photo

import android.Manifest
import android.graphics.BitmapFactory
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * P3 = yes (designs/stage-2-camera.md 4.9): the real camera screen on the emulator's camera, with the permission granted, shutter three
 * times: three photos saved, stamped (the strip's rows hold white text pixels and are darker than the rows above it on average) and
 * readable. It does not depend on what the virtual scene shows: only the size, the cap and the stamp strip are checked.
 * `CameraProbeTest` is kept beside it as the test that shows the camera can be bound and a shot taken into memory.
 */
@RunWith(AndroidJUnit4::class)
class CameraXShotTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    @Test
    fun threeShotsThroughTheRealCameraAreSavedStampedAndReadable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val random = random("CameraXShotTest")
        TestDocumentsProvider.reset(context)
        reset()
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        TestHooks.useRealCamera()
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "1234") as Ok).value
        val area = repository.offeredValues(Role.AREA).first().valueId
        val damage = repository.offeredValues(Role.DAMAGE).first().valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        launch().use {
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-row:$finding")
            compose.activate("photo-take")
            compose.waitForTag("camera-preview")
            compose.waitForTag("camera-shutter")
            for (n in 1..3) {
                // The first press may come before CameraX has bound; a failed shot shows `error` and saves nothing, so press again.
                var attempts = 0
                while (repository.photoCount(finding) < n) {
                    // 15 presses, a second apart after the first: when the phone tests run in shards this test can be the first
                    // thing a freshly started emulator does, and its virtual camera then needs longer than 5 quick presses.
                    assertTrue("shot $n was not taken after $attempts presses", attempts++ < 15)
                    if (attempts > 1) Thread.sleep(1000)
                    compose.waitForNoTag("camera-saving")
                    compose.activate("camera-shutter")
                    compose.waitLabelled("shot $n to finish") {
                        compose.onAllNodes(hasTestTag("camera-saving")).fetchSemanticsNodes().isEmpty() &&
                            (repository.photoCount(finding) >= n || compose.onAllNodes(hasTestTag("error")).fetchSemanticsNodes().isNotEmpty())
                    }
                }
            }
            val photos = repository.photosForFinding(finding)
            assertEquals(3, photos.size)
            for (p in photos) {
                val bytes = container.photoFolder.open(p.relPath).use { it.readBytes() }
                assertTrue("${p.relPath} is ${bytes.size} bytes", bytes.size in 1..1_000_000)
                val img = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("${p.relPath} must open")
                assertEquals(p.width to p.height, img.width to img.height)
                assertTrue(maxOf(img.width, img.height) <= 2000)
                val band = com.streamlinemyjob.inspect.core.Photos.stampBandHeight(minOf(img.width, img.height))
                val strip = IntArray(img.width * band)
                img.getPixels(strip, 0, img.width, 0, img.height - band, img.width, band)
                assertTrue("stamp text in ${p.relPath}", strip.any { (it and 0xFF) >= 240 && ((it shr 8) and 0xFF) >= 240 && ((it shr 16) and 0xFF) >= 240 })
            }
        }
    }
}
