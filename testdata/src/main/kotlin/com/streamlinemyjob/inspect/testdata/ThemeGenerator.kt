package com.streamlinemyjob.inspect.testdata

import com.streamlinemyjob.inspect.core.Text
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import java.util.Random
import java.util.UUID

/**
 * Generated themes (designs/stage-4-home-and-theme.md 4.10), seeded: each accent a random `#RRGGBB` (one in 10 a swatch, one in 10 an extreme:
 * white, black, yellow, a colour of luminance near 0.18), a random mode, a company name made awkward (accents, apostrophes, an emoji) cut to
 * 1 to 40 code points, and no logo or a generated logo file name. The logo picture itself is made by the test that needs one (stage 4 S4.5).
 */
object ThemeGenerator {
    private val extremes = listOf(0xFFFFFF, 0x000000, 0xFFFF00, 0x767676, 0x777777, 0x808080)
    private val bits = listOf("Shelbourne", "Motors", "O'Neill", "O’Neill", "Zoë", "Renée", "Łukasz", "Müller & Sons", "Ó Briain", "Café", "Auto", "Cars 😀", "Dent", "Paint", "Ltd", "(Used)", "Smith's", "Anne-Marie")

    fun accent(random: Random): Int = when (random.nextInt(10)) {
        0 -> ThemeColours.Swatches[random.nextInt(ThemeColours.Swatches.size)].second
        1 -> extremes[random.nextInt(extremes.size)]
        else -> random.nextInt(0x1000000)
    }

    fun company(random: Random): String {
        val text = (0..random.nextInt(8)).joinToString(" ") { bits[random.nextInt(bits.size)] }
        val points = text.codePoints().toArray()
        val cut = String(points, 0, minOf(points.size, 1 + random.nextInt(40)))
        return Text.clean(cut).ifEmpty { "A" }
    }

    fun generate(random: Random): ThemeSettings {
        val custom = (0 until random.nextInt(5)).map { accent(random) }.filter { !ThemeColours.isSwatch(it) }.distinct()
        return ThemeSettings(
            mode = ThemeMode.entries[random.nextInt(ThemeMode.entries.size)],
            primary = accent(random),
            secondary = accent(random),
            company = if (random.nextInt(4) == 0) null else company(random),
            logo = if (random.nextInt(3) == 0) "logo-${UUID(random.nextLong(), random.nextLong())}.png" else null,
            custom = custom,
        )
    }
}
