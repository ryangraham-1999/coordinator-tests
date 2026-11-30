package com.streamlinemyjob.inspect.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.streamlinemyjob.inspect.core.Drawing

/** An opaque colour from a `0xRRGGBB` value. Colours drawn by value (swatches, the colour picker) are made here, inside `ui/theme/`. */
fun rgbColour(c: Int): Color = Color(0xFF000000.toInt() or (c and 0xFFFFFF))

/**
 * The default logo (designs/stage-4-home-and-theme.md 4.3): the car drawing with every region's outline stroked 2 dp in [colour] (the scheme's
 * `primary`, which is `ink(P)`), no fill, fitted to the box. Drawn, not a bitmap, so it follows the theme.
 */
@Composable
fun DefaultLogo(drawing: Drawing, colour: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val scale = minOf(size.width / drawing.width, size.height / drawing.height)
        val dx = (size.width - drawing.width * scale) / 2f
        val dy = (size.height - drawing.height * scale) / 2f
        val stroke = Stroke(width = 2.dp.toPx())
        for (region in drawing.regions) {
            val path = Path()
            region.points.forEachIndexed { i, p ->
                val x = dx + p.x * scale
                val y = dy + p.y * scale
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, colour, style = stroke)
        }
    }
}

/** The logo: [bitmap] fitted in the box, or the default logo when there is none. [tag] is the test tag of the box. */
@Composable
fun LogoView(bitmap: ImageBitmap?, drawing: Drawing, tag: String, modifier: Modifier = Modifier) {
    Box(modifier.testTag(tag)) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = "Logo", contentScale = ContentScale.Fit, modifier = Modifier.matchParentSize())
        } else {
            DefaultLogo(drawing, MaterialTheme.colorScheme.primary, Modifier.matchParentSize())
        }
    }
}

/** A colour circle the owner taps (4.9): a 48 dp touch area, the colour as a 40 dp circle, the selected one ringed. */
@Composable
fun ColourDot(colour: Int, selected: Boolean, description: String, tag: String, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(48.dp).testTag(tag).semantics { contentDescription = description; role = Role.Button; this.selected = selected }.clickable(onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(rgbColour(colour))
                .border(if (selected) 3.dp else 1.dp, if (selected) ring else MaterialTheme.colorScheme.outline, CircleShape),
        )
    }
}

/** A small square of [colour], for the sample of a shade and for a picker's preview. */
@Composable
fun ColourChip(colour: Int, tag: String, modifier: Modifier = Modifier) {
    Box(modifier.testTag(tag).background(rgbColour(colour)).border(1.dp, MaterialTheme.colorScheme.outline))
}

