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
 *  - **touch size**: every node with a click action, not disabled, has a size of at least 48 x 48 dp (its full layout size, also when it is scrolled out of sight);
 *  - **text contrast**: every node with text, not disabled, not inside a photo or the car drawing: its background is the most common pixel under it,
 *    its text colour the pixel with the highest contrast to that, and the two must reach 4.5:1. Only a node that is fully on screen can be judged (a
 *    node cut by the screen's edge shows part of its border, not its text), so [run] scrolls every scrolling list or column to its end in steps and judges
 *    each node when it is fully shown.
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

    /**
     * The dots and number marks drawn on the car drawing (`finding-dot:<n>`, `vehicle-dot:<id>`) are part of the drawing: they are small on purpose, so
     * the owner can mark a precise spot, and their size and taps are the drawing's (stage 1; stage 4 must not change the drawing). They are left out of
     * the touch check only; their text is still judged for contrast.
     */
    private val DRAWING_MARKS = listOf("finding-dot:", "vehicle-dot:")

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

    private fun isMark(n: SemanticsNode): Boolean = tagOf(n)?.let { t -> DRAWING_MARKS.any { t.startsWith(it) } } == true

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
        var nodes = all(root)
        // `within` (a panel or dialog drawn over the screen): only that part is judged, and the top bar, which sits under the panel's scrim, is not.
        if (within != null) {
            val panel = nodes.firstOrNull { tagOf(it) == within } ?: return listOf(Failure(COLOUR, within, "no node with this tag on the screen"))
            val inside = all(panel)
            return touch(inside, density) + contrast(inside, bitmap, density)
        }
        val found = LinkedHashMap<String, Failure>()
        fun add(list: List<Failure>) { for (f in list) found.putIfAbsent("${f.check} ${f.node}", f) }
        add(colour(nodes, bitmap, density, topBar) + touch(nodes, density) + contrast(nodes, bitmap, density))
        // Scroll every scrolling list or column on, a screenful at a time, and judge what each step shows.
        for (step in 0 until MAX_SCROLL_STEPS) {
            val scrollers = nodes.filter { scrollable(it) }
            if (scrollers.isEmpty()) break
            var moved = false
            for (s in scrollers) {
                val range = s.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: continue
                if (range.value() >= range.maxValue() - 0.5f) continue
                val by = s.config[SemanticsActions.ScrollBy].action ?: continue
                compose.runOnIdle { by(0f, s.size.height * 0.8f) }
                moved = true
            }
            if (!moved) break
            compose.waitForIdle()
            val next = compose.onRoot().fetchSemanticsNode()
            val shot = compose.onRoot().captureToImage().asAndroidBitmap()
            val now = all(next)
            add(touch(now, density) + contrast(now, shot, density))
            nodes = now
        }
        return found.values.toList()
    }

    private const val MAX_SCROLL_STEPS = 30

    private fun scrollable(n: SemanticsNode): Boolean =
        n.config.contains(SemanticsActions.ScrollBy) && n.config.contains(SemanticsProperties.VerticalScrollAxisRange)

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
        it.config.contains(SemanticsActions.OnClick) && !it.config.contains(SemanticsProperties.Disabled) && !inSkipped(it) && !isMark(it)
    }.mapNotNull { n ->
        val w = n.size.width / density
        val h = n.size.height / density
        if (w >= 47.5f && h >= 47.5f) null else Failure(TOUCH, describe(n), "%.1f x %.1f dp".format(w, h))
    }

    /**
     * True when everything the node shows is emoji or symbols. An emoji is drawn in its own artwork colours and ignores the text colour, so its
     * darkest pixel says nothing about the colour the app chose (a black wrench measures #797979, 4.17:1). A node that mixes words and emoji is still judged.
     */
    fun emojiOnly(n: SemanticsNode): Boolean {
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: return false
        var seen = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isWhitespace(cp) || cp == 0x200D || cp == 0xFE0F || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF) continue
            if (Character.getType(cp) != Character.OTHER_SYMBOL.toInt()) return false
            seen = true
        }
        return seen
    }

    fun contrast(nodes: List<SemanticsNode>, bitmap: Bitmap, density: Float): List<Failure> = nodes.filter {
        it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text.isNotBlank() } == true &&
            !it.config.contains(SemanticsProperties.Disabled) && !inSkipped(it) && !emojiOnly(it)
    }.mapNotNull { n ->
        val b = n.boundsInRoot
        // Cut by the edge of the screen (or of a scrolling area): only part of it shows, so its text cannot be judged until it is scrolled into full view.
        if (n.size.width == 0 || n.size.height == 0 || b.width < n.size.width - 1f || b.height < n.size.height - 1f) return@mapNotNull null
        // A control (a chip, a button) can have a 1 dp border drawn inside its bounds; the border is not its text, so it is left out of what is judged.
        val inset = if (n.config.contains(SemanticsActions.OnClick)) (1.5f * density).toInt() else 0
        val left = (b.left.toInt() + inset).coerceIn(0, bitmap.width)
        val top = (b.top.toInt() + inset).coerceIn(0, bitmap.height)
        val right = (b.right.toInt() - inset).coerceIn(0, bitmap.width)
        val bottom = (b.bottom.toInt() - inset).coerceIn(0, bitmap.height)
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
        else Failure(CONTRAST, describe(n), "text \"${n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.take(30)}\": ${ThemeColours.formatHex(best)} on ${ThemeColours.formatHex(background)} = ${"%.2f".format(bestContrast)}:1")
    }
}
