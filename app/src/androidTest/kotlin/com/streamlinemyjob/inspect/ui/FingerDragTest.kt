package com.streamlinemyjob.inspect.ui

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.photo.PhotoEncoder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.util.Random
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The press-hold-drag of the photo strip (designs/stage-2-camera.md 4.7, C5) with a real finger's input: the touches are injected into
 * the system's input pipeline (`UiAutomation.injectInputEvent`) in real time, the way a finger's arrive, not through Compose's test
 * input and its test clock. The hold is waited out by the clock. It checks that the order stored in the database changed, and that it
 * survives a reopen. Items are reached by tag.
 */
@RunWith(AndroidJUnit4::class)
class FingerDragTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun addRealPhotos(findingId: String, random: Random, n: Int) {
        val repository = container.repository()
        repeat(n) {
            val img = ImageGenerator.smooth(640, 480, random.asKotlinRandom())
            val bitmap = android.graphics.Bitmap.createBitmap(img.pixels, img.width, img.height, android.graphics.Bitmap.Config.ARGB_8888)
            val e = PhotoEncoder.encode(bitmap, 0, repository.stampInfo(findingId)) as PhotoEncoder.Encoded
            check(repository.addPhoto(findingId, e.bytes, e.width, e.height, e.quality, e.reduced) is Ok)
        }
    }

    /** Waits [ms] of real time without blocking the app (the compose rule keeps the screen drawing). */
    private fun ComposeTestRule.pass(ms: Long) {
        val until = SystemClock.uptimeMillis() + ms
        waitUntil(ms + 5_000) { SystemClock.uptimeMillis() >= until }
    }

    private class Finger(val downTime: Long) {
        val log = StringBuilder()
    }

    private fun send(finger: Finger, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(finger.downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        val ok = instrumentation.uiAutomation.injectInputEvent(event, true)
        finger.log.append(if (action == MotionEvent.ACTION_DOWN) "D" else if (action == MotionEvent.ACTION_UP) "U" else "m").append(if (ok) "" else "!")
        event.recycle()
    }

    /**
     * Press on photo [index] of the strip, hold [holdMs] (with [jitter] pixels of wobble every 16 ms when set, as a real finger has),
     * drag [places] places to the right in steps of 16 ms, release. Returns what it did.
     */
    private fun dragPhoto(photoId: String, places: Int, holdMs: Long, jitter: Float, afterHold: (String) -> Unit = {}): String {
        val node = compose.onNodeWithTag("photo:$photoId").fetchSemanticsNode()
        val rootOnScreen = windowOrigin()
        val bounds = node.boundsInWindow
        val x0 = rootOnScreen[0] + bounds.center.x
        val y0 = rootOnScreen[1] + bounds.center.y
        val width = bounds.width
        val finger = Finger(SystemClock.uptimeMillis())
        note("injecting down at $x0,$y0")
        send(finger, MotionEvent.ACTION_DOWN, x0, y0)
        note("down injected")
        val holdEnd = SystemClock.uptimeMillis() + holdMs
        var wobble = 0f
        while (SystemClock.uptimeMillis() < holdEnd) {
            if (jitter > 0f) {
                wobble = if (wobble == 0f) jitter else -wobble
                send(finger, MotionEvent.ACTION_MOVE, x0 + wobble, y0)
            }
            compose.pass(16)
        }
        note("hold over")
        afterHold(photoId)
        val steps = 24
        val total = width * places
        for (i in 1..steps) {
            send(finger, MotionEvent.ACTION_MOVE, x0 + total * i / steps, y0)
            compose.pass(16)
        }
        note("moved")
        compose.pass(100)
        send(finger, MotionEvent.ACTION_UP, x0 + total, y0)
        note("up injected")
        return "x0=$x0 y0=$y0 width=$width events=${finger.log}"
    }

    private fun windowOrigin(): IntArray {
        val out = IntArray(2)
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            activity.window.decorView.getLocationOnScreen(out)
        }
        return out
    }

    /** What the scenario has done so far, so a test that gets stuck says where. */
    private val progress = StringBuffer()

    private fun note(text: String) {
        progress.append(text).append(" | ")
    }

    /** Runs [body] on a worker thread and fails with [progress] if it is not done in [seconds]: a stuck gesture must never hang the run. */
    private fun withinSeconds(seconds: Long, body: () -> Unit) {
        progress.setLength(0)
        var failure: Throwable? = null
        val worker = Thread { try { body() } catch (t: Throwable) { failure = t } }
        worker.start()
        worker.join(seconds * 1000)
        if (worker.isAlive) {
            // The test runs in the app's process: the app's main thread stack and the test worker's say where it is stuck.
            val main = android.os.Looper.getMainLooper().thread.stackTrace.take(25).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            val work = worker.stackTrace.take(12).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            throw AssertionError("stuck after $seconds s. Progress: $progress MAIN: $main WORKER: $work")
        }
        failure?.let { throw it }
    }

    private fun scenario(name: String, jitter: Float, afterHold: (String) -> Unit = {}) = withinSeconds(150) { scenarioBody(name, jitter, afterHold) }

    private fun scenarioBody(name: String, jitter: Float, afterHold: (String) -> Unit) {
        val random = random("${FingerDragTest::class.qualifiedName}.$name")
        TestDocumentsProvider.reset(context)
        reset()
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "27/11/2026", "${random.nextInt(200_000)}") as Ok).value
        val area = repository.offeredValues(Role.AREA)[0].valueId
        val damage = repository.offeredValues(Role.DAMAGE)[0].valueId
        val finding = (repository.addFinding(inspection, area, damage, ActionChoice.NotChosen, null, false) as Ok).value
        addRealPhotos(finding, random, 4)
        val before = repository.photosForFinding(finding).map { it.id }
        launch().use {
            note("launched")
            compose.click("vehicle-row:$vehicle")
            compose.click("inspection-row:$inspection")
            compose.click("finding-row:$finding")
            note("on the finding")
            before.forEach { compose.waitForTag("photo:$it") }
            // The strip is itself a scroller, so the screen is scrolled by the button just below it.
            compose.onNodeWithTag("photo-take").performScrollTo()
            compose.waitForIdle()
            note("strip in view")
            val done = dragPhoto(before[0], places = 2, holdMs = 700, jitter = jitter, afterHold = afterHold)
            val expected = listOf(before[1], before[2], before[0], before[3])
            try {
                compose.waitLabelled("the new order") { container.repository().photosForFinding(finding).map { it.id } == expected }
            } catch (e: AssertionError) {
                val now = container.repository().photosForFinding(finding).map { before.indexOf(it.id) }
                throw AssertionError("order is now $now (wanted [1, 2, 0, 3]); $done")
            }
            assertEquals(expected, container.repository().photosForFinding(finding).map { it.id })
            assertEquals(listOf(0, 1, 2, 3), container.repository().photosForFinding(finding).map { it.position })
            // The owner has now moved a photo, so the hint that teaches it is done with.
            // The hint is dismissed by the screen after the move is stored (`FindingEditorViewModel.movePhoto`), a moment after
            // the new order can first be read; reading the count once here raced it (expected 3 but was 1). Wait for it.
            compose.waitLabelled("the move hint to be done with") {
                container.hints.shownCount(com.streamlinemyjob.inspect.photo.HintStore.MOVE_PHOTO) == com.streamlinemyjob.inspect.photo.HintStore.SHOW_TIMES
            }
            note("order checked")
        }
    }

    @Test
    fun aFingerThatHoldsStillThenDragsTwoPlacesReordersThePhotos() = scenario("still", jitter = 0f)

    @Test
    fun aFingerWithTheWobbleOfARealHoldThenDragsTwoPlacesReordersThePhotos() = scenario("wobble", jitter = 2f)

    /** A thumb's hold moves a couple of millimetres (30 px is under 2 mm here); that is still a hold, not a scroll of the strip. */
    @Test
    fun aThumbThatWobblesAboutTwoMillimetresWhileHoldingThenDragsReordersThePhotos() = scenario("thumb", jitter = 30f)

    /** Holding a photo buzzes once and lifts it (bigger, with a shadow: its state says "Lifted") before it moves; dropped, it is not lifted. */
    @Test
    fun holdingAPhotoBuzzesOnceAndLiftsItUntilItIsDropped() {
        var liftsAtTheHold = -1
        var stateAtTheHold: String? = null
        scenario("lift", jitter = 2f) { photoId ->
            compose.waitLabelled("the photo to be lifted") {
                compose.onNodeWithTag("photo:$photoId").fetchSemanticsNode().config
                    .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription) == LIFTED
            }
            stateAtTheHold = compose.onNodeWithTag("photo:$photoId").fetchSemanticsNode().config
                .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription)
            liftsAtTheHold = container.liftCount
        }
        assertEquals(LIFTED, stateAtTheHold)
        assertEquals("one buzz and lift per hold", 1, liftsAtTheHold)
        assertEquals(1, container.liftCount)
    }
}
