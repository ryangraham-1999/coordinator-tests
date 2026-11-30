package com.streamlinemyjob.inspect.photo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.ui.Messages

/**
 * Adding photos from the phone's gallery (designs/stage-2-camera.md 4.7a). The picker is not in here: this takes the list of `Uri`s it
 * returned. Each is decoded by `ImageDecoder` (which turns it upright by its EXIF rotation, and is given a target size so the long side is
 * at most [DECODE_LONG_SIDE]), stamped and encoded by 4.3 with rotation 0, and saved with `addPhoto`, one by one, stopping at 20.
 * The original is never touched, and the stored JPEG has no EXIF. Blocks: call it off the main thread.
 */
object GalleryImport {
    /** 4.3: the long side a decoded image is held at (the same as the camera's request). */
    const val DECODE_LONG_SIDE = 2048

    /** [saved] photos were added; [message] is what to show (null when everything was added). */
    class Outcome(val saved: Int, val message: String?)

    fun import(container: AppContainer, resolver: ContentResolver, findingId: String, uris: List<Uri>): Outcome {
        val repository = container.repository()
        var saved = 0
        var undecodable = 0
        var limitReached = false
        val others = LinkedHashSet<String>()
        for (uri in uris) {
            if (repository.photoCount(findingId) >= Photos.MAX_PER_FINDING) {
                limitReached = true
                break
            }
            val bitmap = decode(resolver, uri)
            if (bitmap == null) {
                undecodable++
                continue
            }
            try {
                val stamp = repository.stampInfo(findingId)
                if (stamp == null) {
                    others += Messages.forCode(RepoCodes.NOT_FOUND, findingId)
                    break
                }
                when (val encoded = PhotoEncoder.encode(bitmap, 0, stamp)) {
                    is PhotoEncoder.TooBig -> others += Messages.forCode(encoded.code)
                    is PhotoEncoder.Encoded -> when (
                        val result = repository.addPhoto(findingId, encoded.bytes, encoded.width, encoded.height, encoded.quality, encoded.reduced, encoded.stampEndPx, encoded.stampFontPx)
                    ) {
                        is Ok -> saved++
                        is Refused -> if (result.code == RepoCodes.PHOTO_LIMIT) {
                            limitReached = true
                        } else {
                            others += Messages.forCode(result.code, result.detail)
                        }
                    }
                }
            } finally {
                bitmap.recycle()
            }
            if (limitReached) break
        }
        val lines = ArrayList<String>()
        if (limitReached) lines += Messages.PHOTO_LIMIT
        if (undecodable == 1) lines += Messages.GALLERY_ONE_FAILED
        if (undecodable > 1) lines += Messages.galleryManyFailed(undecodable)
        lines += others
        return Outcome(saved, lines.joinToString("\n").ifEmpty { null })
    }

    /** One picked image as an upright software bitmap of at most [DECODE_LONG_SIDE] on its long side, or null if it cannot be read. */
    private fun decode(resolver: ContentResolver, uri: Uri): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val long = maxOf(w, h)
            if (long > DECODE_LONG_SIDE) {
                val scale = DECODE_LONG_SIDE.toDouble() / long
                decoder.setTargetSize(maxOf(1, Math.round(w * scale).toInt()), maxOf(1, Math.round(h * scale).toInt()))
            }
        }
    } catch (e: Exception) {
        null
    }
}
