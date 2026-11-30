package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.data.TestRandom
import java.io.File
import org.junit.Assert.assertTrue
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screenshots (designs/stage-4-home-and-theme.md 4.7): walks every route in light and dark with the default theme and writes
 * `build/screenshots/<before|after>/<nn>-<route-name>-<light|dark>.png` (`nn` in walk order). Run on request only
 * (`scripts/check --only screenshots`, which passes `-Psmj.screenshots=<before|after>`); a plain run leaves it out.
 * A route Robolectric cannot render is written to `NOT-RENDERED.txt` with the reason (P2), not hidden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class ScreenshotTest {
    @get:Rule
    val photoDir = org.junit.rules.TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    private fun capture(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    /** Waits (without sleeping) until three captures in a row are identical: the screen's data has loaded and nothing moves. */
    private fun settle(): Bitmap {
        var last: Bitmap? = null
        var same = 0
        compose.waitUntil(20_000) {
            val now = capture()
            same = if (last?.sameAs(now) == true) same + 1 else 0
            last = now
            same >= 2
        }
        return last!!
    }

    @Test
    fun everyRouteInLightAndDark() {
        val dir = File(System.getProperty("smj.screenshotsDir") ?: error("run with -Psmj.screenshots=<before|after>")).also {
            it.deleteRecursively()
            it.mkdirs()
        }
        val random = TestRandom.forTest(ScreenshotTest::class.java.name)
        val world = ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), random, DirPhotoFolder(photoDir.root))
        val host = WalkHost(compose)
        host.show()
        ScreenWalk.requireAll(compose.runOnIdle { ScreenWalk.graphRoutes(host.nav) })
        val failed = ArrayList<String>()
        var written = 0
        ScreenWalk.routes.forEachIndexed { i, entry ->
            val nn = "%02d".format(i + 1)
            try {
                for (dark in listOf(false, true)) {
                    host.useDark(dark)
                    host.reach(entry, world)
                    val bitmap = settle()
                    File(dir, "$nn-${entry.name}-${if (dark) "dark" else "light"}.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "PNG write failed" }
                    }
                    written++
                }
            } catch (e: Throwable) {
                failed += "$nn ${entry.name} (${entry.route}): ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull().orEmpty().take(200)}"
            } finally {
                host.useDark(false)
            }
        }
        File(dir, "NOT-RENDERED.txt").writeText(if (failed.isEmpty()) "none\n" else failed.joinToString("\n", postfix = "\n"))
        println("SCREENSHOTS written=$written routes=${ScreenWalk.routes.size} not-rendered=${failed.size}")
        failed.forEach { println("NOT-RENDERED $it") }
        // P2: if most screens cannot be rendered the walk moves to the device tests (an amendment), so this is a failure, not a list.
        assertTrue("Robolectric rendered only ${ScreenWalk.routes.size - failed.size} of ${ScreenWalk.routes.size} routes", failed.size * 2 <= ScreenWalk.routes.size)
    }
}
