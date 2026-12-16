package com.streamlinemyjob.inspect.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.AlloyFinish
import com.streamlinemyjob.inspect.core.AreaRole
import com.streamlinemyjob.inspect.core.DamageGroup
import com.streamlinemyjob.inspect.core.WorkSheet
import com.streamlinemyjob.inspect.core.WorkSheetSeed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Work sheet export data (stage 7 design 4.3, step b): the seed rows, the 10 to 11 upgrade, the repository functions, the row from the database and the backup copy. */
@RunWith(RobolectricTestRunner::class)
class WorkSheetDataTest {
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
    fun aNewDatabaseStartsWithTheOwnersGroupsAndLists() {
        TestDb(ConfirmedSeed.text).use { t ->
            val rules = t.repo.workSheetRules()
            assertEquals(mapOf("damage-scuff" to DamageGroup.POWERPOLISH, "damage-chip" to DamageGroup.TOUCH_IN), rules.damageGroups)
            assertEquals(mapOf("alloys" to AreaRole.ALLOYS, "interior" to AreaRole.OFF), rules.areaRoles)
            // a damage type added later starts on none (body work)
            val mark = idOf(t.repo.addValue("damage", "Water mark"))
            assertNull(t.repo.workSheetRules().damageGroups[mark])
        }
    }

    @Test
    fun aVersion11DatabaseUpgradesToTwelveAddingTwoFixesAndRemovingKerbedAndKeepsItsData() {
        val name = "fix-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 11).use { db ->
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES ('v1', 'AB12 CDE', 'AB12CDE', 1, 'car')")
            for ((i, l) in listOf("actions" to "ACTION", "damage" to "DAMAGE").withIndex()) {
                db.execSQL("INSERT INTO tag_list (id, role, name, name_key, position, removed, vehicle_type) VALUES ('${l.first}', '${l.second}', '${l.first}', '${l.first}', $i, 0, 'car')")
            }
            // the owner already added "Touch In" himself (removed); Powerpolish is missing; Kerbed is there
            db.execSQL("INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES ('own-touch', 'actions', 'Touch In', 'touch in', 0, 1)")
            db.execSQL("INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES ('action-smart', 'actions', 'SMART repair', 'smart repair', 0, 0)")
            db.execSQL("INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES ('damage-kerbed', 'damage', 'Kerbed', 'kerbed', 0, 0)")
        }
        helper.runMigrationsAndValidate(name, 12, true, MIGRATION_11_12).use { db ->
            fun rows(sql: String): Set<String> = HashSet<String>().also { out ->
                db.query(sql).use { c -> while (c.moveToNext()) out.add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
            }
            assertEquals(
                setOf("action-powerpolish|Powerpolish|1|0", "own-touch|Touch In|2|0", "action-smart|SMART repair|0|0"),
                rows("SELECT id, name, position, removed FROM tag_value WHERE list_id = 'actions'"),
            )
            assertEquals(setOf("action-powerpolish|PANELS", "action-powerpolish|WHEELS"), rows("SELECT value_id, step FROM fast_value_fit"))
            assertEquals(setOf("damage-kerbed|1"), rows("SELECT id, removed FROM tag_value WHERE list_id = 'damage'"))
            assertEquals(setOf("v1"), rows("SELECT id FROM vehicle"))
        }
        context.deleteDatabase(name)
    }

    @Test
    fun aVersion10DatabaseUpgradesToElevenSeededOnlyWhereTheIdsExistAndKeepsItsData() {
        val name = "sheet-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 10).use { db ->
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES ('v1', 'AB12 CDE', 'AB12CDE', 1, 'car')")
            db.execSQL("INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES ('i1', 'v1', '2026-12-01', 5000, 2)")
            // the owner removed the chip damage (a removed value still counts), has no scuff, no interior list; alloys exists
            for ((i, l) in listOf("alloys" to "AREA", "panels" to "AREA", "damage" to "DAMAGE").withIndex()) {
                db.execSQL("INSERT INTO tag_list (id, role, name, name_key, position, removed, vehicle_type) VALUES ('${l.first}', '${l.second}', '${l.first}', '${l.first}', $i, 0, 'car')")
            }
            for ((i, v) in listOf("alloys-dsf" to "alloys", "panels-bonnet" to "panels", "damage-chip" to "damage", "damage-dent" to "damage").withIndex()) {
                val removed = if (v.first == "damage-chip") 1 else 0
                db.execSQL("INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES ('${v.first}', '${v.second}', '${v.first}', '${v.first}', $i, $removed)")
            }
            db.execSQL("INSERT INTO finding (id, inspection_id, area_value_id, damage_value_id, action_value_id, no_action, note, created_at, updated_at) VALUES ('f1', 'i1', 'panels-bonnet', 'damage-dent', NULL, 0, 'keep me', 3, 3)")
        }
        helper.runMigrationsAndValidate(name, 11, true, MIGRATION_10_11).use { db ->
            fun rows(sql: String): Set<String> = HashSet<String>().also { out ->
                db.query(sql).use { c -> while (c.moveToNext()) out.add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
            }
            val (wantGroups, wantRoles) = WorkSheetSeed.rowsFor(setOf("alloys", "panels", "damage"), setOf("alloys-dsf", "panels-bonnet", "damage-chip", "damage-dent"))
            assertEquals(wantGroups.map { "${it.first}|${it.second.name}" }.toSet(), rows("SELECT value_id, grp FROM export_damage_group"))
            assertEquals(setOf("damage-chip|TOUCH_IN"), rows("SELECT value_id, grp FROM export_damage_group"))
            assertEquals(wantRoles.map { "${it.first}|${it.second.name}" }.toSet(), rows("SELECT list_id, role FROM export_area_list"))
            assertEquals(setOf("alloys|ALLOYS"), rows("SELECT list_id, role FROM export_area_list"))
            assertEquals(setOf("0"), rows("SELECT COUNT(*) FROM export_mark"))
            assertEquals(setOf("v1|AB12CDE|null|null"), rows("SELECT id, reg_key, photo_link, alloy_finish FROM vehicle"))
            assertEquals(setOf("f1|keep me"), rows("SELECT id, note FROM finding"))
            assertEquals(setOf("i1"), rows("SELECT id FROM inspection"))
            assertEquals(3, rows("SELECT id FROM tag_list").size)
            assertEquals(4, rows("SELECT id FROM tag_value").size)
        }
        context.deleteDatabase(name)
    }

    @Test
    fun theRepositoryRefusesBadCodesAndTheWrongKindOfRow() {
        TestDb(ConfirmedSeed.text).use { t ->
            val v = idOf(t.repo.addVehicle("AB12 CDE"))
            assertEquals(RepoCodes.BAD_GROUP, (t.repo.setExportDamageGroup("damage-dent", "BODY") as Refused).code)
            assertEquals(RepoCodes.NOT_FOUND, (t.repo.setExportDamageGroup("nope", "TOUCH_IN") as Refused).code)
            assertEquals(RepoCodes.ROLE_MISMATCH, (t.repo.setExportDamageGroup("panels-bonnet", "TOUCH_IN") as Refused).code)
            assertEquals(RepoCodes.BAD_ROLE, (t.repo.setExportAreaRole("panels", "BODY") as Refused).code)
            assertEquals(RepoCodes.ROLE_MISMATCH, (t.repo.setExportAreaRole("damage", "OFF") as Refused).code)
            assertEquals(RepoCodes.BAD_FINISH, (t.repo.setAlloyFinish(v, "dc") as Refused).code)
            assertEquals(RepoCodes.NOT_FOUND, (t.repo.setPhotoLink("nope", "https://x.example") as Refused).code)
            for (bad in listOf("ftp://x", "hello", "http://x.example", "https://a b")) {
                assertEquals(bad, RepoCodes.BAD_LINK, (t.repo.setPhotoLink(v, bad) as Refused).code)
            }
            assertNull(t.repo.vehicle(v)!!.photoLink)
            assertEquals(RepoCodes.NOT_FOUND, (t.repo.setAlloyFinish("nope", "DC") as Refused).code)
        }
    }

    @Test
    fun settingsMoveAndTheRulesFollow() {
        TestDb(ConfirmedSeed.text).use { t ->
            assertTrue(t.repo.setExportDamageGroup("damage-dent", "POWERPOLISH") is Ok)
            assertTrue(t.repo.setExportDamageGroup("damage-scuff", null) is Ok)
            assertTrue(t.repo.setExportAreaRole("tyres", "ALLOYS") is Ok)
            assertTrue(t.repo.setExportAreaRole("interior", null) is Ok)
            val rules = t.repo.workSheetRules()
            assertEquals(mapOf("damage-chip" to DamageGroup.TOUCH_IN, "damage-dent" to DamageGroup.POWERPOLISH), rules.damageGroups)
            assertEquals(mapOf("alloys" to AreaRole.ALLOYS, "tyres" to AreaRole.ALLOYS), rules.areaRoles)
        }
    }

    @Test
    fun theCarsRowComesFromItsNewestInspectionOnly() {
        TestDb(ConfirmedSeed.text).use { t ->
            val v = idOf(t.repo.addVehicle("AB12 CDE"))
            val person = idOf(t.repo.addPerson(PersonFields("Sam Smart", null, null, null, null, true), setOf("action-smart"), false))
            val other = idOf(t.repo.addPerson(PersonFields("Not Default", null, null, null, null, true), setOf("action-smart"), false))
            assertTrue(t.repo.setDefaultContractor("action-smart", person) is Ok)
            val old = idOf(t.repo.addInspection(v, "01/11/2026", "100"))
            val new = idOf(t.repo.addInspection(v, "01/12/2026", "200"))
            fun add(i: String, area: String, damage: String?, action: ActionChoice) =
                idOf(t.repo.addFinding(i, area, damage, action, null, true))
            add(old, "panels-front-bumper", "damage-dent", ActionChoice.NoAction)
            add(new, "panels-grille", "damage-scuff", ActionChoice.Value("action-smart"))
            add(new, "panels-ds-headlight", "damage-dent", ActionChoice.NoAction)
            add(new, "alloys-dsf", "damage-scratch", ActionChoice.NotChosen)
            assertTrue(t.repo.setAlloyFinish(v, "DC") is Ok)
            assertTrue(t.repo.setPhotoLink(v, "  https://example.org/f  ") is Ok)
            val car = t.repo.sheetCar(v)!!
            assertEquals("AB12CDE", car.regKey)
            assertEquals(AlloyFinish.DC, car.alloyFinish)
            assertEquals("https://example.org/f", car.photoLink)
            assertEquals(listOf("Grille", "DS headlight", "DSF"), car.findings.map { it.partName })
            assertEquals(listOf("Sam Smart"), car.findings[0].fixPeople)
            assertTrue(other.isNotEmpty())
            val row = WorkSheet.buildRow(car, t.repo.workSheetRules())
            assertEquals("Grille scuff", row.cells[2])
            assertEquals("DC - DSF", row.cells[8])
            assertEquals("", row.cells[5]) // the dent is "No action", the old inspection is history
            assertNull(t.repo.sheetCar("nope"))
            assertTrue(t.repo.setPhotoLink(v, "  ") is Ok)
            assertNull(t.repo.sheetCar(v)!!.photoLink)
        }
    }

    @Test
    fun marksAreKeptReplacedAndGoWithTheCar() {
        TestDb(ConfirmedSeed.text).use { t ->
            val a = idOf(t.repo.addVehicle("AB12 CDE"))
            val b = idOf(t.repo.addVehicle("XY99 ZZZ"))
            assertEquals(emptyMap<String, ExportMark>(), t.repo.exportMarks())
            assertEquals(2, (t.repo.markExported(mapOf(a to "h1", b to "h2", "gone" to "h3")) as Ok).value + 0)
            assertEquals(setOf(a, b), t.repo.exportMarks().keys)
            assertTrue(t.repo.markExported(mapOf(a to "h9")) is Ok)
            assertEquals("h9", t.repo.exportMarks().getValue(a).rowHash)
            assertEquals("h2", t.repo.exportMarks().getValue(b).rowHash)
            assertTrue(t.repo.deleteVehicle(a) is Ok)
            assertEquals(setOf(b), t.repo.exportMarks().keys)
        }
    }

    @Test
    fun theWorkSheetSettingsMarksAndCarFieldsSurviveTheBackupCopyAndARestore() {
        val tmp = Files.createTempDirectory("sheet-backup").toFile().also { dirs += it }
        for (table in listOf("export_damage_group", "export_area_list", "export_mark")) assertTrue(DbBackup.TABLES.contains(table))
        TestDb(ConfirmedSeed.text).use { t ->
            val v = idOf(t.repo.addVehicle("AB12 CDE"))
            t.repo.setExportDamageGroup("damage-dent", "POWERPOLISH")
            t.repo.setExportAreaRole("tyres", "OFF")
            t.repo.setAlloyFinish(v, "SIL")
            t.repo.setPhotoLink(v, "https://example.org/f")
            t.repo.markExported(mapOf(v to "hash1"))
            val rules = t.repo.workSheetRules()
            val marks = t.repo.exportMarks()
            val copy = File(tmp, "copy.db").also { it.writeBytes(DbBackup.copyOf(t.db, tmp)) }
            val name = "sheet-restored-${System.nanoTime()}.db"
            val dbFile = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
            DbBackup.install(copy, dbFile)
            val db = AppDatabase.build(context, name, allowMainThread = true)
            try {
                val after = Repository(db, t.clock)
                assertEquals(rules, after.workSheetRules())
                assertEquals(marks, after.exportMarks())
                val car = after.sheetCar(v)!!
                assertEquals(AlloyFinish.SIL, car.alloyFinish)
                assertEquals("https://example.org/f", car.photoLink)
            } finally {
                db.close(); DbBackup.dropKept(dbFile); context.deleteDatabase(name)
            }
        }
    }
}
