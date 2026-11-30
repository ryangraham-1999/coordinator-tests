package com.streamlinemyjob.inspect.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.streamlinemyjob.inspect.ui.theme.AppIcons
import kotlinx.coroutines.launch

/** How many times the arrow bobs each time it appears; then it stays still, so it is noticed but never keeps moving on screen. */
const val SCROLL_CUE_BOUNCES = 3

/**
 * The "more below" cue (S4.8b, designs/stage-4-home-and-theme.md 4.9a): a small round button with a down arrow (`scroll-more`), floating at the
 * bottom right of a form that scrolls, just above its bottom action (Save). It shows only while the form can scroll further down, so the owner can
 * see there is more to fill in before Save; it bobs [SCROLL_CUE_BOUNCES] times when it appears, then stays still. A tap scrolls the form on by most
 * of a screen. It stays put while the form scrolls under it, and fades out at the end of the form.
 */
@Composable
fun ScrollCue(scroll: ScrollState, modifier: Modifier = Modifier) {
    val more = scroll.canScrollForward
    val scope = rememberCoroutineScope()
    val bob = remember { Animatable(0f) }
    LaunchedEffect(more) {
        bob.snapTo(0f)
        if (more) repeat(SCROLL_CUE_BOUNCES) {
            bob.animateTo(6f, tween(300))
            bob.animateTo(0f, tween(300))
        }
    }
    AnimatedVisibility(visible = more, enter = fadeIn(), exit = fadeOut(), modifier = modifier.padding(end = 8.dp, bottom = 8.dp)) {
        SmallFloatingActionButton(
            onClick = { scope.launch { scroll.animateScrollBy(scroll.viewportSize * 0.8f) } },
            modifier = Modifier.offset(y = bob.value.dp).size(MIN_TOUCH_DP.dp).testTag("scroll-more"),
        ) {
            Icon(AppIcons.Down, contentDescription = "More below")
        }
    }
}
