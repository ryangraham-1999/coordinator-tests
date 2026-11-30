package com.streamlinemyjob.inspect.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Colours for the theme (designs/stage-4-home-and-theme.md 4.2): parsing and writing typed colours, contrast, `onColour`, `ink`,
 * `mix`, the neutral tables, the scheme for one mode and the pair table. Pure Kotlin, no Android. A colour is an opaque `0xRRGGBB` [Int].
 */
object ThemeColours {
    /** Text must reach this contrast (WCAG 2) against what it sits on; there is no large-text exception. */
    const val TEXT_CONTRAST = 4.5

    /** `ink` takes at most this many steps (4.2). */
    const val MAX_INK_STEPS = 100

    const val WHITE = 0xFFFFFF
    const val BLACK = 0x000000

    /** The 12 swatches in order (4.2). */
    val Swatches: List<Pair<String, Int>> = listOf(
        "Blue" to 0x1565C0, "Navy" to 0x283593, "Teal" to 0x00838F, "Green" to 0x2E7D32, "Red" to 0xC62828, "Pink" to 0xAD1457,
        "Purple" to 0x6A1B9A, "Orange" to 0xF57C00, "Amber" to 0xFBC02D, "Brown" to 0x4E342E, "Slate" to 0x37474F, "Black" to 0x000000,
    )

    const val DEFAULT_PRIMARY = 0x1565C0
    const val DEFAULT_SECONDARY = 0x37474F

    /** True if [c] is one of the 12 swatches. */
    fun isSwatch(c: Int): Boolean = Swatches.any { it.second == c }

    // ---- Typed colours ----

    private val HEX = Regex("^#?([0-9a-fA-F]{6})$")
    private val RGB = Regex("^(?:rgb\\(\\s*(.*?)\\s*\\)|(.*))$", RegexOption.IGNORE_CASE)
    private val SEP = Regex("[,\\s]+")
    private val WHOLE = Regex("^[0-9]{1,3}$")

    /** Reads a typed colour: a hex code (`#1565C0`, `1565c0`) or three whole numbers 0 to 255 (`21, 101, 192`, `rgb(21 101 192)`); null is `COLOUR_BAD`. */
    fun parseColour(text: String): Int? {
        val t = text.trim()
        HEX.matchEntire(t)?.let { return it.groupValues[1].toInt(16) }
        val m = RGB.matchEntire(t) ?: return null
        val inner = (m.groups[1]?.value ?: m.groups[2]?.value ?: return null).trim()
        if (inner.isEmpty()) return null
        val parts = inner.split(SEP)
        if (parts.size != 3 || parts.any { !WHOLE.matches(it) }) return null
        val n = parts.map { it.toInt() }
        if (n.any { it > 255 }) return null
        return (n[0] shl 16) or (n[1] shl 8) or n[2]
    }

    /** `#RRGGBB`, upper case. */
    fun formatHex(c: Int): String = "#%06X".format(c and 0xFFFFFF)

    /** `21, 101, 192`. */
    fun formatRgb(c: Int): String = "${red(c)}, ${green(c)}, ${blue(c)}"

    fun red(c: Int): Int = (c shr 16) and 0xFF
    fun green(c: Int): Int = (c shr 8) and 0xFF
    fun blue(c: Int): Int = c and 0xFF
    fun rgb(r: Int, g: Int, b: Int): Int = (r shl 16) or (g shl 8) or b

    // ---- Contrast ----

    private fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(c: Int): Double = 0.2126 * linear(red(c)) + 0.7152 * linear(green(c)) + 0.0722 * linear(blue(c))

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Black or white, whichever has the higher contrast with [c] (white on a tie). */
    fun onColour(c: Int): Int = if (contrast(c, WHITE) >= contrast(c, BLACK)) WHITE else BLACK

    /**
     * Each channel `round(a*t + b*(1-t))`. A value exactly halfway rounds to the even neighbour (`Math.rint`), because 4.2's worked examples
     * 2 and 4 (`#132840`, `#F9DABC`) only come out that way (`Math.round` gives `#132841` and `#F9DBBC`): a flag for the designer.
     */
    fun mix(a: Int, b: Int, t: Double): Int = rgb(mixChannel(red(a), red(b), t), mixChannel(green(a), green(b), t), mixChannel(blue(a), blue(b), t))

    private fun mixChannel(a: Int, b: Int, t: Double): Int = Math.rint(a * t + b * (1 - t)).toInt()

    // ---- HSL and HSV ----

    /** hue 0..1, saturation 0..1, lightness 0..1 */
    private fun toHsl(c: Int): DoubleArray {
        val r = red(c) / 255.0
        val g = green(c) / 255.0
        val b = blue(c) / 255.0
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return doubleArrayOf(0.0, 0.0, l)
        val d = mx - mn
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6 else 0)) / 6
            g -> ((b - r) / d + 2) / 6
            else -> ((r - g) / d + 4) / 6
        }
        return doubleArrayOf(h, s, l)
    }

    private fun hueToChannel(p: Double, q: Double, tIn: Double): Double {
        var t = tIn
        if (t < 0) t += 1.0
        if (t > 1) t -= 1.0
        return when {
            t < 1.0 / 6 -> p + (q - p) * 6 * t
            t < 1.0 / 2 -> q
            t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
            else -> p
        }
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Int {
        if (s == 0.0) {
            val v = Math.round(l * 255).toInt()
            return rgb(v, v, v)
        }
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        return rgb(
            Math.round(hueToChannel(p, q, h + 1.0 / 3) * 255).toInt(),
            Math.round(hueToChannel(p, q, h) * 255).toInt(),
            Math.round(hueToChannel(p, q, h - 1.0 / 3) * 255).toInt(),
        )
    }

    /** hue 0..360, saturation 0..1, value 0..1 (the picker's model). */
    fun toHsv(c: Int): DoubleArray {
        val r = red(c) / 255.0
        val g = green(c) / 255.0
        val b = blue(c) / 255.0
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val h = when {
            d == 0.0 -> 0.0
            mx == r -> 60 * (((g - b) / d) % 6)
            mx == g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        return doubleArrayOf(if (h < 0) h + 360 else h, if (mx == 0.0) 0.0 else d / mx, mx)
    }

    /** The standard HSV to RGB conversion, each channel `Math.round(x * 255)`. */
    fun fromHsv(hue: Double, saturation: Double, value: Double): Int {
        val h = ((hue % 360) + 360) % 360
        val s = saturation.coerceIn(0.0, 1.0)
        val v = value.coerceIn(0.0, 1.0)
        val c = v * s
        val x = c * (1 - abs((h / 60) % 2 - 1))
        val m = v - c
        val (r, g, b) = when (floor(h / 60).toInt()) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return rgb(Math.round((r + m) * 255).toInt(), Math.round((g + m) * 255).toInt(), Math.round((b + m) * 255).toInt())
    }

    // ---- Neutrals ----

    /** The neutral colours of one mode (4.2's table). */
    class Neutrals(
        val background: Int, val surfaceContainerLowest: Int, val surfaceContainerLow: Int, val surfaceContainer: Int,
        val surfaceContainerHigh: Int, val surfaceContainerHighest: Int, val surfaceVariant: Int,
        val onSurface: Int, val onSurfaceVariant: Int, val outline: Int, val outlineVariant: Int,
        val error: Int, val onError: Int, val errorContainer: Int, val onErrorContainer: Int,
    ) {
        /** The six surface roles, by name (background and surface are one). */
        val surfaces: List<Pair<String, Int>> = listOf(
            "background" to background, "surfaceContainerLowest" to surfaceContainerLowest, "surfaceContainerLow" to surfaceContainerLow,
            "surfaceContainer" to surfaceContainer, "surfaceContainerHigh" to surfaceContainerHigh, "surfaceContainerHighest" to surfaceContainerHighest,
        )
    }

    val LightNeutrals = Neutrals(
        0xFAFAFA, 0xFFFFFF, 0xF4F4F6, 0xEEEEF1, 0xE8E8EB, 0xE2E2E6, 0xE1E2EA,
        0x1B1B1F, 0x44464F, 0x74767F, 0xC5C6D0, 0xB3261E, 0xFFFFFF, 0xF9DEDC, 0x410E0B,
    )
    val DarkNeutrals = Neutrals(
        0x121316, 0x0D0E11, 0x1A1B1F, 0x1E1F23, 0x282A2E, 0x333539, 0x44464F,
        0xE3E2E6, 0xC5C6D0, 0x8F909A, 0x44464F, 0xF2B8B5, 0x601410, 0x8C1D18, 0xF9DEDC,
    )

    fun neutrals(dark: Boolean): Neutrals = if (dark) DarkNeutrals else LightNeutrals

    // ---- ink ----

    /**
     * An accent used as text, an icon or a button on the screen's background (4.2): [c] itself if it reaches 4.5:1 on every surface of the mode,
     * otherwise [c] with its HSL lightness stepped by 0.01, down in light mode and up in dark mode, until it does (at most 100 steps).
     */
    fun ink(c: Int, dark: Boolean): Int {
        val surfaces = neutrals(dark).surfaces.map { it.second }
        fun reaches(x: Int) = surfaces.all { contrast(x, it) >= TEXT_CONTRAST }
        if (reaches(c)) return c
        val hsl = toHsl(c)
        var lightness = hsl[2]
        var out = c
        var steps = 0
        while (steps < MAX_INK_STEPS && !reaches(out)) {
            steps++
            // selftest anchor: step the lightness
            lightness = hsl[2] + (if (dark) 0.01 else -0.01) * steps
            out = fromHsl(hsl[0], hsl[1], lightness.coerceIn(0.0, 1.0))
        }
        return out
    }

    /** Whether [ink] differs from [c] in this mode (the accent is "adjusted"). */
    fun adjusted(c: Int, dark: Boolean): Boolean = ink(c, dark) != c

    // ---- The scheme ----

    /** The Material 3 roles the app sets for one effective mode (4.2); every other role is left to the neutral table. */
    class Scheme(
        val dark: Boolean,
        val neutrals: Neutrals,
        val primary: Int, val onPrimary: Int, val primaryContainer: Int, val onPrimaryContainer: Int,
        val secondary: Int, val onSecondary: Int, val secondaryContainer: Int, val onSecondaryContainer: Int,
        val inversePrimary: Int, val inverseSurface: Int, val inverseOnSurface: Int, val surfaceTint: Int,
    ) {
        val tertiary: Int get() = secondary
        val onTertiary: Int get() = onSecondary
        val tertiaryContainer: Int get() = secondaryContainer
        val onTertiaryContainer: Int get() = onSecondaryContainer
    }

    /** The scheme for accents [primary] and [secondary] in one effective mode. */
    fun scheme(primary: Int, secondary: Int, dark: Boolean): Scheme {
        val n = neutrals(dark)
        val other = neutrals(!dark)
        val inkP = ink(primary, dark)
        val inkS = ink(secondary, dark)
        return Scheme(
            dark = dark, neutrals = n,
            primary = inkP, onPrimary = onColour(inkP),
            primaryContainer = mix(primary, n.background, 0.25), onPrimaryContainer = n.onSurface,
            secondary = inkS, onSecondary = onColour(inkS),
            secondaryContainer = mix(secondary, n.background, 0.25), onSecondaryContainer = n.onSurface,
            inversePrimary = ink(primary, !dark), inverseSurface = other.background, inverseOnSurface = other.onSurface,
            surfaceTint = inkP,
        )
    }

    /** One (text, background) pair of the pair table, with a name that says which. */
    class ColourPair(val name: String, val text: Int, val background: Int) {
        val contrast: Double get() = contrast(text, background)
        override fun toString(): String = "$name ${formatHex(text)} on ${formatHex(background)} = ${"%.2f".format(contrast)}"
    }

    /**
     * Every (text colour, background colour) pair the scheme is used with (4.2): [topBar] is the exact primary and [tile] the exact secondary,
     * which sit under `onColour` text.
     */
    fun pairTable(s: Scheme, topBar: Int, tile: Int): List<ColourPair> {
        val n = s.neutrals
        val out = mutableListOf<ColourPair>()
        for ((surfaceName, surface) in n.surfaces) {
            out += ColourPair("onSurface on $surfaceName", n.onSurface, surface)
            out += ColourPair("onSurfaceVariant on $surfaceName", n.onSurfaceVariant, surface)
            out += ColourPair("primary on $surfaceName", s.primary, surface)
            out += ColourPair("secondary on $surfaceName", s.secondary, surface)
            out += ColourPair("error on $surfaceName", n.error, surface)
        }
        out += ColourPair("onSurface on surfaceVariant", n.onSurface, n.surfaceVariant)
        out += ColourPair("onSurfaceVariant on surfaceVariant", n.onSurfaceVariant, n.surfaceVariant)
        out += ColourPair("onPrimary on primary", s.onPrimary, s.primary)
        out += ColourPair("onSecondary on secondary", s.onSecondary, s.secondary)
        out += ColourPair("onPrimaryContainer on primaryContainer", s.onPrimaryContainer, s.primaryContainer)
        out += ColourPair("onSecondaryContainer on secondaryContainer", s.onSecondaryContainer, s.secondaryContainer)
        out += ColourPair("onError on error", n.onError, n.error)
        out += ColourPair("onErrorContainer on errorContainer", n.onErrorContainer, n.errorContainer)
        out += ColourPair("inverseOnSurface on inverseSurface", s.inverseOnSurface, s.inverseSurface)
        out += ColourPair("onTopBar on topBar", onColour(topBar), topBar)
        out += ColourPair("onTile on tile", onColour(tile), tile)
        return out
    }
}
