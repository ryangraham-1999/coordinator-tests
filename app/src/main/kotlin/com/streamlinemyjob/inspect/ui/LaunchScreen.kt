package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.ui.theme.LogoView
import com.streamlinemyjob.inspect.ui.theme.rememberLogo
import kotlinx.coroutines.delay

/** How long the launch screen shows on a fresh start, in milliseconds (designs/stage-4-home-and-theme.md 4.4). */
const val LAUNCH_MS = 1_500L

/**
 * The launch screen (route `launch`, 4.4): the owner's logo (or the default logo) centred, fitted inside 240 x 240 dp, with the company name under
 * it when one is set. After [AppContainer.launchScreenMs] (1.5 s; 0 in the debug build's tests) [done] is called, or at once on a tap anywhere.
 * [done] is called once.
 */
@Composable
fun LaunchScreen(container: AppContainer, done: () -> Unit) {
    val settings = container.themeState.settings
    val logo = rememberLogo(container, settings.logo)
    var finished by remember { mutableStateOf(false) }
    val finish = {
        if (!finished) {
            finished = true
            done()
        }
    }
    LaunchedEffect(Unit) {
        CoordinatorApp.launchShown = true
        val ms = container.launchScreenMs
        if (ms > 0) delay(ms)
        finish()
    }
    // The tap target is its own full-screen layer over the logo, so the logo and the name keep their own test tags (a clickable parent would merge them).
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            if (logo.loaded) {
                LogoView(logo.bitmap, container.drawing, if (logo.bitmap == null) "launch-logo-default" else "launch-logo", Modifier.size(240.dp))
            } else {
                Box(Modifier.size(240.dp))
            }
            settings.company?.let { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp).testTag("launch-company"),
                )
            }
        }
        Box(
            Modifier.matchParentSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = { finish() })
                .testTag("launch"),
        )
    }
}
