package com.streamlinemyjob.inspect.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.ui.noteStamp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.util.UUID

/** Vehicle notes (database version 8): adding stamps the time, newest first, delete, cascade, backup and the 7 to 8 upgrade. */
@RunWith(RobolectricTestRunner::class)
class VehicleNoteTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dirs = ArrayList<File>()

    @After
    fun cleanUp() {
        dirs.forEach { it.deleteRecursively() }
    }

    private fun idOf(r: Result<String>): String = (r as Ok).value

    @Test
    fun notesGetTheTimeTheyWereAddedAndListNewestFirst() {
        TestDb(ConfirmedSeed.text).use { t ->
            val car = idOf(t.repo.addVehicle("AB12 CDE"))
            val other = idOf(t.repo.addVehicle("XY99 ZZZ"))
            val first = idOf(t.repo.addVehicleNote(car, "  Scratch   on\nthe key  "))
            val second = idOf(t.repo.addVehicleNote(car, "Second note"))
            t.repo.addVehicleNote(other, "Not this car")
            val notes = t.repo.notesForVehicle(car)
            assertEquals(listOf(second, first), notes.map { it.id })
            assertEquals("Scratch on\nthe key", notes[1].text)
            assertTrue("the second note is stamped after the first", notes[0].createdAt > notes[1].createdAt)
            assertEquals(1, t.repo.notesForVehicle(other).size)
            assertEquals(Refused::class, t.repo.addVehicleNote(car, "   ")::class)
            assertEquals(Refused::class, t.repo.addVehicleNote(car, "x".repeat(501))::class)
            assertEquals(Refused::class, t.repo.addVehicleNote("nope", "text")::class)
        }
    }

    @Test
    fun anEditedNoteShowsUpdatedWithTheNewTimeAndKeepsTheOldTextHidden() {
        TestDb(ConfirmedSeed.text).use { t ->
            val car = idOf(t.repo.addVehicle("AB12 CDE"))
            val a = idOf(t.repo.addVehicleNote(car, "Original"))
            val b = idOf(t.repo.addVehicleNote(car, "Other"))
            val created = t.repo.notesForVehicle(car).first { it.id == a }.createdAt
            assertTrue(t.repo.editVehicleNote(a, "Changed  text") is Ok)
            val note = t.repo.notesForVehicle(car).first { it.id == a }
            assertEquals("Changed text", note.text)
            assertEquals(created, note.createdAt)
            assertTrue("updated time is later than the added time", note.updatedAt!! > created)
            assertEquals("the edited note moves to the top", listOf(a, b), t.repo.notesForVehicle(car).map { it.id })
            val old = t.repo.editsOfVehicleNote(a).single()
            assertEquals("Original", old.text)
            assertEquals(created, old.writtenAt)
            assertTrue(com.streamlinemyjob.inspect.ui.noteStampText(note).startsWith("Updated "))
            assertEquals(false, com.streamlinemyjob.inspect.ui.noteStampText(t.repo.notesForVehicle(car).first { it.id == b }).startsWith("Updated"))
            // Same text again changes nothing; a second edit keeps both older versions; empty is refused.
            t.repo.editVehicleNote(a, "Changed text")
            assertEquals(1, t.repo.editsOfVehicleNote(a).size)
            t.repo.editVehicleNote(a, "Third")
            assertEquals(listOf("Changed text", "Original"), t.repo.editsOfVehicleNote(a).map { it.text })
            assertTrue(t.repo.editVehicleNote(a, "  ") is Refused)
            t.repo.deleteVehicleNote(a)
            assertEquals(0, t.db.vehicleNoteDao().allEdits().size)
        }
    }

    @Test
    fun aNoteCanBeDeletedAndGoesWithItsVehicle() {
        TestDb(ConfirmedSeed.text).use { t ->
            val car = idOf(t.repo.addVehicle("AB12 CDE"))
            val a = idOf(t.repo.addVehicleNote(car, "A"))
            idOf(t.repo.addVehicleNote(car, "B"))
            assertTrue(t.repo.deleteVehicleNote(a) is Ok)
            assertEquals(listOf("B"), t.repo.notesForVehicle(car).map { it.text })
            assertTrue(t.repo.deleteVehicleNote(a) is Refused)
            t.repo.deleteVehicle(car)
            assertEquals(0, t.db.vehicleNoteDao().all().size)
        }
    }

    @Test
    fun theTimeIsShownInThePhonesZone() {
        // 2026-12-01 16:42 UTC is 16:42 in London in winter and 17:42 in Paris.
        val millis = java.time.Instant.parse("2026-12-01T16:42:00Z").toEpochMilli()
        assertEquals("01/12/2026 16:42", noteStamp(millis, ZoneId.of("Europe/London")))
        assertEquals("01/12/2026 17:42", noteStamp(millis, ZoneId.of("Europe/Paris")))
    }

    @Test
    fun notesAreInTheBackupCopyAndComeBackOnRestore() {
        val tmp = Files.createTempDirectory("notes-backup").toFile().also { dirs += it }
        TestDb(ConfirmedSeed.text).use { t ->
            val car = idOf(t.repo.addVehicle("AB12 CDE"))
            val n = idOf(t.repo.addVehicleNote(car, "Kept in the backup"))
            t.repo.editVehicleNote(n, "Kept in the backup, edited")
            val copy = File(tmp, "copy.db").also { it.writeBytes(DbBackup.copyOf(t.db, tmp)) }
            val name = "notes-restored-${System.nanoTime()}.db"
            val dbFile = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
            DbBackup.install(copy, dbFile)
            val db = AppDatabase.build(context, name, allowMainThread = true)
            try {
                assertEquals(listOf("Kept in the backup, edited"), db.vehicleNoteDao().forVehicle(car).map { it.text })
                assertEquals(listOf("Kept in the backup"), db.vehicleNoteDao().editsOf(n).map { it.text })
            } finally {
                db.close(); DbBackup.dropKept(dbFile); context.deleteDatabase(name)
            }
        }
        assertTrue(DbBackup.TABLES.contains("vehicle_note"))
    }

    @Test
    fun aVersion7DatabaseUpgradesToEightWithNoNotesAndKeepsItsCars() {
        val name = "notes-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES ('v1', 'AB12 CDE', 'AB12CDE', 1, 'car')")
        }
        helper.runMigrationsAndValidate(name, 8, true, MIGRATION_7_8).use { db ->
            db.query("SELECT COUNT(*) FROM vehicle_note").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
            db.execSQL("INSERT INTO vehicle_note (id, vehicle_id, text, created_at) VALUES ('n1', 'v1', 'hi', 5)")
            db.execSQL("INSERT INTO vehicle_note_edit (id, note_id, text, written_at, replaced_at) VALUES ('e1', 'n1', 'old', 5, 6)")
            db.query("SELECT reg_display FROM vehicle").use { c -> c.moveToFirst(); assertEquals("AB12 CDE", c.getString(0)) }
        }
    }

    @Test
    fun aBackupTakenAtVersion7IsUsableByVersion8() {
        val name = "notes-backup7-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 7).use { }
        val found = DbBackup.check(context.getDatabasePath(name), name, 8)
        assertEquals(7, (found as DbBackup.Found.Usable).version)
    }
}
