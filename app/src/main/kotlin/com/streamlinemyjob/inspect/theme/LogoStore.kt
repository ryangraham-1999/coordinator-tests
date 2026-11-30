package com.streamlinemyjob.inspect.theme

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.data.RepoCodes
import com.streamlinemyjob.inspect.data.Repository
import com.streamlinemyjob.inspect.data.Result
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID

/**
 * The logo file (designs/stage-4-home-and-theme.md 4.3): copies, sizes and reads the picture the owner picked. The app keeps its own copy,
 * `filesDir/theme/logo-<uuid>.png`; the picker's `Uri` is never stored. Blocking calls: not from the main thread.
 */
class LogoStore(
    private val dir: File,
    private val resolver: ContentResolver,
    private val repository: () -> Repository,
) {
    private class TooSmall : RuntimeException()

    /**
     * Copies the picture at [uri] as the new logo: refuses `LOGO_TOO_BIG` (over 20,000,000 bytes), `LOGO_BAD` (cannot be decoded) or
     * `LOGO_TOO_SMALL` (longest side under 64 pixels); a longest side over 1,024 is decoded at a target size of 1,024 (aspect kept). Writes PNG
     * (keeps transparency) to a `.part` file, renames it, sets `theme_logo`, and only then deletes the previous file. A refusal at any point
     * leaves the old logo and setting as they were. Returns the new file name.
     */
    fun save(uri: Uri): Result<String> {
        val bytes = try {
            readCapped(uri) ?: return Refused(RepoCodes.LOGO_TOO_BIG, "")
        } catch (e: IOException) {
            return Refused(RepoCodes.LOGO_BAD, "")
        } catch (e: SecurityException) {
            return Refused(RepoCodes.LOGO_BAD, "")
        }
        var tooSmall = false
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val longest = maxOf(w, h)
                if (longest < MIN_SIDE) { tooSmall = true; throw TooSmall() }
                if (longest > MAX_SIDE) {
                    val f = MAX_SIDE.toDouble() / longest
                    decoder.setTargetSize(maxOf(1, Math.round(w * f).toInt()), maxOf(1, Math.round(h * f).toInt()))
                }
            }
        } catch (e: Exception) {
            return Refused(if (tooSmall) RepoCodes.LOGO_TOO_SMALL else RepoCodes.LOGO_BAD, "")
        }
        val name = "logo-${UUID.randomUUID()}.png"
        val part = File(dir, "$name.part")
        val target = File(dir, name)
        try {
            dir.mkdirs()
            part.outputStream().use { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG write failed" } }
            if (!part.renameTo(target)) throw IOException("rename failed")
        } catch (e: Exception) {
            part.delete()
            target.delete()
            return Refused(RepoCodes.LOGO_BAD, "")
        }
        val repo = repository()
        val previous = repo.theme().logo
        val set = repo.setLogo(name)
        if (set is Refused) {
            target.delete()
            return set
        }
        if (previous != null && previous != name) File(dir, previous).delete()
        return Ok(name)
    }

    /** "Use default": clears `theme_logo`, then deletes the file. */
    fun clear(): Result<String> {
        val repo = repository()
        val previous = repo.theme().logo
        val result = repo.clearLogo()
        if (result is Ok && previous != null) File(dir, previous).delete()
        return result
    }

    /** The logo picture for the stored file name, or null (the default logo) for no name, a missing file or one that cannot be decoded. Never throws. */
    fun load(fileName: String?): Bitmap? {
        if (fileName == null) return null
        return try {
            val f = File(dir, fileName)
            if (f.isFile) BitmapFactory.decodeFile(f.path) else null
        } catch (e: Exception) {
            null
        }
    }

    /** True when [fileName] is a logo file that decodes: what `DataCheck` asks for a stored `theme_logo`. */
    fun readable(fileName: String): Boolean = load(fileName) != null

    /** The bytes of [uri], or null when there are more than [MAX_BYTES]. */
    private fun readCapped(uri: Uri): ByteArray? {
        val stream = resolver.openInputStream(uri) ?: throw IOException("cannot open")
        stream.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) return null
            }
            return out.toByteArray()
        }
    }

    companion object {
        const val MAX_BYTES = 20_000_000
        const val MIN_SIDE = 64
        const val MAX_SIDE = 1024
    }
}
