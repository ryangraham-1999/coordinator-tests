package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.MainActivity
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The fast mode Photo step with the REAL camera (CameraX on the emulator's virtual back camera), not the fake one: ryan's phone showed a black
 * preview and "No available camera can be found. Cams:0" there on 12 Dec 2026, which the fake-camera tests could not see. Each test takes a real
 * shot into the pending folder and checks no camera error is on screen:
 * - the Photo step opened straight away;
 * - the Photo step opened while the app is paused (as behind the permission dialog or the folder picker), then resumed;
 * - the app sent to the background from the Photo step and brought back;
 * - the Photo step left and opened again at once, so the old screen's clean-up runs while the new screen's camera is starting.
 */
@RunWith(AndroidJUnit4::class)
class FastPhotoRealCameraTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    // The real camera needs the real permission (the app's own check is overridden by TestHooks, Android's is not).
    @get:Rule
    val permission: androidx.test.rule.GrantPermissionRule = androidx.test.rule.GrantPermissionRule.grant(android.Manifest.permission.CAMERA)

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val pendingRoot get() = File(context.cacheDir, "pending")
    private var scenario: ActivityScenario<MainActivity>? = null

    private fun nav() = TestHooks.nav() ?: throw AssertionError("no navigation")

    private fun files(): List<File> = pendingRoot.listFiles()?.filter { it.isDirectory }.orEmpty().flatMap { it.listFiles().orEmpty().toList() }
        .filter { it.name.endsWith(".jpg") }

    private fun prepare(test: String): ScreenWalk.World {
        pendingRoot.deleteRecursively()
        val w = ScreenWalk.prepare(context, random("FastPhotoRealCameraTest.$test"))
        TestHooks.setCameraPermission(true)
        TestHooks.useRealCamera()
        return w
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestHooks.setCameraPermission(null)
    }

    private fun cameraErrors(): List<String> = compose.onAllNodes(hasTestTag("error")).fetchSemanticsNodes().mapNotNull { node ->
        node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString { it.text }
    }

    /** The phone's recent camera log lines, put in a failure's message so the public run's summary shows why (its artifacts cannot be fetched). */
    private fun cameraLog(): String = try {
        val pfd = instrumentation.uiAutomation.executeShellCommand("logcat -d -v brief -t 400")
        val text = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        text.lines().filter { l -> listOf("CameraX", "Camera2", "CameraStateRegistry", "UseCase", "ImageCapture", "PreviewView", "Capture", "camera").any { it in l } }
            .takeLast(30).joinToString(" | ") { it.take(200) }
    } catch (e: Exception) {
        "no log: $e"
    }

    private fun check(ok: Boolean, what: () -> String) {
        if (!ok) throw AssertionError("${what()}; on screen: ${cameraErrors()}; LOG: ${cameraLog()}")
    }

    /** Presses the shutter until one more real shot is in the pending folder (the first press may come before CameraX has bound). */
    private fun takeOneRealShot() {
        val before = files().size
        var attempts = 0
        while (files().size <= before) {
            check(attempts++ < 15) { "no real shot after $attempts presses" }
            if (attempts > 1) Thread.sleep(1000)
            compose.waitLabelled("the shutter to be free") {
                compose.onAllNodes(hasTestTag("pending-shutter")).fetchSemanticsNodes().any { n ->
                    !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled)
                }
            }
            compose.activate("pending-shutter")
            val finished = try {
                compose.waitLabelled("the shot to finish") {
                    files().size > before || cameraErrors().isNotEmpty() ||
                        compose.onAllNodes(hasTestTag("pending-shutter")).fetchSemanticsNodes().any { n ->
                            !n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled)
                        }
                }
                true
            } catch (e: AssertionError) {
                false
            }
            check(finished) { "the shot did not finish (press $attempts)" }
            // A shot the camera never answers (the shutter stuck grey on ryan's phone) must not happen at all.
            check(cameraErrors().none { "did not answer" in it }) { "the camera did not answer a shot (press $attempts)" }
        }
        check(cameraErrors().none { "No available camera" in it }) { "a camera error is on screen" }
    }

    @Test
    fun aRealShotIsTakenOnThePhotoStep() {
        val w = prepare("straight")
        scenario = launchHome()
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, "INTERIOR")) }
        compose.waitForTag("pending-shutter")
        takeOneRealShot()
        takeOneRealShot()
    }

    @Test
    fun aRealShotIsTakenAfterTheAppGoesToTheBackgroundAndComesBack() {
        val w = prepare("background")
        val s = launchHome().also { scenario = it }
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, "INTERIOR")) }
        compose.waitForTag("pending-shutter")
        takeOneRealShot()
        // Out of sight (as when another app is opened) and back: Android takes the camera away, and it must come back.
        s.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(1500)
        s.moveToState(Lifecycle.State.RESUMED)
        compose.waitForTag("pending-shutter")
        takeOneRealShot()
    }

    @Test
    fun aRealShotIsTakenWhenThePhotoStepOpensWhileTheAppIsPaused() {
        val w = prepare("paused")
        val s = launchHome().also { scenario = it }
        // Paused but visible, as when the camera permission dialog or the folder picker is in front.
        s.moveToState(Lifecycle.State.STARTED)
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, "INTERIOR")) }
        Thread.sleep(1500)
        s.moveToState(Lifecycle.State.RESUMED)
        compose.waitForTag("pending-shutter")
        takeOneRealShot()
    }

    @Test
    fun aRealShotIsTakenAfterLeavingAndOpeningThePhotoStepAgain() {
        val w = prepare("again")
        scenario = launchHome()
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, "INTERIOR")) }
        compose.waitForTag("pending-shutter")
        takeOneRealShot()
        // Leave (Discard) and open the next one at once: the old screen lets go of the camera while the new one starts it.
        compose.click("nav-back")
        compose.waitForTag("fast-discard-dialog")
        compose.click("fast-discard")
        compose.waitForNoTag("fast-photo")
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, "WHEELS")) }
        compose.waitForTag("pending-shutter")
        Thread.sleep(2000)
        takeOneRealShot()
        // The preview is still bound a while later (the old screen's clean-up did not unbind it).
        Thread.sleep(2000)
        takeOneRealShot()
    }
}
