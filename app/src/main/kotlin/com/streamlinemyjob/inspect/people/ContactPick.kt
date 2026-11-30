package com.streamlinemyjob.inspect.people

import android.content.ContentResolver
import android.net.Uri
import android.provider.ContactsContract

/**
 * Turns the Uri that Android's contact picker returned into a name and a number (designs/stage-3-phone-book.md 4.7). It queries that
 * one Uri for `Phone.DISPLAY_NAME` and `Phone.NUMBER` only, never the contacts list, and needs no permission of its own: the picker
 * grants a temporary read on the row it returns.
 */
object ContactPick {
    data class Picked(val name: String, val phone: String)

    /**
     * The picked row, or null when the query fails or returns no row. A `SecurityException` (the phone did not let the app read the
     * row, P2) is not caught here: the screen shows its own text for it and does not ask for a permission.
     */
    fun read(resolver: ContentResolver, uri: Uri): Picked? {
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        return try {
            resolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val name = c.getString(0) ?: return@use null
                Picked(name, c.getString(1).orEmpty())
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: RuntimeException) {
            null
        }
    }
}
