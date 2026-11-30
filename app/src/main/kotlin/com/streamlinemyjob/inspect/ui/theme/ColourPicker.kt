package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.streamlinemyjob.inspect.core.ColourPickerModel
import com.streamlinemyjob.inspect.core.ThemeColours

private val SQUARE = 240.dp
private val HUE_HEIGHT = 32.dp

/**
 * The colour picker, drawn as a dialog over the screen (designs/stage-4-home-and-theme.md 4.2, 4.9): a dialog with the colour square, the hue bar, the colour's codes, a code box,
 * and "Use" and "Cancel". It opens on [initial]; "Use" gives the picked colour to [onUse] (an exact `0xRRGGBB`). It says, as the Theme screen
 * does, when the colour is adjusted for text in light or in dark mode (choice 7).
 */
@Composable
fun ColourPickerPanel(initial: Int, onUse: (Int) -> Unit, onCancel: () -> Unit) {
    val model = remember { ColourPickerModel(initial) }
    var version by remember { mutableIntStateOf(0) }
    var typed by remember { mutableStateOf(ThemeColours.formatHex(initial)) }
    // Reading `version` makes every change to the model (which is not Compose state) redraw what follows.
    @Suppress("UNUSED_VARIABLE") val seen = version
    val colour = model.colour
    val hue = model.hue
    val saturation = model.saturation
    val value = model.value
    fun moved() { typed = ThemeColours.formatHex(model.colour); version++ }

    // A panel over the whole screen, not a separate window: the screen's own tests and walk reach it like any other part of the screen.
    BackHandler(onBack = onCancel)
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onCancel() } },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp).testTag("colour-picker").pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pick a colour", style = MaterialTheme.typography.titleLarge)
                val outline = MaterialTheme.colorScheme.onSurface
                val outlineContrast = MaterialTheme.colorScheme.surface
                Canvas(
                    Modifier.size(SQUARE).testTag("colour-picker-square").pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            model.setSquare(ColourPickerModel.fraction(down.position.x, size.width.toFloat()), ColourPickerModel.fraction(down.position.y, size.height.toFloat()))
                            moved()
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { c ->
                                    if (c.pressed) {
                                        model.setSquare(ColourPickerModel.fraction(c.position.x, size.width.toFloat()), ColourPickerModel.fraction(c.position.y, size.height.toFloat()))
                                        moved()
                                        c.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                ) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, rgbColour(ThemeColours.fromHsv(hue, 1.0, 1.0)))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val at = Offset((saturation * (size.width - 1)).toFloat(), ((1 - value) * (size.height - 1)).toFloat())
                    drawCircle(outlineContrast, radius = 9.dp.toPx(), center = at, style = Stroke(3.dp.toPx()))
                    drawCircle(outline, radius = 9.dp.toPx(), center = at, style = Stroke(1.dp.toPx()))
                }
                Canvas(
                    Modifier.size(SQUARE, HUE_HEIGHT).testTag("colour-picker-hue").pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            model.setHue(ColourPickerModel.fraction(down.position.x, size.width.toFloat()))
                            moved()
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { c ->
                                    if (c.pressed) {
                                        model.setHue(ColourPickerModel.fraction(c.position.x, size.width.toFloat()))
                                        moved()
                                        c.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                ) {
                    val stops = (0..6).map { rgbColour(ThemeColours.fromHsv(it * 60.0, 1.0, 1.0)) }
                    drawRect(Brush.horizontalGradient(stops))
                    val x = (hue / 360.0 * (size.width - 1)).toFloat()
                    drawLine(outlineContrast, Offset(x, 0f), Offset(x, size.height), strokeWidth = 5.dp.toPx())
                    drawLine(outline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ColourChip(colour, "colour-picker-swatch", Modifier.size(40.dp))
                    Text("${ThemeColours.formatHex(colour)} · RGB ${ThemeColours.formatRgb(colour)}", modifier = Modifier.testTag("colour-picker-value"))
                }
                OutlinedTextField(
                    value = typed,
                    onValueChange = { text ->
                        typed = text
                        ThemeColours.parseColour(text)?.let { model.moveTo(it); version++ }
                    },
                    label = { Text("Hex or RGB code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("colour-picker-input"),
                )
                AdjustedNotes(colour, "colour-picker")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp).testTag("cancel")) { Text("Cancel") }
                    Button(onClick = { onUse(model.colour) }, modifier = Modifier.padding(start = 8.dp).heightIn(min = 48.dp).testTag("confirm")) { Text("Use") }
                }
            }
        }
    }
}

/**
 * choice 7: when the text and buttons use another shade of [colour] in a mode, say so, with a sample of the shade. The tags are
 * `<prefix>-adjusted-light` and `<prefix>-adjusted-dark` (and `-sample` after each); the fill itself is never changed.
 */
@Composable
fun AdjustedNotes(colour: Int, prefix: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ThemeColours.adjusted(colour, false)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ColourChip(ThemeColours.ink(colour, false), "$prefix-adjusted-light-sample", Modifier.size(24.dp))
                Text(
                    "In light mode, text and buttons use a darker shade of this colour so they are easy to read.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("$prefix-adjusted-light"),
                )
            }
        }
        if (ThemeColours.adjusted(colour, true)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ColourChip(ThemeColours.ink(colour, true), "$prefix-adjusted-dark-sample", Modifier.size(24.dp))
                Text(
                    "In dark mode, text and buttons use a lighter shade of this colour so they are easy to read.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("$prefix-adjusted-dark"),
                )
            }
        }
    }
}
