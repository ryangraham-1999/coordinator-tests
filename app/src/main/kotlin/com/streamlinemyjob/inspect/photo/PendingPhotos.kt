package com.streamlinemyjob.inspect.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Pending photos (designs/stage-6-fast-mode.md 4.5): photos taken for a finding that is not saved yet. A shot is kept as a JPEG at the
 * camera's full size in `<root>/<session id>/<n>_<rotation>.jpg` (`root` is `cacheDir/pending`, so neither the gallery nor the photo folder
 * can see it). Nothing is encoded, stamped or put in the photo folder here; that happens at Save, through [PhotoEncoder.encode].
 * [n] only ever goes up inside a session (a deleted photo's number is not used again), so the files sort in the order they were taken.
 */
class PendingPhotos(private val root: File) {
    /** One kept shot: its [file] and how far it must be turned clockwise to be upright. */
    class Pending(val file: File, val number: Int, val rotationDegrees: Int)

    /** A new, empty session's id; its folder is made by the first [add]. */
    fun newSession(): String = UUID.randomUUID().toString()

    private fun dir(session: String): File {
        require(session.isNotEmpty() && '/' !in session && '\\' !in session && session != "." && session != "..") { "bad session id" }
        return File(root, session)
    }

    /** Keeps [shot] as the session's next pending photo: its own JPEG bytes when the camera gave them, else its picture at quality 100. */
    fun add(session: String, shot: Shot): Pending {
        val bytes = shot.jpeg ?: ByteArrayOutputStream(512 * 1024).also {
            check(shot.bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) { "JPEG compress failed" }
        }.toByteArray()
        return add(session, bytes, shot.rotationDegrees)
    }

    /** Keeps [jpeg] as the session's next pending photo, turned [rotationDegrees] (0, 90, 180 or 270) to be upright. */
    fun add(session: String, jpeg: ByteArray, rotationDegrees: Int): Pending {
        require(rotationDegrees in setOf(0, 90, 180, 270)) { "rotationDegrees must be 0, 90, 180 or 270" }
        val d = dir(session)
        check(d.isDirectory || d.mkdirs()) { "cannot make the pending folder" }
        val number = (list(session).maxOfOrNull { it.number } ?: 0) + 1
        val file = File(d, "${"%03d".format(number)}_$rotationDegrees.jpg")
        val partial = File(d, "${file.name}.part")
        partial.writeBytes(jpeg)
        check(partial.renameTo(file)) { "cannot keep the pending photo" }
        return Pending(file, number, rotationDegrees)
    }

    /** The session's pending photos, in the order taken. */
    fun list(session: String): List<Pending> {
        val files = dir(session).listFiles() ?: return emptyList()
        return files.mapNotNull { f ->
            val m = NAME.matchEntire(f.name) ?: return@mapNotNull null
            Pending(f, m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }.sortedBy { it.number }
    }

    fun count(session: String): Int = list(session).size

    /** The photo as the camera gave it (not yet turned upright) and its rotation, ready for [PhotoEncoder.encode]; null if it cannot be read. */
    fun load(p: Pending): Shot? {
        val bytes = p.file.takeIf { it.isFile }?.readBytes() ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return Shot(bitmap, p.rotationDegrees, bytes)
    }

    /** A small copy (about [target] px on the long side, not turned) for the strip; never written to a file. */
    fun thumbnail(p: Pending, target: Int): Bitmap? {
        if (!p.file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(p.file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        return BitmapFactory.decodeFile(p.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Deletes one pending photo. */
    fun delete(p: Pending) {
        p.file.delete()
    }

    /** Deletes the session's whole folder (Discard, or after Save). */
    fun deleteSession(session: String) {
        dir(session).deleteRecursively()
    }

    /**
     * App start (4.5): deletes every session folder not touched for more than [maxAgeMs] (the app was killed mid-finding). A folder counts as
     * touched when a photo was last added to it or deleted from it. Returns how many folders it deleted.
     */
    fun cleanOld(nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): Int {
        var deleted = 0
        for (d in root.listFiles().orEmpty()) {
            if (d.isDirectory && nowMs - d.lastModified() > maxAgeMs && d.deleteRecursively()) deleted++
        }
        return deleted
    }

    companion object {
        /** 24 hours. */
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
        private val NAME = Regex("""(\d{3,})_(0|90|180|270)\.jpg""")
    }
}
