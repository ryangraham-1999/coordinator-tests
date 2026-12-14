package com.streamlinemyjob.inspect.ui

import android.graphics.Rect
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ryan 12 Dec: the Save button must stay visible above the keyboard on every form. This test raises the phone's REAL keyboard (the emulator's own
 * input method, not a faked inset) and checks the form's bottom action sits wholly above the keyboard's top edge, on screen.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardSaveTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun go(route: String) {
        instrumentation.runOnMainSync { TestHooks.nav()!!.navigate(route) }
        instrumentation.waitForIdleSync()
    }

    private fun check(name: String, route: String, field: String, action: String) {
        go(route)
        compose.waitForTag("nav-back")
        compose.waitForTag(field)
        compose.onNodeWithTag(field).performClick()
        var activity: android.app.Activity? = null
        // Ask for the keyboard the way a tap in a field does, on the real window.
        instrumentation.runOnMainSync {
            val a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            activity = a
            androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView).show(WindowInsetsCompat.Type.ime())
        }
        val a = activity!!
        var keyboardTop = Int.MAX_VALUE
        compose.waitLabelled("$name: the keyboard to show") {
            instrumentation.runOnMainSync {
                val v = a.window.decorView
                val shown = ViewCompat.getRootWindowInsets(v)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                val frame = Rect().also { v.getWindowVisibleDisplayFrame(it) }
                keyboardTop = if (shown) frame.bottom else Int.MAX_VALUE
            }
            keyboardTop != Int.MAX_VALUE
        }
        // Let the window finish resizing, then read where the action is on the screen.
        Thread.sleep(1500); instrumentation.waitForIdleSync()
        var actionBottom = -1
        var screenBottom = 0
        instrumentation.runOnMainSync {
            val v = a.window.decorView
            val frame = Rect().also { v.getWindowVisibleDisplayFrame(it) }
            keyboardTop = frame.bottom
            screenBottom = a.resources.displayMetrics.heightPixels
            val loc = IntArray(2); v.getLocationOnScreen(loc)
            actionBottom = loc[1] + compose.onNodeWithTag(action).fetchSemanticsNode().boundsInWindow.bottom.toInt()
        }
        assertTrue("$name: keyboard top $keyboardTop must be well above the screen bottom $screenBottom", keyboardTop < screenBottom - 100)
        assertTrue("$name: the action's bottom $actionBottom must be above the keyboard's top $keyboardTop", actionBottom <= keyboardTop)
        instrumentation.runOnMainSync { androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    }

    @Test
    fun saveStaysAboveTheKeyboardOnEachForm() {
        val w = ScreenWalk.prepare(instrumentation.targetContext, random("KeyboardSaveTest"))
        launchHome().use {
            check("new car form", Routes.vehicleForm(), "reg-input", "save")
            check("new inspection form", Routes.inspectionForm(w.vehicleId), "mileage-input", "save")
            check("person form", Routes.personForm(), "person-name", PERSON_ACTION)
        }
    }

    private companion object { const val PERSON_ACTION = "person-save" }
}
