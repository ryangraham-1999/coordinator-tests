package com.streamlinemyjob.inspect.core

import com.streamlinemyjob.inspect.core.ThemeColours.formatHex
import com.streamlinemyjob.inspect.core.ThemeColours.ink
import com.streamlinemyjob.inspect.core.ThemeColours.parseColour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random

/** designs/stage-4-home-and-theme.md 4.2 and section 6 "ThemeColoursTest". */
class ThemeColoursTest {
    private val light = false
    private val dark = true

    private fun hex(s: String) = parseColour(s)!!

    // ---- worked examples 1-5 ----

    @Test fun example1BlueLight() {
        assertEquals("#1463BB", formatHex(ink(hex("#1565C0"), light)))
        val s = ThemeColours.scheme(hex("#1565C0"), hex("#F57C00"), light)
        assertEquals("#FFFFFF", formatHex(s.onPrimary))
        assertEquals("#C1D5EC", formatHex(s.primaryContainer))
        assertTrue(ThemeColours.adjusted(hex("#1565C0"), light))
        // 5.51:1 on the main surface, 4.4:1 on surfaceContainerHighest
        assertEquals(5.51, ThemeColours.contrast(hex("#1565C0"), hex("#FAFAFA")), 0.01)
        assertEquals(4.4, ThemeColours.contrast(hex("#1565C0"), hex("#E2E2E6")), 0.05)
    }

    @Test fun example2BlueDark() {
        assertEquals("#5DA1ED", formatHex(ink(hex("#1565C0"), dark)))
        val s = ThemeColours.scheme(hex("#1565C0"), hex("#F57C00"), dark)
        assertEquals("#000000", formatHex(s.onPrimary))
        assertEquals("#132840", formatHex(s.primaryContainer))
        assertTrue(ThemeColours.adjusted(hex("#1565C0"), dark))
    }

    @Test fun example3AmberPrimary() {
        assertEquals("#825E02", formatHex(ink(hex("#FBC02D"), light)))
        assertEquals("#000000", formatHex(ThemeColours.onColour(hex("#FBC02D"))))
        assertEquals("#FBC02D", formatHex(ink(hex("#FBC02D"), dark)))
        assertTrue(!ThemeColours.adjusted(hex("#FBC02D"), dark))
        assertEquals(1.6, ThemeColours.contrast(hex("#FBC02D"), hex("#FAFAFA")), 0.1)
    }

    @Test fun defaultSecondaryIsTheSlateSwatch() {
        assertEquals(hex("#37474F"), ThemeColours.DEFAULT_SECONDARY)
        assertEquals(ThemeColours.DEFAULT_SECONDARY, ThemeColours.Swatches.first { it.first == "Slate" }.second)
    }

    @Test fun example4OrangeSecondary() {
        assertEquals("#9E5000", formatHex(ink(hex("#F57C00"), light)))
        assertEquals("#F57C00", formatHex(ink(hex("#F57C00"), dark)))
        assertEquals("#000000", formatHex(ThemeColours.onColour(hex("#F57C00"))))
        assertEquals("#F9DABC", formatHex(ThemeColours.scheme(hex("#1565C0"), hex("#F57C00"), light).secondaryContainer))
        assertEquals("#4B2D10", formatHex(ThemeColours.scheme(hex("#1565C0"), hex("#F57C00"), dark).secondaryContainer))
    }

    @Test fun example5WhiteAndBlack() {
        assertEquals("#636363", formatHex(ink(hex("#FFFFFF"), light)))
        assertEquals("#000000", formatHex(ThemeColours.onColour(hex("#FFFFFF"))))
        assertEquals("#9E9E9E", formatHex(ink(hex("#000000"), dark)))
    }

    // ---- typed colours ----

    @Test fun everyTypedFormIsTheSameColour() {
        for (t in listOf("1565c0", " #1565c0 ", "#1565C0", "rgb(21, 101, 192)", "21 101 192", "21,101,192", "21, 101, 192", "RGB( 21 , 101 , 192 )")) {
            assertEquals(t, 0x1565C0, parseColour(t))
        }
    }

    @Test fun badTypedColoursAreRefused() {
        for (t in listOf("#156", "#1565C0FF", "256, 0, 0", "21, 101", "21, 101, 192, 7", "-1, 0, 0", "21.5, 101, 192", "rgb(21, 101, 192", "", "#", "blue", "#GGGGGG")) {
            assertNull(t, parseColour(t))
        }
    }

    @Test fun typedColoursRoundTrip() {
        val r = Random(7)
        repeat(2000) {
            val c = r.nextInt(0x1000000)
            assertEquals(c, parseColour(ThemeColours.formatHex(c)))
            assertEquals(c, parseColour(ThemeColours.formatRgb(c)))
            assertEquals(c, parseColour("rgb(${ThemeColours.formatRgb(c)})"))
        }
    }

    // ---- the neutral table ----

    @Test fun neutralTableReaches() {
        fun min(n: ThemeColours.Neutrals, text: Int) = n.surfaces.minOf { ThemeColours.contrast(text, it.second) }
        assertTrue(min(ThemeColours.LightNeutrals, ThemeColours.LightNeutrals.onSurface) >= 13.2)
        assertTrue(min(ThemeColours.DarkNeutrals, ThemeColours.DarkNeutrals.onSurface) >= 7.2)
        assertTrue(min(ThemeColours.LightNeutrals, ThemeColours.LightNeutrals.onSurfaceVariant) >= 7.2)
        assertTrue(min(ThemeColours.DarkNeutrals, ThemeColours.DarkNeutrals.onSurfaceVariant) >= 5.5)
        assertTrue(min(ThemeColours.LightNeutrals, ThemeColours.LightNeutrals.error) >= 5.0)
        assertTrue(min(ThemeColours.DarkNeutrals, ThemeColours.DarkNeutrals.error) >= 7.1)
    }

    // ---- properties ----

    private fun randomAccent(r: Random): Int = when (r.nextInt(10)) {
        0 -> ThemeColours.Swatches[r.nextInt(12)].second
        1 -> listOf(0xFFFFFF, 0x000000, 0xFFFF00, 0x767676, 0x777777)[r.nextInt(5)]
        else -> r.nextInt(0x1000000)
    }

    @Test fun everyPairOfThePairTableReachesTheThresholdForRandomAccents() {
        val r = Random(11)
        repeat(2000) {
            val p = randomAccent(r)
            val s = randomAccent(r)
            for (dark in listOf(false, true)) {
                val scheme = ThemeColours.scheme(p, s, dark)
                for (pair in ThemeColours.pairTable(scheme, p, s)) {
                    assertTrue("P=${formatHex(p)} S=${formatHex(s)} dark=$dark: $pair", pair.contrast >= ThemeColours.TEXT_CONTRAST)
                }
            }
        }
    }

    @Test fun inkEndsWithinTheStepsAndLeavesAGoodColourAlone() {
        val r = Random(13)
        repeat(3000) {
            val c = randomAccent(r)
            for (dark in listOf(false, true)) {
                val surfaces = ThemeColours.neutrals(dark).surfaces.map { it.second }
                val i = ink(c, dark)
                assertTrue("${formatHex(c)} dark=$dark -> ${formatHex(i)}", surfaces.all { ThemeColours.contrast(i, it) >= 4.5 })
                if (surfaces.all { ThemeColours.contrast(c, it) >= 4.5 }) assertEquals(c, i)
            }
        }
    }

    @Test fun containersKeepOnSurfaceReadable() {
        val r = Random(17)
        repeat(3000) {
            val p = randomAccent(r)
            assertTrue(ThemeColours.contrast(ThemeColours.LightNeutrals.onSurface, ThemeColours.scheme(p, p, false).primaryContainer) >= 9.0)
            assertTrue(ThemeColours.contrast(ThemeColours.DarkNeutrals.onSurface, ThemeColours.scheme(p, p, true).primaryContainer) >= 6.4)
        }
    }

    @Test fun onColourReaches4_58() {
        val r = Random(19)
        repeat(5000) {
            val c = r.nextInt(0x1000000)
            val on = ThemeColours.onColour(c)
            assertTrue(formatHex(c), ThemeColours.contrast(on, c) >= 4.58)
        }
    }

    // ---- planted failures ----

    @Test fun aPlantedLowContrastPairIsReportedByName() {
        val bad = ThemeColours.ColourPair("primary on background", hex("#FBC02D"), hex("#FAFAFA"))
        assertTrue(bad.contrast < ThemeColours.TEXT_CONTRAST)
        assertTrue(bad.toString().startsWith("primary on background"))
    }

    @Test fun aPairTableBuiltWithPInsteadOfInkFailsForAmber() {
        val amber = hex("#FBC02D")
        val s = ThemeColours.scheme(amber, amber, false)
        val naive = ThemeColours.pairTable(s, amber, amber).filter { it.name.startsWith("primary on") }.map { ThemeColours.ColourPair(it.name, amber, it.background) }
        if (naive.all { it.contrast >= ThemeColours.TEXT_CONTRAST }) fail("Amber as raw primary must fail the contrast")
    }

    // ---- HSV (the picker's model) ----

    @Test fun hsvExamples() {
        assertEquals("#FF0000", formatHex(ThemeColours.fromHsv(0.0, 1.0, 1.0)))
        assertEquals("#FFFFFF", formatHex(ThemeColours.fromHsv(200.0, 0.0, 1.0)))
        assertEquals("#00FF00", formatHex(ThemeColours.fromHsv(120.0, 1.0, 1.0)))
        for (h in listOf(0.0, 90.0, 217.0, 359.0)) assertEquals("#000000", formatHex(ThemeColours.fromHsv(h, 0.6, 0.0)))
    }

    @Test fun hsvRoundTripsRandomColours() {
        val r = Random(23)
        repeat(2000) {
            val c = r.nextInt(0x1000000)
            val hsv = ThemeColours.toHsv(c)
            assertEquals(formatHex(c), formatHex(ThemeColours.fromHsv(hsv[0], hsv[1], hsv[2])))
        }
    }

    // ---- Your colours ----

    @Test fun yourColoursKeepEightNewestFirstWithNoRepeatsAndNoSwatches() {
        var custom = emptyList<Int>()
        val r = Random(29)
        val seen = mutableListOf<Int>()
        repeat(30) {
            val c = r.nextInt(0x1000000)
            custom = ThemeSettings.withCustom(custom, c)
            seen.add(0, c)
            assertEquals(seen.distinct().take(8), custom)
        }
        val before = custom
        assertEquals(before, ThemeSettings.withCustom(before, 0x1565C0))
        assertEquals(listOf(before[3]) + before.filter { it != before[3] }, ThemeSettings.withCustom(before, before[3]))
    }
}
