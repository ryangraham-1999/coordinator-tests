package com.streamlinemyjob.inspect.ui

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.data.AppDatabase
import com.streamlinemyjob.inspect.data.DbBackup
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.data.Refused
import com.streamlinemyjob.inspect.photo.SafPhotoFolder
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Restoring a backup made by an earlier version of the app (owner's report, 11 Dec 2026: a backup from an earlier test app was refused
 * as "damaged"). Each backup is a database of that version, built on the phone's own SQLite from the schema file Room exported for it,
 * with a car, an inspection, a person and settings in it, and kept in a folder through the same documents provider path the app uses.
 * The restore must upgrade it and bring every record back. On a failure the message shows the reason the app gave.
 */
@RunWith(AndroidJUnit4::class)
class OldBackupRestoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun aBackupFromEveryEarlierVersionIsRestored() {
        val current = container.database().openHelper.readableDatabase.version
        // The backup came in with version 6 (stage 4), so every backup is version 6 or later.
        for (version in 6..current) {
            TestDocumentsProvider.reset(context)
            reset()
            val tree = TestDocumentsProvider.treeUri(context, sub = "Backup")
            val folder = SafPhotoFolder(context, tree)
            folder.write(DbBackup.FILE, oldDatabase(version, tree.toString()))
            reset()
            when (val result = container.restoreFrom(tree) {}) {
                is Ok -> assertEquals("cars in the version $version backup", 1, result.value)
                is Refused -> fail("the version $version backup was refused: ${result.code} ${result.detail}")
            }
            assertEquals("cars after restoring version $version", 1, container.vehicleCount())
            val db = container.database().openHelper.readableDatabase
            db.query("SELECT COUNT(*) FROM inspection").use { it.moveToFirst(); assertEquals("inspections, version $version", 1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM person").use { it.moveToFirst(); assertEquals("people, version $version", 1, it.getInt(0)) }
            assertEquals("backup stays on, version $version", tree.toString(), container.backupUri)
            container.turnBackupOff()
        }
        reset()
    }

    /** A whole database of [version], as the app of that version made it, holding one car with one inspection and one person. */
    private fun oldDatabase(version: Int, backupUri: String): ByteArray {
        val json = context.assets.open("${AppDatabase::class.java.name}/$version.json").use { JSONObject(it.reader().readText()) }
            .getJSONObject("database")
        val file = File(context.cacheDir, "old-$version.db")
        file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = json.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = e.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = json.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            val now = System.currentTimeMillis()
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at) VALUES ('v1', 'AB12 CDE', 'AB12CDE', $now)")
            db.execSQL("INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES ('i1', 'v1', '2026-12-01', 12345, $now)")
            db.execSQL("INSERT INTO person (id, name, name_key, internal, created_at, updated_at) VALUES ('p1', 'Sam Body', 'sam body', 1, $now, $now)")
            db.execSQL("INSERT INTO app_setting (`key`, `value`) VALUES ('backup_folder', '$backupUri')")
            db.version = version
        }
        return file.readBytes().also { file.delete() }
    }
}
