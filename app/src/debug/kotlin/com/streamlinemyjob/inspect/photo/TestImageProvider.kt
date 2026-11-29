package com.streamlinemyjob.inspect.photo

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves the gallery tests' pictures as content URIs (designs/stage-2-camera.md 4.7a): files in the app's cache folder `test-images`,
 * opened read-only by name. [put] writes a file and returns its URI; [reset] empties the folder. Debug build only, not exported.
 */
class TestImageProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.lastPathSegment ?: throw FileNotFoundException(uri.toString())
        val file = File(folder(context!!), name)
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private fun folder(context: Context) = File(context.cacheDir, "test-images").also { it.mkdirs() }

        private fun authority(context: Context) = "${context.packageName}.testimages"

        /** Removes every file the tests put there. */
        fun reset(context: Context) {
            folder(context).listFiles()?.forEach { it.delete() }
        }

        /** Writes [bytes] as [name] and returns its content URI. */
        fun put(context: Context, name: String, bytes: ByteArray): Uri {
            File(folder(context), name).writeBytes(bytes)
            return Uri.parse("content://${authority(context)}/$name")
        }

        /** The file behind [name], for a test that must change it (an EXIF rotation, say). */
        fun file(context: Context, name: String): File = File(folder(context), name)

        fun uri(context: Context, name: String): Uri = Uri.parse("content://${authority(context)}/$name")
    }
}
