package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/** How many touch slops a finger may wander while it holds a photo before the hold counts as a scroll of the strip (4.7, C5). */
private const val HOLD_SLOP_FACTOR = 3f

/** The state a photo reports while it is held up for a move (`photo:<id>`'s state description). */
const val LIFTED = "Lifted"

/** One small photo of the strip: [thumbnail] is null when the file is missing from the photo folder (4.7). */
class PhotoItem(val id: String, val thumbnail: Bitmap?)

/**
 * The row of small photos of a finding (designs/stage-2-camera.md 4.7), in position order, each tagged `photo:<id>`; a photo whose file
 * is missing is a grey box tagged `photo-missing:<id>`. Press and hold a photo, drag it left or right and release: [onMove] is called
 * once, on release, with the place it was dropped (C5). A tap opens the photo in the viewer ([onOpen], 4.7).
 */
@Composable
fun PhotoStrip(
    items: List<PhotoItem>,
    onMove: (photoId: String, toPosition: Int) -> Unit,
    onOpen: (photoId: String) -> Unit = {},
    onPickedUp: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val itemWidth = 80.dp
    val itemPx = with(LocalDensity.current) { itemWidth.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    Row(Modifier.horizontalScroll(rememberScrollState()).testTag("photo-strip")) {
        items.forEachIndexed { index, item ->
            val dragging = draggingId == item.id
            Box(
                Modifier
                    .size(itemWidth)
                    .zIndex(if (dragging) 1f else 0f)
                    .testTag("photo:${item.id}")
                    // A click action for the viewer (and for accessibility) that does not merge the item's children into one node, so
                    // `photo-missing:<id>` stays findable. A finger's tap is handled in the gesture below. The same reorder without a
                    // finger drag is offered as custom actions, for screen readers and switch access.
                    .semantics {
                        if (dragging) stateDescription = LIFTED
                        onClick { onOpen(item.id); true }
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("Move earlier") { onMove(item.id, index - 1); true })
                            if (index < items.size - 1) add(CustomAccessibilityAction("Move later") { onMove(item.id, index + 1); true })
                        }
                    }
                    .pointerInput(item.id, index, items.size) {
                        val longPress = viewConfiguration.longPressTimeoutMillis
                        // A thumb held on a photo wobbles a couple of millimetres; that is still a hold. Only a move well beyond the touch slop
                        // before the long press is a scroll of the strip (a real finger's hold failed the plain slop on a phone).
                        val holdSlop = viewConfiguration.touchSlop * HOLD_SLOP_FACTOR
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // Phase 1: held still long enough (by the clock, or by the time the events themselves carry). A move beyond the
                            // touch slop before that is a scroll of the strip, which is left to it.
                            var ended = false
                            var tapped = false
                            withTimeoutOrNull(longPress) {
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                    if (change == null || change.changedToUpIgnoreConsumed()) {
                                        ended = true
                                        tapped = change != null // lifted before the long press, without moving: a tap
                                        return@withTimeoutOrNull
                                    }
                                    if (change.uptimeMillis - down.uptimeMillis >= longPress) {
                                        dragX += change.positionChange().x
                                        change.consume()
                                        return@withTimeoutOrNull
                                    }
                                    if ((change.position - down.position).getDistance() > holdSlop) {
                                        ended = true
                                        return@withTimeoutOrNull
                                    }
                                }
                            }
                            if (ended) {
                                if (tapped) onOpen(item.id)
                                return@awaitEachGesture
                            }
                            draggingId = item.id
                            // Picked up: a short buzz, and the photo is lifted (bigger, with a shadow) until it is dropped.
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onPickedUp()
                            // Phase 2: dragged until released.
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                if (change == null || change.changedToUpIgnoreConsumed()) break
                                dragX += change.positionChange().x
                                change.consume()
                            }
                            val to = (index + (dragX / itemPx).roundToInt()).coerceIn(0, items.size - 1)
                            draggingId = null
                            dragX = 0f
                            if (to != index) onMove(item.id, to)
                        }
                    }
                    // After the pointer input, so the finger's position is measured on the node that stays put (an offset before it would
                    // cancel the drag's own movement).
                    .offset { IntOffset(if (dragging) dragX.roundToInt() else 0, 0) }
                    .graphicsLayer {
                        val lift = if (dragging) 1.12f else 1f
                        scaleX = lift
                        scaleY = lift
                        shadowElevation = if (dragging) 24f else 0f
                    }
                    .padding(4.dp),
            ) {
                if (item.thumbnail != null) {
                    Image(item.thumbnail.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clipToBounds())
                } else {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).testTag("photo-missing:${item.id}"),
                        contentAlignment = Alignment.Center,
                    ) { Text("Missing", style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}
