package com.streamlinemyjob.inspect.core

/** `system` (Follow phone), `light` or `dark` (designs/stage-4-home-and-theme.md 2, 4.5). */
enum class ThemeMode(val stored: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    companion object {
        fun fromStored(text: String?): ThemeMode? = entries.firstOrNull { it.stored == text }
    }
}

/**
 * The owner's theme (4.5): mode, the two accents, the company name, the logo's file name and "Your colours". Pure Kotlin; the Repository
 * stores it in `app_setting`, one row per key, and a missing row is the default.
 */
data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val primary: Int = ThemeColours.DEFAULT_PRIMARY,
    val secondary: Int = ThemeColours.DEFAULT_SECONDARY,
    /** The cleaned company name, 1 to 40 code points; null shows "Coordinator". */
    val company: String? = null,
    /** `logo-<uuid>.png` in `filesDir/theme/`, or null for the default logo. */
    val logo: String? = null,
    /** "Your colours": up to 8, newest first, never a swatch. */
    val custom: List<Int> = emptyList(),
) {
    /** The scheme's accent for [which] (`primary` or `secondary`). */
    fun accent(which: Accent): Int = if (which == Accent.PRIMARY) primary else secondary

    enum class Accent { PRIMARY, SECONDARY }

    /** The result of reading the rows: the settings, and the keys whose stored value broke its rule (read as the default). */
    class Read(val settings: ThemeSettings, val badKeys: List<String>)

    companion object {
        const val MODE = "theme_mode"
        const val PRIMARY = "theme_primary"
        const val SECONDARY = "theme_secondary"
        const val COMPANY = "theme_company"
        const val LOGO = "theme_logo"
        const val CUSTOM = "theme_custom"

        /** Every key, in 4.5's table order. */
        val KEYS = listOf(MODE, PRIMARY, SECONDARY, COMPANY, LOGO, CUSTOM)

        const val CUSTOM_MAX = 8
        const val COMPANY_MAX = 40

        /** The fallback name shown when there is no company name. */
        const val DEFAULT_COMPANY = "Coordinator"

        private val LOGO_NAME = Regex("^logo-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.png$")
        private val STORED_HEX = Regex("^#[0-9A-F]{6}$")

        /** A stored colour is `#RRGGBB`, upper case; null if it is not. */
        private fun storedColour(text: String): Int? = if (STORED_HEX.matches(text)) text.substring(1).toInt(16) else null

        fun isLogoName(text: String): Boolean = LOGO_NAME.matches(text)

        /**
         * Reads the rows ([rows]: key to value, a missing key is a missing row). A bad entry of `theme_custom` is left out and the rest kept;
         * any other value that does not follow its rule is read as the default and its key is in [Read.badKeys]. Never throws.
         */
        fun from(rows: Map<String, String>): Read {
            val bad = mutableListOf<String>()
            val mode = rows[MODE]?.let { ThemeMode.fromStored(it) ?: run { bad += MODE; null } } ?: ThemeMode.SYSTEM
            val primary = rows[PRIMARY]?.let { storedColour(it) ?: run { bad += PRIMARY; null } } ?: ThemeColours.DEFAULT_PRIMARY
            val secondary = rows[SECONDARY]?.let { storedColour(it) ?: run { bad += SECONDARY; null } } ?: ThemeColours.DEFAULT_SECONDARY
            val company = rows[COMPANY]?.let { raw ->
                val c = checkCompany(raw)
                if (c.ok && c.cleaned == raw && c.cleaned.isNotEmpty()) c.cleaned else { bad += COMPANY; null }
            }
            val logo = rows[LOGO]?.let { if (isLogoName(it)) it else { bad += LOGO; null } }
            val custom = rows[CUSTOM]?.let { raw ->
                raw.split(',').mapNotNull { storedColour(it) }.filter { !ThemeColours.isSwatch(it) }.distinct().take(CUSTOM_MAX)
            }.orEmpty()
            return Read(ThemeSettings(mode, primary, secondary, company, logo, custom), bad)
        }

        /** The rows that hold [settings]: only what differs from the default has a row. */
        fun toRows(settings: ThemeSettings): Map<String, String> = buildMap {
            if (settings.mode != ThemeMode.SYSTEM) put(MODE, settings.mode.stored)
            if (settings.primary != ThemeColours.DEFAULT_PRIMARY) put(PRIMARY, ThemeColours.formatHex(settings.primary))
            if (settings.secondary != ThemeColours.DEFAULT_SECONDARY) put(SECONDARY, ThemeColours.formatHex(settings.secondary))
            settings.company?.let { put(COMPANY, it) }
            settings.logo?.let { put(LOGO, it) }
            if (settings.custom.isNotEmpty()) put(CUSTOM, settings.custom.joinToString(",") { ThemeColours.formatHex(it) })
        }

        /** [colour] put first in [custom] unless it is a swatch, no repeats, at most 8 (the oldest dropped). */
        fun withCustom(custom: List<Int>, colour: Int): List<Int> =
            if (ThemeColours.isSwatch(colour)) custom else (listOf(colour) + custom.filter { it != colour }).take(CUSTOM_MAX)

        /** A checked company name: [cleaned] is `Text.clean` of the input (empty means "no company name"); [problems] is empty when ok. */
        class Company(val cleaned: String, val problems: List<Problem>) {
            val ok: Boolean get() = problems.isEmpty()
        }

        /** 4.5: `COMPANY_TOO_LONG <n>` over 40 code points, `COMPANY_BAD_CHAR U+XXXX` for a control character. */
        fun checkCompany(raw: String): Company {
            val cleaned = Text.clean(raw)
            val length = Text.codePoints(cleaned)
            val problems = mutableListOf<Problem>()
            if (length > COMPANY_MAX) problems += Problem(Codes.COMPANY_TOO_LONG, "$length")
            cleaned.codePoints().toArray().filter { Character.getType(it) == Character.CONTROL.toInt() }
                .forEach { problems += Problem(Codes.COMPANY_BAD_CHAR, "U+%04X".format(it)) }
            return Company(cleaned, problems)
        }
    }
}
