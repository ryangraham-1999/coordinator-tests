package com.streamlinemyjob.inspect.data

import androidx.room.InvalidationTracker
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import com.streamlinemyjob.inspect.photo.PhotoFolder
import com.streamlinemyjob.inspect.testdata.Snapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The backup copy of the database (DbBackup; owner's request, 1 Dec 2026): a copy is written after a change and holds it; after an
 * uninstall (the database file deleted) and a reinstall (a fresh database), restoring from the folder brings every record back; a copy
 * cut off half way, a damaged copy, a copy from a newer app and an empty folder are each handled; the backup's own files never show
 * as unknown photo files.
 */
@RunWith(RobolectricTestRunner::class)
class DbBackupTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val random = TestRandom.forTest(DbBackupTest::class.java.name)
    private val dirs = ArrayList<File>()

    @After
    fun cleanUp() {
        dirs.forEach { it.deleteRecursively() }
    }

    private fun tempDir(name: String): File = Files.createTempDirectory(name).toFile().also { dirs += it }

    private fun version(t: TestDb): Int = t.db.openHelper.readableDatabase.version

    /** Opens the backup [file] as the app would after a restore, on a database file of its own, and reads it. */
    private fun openRestored(file: File, folder: PhotoFolder?): Pair<Snapshot, List<Violation>> {
        val name = "restored-${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        DbBackup.install(file, dbFile)
        val db = AppDatabase.build(context, name, allowMainThread = true)
        try {
            return Snapshot.read(db, folder) to DataCheck.run(db, ConfirmedDrawing.drawing, folder)
        } finally {
            db.close()
            DbBackup.dropKept(dbFile)
            context.deleteDatabase(name)
        }
    }

    @Test
    fun aChangeIsInTheNextCopyWrittenByTheChangeWatcher() {
        val folder = DirPhotoFolder(tempDir("backup-folder"))
        val tmp = tempDir("backup-tmp")
        TestDb(ConfirmedSeed.text).use { t ->
            populate(t, random)
            // The app's watcher: every change to any table asks for a copy (AppContainer.open does the same, with a short wait).
            val written = CountDownLatch(1)
            t.db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(DbBackup.TABLES) {
                override fun onInvalidated(tables: Set<String>) {
                    DbBackup.write(t.db, tmp, folder)
                    written.countDown()
                }
            })
            val added = (t.repo.addVehicle("BK51 UPX") as Ok).value
            assertTrue("a copy was written after the change", written.await(10, TimeUnit.SECONDS))
            assertTrue(folder.exists(DbBackup.FILE))
            assertFalse("the in-between copy is gone after a whole write", folder.exists(DbBackup.NEW_FILE))
            val found = DbBackup.find(folder, tmp, version(t)) as DbBackup.Found.Usable
            val (restored, _) = openRestored(found.file, null)
            assertTrue("the copy holds the car just added", restored.vehicles.any { it.id == added })
        }
    }

    @Test
    fun aRestoreAfterAnUninstallBringsEveryRecordBack() {
        val photoDir = tempDir("photos")
        val photos = DirPhotoFolder(photoDir)
        val tmp = tempDir("backup-tmp")
        // The owner keeps the backup in the photo folder itself.
        val first = TestDb(ConfirmedSeed.text, folder = photos)
        populate(first, random, vehicles = 6)
        val f = first.db.findingDao().all().first()
        assertTrue(first.repo.addPhoto(f.id, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2), 10, 10, 85, false) is Ok)
        val before = first.snapshot()
        DbBackup.write(first.db, tmp, photos)
        val currentVersion = version(first)
        // Uninstall: the app's database is deleted; the folder stays.
        first.close()
        assertTrue(photos.exists(DbBackup.FILE))

        // Reinstall: a fresh, empty app. The restore finds the copy and it opens with every record and photo row as before.
        val found = DbBackup.find(photos, tmp, currentVersion)
        assertTrue("found $found", found is DbBackup.Found.Usable)
        found as DbBackup.Found.Usable
        assertEquals(before.vehicles.size, found.vehicles)
        assertEquals(currentVersion, found.version)
        val (restored, check) = openRestored(found.file, photos)
        Snapshot.assertSame(before, restored, "after the restore")
        assertEquals("the restored database passes the integrity check", emptyList<Violation>(), check)
    }

    @Test
    fun theBackupFilesAreNeverUnknownPhotoFiles() {
        val photos = DirPhotoFolder(tempDir("photos"))
        val tmp = tempDir("backup-tmp")
        TestDb(ConfirmedSeed.text, folder = photos).use { t ->
            populate(t, random)
            DbBackup.write(t.db, tmp, photos)
            photos.write(DbBackup.NEW_FILE, byteArrayOf(1, 2, 3))
            assertEquals(emptyList<PhotoFolder.Entry>(), photos.list())
            assertEquals(emptyList<Violation>(), t.check())
        }
    }

    @Test
    fun aCopyCutOffHalfWayLeavesTheWholeOneToRestore() {
        val folder = DirPhotoFolder(tempDir("backup-folder"))
        val tmp = tempDir("backup-tmp")
        TestDb(ConfirmedSeed.text).use { t ->
            populate(t, random)
            DbBackup.write(t.db, tmp, folder)
            val older = t.snapshot()
            t.repo.addVehicle("NW19 ABC")
            val newer = t.snapshot()
            // The phone died after the new copy was written and the old one deleted: only the new copy is there.
            folder.write(DbBackup.NEW_FILE + PhotoFolder.PART, byteArrayOf(9, 9))
            folder.delete(DbBackup.FILE)
            folder.write(DbBackup.NEW_FILE, DbBackup.copyOf(t.db, tmp))
            val onlyNew = DbBackup.find(folder, tmp, version(t)) as DbBackup.Found.Usable
            assertEquals(DbBackup.NEW_FILE, onlyNew.name)
            Snapshot.assertSame(newer, openRestored(onlyNew.file, null).first, "only the new copy")

            // The phone died while the new copy was being written: the old whole copy is used, the half one is ignored.
            folder.delete(DbBackup.NEW_FILE)
            DbBackup.write(t.db, tmp, folder)
            folder.write(DbBackup.NEW_FILE, ByteArray(4096) { 7 })
            val withHalf = DbBackup.find(folder, tmp, version(t)) as DbBackup.Found.Usable
            assertEquals(DbBackup.FILE, withHalf.name)
            Snapshot.assertSame(newer, openRestored(withHalf.file, null).first, "the whole copy, past a damaged new one")
            assertTrue(older.vehicles.size + 1 == newer.vehicles.size)
        }
    }

    @Test
    fun anEmptyFolderADamagedCopyAndACopyFromANewerAppAreRefused() {
        val folder = DirPhotoFolder(tempDir("backup-folder"))
        val tmp = tempDir("backup-tmp")
        TestDb(ConfirmedSeed.text).use { t ->
            val v = version(t)
            assertEquals(DbBackup.Found.None, DbBackup.find(folder, tmp, v))

            folder.write(DbBackup.FILE, ByteArray(8192) { (it % 251).toByte() })
            assertTrue(DbBackup.find(folder, tmp, v) is DbBackup.Found.Damaged)

            // A copy whose database version is newer than this app's.
            folder.delete(DbBackup.FILE)
            val copy = File(tmp, "newer.db")
            copy.writeBytes(DbBackup.copyOf(t.db, tmp))
            android.database.sqlite.SQLiteDatabase.openDatabase(copy.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use {
                it.version = v + 1
            }
            folder.write(DbBackup.FILE, copy.readBytes())
            assertEquals(DbBackup.Found.TooNew(v + 1), DbBackup.find(folder, tmp, v))
            // Nothing in the folder was changed by looking.
            assertTrue(folder.exists(DbBackup.FILE))
        }
    }

    @Test
    fun aFailedInstallPutsTheOldDatabaseBack() {
        val name = "putback-${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        dbFile.writeBytes(byteArrayOf(1, 2, 3))
        val backup = File(tempDir("backup-tmp"), "copy.db").apply { writeBytes(byteArrayOf(4, 5, 6, 7)) }
        DbBackup.install(backup, dbFile)
        assertEquals(listOf<Byte>(4, 5, 6, 7), dbFile.readBytes().toList())
        DbBackup.putBack(dbFile)
        assertEquals(listOf<Byte>(1, 2, 3), dbFile.readBytes().toList())
        dbFile.delete()
    }
}
