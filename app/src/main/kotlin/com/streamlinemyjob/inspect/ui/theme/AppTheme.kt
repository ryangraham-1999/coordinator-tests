package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings

/** The colours outside Material's scheme (4.2): the top bar and the home banner (exact primary), and the home buttons (exact secondary). */
class AppColours(val topBar: Color, val onTopBar: Color, val tile: Color, val onTile: Color)

val LocalAppColours = staticCompositionLocalOf { colours(ThemeSettings()) }

/** [AppColours] of the current theme. */
val MaterialTheme.appColours: AppColours
    @Composable @ReadOnlyComposable get() = LocalAppColours.current

private fun colour(c: Int) = Color(0xFF000000.toInt() or c)

internal fun colours(s: ThemeSettings): AppColours = AppColours(
    topBar = colour(s.primary), onTopBar = colour(ThemeColours.onColour(s.primary)),
    tile = colour(s.secondary), onTile = colour(ThemeColours.onColour(s.secondary)),
)

/** The Material 3 scheme for the theme in one effective mode (4.2's table; dynamic colour is never used). */
fun materialScheme(s: ThemeSettings, dark: Boolean): ColorScheme {
    val x = ThemeColours.scheme(s.primary, s.secondary, dark)
    val n = x.neutrals
    return if (dark) {
        darkColorScheme(
            primary = colour(x.primary), onPrimary = colour(x.onPrimary), primaryContainer = colour(x.primaryContainer), onPrimaryContainer = colour(x.onPrimaryContainer),
            secondary = colour(x.secondary), onSecondary = colour(x.onSecondary), secondaryContainer = colour(x.secondaryContainer), onSecondaryContainer = colour(x.onSecondaryContainer),
            tertiary = colour(x.tertiary), onTertiary = colour(x.onTertiary), tertiaryContainer = colour(x.tertiaryContainer), onTertiaryContainer = colour(x.onTertiaryContainer),
            background = colour(n.background), onBackground = colour(n.onSurface), surface = colour(n.background), onSurface = colour(n.onSurface),
            surfaceVariant = colour(n.surfaceVariant), onSurfaceVariant = colour(n.onSurfaceVariant), surfaceTint = colour(x.surfaceTint),
            inverseSurface = colour(x.inverseSurface), inverseOnSurface = colour(x.inverseOnSurface), inversePrimary = colour(x.inversePrimary),
            error = colour(n.error), onError = colour(n.onError), errorContainer = colour(n.errorContainer), onErrorContainer = colour(n.onErrorContainer),
            outline = colour(n.outline), outlineVariant = colour(n.outlineVariant), scrim = colour(ThemeColours.BLACK),
            surfaceContainerLowest = colour(n.surfaceContainerLowest), surfaceContainerLow = colour(n.surfaceContainerLow),
            surfaceContainer = colour(n.surfaceContainer), surfaceContainerHigh = colour(n.surfaceContainerHigh), surfaceContainerHighest = colour(n.surfaceContainerHighest),
        )
    } else {
        lightColorScheme(
            primary = colour(x.primary), onPrimary = colour(x.onPrimary), primaryContainer = colour(x.primaryContainer), onPrimaryContainer = colour(x.onPrimaryContainer),
            secondary = colour(x.secondary), onSecondary = colour(x.onSecondary), secondaryContainer = colour(x.secondaryContainer), onSecondaryContainer = colour(x.onSecondaryContainer),
            tertiary = colour(x.tertiary), onTertiary = colour(x.onTertiary), tertiaryContainer = colour(x.tertiaryContainer), onTertiaryContainer = colour(x.onTertiaryContainer),
            background = colour(n.background), onBackground = colour(n.onSurface), surface = colour(n.background), onSurface = colour(n.onSurface),
            surfaceVariant = colour(n.surfaceVariant), onSurfaceVariant = colour(n.onSurfaceVariant), surfaceTint = colour(x.surfaceTint),
            inverseSurface = colour(x.inverseSurface), inverseOnSurface = colour(x.inverseOnSurface), inversePrimary = colour(x.inversePrimary),
            error = colour(n.error), onError = colour(n.onError), errorContainer = colour(n.errorContainer), onErrorContainer = colour(n.onErrorContainer),
            outline = colour(n.outline), outlineVariant = colour(n.outlineVariant), scrim = colour(ThemeColours.BLACK),
            surfaceContainerLowest = colour(n.surfaceContainerLowest), surfaceContainerLow = colour(n.surfaceContainerLow),
            surfaceContainer = colour(n.surfaceContainer), surfaceContainerHigh = colour(n.surfaceContainerHigh), surfaceContainerHighest = colour(n.surfaceContainerHighest),
        )
    }
}

/** The effective mode: `system` follows the phone. */
@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * Replaces `ui/Theme.kt` (4.2): builds the scheme from the theme in [state] and gives it to every screen. No dynamic colour.
 */
@Composable
fun AppTheme(state: ThemeState, content: @Composable () -> Unit) {
    val s = state.settings
    val dark = isDark(s.mode)
    val scheme = remember(s.primary, s.secondary, dark) { materialScheme(s, dark) }
    val extra = remember(s.primary, s.secondary) { colours(s) }
    CompositionLocalProvider(LocalAppColours provides extra) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
