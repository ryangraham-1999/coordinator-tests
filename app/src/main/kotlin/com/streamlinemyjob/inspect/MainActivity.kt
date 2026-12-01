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
        OffMainWatch.start()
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


/** Investigation only: finds any thread other than main inside Compose's measure/layout/draw/semantics observation, and dumps every thread on a crash. */
object OffMainWatch {
    @Volatile private var started = false
    private val seen = java.util.Collections.synchronizedSet(HashSet<String>())

    fun start() {
        if (started) return
        started = true
        android.util.Log.e("OFFMAIN", "watch started; main id=${android.os.Looper.getMainLooper().thread.id}")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> dumpAll("uncaught on ${t.name} id=${t.id}: $e"); prev?.uncaughtException(t, e) }
        val main = android.os.Looper.getMainLooper().thread
        val prevMain = main.uncaughtExceptionHandler
        if (prevMain != null) main.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { t, e -> dumpAll("main handler: $e"); prevMain.uncaughtException(t, e) }
        Thread({
            while (true) {
                try {
                    for ((t, stack) in Thread.getAllStackTraces()) {
                        if (t === main) continue
                        val hit = stack.any { (it.className.startsWith("androidx.compose.runtime.snapshots.SnapshotStateObserver") && it.methodName == "observeReads") || it.className.startsWith("androidx.compose.runtime.Recomposer") || it.className.startsWith("androidx.compose.runtime.ComposerImpl") || it.className.startsWith("androidx.compose.ui.node.LayoutNode") || it.className.startsWith("androidx.compose.ui.node.MeasureAndLayoutDelegate") || it.className.startsWith("androidx.compose.ui.node.NodeChain") }
                        if (hit) {
                            val text = stack.take(60).joinToString("\n") { "    at $it" }
                            val key = t.name + stack.take(25).joinToString()
                            if (seen.add(key)) android.util.Log.e("OFFMAIN", "Compose observation on thread ${t.name} id=${t.id}:\n$text")
                        }
                    }
                    Thread.sleep(5)
                } catch (e: Throwable) {
                    android.util.Log.e("OFFMAIN", "watch error $e")
                }
            }
        }, "OffMainWatch").apply { isDaemon = true; start() }
    }

    fun dumpAll(why: String) {
        val sb = StringBuilder("ALL THREADS at $why\n")
        for ((t, stack) in Thread.getAllStackTraces()) {
            sb.append("Thread ${t.name} id=${t.id} state=${t.state}\n")
            stack.take(80).forEach { sb.append("    at ").append(it).append('\n') }
        }
        sb.toString().chunked(3500).forEach { android.util.Log.e("OFFMAIN", it) }
    }
}
