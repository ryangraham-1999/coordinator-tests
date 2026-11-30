package com.streamlinemyjob.inspect.ui

import androidx.navigation.NavHostController

/**
 * The debug build's hook that lets `TestHooks.nav()` reach the running [NavHostController]
 * (designs/stage-4-home-and-theme.md 4.10). `CoordinatorNav` calls [set]; the release build has a [NavHook] whose [set] does nothing
 * and keeps nothing (`src/release`).
 */
object NavHook {
    @Volatile var current: NavHostController? = null
        private set

    fun set(nav: NavHostController?) {
        current = nav
    }
}
