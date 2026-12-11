package com.streamlinemyjob.inspect.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.Files
import java.util.UUID

/** Inspection types (stage 5, database version 8): the migration, the repository rules and the backup. */
@RunWith(RobolectricTestRunner::class)
class InspectionTypeTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun theMigrationKeepsEveryInspectionWithNoTypeAndAddsTheTwoStartingTypes() {
        val name = "types-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at) VALUES ('v', 'AB12 CDE', 'AB12CDE', 1)")
            for (i in 0 until 3) {
                db.execSQL("INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES ('i$i', 'v', '2026-11-0${i + 1}', ${1000 * i}, $i)")
            }
        }
        helper.runMigrationsAndValidate(name, 8, true, MIGRATION_7_8).use { db ->
            db.query("SELECT id, mileage, type_id FROM inspection ORDER BY id").use { c ->
                assertEquals(3, c.count)
                var i = 0
                while (c.moveToNext()) {
                    assertEquals(listOf("i$i", 1000 * i, true), listOf(c.getString(0), c.getInt(1), c.isNull(2)))
                    i++
                }
            }
            db.query("SELECT name, hidden FROM inspection_type ORDER BY position").use { c ->
                assertEquals(2, c.count)
                c.moveToFirst(); assertEquals("Part exchange", c.getString(0)); assertEquals(0, c.getInt(1))
                c.moveToNext(); assertEquals("Motability", c.getString(0))
            }
        }
    }

    @Test
    fun aNewDatabaseStartsWithTheTwoTypes() {
        TestDb(ConfirmedSeed.text).use { t ->
            assertEquals(listOf("Part exchange", "Motability"), t.repo.inspectionTypes().map { it.name })
        }
    }

    @Test
    fun addHideAndShowFollowTheRules() {
        TestDb(ConfirmedSeed.text).use { t ->
            val added = (t.repo.addInspectionType("  Trade   in ") as Ok)
            assertEquals("Trade in", t.repo.inspectionTypes().last().name)
            val same = t.repo.addInspectionType("trade IN")
            assertTrue(same is Refused && same.code == Codes.NAME_TAKEN)
            assertTrue(t.repo.addInspectionType("  ") is Refused)
            assertTrue(t.repo.setInspectionTypeHidden(added.value, true) is Ok)
            assertTrue(t.repo.inspectionTypes().last().hidden)
            val again = t.repo.addInspectionType("Trade in") as Ok
            assertEquals(added.value, again.value)
            assertTrue(again.restored)
            assertTrue(t.repo.inspectionTypes().none { it.hidden })
            assertTrue(t.repo.setInspectionTypeHidden("nope", true) is Refused)
        }
    }

    @Test
    fun anInspectionKeepsItsTypeEvenWhenHiddenAndTheTypeIsOptional() {
        TestDb(ConfirmedSeed.text).use { t ->
            val v = (t.repo.addVehicle("AB12 CDE") as Ok).value
            val plain = (t.repo.addInspection(v, "01/11/2026", "1000") as Ok).value
            assertNull(t.repo.inspection(plain)!!.typeId)
            assertNull(t.repo.inspectionTypeName(null))
            val typed = (t.repo.addInspection(v, "02/11/2026", "2000", typeId = InspectionType.MOTABILITY_ID) as Ok).value
            assertEquals("Motability", t.repo.inspectionTypeName(t.repo.inspection(typed)!!.typeId))
            t.repo.setInspectionTypeHidden(InspectionType.MOTABILITY_ID, true)
            assertEquals(InspectionType.MOTABILITY_ID, t.repo.inspection(typed)!!.typeId)
            assertTrue(t.repo.editInspection(typed, "02/11/2026", "2500", typeId = InspectionType.PART_EXCHANGE_ID) is Ok)
            assertEquals(InspectionType.PART_EXCHANGE_ID, t.repo.inspection(typed)!!.typeId)
            assertTrue(t.repo.editInspection(typed, "02/11/2026", "2500", typeId = null) is Ok)
            assertNull(t.repo.inspection(typed)!!.typeId)
            assertTrue(t.repo.addInspection(v, "03/11/2026", "3000", typeId = "nope") is Refused)
        }
    }

    @Test
    fun theBackupCarriesTheTypesTheirInspectionsAndTheSettings() {
        val dir = Files.createTempDirectory("types-backup").toFile()
        val tmp = Files.createTempDirectory("types-tmp").toFile()
        try {
            val folder = DirPhotoFolder(dir)
            TestDb(ConfirmedSeed.text, folder = folder).use { t ->
                val v = (t.repo.addVehicle("AB12 CDE") as Ok).value
                (t.repo.addInspection(v, "01/11/2026", "1000", typeId = InspectionType.MOTABILITY_ID) as Ok)
                val extra = (t.repo.addInspectionType("Trade in") as Ok).value
                t.repo.setInspectionTypeHidden(extra, true)
                t.db.appSettingDao().set(AppSetting("some_switch", "on"))
                DbBackup.write(t.db, tmp, folder)
                val found = DbBackup.find(folder, tmp, t.db.openHelper.readableDatabase.version) as DbBackup.Found.Usable
                SQLiteDatabase.openDatabase(found.file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { b ->
                    b.rawQuery("SELECT name, hidden FROM inspection_type ORDER BY position", null).use { c ->
                        assertEquals(3, c.count)
                        c.moveToLast(); assertEquals(listOf("Trade in", 1), listOf(c.getString(0), c.getInt(1)))
                    }
                    b.rawQuery("SELECT type_id FROM inspection", null).use { c -> c.moveToFirst(); assertEquals(InspectionType.MOTABILITY_ID, c.getString(0)) }
                    b.rawQuery("SELECT value FROM app_setting WHERE `key` = 'some_switch'", null).use { c -> c.moveToFirst(); assertEquals("on", c.getString(0)) }
                }
                found.file.delete()
            }
        } finally {
            dir.deleteRecursively(); tmp.deleteRecursively()
        }
    }
}
