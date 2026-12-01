package com.streamlinemyjob.inspect.photo

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException

/**
 * [PhotoFolder] over the folder the owner picked with Android's folder picker (designs/stage-2-camera.md 4.12). It reaches the
 * folder only through [DocumentsContract] (`createDocument`, `renameDocument`, `deleteDocument` and child queries on the tree), so
 * no storage permission is needed and each call's cost and failure are visible. A file is looked up by its subfolder and display
 * name on every call, never by a stored document id, so a folder that was picked again works by name.
 *
 * Every call blocks and queries the provider: callers are off the main thread. A call that cannot do its job throws
 * [IOException]. It never deletes or overwrites a file it was not asked to ([write] refuses a taken path; [sweepParts] removes
 * only `.part` files).
 */
class SafPhotoFolder(context: Context, private val treeUri: Uri) : PhotoFolder {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val authority: String = treeUri.authority ?: throw IllegalArgumentException("not a tree uri: $treeUri")
    private val rootId: String = DocumentsContract.getTreeDocumentId(treeUri)

    private class Doc(val id: String, val name: String, val isDir: Boolean, val size: Long?)

    private fun docUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    private fun children(parentId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val out = ArrayList<Doc>()
        val cursor = try {
            resolver.query(uri, columns, null, null, null)
        } catch (e: Exception) {
            throw IOException("could not list the photo folder: ${e.javaClass.simpleName}", e)
        } ?: throw IOException("the photo folder gave no answer")
        cursor.use {
            while (it.moveToNext()) {
                out += Doc(
                    id = it.getString(0),
                    name = it.getString(1) ?: continue,
                    isDir = it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    size = if (it.isNull(3)) null else it.getLong(3),
                )
            }
        }
        return out
    }

    /** The child of [parentId] called [name] (a file or a folder), or null. The first one if a provider shows two. */
    private fun child(parentId: String, name: String): Doc? = children(parentId).firstOrNull { it.name == name }

    /** The document of [relPath] (a file), or null if there is none or it is a folder. */
    private fun find(relPath: String): Doc? {
        val parts = relPath.split('/')
        var parent = rootId
        for (dir in parts.dropLast(1)) {
            val d = child(parent, dir) ?: return null
            if (!d.isDir) return null
            parent = d.id
        }
        return child(parent, parts.last())?.takeIf { !it.isDir }
    }

    override fun isReady(): Boolean = try {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS)
        resolver.query(docUri(rootId), columns, null, null, null)?.use {
            it.moveToFirst() && it.getString(0) == DocumentsContract.Document.MIME_TYPE_DIR &&
                (it.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0
        } ?: false
    } catch (e: Exception) {
        // A permission the app no longer holds (after a reinstall), or a folder that is gone.
        false
    }

    /** The folder's name as the picker reports it, for example `Documents/Coordinator` (4.8). */
    fun displayName(): String = nameOf(treeUri.toString())

    /** Makes the subfolder [name] under [parentId] if there is none, and returns its id. */
    private fun ensureDir(parentId: String, name: String): String {
        child(parentId, name)?.let { if (it.isDir) return it.id else throw IOException("$name is a file, not a folder") }
        val created = try {
            DocumentsContract.createDocument(resolver, docUri(parentId), DocumentsContract.Document.MIME_TYPE_DIR, name)
        } catch (e: Exception) {
            throw IOException("could not make folder $name: ${e.javaClass.simpleName}", e)
        } ?: throw IOException("could not make folder $name")
        return DocumentsContract.getDocumentId(created)
    }

    override fun write(relPath: String, bytes: ByteArray) {
        if (find(relPath) != null) throw FileAlreadyExistsException(relPath)
        val parts = relPath.split('/')
        var parent = rootId
        for (dir in parts.dropLast(1)) parent = ensureDir(parent, dir)
        val name = parts.last()
        val partName = name + PhotoFolder.PART
        // A `.part` of this very name left by a crash is the app's own leftover: it goes, so the new one gets the name.
        child(parent, partName)?.let { if (!it.isDir) deleteDoc(it.id) }
        val part = try {
            DocumentsContract.createDocument(resolver, docUri(parent), "application/octet-stream", partName)
        } catch (e: Exception) {
            throw IOException("could not create $partName: ${e.javaClass.simpleName}", e)
        } ?: throw IOException("could not create $partName")
        var partId: String? = DocumentsContract.getDocumentId(part)
        try {
            if (DisplayName.of(resolver, part) != partName) throw IOException("the provider renamed $partName")
            (resolver.openOutputStream(part, "w") ?: throw IOException("could not open $partName")).use {
                it.write(bytes)
                it.flush()
            }
            val renamed = try {
                DocumentsContract.renameDocument(resolver, part, name)
            } catch (e: Exception) {
                throw IOException("could not rename $partName: ${e.javaClass.simpleName}", e)
            } ?: throw IOException("could not rename $partName")
            partId = null // the document now has its final name
            if (DisplayName.of(resolver, renamed) != name) {
                deleteDoc(DocumentsContract.getDocumentId(renamed))
                throw IOException("the provider gave $name another name")
            }
        } catch (e: Exception) {
            partId?.let { try { deleteDoc(it) } catch (_: Exception) {} }
            throw if (e is IOException) e else IOException(e)
        }
    }

    private fun deleteDoc(id: String) {
        val ok = try {
            DocumentsContract.deleteDocument(resolver, docUri(id))
        } catch (e: Exception) {
            throw IOException("could not delete: ${e.javaClass.simpleName}", e)
        }
        if (!ok) throw IOException("could not delete $id")
    }

    override fun delete(relPath: String) {
        val doc = find(relPath) ?: return
        deleteDoc(doc.id)
    }

    override fun exists(relPath: String): Boolean = find(relPath) != null

    override fun length(relPath: String): Long {
        val doc = find(relPath) ?: throw IOException("no such file: $relPath")
        return doc.size ?: throw IOException("the provider gave no length for $relPath")
    }

    override fun open(relPath: String): InputStream {
        val doc = find(relPath) ?: throw IOException("no such file: $relPath")
        return try {
            resolver.openInputStream(docUri(doc.id))
        } catch (e: Exception) {
            throw IOException("could not open $relPath: ${e.javaClass.simpleName}", e)
        } ?: throw IOException("could not open $relPath")
    }

    private fun allFiles(): List<Pair<String, Doc>> {
        val top = children(rootId)
        val out = ArrayList<Pair<String, Doc>>()
        for (d in top) if (!d.isDir) out += d.name to d
        for (dir in top) if (dir.isDir) for (f in children(dir.id)) if (!f.isDir) out += "${dir.name}/${f.name}" to f
        return out
    }

    override fun list(): List<PhotoFolder.Entry> = allFiles()
        .filter { (_, d) -> d.name != PhotoFolder.NOMEDIA && d.name != PhotoFolder.WRITE_TEST && !com.streamlinemyjob.inspect.data.DbBackup.isBackupName(d.name) }
        .map { (path, d) -> PhotoFolder.Entry(path, d.size ?: throw IOException("the provider gave no length for $path")) }
        .sortedBy { it.relPath }

    override fun sweepParts(): Int {
        var n = 0
        for ((_, d) in allFiles()) {
            if (d.name.endsWith(PhotoFolder.PART)) {
                deleteDoc(d.id)
                n++
            }
        }
        return n
    }

    /**
     * Free space where the folder is: the provider's root that holds the folder (`COLUMN_AVAILABLE_BYTES`). A provider that
     * does not say gives [Long.MAX_VALUE] (unknown: no low-space warning).
     */
    override fun freeBytes(): Long {
        val columns = arrayOf(DocumentsContract.Root.COLUMN_DOCUMENT_ID, DocumentsContract.Root.COLUMN_AVAILABLE_BYTES)
        val uri = DocumentsContract.buildRootsUri(authority)
        val cursor = try {
            resolver.query(uri, columns, null, null, null)
        } catch (e: Exception) {
            throw IOException("could not read free space: ${e.javaClass.simpleName}", e)
        } ?: return Long.MAX_VALUE
        cursor.use {
            var fallback: Long? = null
            while (it.moveToNext()) {
                if (it.isNull(1)) continue
                val free = it.getLong(1)
                val rootDoc = it.getString(0)
                // The root whose document the folder is, or sits under (`primary:` for `primary:Documents/x`).
                if (rootId.startsWith(rootDoc)) return free
                if (fallback == null) fallback = free
            }
            return fallback ?: Long.MAX_VALUE
        }
    }

    private object DisplayName {
        fun of(resolver: ContentResolver, uri: Uri): String? = try {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /**
         * The name to show for a tree URI string: the part of the folder's document id after the volume (`primary:Documents/Coordinator`
         * shows as `Documents/Coordinator`). Pure; no provider call, so it works for a folder that is not ready.
         */
        fun nameOf(treeUri: String): String {
            val id = try {
                DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
            } catch (e: Exception) {
                return treeUri
            }
            val after = id.substringAfter(':', id)
            return after.ifEmpty { id }
        }
    }
}
