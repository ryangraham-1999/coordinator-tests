package com.streamlinemyjob.inspect.data

import android.database.sqlite.SQLiteDatabase
import com.streamlinemyjob.inspect.photo.PhotoFolder
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * The backup copy of the database (owner's request, 1 Dec 2026): a copy of `smj.db` kept in a folder the owner picked, so the records
 * outlive an uninstall (Android deletes the app's own storage then). The app keeps working from its own database; the copy is only
 * written and read here.
 *
 * Two names are used so that a copy cut off half way (the phone dies, the folder goes away) never leaves the folder without a whole
 * copy: [write] first writes [NEW_FILE], then replaces [FILE], then deletes [NEW_FILE]. Each single write is whole or absent (the
 * folder's own `.part` then rename). So when [NEW_FILE] is there it is never older than [FILE], and [find] tries it first.
 *
 * The copy is made with SQLite's `VACUUM INTO`, which reads one consistent moment of the database while the app goes on using it.
 * Every call blocks and does file work: callers are off the main thread.
 */
object DbBackup {
    /** The backup copy's file name in the picked folder. */
    const val FILE = "Coordinator backup.db"

    /** The newer copy while [FILE] is being replaced; normally absent. */
    const val NEW_FILE = "Coordinator backup (new).db"

    /** Every table of the database: a change to any of them asks for a fresh copy. */
    val TABLES = arrayOf(
        "vehicle", "inspection", "tag_list", "tag_value", "finding", "region_link", "photo", "app_setting", "person", "action_contractor", "inspection_type", "vehicle_note", "vehicle_note_edit", "fast_list_step", "fast_value_fit", "inspection_step_check", "export_damage_group", "export_area_list", "export_mark",
    )

    /** True for the backup's own files, which the photo folder's list leaves out (the owner may pick the photo folder for the backup). */
    fun isBackupName(name: String): Boolean = name == FILE || name == NEW_FILE

    /** A consistent copy of [db] as bytes, made through a temporary file in [tmpDir] that is deleted again. */
    fun copyOf(db: AppDatabase, tmpDir: File): ByteArray {
        tmpDir.mkdirs()
        val tmp = File(tmpDir, "backup-${UUID.randomUUID()}.db")
        try {
            db.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf<Any?>(tmp.absolutePath))
            return tmp.readBytes()
        } finally {
            tmp.delete()
        }
    }

    /** Writes a fresh copy of [db] into [folder] (see the class note for the order). Throws [IOException] if the folder fails. */
    fun write(db: AppDatabase, tmpDir: File, folder: PhotoFolder) {
        val bytes = copyOf(db, tmpDir)
        folder.delete(NEW_FILE)
        folder.write(NEW_FILE, bytes)
        folder.delete(FILE)
        folder.write(FILE, bytes)
        folder.delete(NEW_FILE)
    }

    /** What [find] found in a folder. */
    sealed class Found {
        /** A whole copy, saved to [file] (a temporary file the caller passes to [install] or deletes). */
        data class Usable(val file: File, val name: String, val version: Int, val vehicles: Int) : Found()

        /** No backup file in the folder. */
        object None : Found()

        /** The copy was made by a newer version of the app than this one, which cannot read it. */
        data class TooNew(val version: Int) : Found()

        /** A file is there but it is not a whole database; [reason] says what failed (shown in small print, so a fault can be traced). */
        data class Damaged(val reason: String) : Found()
    }

    /**
     * Looks for a backup copy in [folder] that this app (database version [currentVersion]) can open: [NEW_FILE] first, then [FILE].
     * A usable copy is saved into [tmpDir]; nothing in the folder is changed.
     */
    fun find(folder: PhotoFolder, tmpDir: File, currentVersion: Int): Found {
        var worst: Found = Found.None
        for (name in listOf(NEW_FILE, FILE)) {
            if (!folder.exists(name)) continue
            tmpDir.mkdirs()
            val tmp = File(tmpDir, "restore-${UUID.randomUUID()}.db")
            try {
                folder.open(name).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            } catch (e: IOException) {
                tmp.delete()
                if (worst == Found.None) worst = Found.Damaged("could not read $name: ${describe(e)}")
                continue
            }
            when (val checked = check(tmp, name, currentVersion)) {
                is Found.Usable -> return checked
                else -> {
                    tmp.delete()
                    if (worst == Found.None || checked is Found.TooNew) worst = checked
                }
            }
        }
        return worst
    }

    /** Opens [file] read-only and checks it is a whole app database of a version this app can open. */
    fun check(file: File, name: String, currentVersion: Int): Found = try {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val ok = db.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
            val version = db.version
            when {
                !ok -> Found.Damaged("$name failed the integrity check")
                version < 1 -> Found.Damaged("$name has no database version")
                version > currentVersion -> Found.TooNew(version)
                else -> {
                    val vehicles = db.rawQuery("SELECT COUNT(*) FROM vehicle", null).use { it.moveToFirst(); it.getInt(0) }
                    Found.Usable(file, name, version, vehicles)
                }
            }
        }
    } catch (e: Exception) {
        Found.Damaged("$name did not open: ${describe(e)}")
    }

    /** A short description of [e] for the small print: its class and the first line of its message. */
    fun describe(e: Throwable): String {
        val message = e.message?.lineSequence()?.firstOrNull()?.take(160)
        return if (message.isNullOrBlank()) e.javaClass.simpleName else "${e.javaClass.simpleName}: $message"
    }

    /**
     * Puts the checked copy [backup] in place of the database file [dbFile] (which must be closed). The database's own journal files
     * go with the old file. The file it replaces is kept as `<dbFile>.before-restore` until [dropKept], so [putBack] can undo it.
     */
    fun install(backup: File, dbFile: File) {
        val kept = keptFile(dbFile)
        kept.delete()
        if (dbFile.exists() && !dbFile.renameTo(kept)) throw IOException("could not set the old database aside")
        journals(dbFile).forEach { it.delete() }
        try {
            backup.copyTo(dbFile, overwrite = true)
        } catch (e: Exception) {
            putBack(dbFile)
            throw if (e is IOException) e else IOException(e)
        }
    }

    /** Undoes [install]: the kept file goes back in place. */
    fun putBack(dbFile: File) {
        val kept = keptFile(dbFile)
        dbFile.delete()
        journals(dbFile).forEach { it.delete() }
        // With no kept file there was no database before: the next open starts a fresh one, as before the restore.
        if (kept.exists()) kept.renameTo(dbFile)
    }

    /** Deletes the file [install] kept, once the restored database has opened. */
    fun dropKept(dbFile: File) {
        keptFile(dbFile).delete()
    }

    private fun keptFile(dbFile: File) = File(dbFile.path + ".before-restore")

    private fun journals(dbFile: File) = listOf("-wal", "-shm", "-journal").map { File(dbFile.path + it) }
}
