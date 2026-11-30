package com.streamlinemyjob.inspect.core

/**
 * The colour picker's state (designs/stage-4-home-and-theme.md 4.2, "The colour picker"). HSV: a square whose x is saturation (0 to 1, left to
 * right) and whose y is value (1 to 0, top to bottom) for the current hue, and a hue bar from 0 to 360 degrees. Pure Kotlin.
 *
 * It keeps the colour it was opened on (or typed) exactly until the owner moves the square or the hue bar, so opening the picker and using it
 * without moving gives the same hex back (the HSV round trip would not always).
 */
class ColourPickerModel(opened: Int) {
    var hue: Double = 0.0
        private set
    var saturation: Double = 0.0
        private set
    var value: Double = 0.0
        private set
    private var kept: Int? = null

    init { moveTo(opened) }

    /** The colour now: the kept one when nothing was moved, else the HSV conversion. */
    val colour: Int get() = kept ?: ThemeColours.fromHsv(hue, saturation, value)

    /** Puts the picker on [c] (opening it, or a typed code) and keeps exactly [c] until it is moved. */
    fun moveTo(c: Int) {
        val hsv = ThemeColours.toHsv(c)
        // A grey has no hue: keep the hue bar where it was, so typing a grey does not throw the bar back to red.
        if (hsv[1] > 0.0 && hsv[2] > 0.0) hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
        kept = c and 0xFFFFFF
    }

    /** A tap or drag on the square at fractions [fx] (left 0 to right 1) and [fy] (top 0 to bottom 1). */
    fun setSquare(fx: Double, fy: Double) {
        saturation = fx.coerceIn(0.0, 1.0)
        value = 1.0 - fy.coerceIn(0.0, 1.0)
        kept = null
    }

    /** A tap or drag on the hue bar at fraction [fx] (left 0 to right 1); whole degrees. */
    fun setHue(fx: Double) {
        hue = Math.round(fx.coerceIn(0.0, 1.0) * 360.0).toDouble()
        kept = null
    }

    companion object {
        /** The fraction of a bar [size] pixels long that pixel [position] is at: the first pixel is 0 and the last is 1. */
        fun fraction(position: Float, size: Float): Double = if (size <= 1f) 0.0 else (position / (size - 1f)).toDouble().coerceIn(0.0, 1.0)
    }
}
