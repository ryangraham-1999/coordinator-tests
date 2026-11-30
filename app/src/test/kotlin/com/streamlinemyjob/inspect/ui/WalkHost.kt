package com.streamlinemyjob.inspect.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.streamlinemyjob.inspect.CoordinatorApp

/**
 * The real app's navigation (`CoordinatorNav` inside `AppTheme`, as `MainActivity` composes them) in a Robolectric compose
 * rule, in light or dark mode as the walk's tests ask (designs/stage-4-home-and-theme.md 4.7). Dark mode is the phone's night setting
 * as the theme reads it (`isSystemInDarkTheme` reads `LocalConfiguration`), so the app's own code is untouched.
 */
class WalkHost(private val compose: ComposeContentTestRule) {
    lateinit var nav: NavHostController
        private set

    private var isDark by mutableStateOf(false)

    fun show() {
        compose.setContent {
            nav = rememberNavController()
            val base = LocalConfiguration.current
            val night = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            val cfg = Configuration(base).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night }
            CompositionLocalProvider(LocalConfiguration provides cfg) {
                com.streamlinemyjob.inspect.ui.theme.AppTheme(CoordinatorApp.current.container.themeState) { CoordinatorNav(CoordinatorApp.current.container, nav) }
            }
        }
        compose.waitForIdle()
    }

    fun useDark(value: Boolean) {
        compose.runOnIdle { isDark = value }
        compose.waitForIdle()
    }

    fun reach(entry: ScreenWalk.Entry, world: ScreenWalk.World) {
        compose.runOnUiThread { ScreenWalk.reach(entry, nav, world) }
        compose.waitForIdle()
    }
}
