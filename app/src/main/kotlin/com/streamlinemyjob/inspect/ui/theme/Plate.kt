package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The plate's two fixed colours (designs/stage-4-home-and-theme.md T6): the only colours outside the theme besides the photos. Contrast 14.8:1. */
private val PLATE_YELLOW = Color(0xFFF9D71C)
private val PLATE_BLACK = Color(0xFF000000)

/** The reg shown as a number plate (T6): bold, letter-spaced, black on yellow, 4 dp corners, a 1 dp black border. */
@Composable
fun Plate(reg: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = PLATE_YELLOW,
        contentColor = PLATE_BLACK,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, PLATE_BLACK),
    ) {
        Text(
            reg,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            color = PLATE_BLACK,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
