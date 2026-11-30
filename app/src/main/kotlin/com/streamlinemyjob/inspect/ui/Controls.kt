package com.streamlinemyjob.inspect.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.Checkbox as MaterialCheckbox
import androidx.compose.material3.FilterChip as MaterialFilterChip
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.RadioButton as MaterialRadioButton
import androidx.compose.material3.TextButton as MaterialTextButton

/*
 * The app's tappable controls (designs/stage-4-home-and-theme.md 4.7, 4.9 T2): Material's buttons, chips, check boxes and radio buttons are 40, 32 or
 * 24 dp, under the 48 dp touch size that `LookCheck` demands. These keep Material's look and make the control itself 48 dp. Screens in this package
 * use these names (not Material's) so a new control cannot slip under 48 dp.
 */

/** The shortest a tappable control is, in dp (the touch size the look checks demand). */
const val MIN_TOUCH_DP = 48

@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    MaterialButton(onClick = onClick, modifier = modifier.heightIn(min = MIN_TOUCH_DP.dp), enabled = enabled, content = content)

@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    MaterialOutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = MIN_TOUCH_DP.dp), enabled = enabled, content = content)

@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    MaterialTextButton(onClick = onClick, modifier = modifier.heightIn(min = MIN_TOUCH_DP.dp), enabled = enabled, content = content)

@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    MaterialFilterChip(selected = selected, onClick = onClick, label = label, modifier = modifier.defaultMinSize(minWidth = MIN_TOUCH_DP.dp, minHeight = MIN_TOUCH_DP.dp), enabled = enabled)

@Composable
fun Checkbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    MaterialCheckbox(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier.size(MIN_TOUCH_DP.dp), enabled = enabled)

@Composable
fun RadioButton(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    MaterialRadioButton(selected = selected, onClick = onClick, modifier = modifier.size(MIN_TOUCH_DP.dp), enabled = enabled)

/** The gap between chips, across and down (S4.8b): chips that wrap onto a new line never touch the line above. */
val CHIP_GAP = 8.dp
