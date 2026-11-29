package com.streamlinemyjob.inspect.photo

import android.content.Context
import android.net.Uri
import java.io.IOException
import java.io.InputStream

/**
 * The photo folder the app uses (designs/stage-2-camera.md 4.12): whichever folder `app_setting.photo_folder` names right now.
 * The setting is read on every call, so picking another folder, or the debug build's test hooks setting or clearing it, takes
 * effect at once without rebuilding the Repository. With no setting it is not ready, and every other call throws
 * [IOException]. [readSetting] reads the tree URI string and may touch the database, so callers are off the main thread.
 */
class AppPhotoFolder(private val context: Context, private val readSetting: () -> String?) : PhotoFolder {
    private var cachedUri: String? = null
    private var cached: SafPhotoFolder? = null

    @Synchronized
    private fun current(): SafPhotoFolder? {
        val uri = readSetting()?.takeIf { it.isNotBlank() } ?: return null
        if (uri != cachedUri) {
            cached = try {
                SafPhotoFolder(context, Uri.parse(uri))
            } catch (e: IllegalArgumentException) {
                null
            }
            cachedUri = uri
        }
        return cached
    }

    private fun need(): SafPhotoFolder = current() ?: throw IOException("no photo folder is set")

    override fun isReady(): Boolean = current()?.isReady() ?: false
    override fun write(relPath: String, bytes: ByteArray) = need().write(relPath, bytes)
    override fun delete(relPath: String) = need().delete(relPath)
    override fun exists(relPath: String): Boolean = need().exists(relPath)
    override fun length(relPath: String): Long = need().length(relPath)
    override fun open(relPath: String): InputStream = need().open(relPath)
    override fun list(): List<PhotoFolder.Entry> = need().list()
    override fun sweepParts(): Int = need().sweepParts()
    override fun freeBytes(): Long = need().freeBytes()
}
