package com.streamlinemyjob.inspect.photo

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/**
 * A documents provider over a temporary directory (designs/stage-2-camera.md 3, 4.12), in the debug build only, so the
 * instrumented tests drive [SafPhotoFolder] through real `DocumentsContract` calls without the system picker.
 *
 * It has two roots under `<cache>/test-documents/`: `rw` (a folder that can be written) and `ro` (a read-only tree: no create,
 * delete, rename or write flags, so a folder pick on it must be refused). A document id is its path under that directory
 * (`rw`, `rw/AB12CDE`, `rw/AB12CDE/photo.jpg`). Like a real provider, a create whose name is taken gets a numbered name
 * (`name (1)`), which is why [SafPhotoFolder] looks before it writes.
 */
class TestDocumentsProvider : DocumentsProvider() {
    private val base: File get() = baseDir(context!!)

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: ROOT_COLUMNS)
        for (id in arrayOf(RW, RO)) {
            val dir = File(base, id).also { it.mkdirs() }
            result.newRow()
                .add(Root.COLUMN_ROOT_ID, id)
                .add(Root.COLUMN_DOCUMENT_ID, id)
                .add(Root.COLUMN_TITLE, "Test documents $id")
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY)
                .add(Root.COLUMN_ICON, android.R.drawable.ic_menu_gallery)
                .add(Root.COLUMN_AVAILABLE_BYTES, dir.usableSpace)
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DOC_COLUMNS)
        addRow(result, documentId, file(documentId))
        return result
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val result = MatrixCursor(projection ?: DOC_COLUMNS)
        val dir = file(parentDocumentId)
        for (f in dir.listFiles().orEmpty().sortedBy { it.name }) addRow(result, "$parentDocumentId/${f.name}", f)
        return result
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val f = file(documentId)
        if (isReadOnly(documentId) && mode != "r") throw SecurityException("read-only tree")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        if (isReadOnly(parentDocumentId)) throw UnsupportedOperationException("read-only tree")
        val parent = file(parentDocumentId)
        var name = displayName
        var n = 0
        while (File(parent, name).exists()) {
            n++
            val dot = displayName.lastIndexOf('.')
            name = if (dot > 0) "${displayName.substring(0, dot)} ($n)${displayName.substring(dot)}" else "$displayName ($n)"
        }
        val f = File(parent, name)
        val ok = if (mimeType == Document.MIME_TYPE_DIR) f.mkdir() else f.createNewFile()
        if (!ok) throw FileNotFoundException("could not create $name")
        return "$parentDocumentId/$name"
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (isReadOnly(documentId)) throw UnsupportedOperationException("read-only tree")
        val f = file(documentId)
        val target = File(f.parentFile, displayName)
        if (target.exists()) throw FileNotFoundException("$displayName exists")
        if (!f.renameTo(target)) throw FileNotFoundException("could not rename")
        return documentId.substringBeforeLast('/') + "/" + displayName
    }

    override fun deleteDocument(documentId: String) {
        if (isReadOnly(documentId)) throw UnsupportedOperationException("read-only tree")
        if (!file(documentId).deleteRecursively()) throw FileNotFoundException("could not delete")
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        documentId == parentDocumentId || documentId.startsWith("$parentDocumentId/")

    private fun isReadOnly(documentId: String) = documentId == RO || documentId.startsWith("$RO/")

    private fun file(documentId: String): File {
        if (documentId.split('/').any { it == ".." }) throw FileNotFoundException(documentId)
        val f = File(base, documentId)
        if (documentId == RW || documentId == RO) f.mkdirs()
        if (!f.exists()) throw FileNotFoundException(documentId)
        return f
    }

    private fun addRow(result: MatrixCursor, id: String, f: File) {
        val readOnly = isReadOnly(id)
        val flags = when {
            readOnly -> 0
            f.isDirectory -> Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
            else -> Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        }
        result.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, id)
            .add(Document.COLUMN_DISPLAY_NAME, f.name)
            .add(Document.COLUMN_MIME_TYPE, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_SIZE, if (f.isDirectory) null else f.length())
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
    }

    companion object {
        const val RW = "rw"
        const val RO = "ro"
        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_AVAILABLE_BYTES,
        )
        private val DOC_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )

        /** The directory behind the provider; tests look in it to see what is really on disk. */
        fun baseDir(context: Context): File = File(context.cacheDir, "test-documents")

        fun authority(context: Context): String = context.packageName + ".testdocuments"

        /** The tree URI of the writable root or of a folder under it (`sub` = `Photos/Coordinator`), made if absent. */
        fun treeUri(context: Context, root: String = RW, sub: String = ""): Uri {
            val id = if (sub.isEmpty()) root else "$root/$sub"
            File(baseDir(context), id).mkdirs()
            return DocumentsContract.buildTreeDocumentUri(authority(context), id)
        }

        /** Empties both roots. */
        fun reset(context: Context) {
            for (id in arrayOf(RW, RO)) {
                val dir = File(baseDir(context), id)
                dir.deleteRecursively()
                dir.mkdirs()
            }
        }
    }
}
