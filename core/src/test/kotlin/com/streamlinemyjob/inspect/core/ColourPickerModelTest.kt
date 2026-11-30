package com.streamlinemyjob.inspect.core

import com.streamlinemyjob.inspect.core.ThemeColours.formatHex
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** The colour picker's model (designs/stage-4-home-and-theme.md 4.2): the worked examples, exactly, and the round trip that keeps the opened hex. */
class ColourPickerModelTest {
    private fun at(hueFraction: Double, fx: Double, fy: Double): String {
        val m = ColourPickerModel(0x1565C0)
        m.setHue(hueFraction)
        m.setSquare(fx, fy)
        return formatHex(m.colour)
    }

    @Test fun cornersOfTheSquare() {
        assertEquals("#FF0000", at(0.0, 1.0, 0.0)) // hue 0, top-right
        assertEquals("#FFFFFF", at(0.0, 0.0, 0.0)) // top-left
        assertEquals("#FFFFFF", at(0.6, 0.0, 0.0)) // top-left, any hue
    }

    @Test fun theBottomEdgeIsBlackForEveryHue() {
        val random = Random(4)
        repeat(50) {
            val hue = random.nextDouble()
            assertEquals("#000000", at(hue, random.nextDouble(), 1.0))
        }
        assertEquals("#000000", at(0.0, 0.0, 1.0))
        assertEquals("#000000", at(1.0, 1.0, 1.0))
    }

    @Test fun theHueBarsThirdIsGreen() {
        assertEquals("#00FF00", at(1.0 / 3.0, 1.0, 0.0))
        assertEquals("#0000FF", at(2.0 / 3.0, 1.0, 0.0))
        assertEquals("#FF0000", at(1.0, 1.0, 0.0)) // the right end of the bar is 360 degrees, red again
    }

    @Test fun openingAndUsingWithoutMovingKeepsTheExactHex() {
        assertEquals("#1565C0", formatHex(ColourPickerModel(0x1565C0).colour))
        val random = Random(9)
        repeat(20_000) {
            val c = random.nextInt(0x1000000)
            assertEquals(formatHex(c), formatHex(ColourPickerModel(c).colour))
        }
    }

    @Test fun movingDropsTheKeptColourAndTypingKeepsTheNewOne() {
        val m = ColourPickerModel(0x1565C0)
        m.setSquare(0.5, 0.5)
        assertEquals(ThemeColours.fromHsv(m.hue, 0.5, 0.5), m.colour)
        m.moveTo(0x2E7D32)
        assertEquals(0x2E7D32, m.colour)
    }

    @Test fun aGreyKeepsTheHueBar() {
        val m = ColourPickerModel(0x1565C0)
        val hue = m.hue
        m.moveTo(0x808080)
        assertEquals(hue, m.hue, 0.0)
        assertEquals(0x808080, m.colour)
    }

    @Test fun fractionsMapTheFirstPixelToZeroAndTheLastToOne() {
        assertEquals(0.0, ColourPickerModel.fraction(0f, 240f), 0.0)
        assertEquals(1.0, ColourPickerModel.fraction(239f, 240f), 0.0)
        assertEquals(1.0, ColourPickerModel.fraction(500f, 240f), 0.0)
        assertEquals(0.0, ColourPickerModel.fraction(-5f, 240f), 0.0)
    }
}
