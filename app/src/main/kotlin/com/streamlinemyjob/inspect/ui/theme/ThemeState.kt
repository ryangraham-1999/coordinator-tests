package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.streamlinemyjob.inspect.core.ThemeSettings

/**
 * The theme every screen reads (designs/stage-4-home-and-theme.md 4.2, 4.5), held by `AppContainer`. The Repository's theme calls set it
 * after each write, so every screen changes at once. Compose state: reading [settings] in a composable recomposes it when the theme changes.
 */
class ThemeState {
    var settings: ThemeSettings by mutableStateOf(ThemeSettings())
        private set

    fun set(value: ThemeSettings) {
        settings = value
    }
}
