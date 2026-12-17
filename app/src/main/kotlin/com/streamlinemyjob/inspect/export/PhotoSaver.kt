package com.streamlinemyjob.inspect.export

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException

/**
 * "Save photos to folder" (17 Dec, OneDrive fix): copies a car's photos into a folder the owner picked with the phone's folder picker
 * (for example a OneDrive folder), inside a subfolder named after the reg: `<picked folder>/<REG>/<REG> 01.jpg`...
 * The reg's subfolder is made if it is not there. A photo of the same name already in it is replaced, so saving again after more
 * photos gives the car's current set. Nothing else in the folder is touched. Blocks: callers are off the main thread.
 */
object PhotoSaver {
    private class Doc(val id: String, val name: String, val isDir: Boolean)

    private fun children(resolver: ContentResolver, tree: Uri, parentId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(uri, cols, null, null, null) ?: throw IOException("the folder gave no answer")
        val out = ArrayList<Doc>()
        cursor.use { while (it.moveToNext()) out += Doc(it.getString(0), it.getString(1) ?: continue, it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) }
        return out
    }

    /** Saves [files] (already named `<REG> 01.jpg`...) into `<tree>/<regFolder>/`. Returns how many were saved; throws [IOException] when the folder can't be written. */
    fun save(resolver: ContentResolver, tree: Uri, regFolder: String, files: List<File>): Int {
        try {
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val dirId = children(resolver, tree, rootId).firstOrNull { it.isDir && it.name == regFolder }?.id
                ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), DocumentsContract.Document.MIME_TYPE_DIR, regFolder)
                    ?.let { DocumentsContract.getDocumentId(it) }
                ?: throw IOException("could not make the folder $regFolder")
            val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)
            val existing = children(resolver, tree, dirId)
            for (f in files) {
                existing.filter { !it.isDir && it.name == f.name }.forEach { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it.id)) }
                val doc = DocumentsContract.createDocument(resolver, dirUri, "image/jpeg", f.name) ?: throw IOException("could not make ${f.name}")
                (resolver.openOutputStream(doc, "w") ?: throw IOException("could not open ${f.name}")).use { out -> f.inputStream().use { it.copyTo(out) } }
            }
            return files.size
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.javaClass.simpleName, e)
        }
    }
}
