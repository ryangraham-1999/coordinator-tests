package com.streamlinemyjob.inspect.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import com.streamlinemyjob.inspect.core.Photos
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/**
 * Turns a shot (or a test or gallery image) into the stored JPEG (designs/stage-2-camera.md 4.3, 4.13):
 * rotate upright, then for each try scale, stamp the scaled copy and compress. The step-down rule itself
 * is [Photos.plan]; this class does the bitmap work for it. No EXIF is written (the JPEG is re-encoded
 * from pixels).
 */
object PhotoEncoder {
    /**
     * What the stamp says (4.13); the names are as the finding has them when the photo is stamped. [damageName] is null while the
     * finding has no damage type yet (S4.8b); [damageValueId] is that damage's id, stored on the photo as what its stamp shows.
     */
    data class StampInfo(
        val regDisplay: String,
        val inspectionDate: LocalDate,
        val areaListName: String,
        val areaName: String,
        val damageName: String? = null,
        val damageValueId: String? = null,
    )

    sealed interface Result

    /**
     * The stored photo: [bytes] are the JPEG, [width] x [height] its size, [quality] and [reduced] by 4.3 step 5. [stampEndPx] is
     * where the stamp's text ends (its right edge, in pixels of the stored photo) and [stampFontPx] its font size (S4.8b: so the
     * damage type can be added on the end later); both null when nothing was drawn.
     */
    class Encoded(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val quality: Int,
        val reduced: Boolean,
        val tries: Int,
        val stampEndPx: Int? = null,
        val stampFontPx: Int? = null,
    ) : Result

    /** Nothing fitted (`PHOTO_TOO_BIG`, 4.3 step 4): nothing is saved. */
    class TooBig(val tries: Int) : Result {
        val code: String get() = Photos.PHOTO_TOO_BIG
    }

    /** Where a drawn text ends and its font size, in pixels of the bitmap it was drawn on. */
    private class Mark(val endPx: Float, val fontPx: Int)

    /**
     * Encodes [source] turned clockwise by [rotationDegrees] (0, 90, 180 or 270) with [stamp] drawn on each
     * scaled copy. A null [stamp] draws none (only for tests that compare with the unstamped picture; the
     * app always stamps). [source] is left untouched.
     */
    fun encode(source: Bitmap, rotationDegrees: Int, stamp: StampInfo?): Result =
        encodeWith(source, rotationDegrees) { bitmap -> stamp?.let { drawStamp(bitmap, it) } }

    /**
     * S4.8b: draws the damage section of a stored photo's stamp again with [damageName]: the damage type was picked, or changed, after
     * the photo was taken. The damage is the stamp's last part, so only its section changes: from [endPx] (where the rest of the text
     * ends) to the right edge of the strip, filled solid black (covering the damage drawn there before, if any), then ` · <damage>`
     * in [fontPx], cut with `…` if it would pass the padding. Nothing left of [endPx] is drawn again. The result's
     * [Encoded.stampEndPx] is [endPx] again (in the result's pixels).
     */
    fun drawDamage(stored: Bitmap, damageName: String, endPx: Int, fontPx: Int): Result =
        encodeWith(stored, 0) { bitmap ->
            val k = bitmap.width.toFloat() / stored.width
            val font = Math.round(fontPx * k).coerceAtLeast(1)
            drawDamageSection(bitmap, Photos.SEP + damageName, endPx * k, font)
            Mark(endPx * k, font)
        }

    private fun encodeWith(source: Bitmap, rotationDegrees: Int, draw: (Bitmap) -> Mark?): Result {
        require(rotationDegrees in setOf(0, 90, 180, 270)) { "rotationDegrees must be 0, 90, 180 or 270" }
        val upright = rotate(source, rotationDegrees)
        try {
            var lastBytes = ByteArray(0)
            var lastMark: Mark? = null
            val plan = Photos.plan(upright.width, upright.height) { longSide, quality ->
                val (bytes, mark) = compress(upright, longSide, quality, draw)
                lastBytes = bytes
                lastMark = mark
                lastBytes.size
            }
            return when (plan) {
                // plan() returns on the first fit, so the last try's bytes are the kept ones.
                is Photos.Kept -> {
                    val (w, h) = Photos.scaledSize(upright.width, upright.height, plan.longSide)
                    val mark = lastMark
                    Encoded(lastBytes, w, h, plan.quality, plan.reduced, plan.tries, mark?.endPx?.let { Math.round(it) }, mark?.fontPx)
                }
                is Photos.TooBig -> TooBig(plan.tries)
            }
        } finally {
            if (upright !== source) upright.recycle()
        }
    }

    /** 4.3 step 1: a pixel at (x, y) of a W x H image goes to (H-1-y, x) for 90, and so on (`Matrix.postRotate` is clockwise). */
    private fun rotate(source: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return source
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, false)
    }

    private fun compress(upright: Bitmap, longSide: Int, quality: Int, draw: (Bitmap) -> Mark?): Pair<ByteArray, Mark?> {
        val (w, h) = Photos.scaledSize(upright.width, upright.height, longSide)
        // Always a fresh mutable copy: createScaledBitmap can hand back the source when the size is unchanged.
        val scaled = if (w == upright.width && h == upright.height) {
            upright.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            val s = Bitmap.createScaledBitmap(upright, w, h, true)
            if (s.isMutable) s else s.copy(Bitmap.Config.ARGB_8888, true).also { s.recycle() }
        }
        try {
            val mark = draw(scaled)
            val out = ByteArrayOutputStream(256 * 1024)
            check(scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "JPEG compress failed" }
            return out.toByteArray() to mark
        } finally {
            scaled.recycle()
        }
    }

    private fun textPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.SANS_SERIF
    }

    /** The text's baseline: centred in the strip of height [band] at the bottom of a [h] pixel high image. */
    private fun baseline(paint: Paint, h: Int, band: Int): Float {
        val top = (h - band).coerceAtLeast(0)
        val metrics = paint.fontMetrics
        return top + band / 2f - (metrics.ascent + metrics.descent) / 2f
    }

    /**
     * 4.13: a black 60% strip along the bottom, white text sized and fitted by [Photos.fitStamp]. S4.8b: the damage type, when there
     * is one, is the stamp's last part and has its own section: from where the rest of the text ends to the right edge, solid black,
     * so it can be drawn again later on its own ([drawDamage]). The mark is where the rest of the text ends (the damage section's start).
     */
    private fun drawStamp(bitmap: Bitmap, stamp: StampInfo): Mark {
        val w = bitmap.width
        val h = bitmap.height
        val band = Photos.stampBandHeight(minOf(w, h))
        val padding = Photos.stampPadding(band)
        val canvas = Canvas(bitmap)
        val strip = Paint().apply { color = 0x99000000.toInt(); style = Paint.Style.FILL }
        val top = (h - band).coerceAtLeast(0)
        canvas.drawRect(0f, top.toFloat(), w.toFloat(), h.toFloat(), strip)
        val paint = textPaint()
        val fit = Photos.fitStamp(
            stamp.regDisplay, stamp.inspectionDate, stamp.areaListName, stamp.areaName,
            band, (w - 2 * padding).toFloat(), stamp.damageName,
        ) { text, size -> paint.textSize = size.toFloat(); paint.measureText(text) }
        paint.textSize = fit.fontSize.toFloat()
        // The text before the damage section: all of it when there is no damage type, or when even the area had to be cut.
        val base = Photos.stampText(stamp.regDisplay, stamp.inspectionDate, stamp.areaListName, stamp.areaName)
        val damagePart = if (stamp.damageName != null && fit.text.startsWith(base) && fit.text.length > base.length) fit.text.substring(base.length) else null
        val shownBase = if (damagePart == null) fit.text else base
        canvas.drawText(shownBase, padding.toFloat(), baseline(paint, h, band), paint)
        val end = padding + paint.measureText(shownBase)
        if (damagePart != null) drawDamageSection(bitmap, damagePart, end, fit.fontSize, cut = false)
        return Mark(end, fit.fontSize)
    }

    /**
     * S4.8b: the damage section, from [startX] to the right edge of the strip: filled solid black (covering any damage type drawn
     * there before), then [text] in [fontPx], cut from its end with `…` to stay inside the right padding when [cut].
     */
    private fun drawDamageSection(bitmap: Bitmap, text: String, startX: Float, fontPx: Int, cut: Boolean = true) {
        val w = bitmap.width
        val h = bitmap.height
        val band = Photos.stampBandHeight(minOf(w, h))
        val padding = Photos.stampPadding(band)
        val canvas = Canvas(bitmap)
        val top = (h - band).coerceAtLeast(0)
        canvas.drawRect(startX, top.toFloat(), w.toFloat(), h.toFloat(), Paint().apply { color = 0xFF000000.toInt(); style = Paint.Style.FILL })
        val paint = textPaint().apply { textSize = fontPx.toFloat() }
        val shown = if (cut) Photos.cutToFit(text, w - padding - startX) { paint.measureText(it) } else text
        if (shown.isNotEmpty()) canvas.drawText(shown, startX, baseline(paint, h, band), paint)
    }
}
