package com.streamlinemyjob.inspect.export

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/**
 * "Save photos to phone" (17 Dec): OneDrive's share screen black-screens on ryan's phone (from Gallery too), but uploading from inside
 * OneDrive works. So the car's photos are saved into the phone's own Pictures folder, `Pictures/Coordinator/<REG>/<REG> 01.jpg`...,
 * where OneDrive's + > Upload can pick them. No folder picker and no storage permission: the app writes through MediaStore.
 *
 * A photo of the same name that this app saved before is overwritten, so saving again gives the car's current set. Blocks: off the main thread.
 */
object PhonePhotoSaver {
    /** The folder, under the phone's shared storage, that a car's photos go in. */
    fun relativePath(regFolder: String): String = "Pictures/Coordinator/$regFolder/"

    private val collection: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** This app's own earlier copy of [name] in [path], or null. */
    private fun existing(resolver: ContentResolver, path: String, name: String): Uri? =
        resolver.query(
            collection, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} = ? AND ${MediaStore.Images.Media.DISPLAY_NAME} = ?", arrayOf(path, name), null,
        )?.use { if (it.moveToFirst()) android.content.ContentUris.withAppendedId(collection, it.getLong(0)) else null }

    /** Saves [files] (already named `<REG> 01.jpg`...) into `Pictures/Coordinator/<regFolder>/`. Returns how many; throws [IOException] if one can't be written. */
    fun save(resolver: ContentResolver, regFolder: String, files: List<File>): Int {
        val path = relativePath(regFolder)
        for (f in files) {
            try {
                val old = existing(resolver, path, f.name)
                val uri = old ?: resolver.insert(collection, ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, path)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }) ?: throw IOException("could not make ${f.name}")
                if (old != null) resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 1) }, null, null)
                (resolver.openOutputStream(uri, "wt") ?: throw IOException("could not open ${f.name}")).use { out -> f.inputStream().use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("${f.name}: ${e.javaClass.simpleName}", e)
            }
        }
        return files.size
    }
}
