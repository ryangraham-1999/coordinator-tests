package com.streamlinemyjob.inspect.people

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.streamlinemyjob.inspect.CoordinatorApp
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/**
 * Serves the import tests' bytes and contact rows (designs/stage-3-phone-book.md 4.10). Debug build only, not exported.
 *
 * - `content://<applicationId>.testimport/file/<name>`: the bytes a test registered with [putFile] (kept as files in the cache folder
 *   `test-import`, so `ContentResolver.openInputStream` reads them as it reads a picked file).
 * - `content://<applicationId>.testimport/contact/<n>`: a one-row cursor with `display_name` and `data1` (what `Phone.DISPLAY_NAME`
 *   and `Phone.NUMBER` name) registered with [putContact], or, for [putBrokenContact], a query that throws `SecurityException`.
 */
class TestImportProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "file") throw FileNotFoundException(uri.toString())
        val file = File(folder(context!!), segments[1])
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "contact") return null
        val row = contacts[segments[1].toIntOrNull()] ?: return MatrixCursor(COLUMNS)
        if (row.refuse) throw SecurityException("The test contact ${segments[1]} cannot be read")
        return MatrixCursor(COLUMNS).also { it.addRow(arrayOf(row.name, row.number)) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private class ContactRow(val name: String, val number: String, val refuse: Boolean)

    companion object {
        private val COLUMNS = arrayOf("display_name", "data1")
        private val contacts = ConcurrentHashMap<Int, ContactRow>()
        private var next = 1

        private fun context(): Context = CoordinatorApp.current
        private fun folder(context: Context) = File(context.cacheDir, "test-import").also { it.mkdirs() }
        private fun authority() = "${context().packageName}.testimport"

        /** Removes every file and contact the tests registered. */
        fun reset() {
            folder(context()).listFiles()?.forEach { it.delete() }
            contacts.clear()
        }

        /** Registers [bytes] as the file [name] and returns its content URI. */
        fun putFile(name: String, bytes: ByteArray): Uri {
            File(folder(context()), name).writeBytes(bytes)
            return Uri.parse("content://${authority()}/file/$name")
        }

        /** Registers a contact row and returns the URI the picker would return for it. */
        @Synchronized
        fun putContact(name: String, number: String): Uri = put(ContactRow(name, number, false))

        /** Registers a contact whose row cannot be read: a query on it throws `SecurityException` (P2). */
        @Synchronized
        fun putBrokenContact(): Uri = put(ContactRow("", "", true))

        /** The URI of file [name], whether or not a test registered it. */
        fun fileUri(name: String): Uri = Uri.parse("content://${authority()}/file/$name")

        /** A contact URI that has no row at all. */
        fun missingContact(): Uri = Uri.parse("content://${authority()}/contact/0")

        private fun put(row: ContactRow): Uri {
            val n = next++
            contacts[n] = row
            return Uri.parse("content://${authority()}/contact/$n")
        }
    }
}
