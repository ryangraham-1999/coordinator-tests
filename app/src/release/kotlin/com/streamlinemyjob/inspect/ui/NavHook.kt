package com.streamlinemyjob.inspect.ui

import androidx.navigation.NavHostController

/** The release build's [NavHook]: it keeps nothing (the debug build's one is for `TestHooks.nav()`). */
object NavHook {
    @Suppress("UNUSED_PARAMETER")
    fun set(nav: NavHostController?) = Unit
}
