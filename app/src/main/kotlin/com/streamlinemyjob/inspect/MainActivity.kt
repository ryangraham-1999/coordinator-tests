package com.streamlinemyjob.inspect

import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.streamlinemyjob.inspect.ui.CoordinatorNav
import com.streamlinemyjob.inspect.ui.theme.AppTheme
import java.util.concurrent.atomic.AtomicBoolean

/** The app's one activity (designs/stage-1-foundation.md 4.16). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as CoordinatorApp).container
        // The launch screen shows only on a fresh start (stage 4 design 4.4): not after a recreate (rotation, a return from the camera) or a resume.
        val showLaunch = savedInstanceState == null && !CoordinatorApp.launchShown
        setContent {
            AppTheme(container.themeState) { CoordinatorNav(container, showLaunch = showLaunch) }
        }
        holdFirstFrameForTheTheme(container)
    }

    /**
     * Waits for the theme (stage 4 design 4.4): reads it on another thread (opening the database sets it) and keeps the first frame from drawing until it
     * is read or 1,000 ms have passed, whichever is first, so there is no frame in the wrong colours. After the timeout it draws with the defaults and the
     * screens switch when the read ends.
     */
    private fun holdFirstFrameForTheTheme(container: AppContainer) {
        val content = findViewById<View>(android.R.id.content)
        val ready = AtomicBoolean(false)
        val started = SystemClock.uptimeMillis()
        Thread({
            try {
                container.database()
            } catch (e: RuntimeException) {
                // the screens report a database that cannot open; the first frame must not wait for it
            } finally {
                ready.set(true)
                content.post { content.invalidate() }
            }
        }, "theme-read").start()
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready.get() || SystemClock.uptimeMillis() - started >= THEME_WAIT_MS) {
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
                return false
            }
        })
        content.postDelayed({ content.invalidate() }, THEME_WAIT_MS)
    }

    private companion object {
        const val THEME_WAIT_MS = 1_000L
    }
}
