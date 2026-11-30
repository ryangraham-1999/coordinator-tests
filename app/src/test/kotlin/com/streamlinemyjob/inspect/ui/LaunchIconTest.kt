package com.streamlinemyjob.inspect.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * S4.6 `LaunchIconTest` (designs/stage-4-home-and-theme.md 4.3, section 6): `designs/drawing/make_icon.py` run on the car drawing gives exactly the
 * committed launcher icon foreground, and the manifest names the icon and the round icon.
 */
class LaunchIconTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val app = File(System.getProperty("user.dir"))
    private val script = File(app.parentFile, "designs/drawing/make_icon.py")
    private val drawing = File(app, "src/main/assets/drawing/car-top.json")
    private val committed = File(app, "src/main/res/drawable/ic_launcher_foreground.xml")

    private fun made(): String {
        assertTrue("the script ${script.absolutePath} must exist", script.isFile)
        val out = temp.newFile()
        val p = ProcessBuilder("python3", "-I", script.path, drawing.path, out.path).redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText()
        assertEquals("make_icon.py failed: $log", 0, p.waitFor())
        return out.readText()
    }

    @Test fun theCommittedForegroundIsExactlyTheScriptsOutput() {
        assertEquals(made(), committed.readText())
    }

    @Test fun oneNumberEditedInTheCommittedFileFailsTheComparison() {
        val text = committed.readText()
        val first = Regex("""\d+\.\d+""").find(text.substringAfter("pathData=\""))!!.value
        val edited = text.replaceFirst("pathData=\"M$first", "pathData=\"M${first}1")
        assertNotEquals(text, edited)
        assertNotEquals(made(), edited)
    }

    @Test fun everyRegionIsOneSubpathInsideTheCentreSafeZone() {
        val text = committed.readText()
        val data = text.substringAfter("pathData=\"").substringBefore("\"")
        val regions = Regex(""""anchor":""").findAll(drawing.readText().substringBefore("\"decor\"")).count()
        assertEquals(regions, data.split("M").filter { it.isNotBlank() }.size)
        val numbers = Regex("""(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""").findAll(data).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
        // The centre safe zone of a 108 x 108 adaptive icon is the middle 66 x 66, so 21 to 87 (a hair more for rounding).
        assertTrue(numbers.all { (x, y) -> x in 20.9..87.1 && y in 20.9..87.1 })
        assertTrue("the outline fills the zone", numbers.maxOf { it.second } - numbers.minOf { it.second } > 60)
    }

    @Test fun theManifestNamesTheIconAndTheRoundIconAndTheAppTheme() {
        val manifest = File(app, "src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(manifest.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""))
        assertTrue(manifest.contains("android:theme=\"@style/Theme.Coordinator\""))
        for (n in listOf("ic_launcher", "ic_launcher_round")) {
            val xml = File(app, "src/main/res/mipmap-anydpi-v26/$n.xml").readText()
            assertTrue(xml.contains("@drawable/ic_launcher_foreground") && xml.contains("@color/ic_launcher_background"))
        }
        assertTrue(File(app, "src/main/res/values/colors.xml").readText().contains("<color name=\"ic_launcher_background\">#1565C0</color>"))
    }

    @Test fun theSplashIsPlainInLightAndDark() {
        for ((dir, parent, colour) in listOf(Triple("values", "Theme.Material.Light.NoActionBar", "#FAFAFA"), Triple("values-night", "Theme.Material.NoActionBar", "#121316"))) {
            val themes = File(app, "src/main/res/$dir/themes.xml").readText()
            assertTrue(themes.contains("parent=\"@android:style/$parent\""))
            assertTrue(themes.contains("android:windowSplashScreenAnimatedIcon\">@drawable/splash_blank"))
            assertTrue(themes.contains("android:windowSplashScreenBackground\">@color/splash_background"))
        }
        assertTrue(File(app, "src/main/res/values/colors.xml").readText().contains("<color name=\"splash_background\">#FAFAFA</color>"))
        assertTrue(File(app, "src/main/res/values-night/colors.xml").readText().contains("<color name=\"splash_background\">#121316</color>"))
    }
}
