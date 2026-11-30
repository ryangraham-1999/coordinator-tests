package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.ui.io

/** The logo as a screen reads it: [loaded] is false until the first read ends; [bitmap] is the picture, or null for the default logo (designs/stage-4-home-and-theme.md 4.3). */
class LogoLoad(val loaded: Boolean, val bitmap: ImageBitmap?)

/**
 * Reads the logo file named by [logoName] (the `theme_logo` setting) off the main thread, for the launch screen and the home banner. A missing or
 * broken file gives the default logo, never a crash (`LogoStore.load`). While a new logo loads, the old one stays.
 */
@Composable
fun rememberLogo(container: AppContainer, logoName: String?): LogoLoad {
    var state by remember { mutableStateOf(LogoLoad(false, null)) }
    LaunchedEffect(logoName) { state = LogoLoad(true, io { container.logoStore.load(logoName)?.asImageBitmap() }) }
    return state
}
