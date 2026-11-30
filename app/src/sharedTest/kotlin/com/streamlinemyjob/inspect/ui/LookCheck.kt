package com.streamlinemyjob.inspect.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.streamlinemyjob.inspect.core.ThemeColours

/**
 * The look checks (designs/stage-4-home-and-theme.md 4.7), run on the screen the compose rule shows:
 *  - **top bar colour**: the `top-bar` node's pixel at (8 dp, 8 dp) from its top left equals the theme's `topBar` exactly (on home the same for `home-banner`);
 *  - **touch size**: every node with a click action, not disabled, has touch bounds of at least 48 x 48 dp;
 *  - **text contrast**: every node with text, not disabled, not inside a photo or the car drawing: its background is the most common pixel under it,
 *    its text colour the pixel with the highest contrast to that, and the two must reach 4.5:1.
 * Test code only; no new library (Google's accessibility framework is not allowed, 4.7).
 */
object LookCheck {
    const val COLOUR = "COLOUR"
    const val TOUCH = "TOUCH"
    const val CONTRAST = "CONTRAST"

    /** One failure: which check, which node (its test tag, or its text for the report only), and what was found. */
    class Failure(val check: String, val node: String, val detail: String) {
        override fun toString(): String = "$check $node: $detail"
    }

    /** Subtrees whose pixels are a photo, the camera picture or the car drawing, which are not text on a surface. */
    private val SKIPPED_TAGS = listOf("car-drawing", "drawing-magnifier", "photo-viewer", "photo-strip", "photo-page", "camera-preview", "finding-photos")

    private fun tagOf(n: SemanticsNode): String? = n.config.getOrNull(SemanticsProperties.TestTag)

    private fun inSkipped(n: SemanticsNode): Boolean {
        var cur: SemanticsNode? = n
        while (cur != null) {
            val t = tagOf(cur)
            if (t != null && SKIPPED_TAGS.any { t == it || t.startsWith("$it:") }) return true
            cur = cur.parent
        }
        return false
    }

    private fun all(root: SemanticsNode): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) { out += n; n.children.forEach { walk(it) } }
        walk(root)
        return out
    }

    private fun describe(n: SemanticsNode): String =
        tagOf(n) ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.take(40)?.let { "text \"$it\"" } ?: "node ${n.id}"

    private fun rgb(argb: Int): Int = argb and 0xFFFFFF

    /** Runs all three checks on the current screen. [topBar] is the theme's exact primary. */
    fun run(compose: ComposeTestRule, topBar: Int, within: String? = null): List<Failure> {
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val density = compose.density.density
        val nodes = all(root)
        // `within` (a panel or dialog drawn over the screen): only that part is judged, and the top bar, which sits under the panel's scrim, is not.
        if (within != null) {
            val panel = nodes.firstOrNull { tagOf(it) == within } ?: return listOf(Failure(COLOUR, within, "no node with this tag on the screen"))
            val inside = all(panel)
            return touch(inside, density) + contrast(inside, bitmap)
        }
        return colour(nodes, bitmap, density, topBar) + touch(nodes, density) + contrast(nodes, bitmap)
    }

    fun colour(nodes: List<SemanticsNode>, bitmap: Bitmap, density: Float, topBar: Int): List<Failure> {
        // The launch screen (4.4) is the logo on the background: it has no top bar and no banner, so this check does not apply to it
        // (its touch and contrast checks still run).
        if (nodes.any { tagOf(it) == "launch" }) return emptyList()
        val bar = nodes.firstOrNull { tagOf(it) == "top-bar" } ?: nodes.firstOrNull { tagOf(it) == "home-banner" }
            ?: return listOf(Failure(COLOUR, "top-bar", "no top-bar or home-banner on this screen"))
        val x = (bar.boundsInRoot.left + 8 * density).toInt().coerceIn(0, bitmap.width - 1)
        val y = (bar.boundsInRoot.top + 8 * density).toInt().coerceIn(0, bitmap.height - 1)
        val got = rgb(bitmap.getPixel(x, y))
        return if (got == topBar) emptyList() else listOf(Failure(COLOUR, tagOf(bar) ?: "bar", "pixel is ${ThemeColours.formatHex(got)}, theme says ${ThemeColours.formatHex(topBar)}"))
    }

    fun touch(nodes: List<SemanticsNode>, density: Float): List<Failure> = nodes.filter {
        it.config.contains(SemanticsActions.OnClick) && !it.config.contains(SemanticsProperties.Disabled) && !inSkipped(it)
    }.mapNotNull { n ->
        val b = n.boundsInRoot
        val w = b.width / density
        val h = b.height / density
        if (w >= 47.5f && h >= 47.5f) null else Failure(TOUCH, describe(n), "%.1f x %.1f dp".format(w, h))
    }

    fun contrast(nodes: List<SemanticsNode>, bitmap: Bitmap): List<Failure> = nodes.filter {
        it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text.isNotBlank() } == true &&
            !it.config.contains(SemanticsProperties.Disabled) && !inSkipped(it)
    }.mapNotNull { n ->
        val b = n.boundsInRoot
        val left = b.left.toInt().coerceIn(0, bitmap.width)
        val top = b.top.toInt().coerceIn(0, bitmap.height)
        val right = b.right.toInt().coerceIn(0, bitmap.width)
        val bottom = b.bottom.toInt().coerceIn(0, bitmap.height)
        val w = right - left
        val h = bottom - top
        if (w < 2 || h < 2) return@mapNotNull null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, left, top, w, h)
        val counts = HashMap<Int, Int>()
        for (p in pixels) counts.merge(rgb(p), 1, Int::plus)
        val background = counts.maxByOrNull { it.value }!!.key
        var best = background
        var bestContrast = 1.0
        for (c in counts.keys) {
            val k = ThemeColours.contrast(c, background)
            if (k > bestContrast) { bestContrast = k; best = c }
        }
        if (counts.size == 1) return@mapNotNull null // nothing drawn under it: no text pixels to judge
        if (bestContrast >= ThemeColours.TEXT_CONTRAST) null
        else Failure(CONTRAST, describe(n), "${ThemeColours.formatHex(best)} on ${ThemeColours.formatHex(background)} = ${"%.2f".format(bestContrast)}:1")
    }
}
