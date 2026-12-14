package com.streamlinemyjob.inspect.ui

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * S4.8b's finding editor layout (designs/stage-4-home-and-theme.md 4.9a): the photos come before the area, damage and action chips;
 * "Take photo" and "Add from gallery" sit side by side with a gap; chips that wrap onto a new line never touch the line above; and the
 * "more below" arrow (`scroll-more`) shows while the form can scroll further, scrolls it on when tapped, and goes at the end. The
 * scrolling is done with a real finger's swipes, injected into the system's input pipeline in real time (as `FingerDragTest` does).
 */
@RunWith(AndroidJUnit4::class)
class FindingLayoutTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun openNewFinding(test: String) {
        val random = random("${FindingLayoutTest::class.qualifiedName}.$test")
        reset()
        val repository = container.repository()
        val vehicle = (repository.addVehicle(RegGenerator(random).next().typed) as Ok).value
        val inspection = (repository.addInspection(vehicle, "01/10/2026", "${random.nextInt(200_000)}") as Ok).value
        compose.click("vehicle-row:$vehicle")
        compose.click("inspection-row:$inspection")
        compose.click("finding-add")
        compose.waitForTag("photo-take")
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    private fun nodes(prefix: String): List<SemanticsNode> = compose.onAllNodes(
        androidx.compose.ui.test.SemanticsMatcher("tag starts $prefix") { (it.config.getOrNull(SemanticsProperties.TestTag) ?: "").startsWith(prefix) },
        useUnmergedTree = true,
    ).fetchSemanticsNodes()

    private val density get() = compose.density.density

    @Test
    fun thePhotosComeFirstAndTheirButtonsSitSideBySide() {
        launch().use {
            openNewFinding("order")
            val take = node("photo-take").boundsInRoot
            val gallery = node("photo-gallery").boundsInRoot
            // Every area, damage and action chip on the form (a node not placed yet reads 0 x 0 and is left out). The area tabs sit
            // just above the area chips, inside the tab row, so the area chips stand for them.
            val firstChip = (nodes("value:") + listOf(node("action-none")))
                .filter { it.size.height > 0 && it.size.width > 0 }.minOf { it.positionInRoot.y }
            assertTrue("the photo buttons (${take.top}) are above every chip and tab ($firstChip)", take.bottom <= firstChip)
            assertEquals("side by side: same top", take.top, gallery.top, 1f)
            val gap = (gallery.left - take.right) / density
            assertTrue("a gap of $gap dp between them", gap >= 6f)
            assertTrue("each about half the width", Math.abs(take.width - gallery.width) <= 2f)
        }
    }

    @Test
    fun chipsThatWrapNeverTouchTheLineAbove() {
        launch().use {
            openNewFinding("gaps")
            val damages = container.repository().offeredValues(Role.DAMAGE).map { node("value:${it.valueId}") }
            val actions = container.repository().offeredValues(Role.ACTION).map { node("value:${it.valueId}") } + node("action-none")
            for ((name, chips) in listOf("damage" to damages, "action" to actions)) {
                val rows = chips.map { it.boundsInRoot }.groupBy { Math.round(it.top) }.toSortedMap()
                val tops = rows.keys.toList()
                for (i in 1 until tops.size) {
                    val upperBottom = rows.getValue(tops[i - 1]).maxOf { it.bottom }
                    val gap = (tops[i] - upperBottom) / density
                    assertTrue("$name chips: line ${i + 1} is $gap dp below line $i", gap >= 6f)
                }
            }
        }
    }

    @Test
    fun theMoreBelowArrowShowsUntilTheEndAndATapScrollsOn() = withinSeconds(150) {
        launch().use {
            openNewFinding("cue")
            compose.waitForTag("scroll-more")
            // A tap on the arrow scrolls the form on.
            val before = node("photo-take").boundsInRoot.top
            compose.click("scroll-more")
            compose.waitLabelled("the form scrolled") { node("photo-take").boundsInRoot.top < before - 50 }
            // Real swipes up, in the middle of the form, until the end: then the arrow is gone.
            var swipes = 0
            while (compose.onAllNodes(androidx.compose.ui.test.hasTestTag("scroll-more")).fetchSemanticsNodes().isNotEmpty() && swipes < 20) {
                swipeUp()
                swipes++
            }
            compose.waitForNoTag("scroll-more")
            assertTrue("reached the end in $swipes swipes", swipes < 20)
            // Swiping back down shows it again.
            swipeDown()
            compose.waitForTag("scroll-more")
        }
    }

    private fun swipeUp() = swipe(0.70f, 0.30f)
    private fun swipeDown() = swipe(0.30f, 0.70f)

    /** A finger on the form at [from] of its height, moved to [to] in 20 steps of 16 ms, then lifted. */
    private fun swipe(from: Float, to: Float) {
        val form = node("finding-form").boundsInWindow
        val origin = windowOrigin()
        val x = origin[0] + form.left + form.width * 0.9f
        val y0 = origin[1] + form.top + form.height * from
        val y1 = origin[1] + form.top + form.height * to
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, x, y0)
        for (i in 1..20) {
            pass(16)
            send(down, MotionEvent.ACTION_MOVE, x, y0 + (y1 - y0) * i / 20)
        }
        pass(16)
        send(down, MotionEvent.ACTION_UP, x, y1)
        pass(400)
        compose.waitForIdle()
    }

    private fun send(downTime: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        instrumentation.uiAutomation.injectInputEvent(event, true)
        event.recycle()
    }

    private fun pass(ms: Long) {
        val until = SystemClock.uptimeMillis() + ms
        compose.waitUntil(ms + 5_000) { SystemClock.uptimeMillis() >= until }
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

    /** Runs [body] on a worker thread and fails if it is not done in [seconds]: a stuck gesture must never hang the run. */
    private fun withinSeconds(seconds: Long, body: () -> Unit) {
        var failure: Throwable? = null
        val worker = Thread { try { body() } catch (t: Throwable) { failure = t } }
        worker.start()
        worker.join(seconds * 1000)
        if (worker.isAlive) throw AssertionError("stuck after $seconds s")
        failure?.let { throw it }
    }
}
