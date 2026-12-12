package com.streamlinemyjob.inspect.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastModeSeed
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Role
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Fast mode's data (stage 6 design 4.2, step a): the seed rows, the 9 to 10 upgrade, the repository functions and the backup copy. */
@RunWith(RobolectricTestRunner::class)
class FastModeDataTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dirs = ArrayList<File>()

    @After
    fun cleanUp() {
        dirs.forEach { it.deleteRecursively() }
    }

    private fun idOf(r: Result<String>): String = (r as Ok).value

    private fun seedIds(): Pair<Set<String>, Set<String>> =
        ConfirmedSeed.data.lists.map { it.id }.toSet() to ConfirmedSeed.data.lists.flatMap { l -> l.values.map { it.id } }.toSet()

    private fun expectedRows(lists: Set<String>, values: Set<String>): Pair<Set<String>, Set<String>> {
        val (l, f) = FastModeSeed.rowsFor(lists, values)
        return l.map { "${it.first}|${it.second.code}|${if (it.third) 1 else 0}" }.toSet() to f.map { "${it.first}|${it.second.code}" }.toSet()
    }

    @Test
    fun aNewDatabaseStartsWithTheSeedRowsOfTheOwnersTable() {
        TestDb(ConfirmedSeed.text).use { t ->
            val (ls, vs) = seedIds()
            val (wantLists, wantFits) = expectedRows(ls, vs)
            assertEquals(wantLists, t.db.fastModeDao().listSteps().map { "${it.listId}|${it.step}|${if (it.on) 1 else 0}" }.toSet())
            assertEquals(wantFits, t.db.fastModeDao().fits().map { "${it.valueId}|${it.step}" }.toSet())
            // tyres start switched off; Valet and Mechanical check fit no step
            val cfg = t.repo.fastConfig()
            assertEquals(listOf("alloys-dsf", "alloys-dsr", "alloys-psf", "alloys-psr", "alloys-spare").sorted(),
                FastMode.areaOffer(FastStep.WHEELS, cfg).buttons.map { it.value.id }.sorted())
            assertEquals(listOf("tyres"), FastMode.areaOffer(FastStep.WHEELS, cfg).switchedOff.map { it.list.id })
            for (s in FastStep.entries) {
                assertTrue(FastMode.fixButtons(s, cfg).none { it.valueId == "action-valet" || it.valueId == "action-mechanical" })
                assertEquals(null, FastMode.fixButtons(s, cfg).first().valueId)
            }
            assertEquals(listOf("damage-kerbed"), FastMode.damageButtons(FastStep.WHEELS, cfg).map { it.id }.filter { it == "damage-kerbed" })
        }
    }

    @Test
    fun aVersion9DatabaseUpgradesToTenSeededExactlyAndKeepsItsData() {
        val name = "fast-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 9).use { db ->
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES ('v1', 'AB12 CDE', 'AB12CDE', 1, 'car')")
            db.execSQL("INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES ('i1', 'v1', '2026-12-01', 5000, 2)")
            // some seed lists, one the owner added, one the owner removed; an unrelated damage value and one removed seed value
            for ((i, l) in listOf("interior" to "AREA", "alloys" to "AREA", "tyres" to "AREA", "panels" to "AREA", "damage" to "DAMAGE", "actions" to "ACTION", "extra" to "AREA").withIndex()) {
                val removed = if (l.first == "tyres") 1 else 0
                db.execSQL("INSERT INTO tag_list (id, role, name, name_key, position, removed, vehicle_type) VALUES ('${l.first}', '${l.second}', '${l.first}', '${l.first}', $i, $removed, 'car')")
            }
            val values = listOf(
                "interior-boot" to "interior", "alloys-dsf" to "alloys", "tyres-dsf" to "tyres", "panels-bonnet" to "panels", "extra-a" to "extra",
                "damage-scratch" to "damage", "damage-dent" to "damage", "damage-owner" to "damage", "action-valet" to "actions", "action-smart" to "actions",
            )
            values.forEachIndexed { i, (v, l) ->
                val removed = if (v == "damage-dent") 1 else 0
                db.execSQL("INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES ('$v', '$l', '$v', '$v', $i, $removed)")
            }
            db.execSQL("INSERT INTO finding (id, inspection_id, area_value_id, damage_value_id, action_value_id, no_action, note, created_at, updated_at) VALUES ('f1', 'i1', 'panels-bonnet', 'damage-scratch', 'action-smart', 0, 'keep me', 3, 3)")
        }
        helper.runMigrationsAndValidate(name, 10, true, MIGRATION_9_10).use { db ->
            fun rows(sql: String): Set<String> = HashSet<String>().also { out ->
                db.query(sql).use { c -> while (c.moveToNext()) out.add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
            }
            val lists = setOf("interior", "alloys", "tyres", "panels", "damage", "actions", "extra")
            val vals = values().toSet()
            val (wantLists, wantFits) = expectedRows(lists, vals)
            assertEquals(wantLists, rows("SELECT list_id, step, `on` FROM fast_list_step"))
            assertEquals(wantFits, rows("SELECT value_id, step FROM fast_value_fit"))
            assertTrue(wantLists.contains("tyres|WHEELS|0"))
            assertTrue(rows("SELECT value_id FROM fast_value_fit").none { it == "damage-owner" || it == "action-valet" })
            assertTrue(rows("SELECT value_id || '|' || step FROM fast_value_fit").contains("damage-dent|PANELS"))
            assertEquals(setOf("0"), rows("SELECT COUNT(*) FROM inspection_step_check"))
            assertEquals(setOf("f1|keep me"), rows("SELECT id, note FROM finding"))
            assertEquals(setOf("i1"), rows("SELECT id FROM inspection"))
            assertEquals(7, rows("SELECT id FROM tag_list").size)
            assertEquals(10, rows("SELECT id FROM tag_value").size)
        }
    }

    private fun values() = listOf(
        "interior-boot", "alloys-dsf", "tyres-dsf", "panels-bonnet", "extra-a", "damage-scratch", "damage-dent", "damage-owner", "action-valet", "action-smart",
    )

    @Test
    fun aValueAddedLaterFitsAllThreeStepsAndAnAreaValueFitsNone() {
        TestDb(ConfirmedSeed.text).use { t ->
            val d = t.repo.fastConfig().lists.first { it.role == Role.DAMAGE }.id
            val a = t.repo.fastConfig().lists.first { it.role == Role.ACTION }.id
            val area = t.repo.fastConfig().lists.first { it.id == "panels" }.id
            val mark = idOf(t.repo.addValue(d, "Water mark"))
            val fix = idOf(t.repo.addValue(a, "Wax"))
            val spot = idOf(t.repo.addValue(area, "Spoiler"))
            assertEquals(FastStep.entries.toSet(), FastMode.stepsOf(mark, t.repo.fastConfig()))
            assertEquals(FastStep.entries.toSet(), FastMode.stepsOf(fix, t.repo.fastConfig()))
            assertEquals(emptySet<FastStep>(), FastMode.stepsOf(spot, t.repo.fastConfig()))
            // worked example 3: untick Wheels and Panels, then Interior
            assertTrue(t.repo.setFastValueFit(mark, "WHEELS", false) is Ok)
            assertTrue(t.repo.setFastValueFit(mark, "PANELS", false) is Ok)
            assertEquals(setOf(FastStep.INTERIOR), FastMode.stepsOf(mark, t.repo.fastConfig()))
            assertTrue(t.repo.setFastValueFit(mark, "INTERIOR", false) is Ok)
            assertTrue(FastMode.damageButtons(FastStep.INTERIOR, t.repo.fastConfig()).none { it.id == mark })
            assertTrue(t.repo.setFastValueFit(mark, "WHEELS", true) is Ok)
            assertEquals(setOf(FastStep.WHEELS), FastMode.stepsOf(mark, t.repo.fastConfig()))
        }
    }

    @Test
    fun theRepositoryRefusesABadStepAndAnAreaValueFit() {
        TestDb(ConfirmedSeed.text).use { t ->
            val inspection = idOf(t.repo.addInspection(idOf(t.repo.addVehicle("AB12 CDE")), "01/12/2026", "100"))
            for (bad in listOf("MILEAGE", "interior", "", "ALL")) {
                assertEquals(RepoCodes.BAD_STEP, (t.repo.setFastValueFit("damage-scratch", bad, true) as Refused).code)
                assertEquals(RepoCodes.BAD_STEP, (t.repo.setFastListStep("panels", bad) as Refused).code)
                assertEquals(RepoCodes.BAD_STEP, (t.repo.setStepChecked(inspection, bad, true) as Refused).code)
            }
            assertEquals(RepoCodes.ROLE_MISMATCH, (t.repo.setFastValueFit("panels-bonnet", "PANELS", true) as Refused).code)
            assertEquals(RepoCodes.NOT_FOUND, (t.repo.setFastValueFit("nope", "PANELS", true) as Refused).code)
            assertEquals(RepoCodes.NOT_FOUND, (t.repo.setStepChecked("nope", "PANELS", true) as Refused).code)
            assertEquals(RepoCodes.ROLE_MISMATCH, (t.repo.setFastListStep("damage", "PANELS") as Refused).code)
        }
    }

    @Test
    fun listsMoveBetweenStepsAndSwitchAndANewListStartsOnNoStep() {
        TestDb(ConfirmedSeed.text).use { t ->
            assertTrue(t.repo.setFastListOn("tyres", true) is Ok)
            assertTrue(FastMode.areaOffer(FastStep.WHEELS, t.repo.fastConfig()).buttons.any { it.list.id == "tyres" })
            assertTrue(t.repo.setFastListStep("interior", "PANELS") is Ok)
            assertTrue(FastMode.areaOffer(FastStep.INTERIOR, t.repo.fastConfig()).buttons.isEmpty())
            assertTrue(FastMode.areaOffer(FastStep.PANELS, t.repo.fastConfig()).buttons.any { it.list.id == "interior" })
            assertTrue(t.repo.setFastListStep("interior", null) is Ok)
            assertEquals(null, FastMode.stepOfList("interior", t.repo.fastConfig()))
            val fresh = idOf(t.repo.addAreaList("Roof rack"))
            assertEquals(null, FastMode.stepOfList(fresh, t.repo.fastConfig()))
            assertTrue(t.db.fastModeDao().listSteps().none { it.listId == fresh })
            assertTrue(t.repo.setFastListStep(fresh, "WHEELS") is Ok)
            assertEquals(FastStep.WHEELS, FastMode.stepOfList(fresh, t.repo.fastConfig()))
        }
    }

    @Test
    fun nothingFoundNotesAreRecordedUndoneAndGoWithTheInspection() {
        TestDb(ConfirmedSeed.text).use { t ->
            val car = idOf(t.repo.addVehicle("AB12 CDE"))
            val i = idOf(t.repo.addInspection(car, "01/12/2026", "100"))
            assertEquals(emptySet<FastStep>(), t.repo.checkedSteps(i))
            assertTrue(t.repo.setStepChecked(i, "INTERIOR", true) is Ok)
            assertTrue(t.repo.setStepChecked(i, "INTERIOR", true) is Ok)
            assertTrue(t.repo.setStepChecked(i, "PANELS", true) is Ok)
            assertEquals(setOf(FastStep.INTERIOR, FastStep.PANELS), t.repo.checkedSteps(i))
            assertTrue(t.repo.setStepChecked(i, "INTERIOR", false) is Ok)
            assertEquals(setOf(FastStep.PANELS), t.repo.checkedSteps(i))
            t.repo.deleteVehicle(car)
            assertEquals(0, t.raw.query("SELECT COUNT(*) FROM inspection_step_check").use { it.moveToFirst(); it.getInt(0) })
        }
    }

    @Test
    fun savingAFindingOnAStepTakesItsNothingFoundNoteOff() {
        TestDb(ConfirmedSeed.text).use { t ->
            val i = idOf(t.repo.addInspection(idOf(t.repo.addVehicle("AB12 CDE")), "01/12/2026", "100"))
            val config = t.repo.fastConfig()
            val area = config.values.first { v -> !v.removed && FastMode.stepOfList(v.listId, config) != null }
            val step = FastMode.stepOfList(area.listId, config)!!
            val other = FastStep.entries.first { it != step }
            t.repo.setStepChecked(i, step.code, true)
            t.repo.setStepChecked(i, other.code, true)
            assertTrue(t.repo.addFinding(i, area.id, null, ActionChoice.NotChosen, null, true) is Ok)
            assertEquals(setOf(other), t.repo.checkedSteps(i))
        }
    }

    @Test
    fun fastModeSettingsAndNotesSurviveTheBackupCopyAndARestoreOnAFreshInstall() {
        val tmp = Files.createTempDirectory("fast-backup").toFile().also { dirs += it }
        for (table in listOf("fast_list_step", "fast_value_fit", "inspection_step_check")) assertTrue(DbBackup.TABLES.contains(table))
        TestDb(ConfirmedSeed.text).use { t ->
            val i = idOf(t.repo.addInspection(idOf(t.repo.addVehicle("AB12 CDE")), "01/12/2026", "100"))
            t.repo.setFastListOn("tyres", true)
            t.repo.setFastListStep("interior", "WHEELS")
            t.repo.setFastValueFit("damage-scratch", "PANELS", false)
            val mark = idOf(t.repo.addValue("damage", "Water mark"))
            t.repo.setStepChecked(i, "WHEELS", true)
            val before = t.repo.fastConfig()
            val copy = File(tmp, "copy.db").also { it.writeBytes(DbBackup.copyOf(t.db, tmp)) }
            val name = "fast-restored-${System.nanoTime()}.db"
            val dbFile = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
            DbBackup.install(copy, dbFile)
            val db = AppDatabase.build(context, name, allowMainThread = true)
            try {
                val after = Repository(db, t.clock)
                assertEquals(before, after.fastConfig())
                assertEquals(setOf(FastStep.WHEELS), after.checkedSteps(i))
                assertEquals(FastStep.entries.toSet(), FastMode.stepsOf(mark, after.fastConfig()))
                assertTrue(FastStep.PANELS !in FastMode.stepsOf("damage-scratch", after.fastConfig()))
                assertTrue(after.fastConfig().listSteps.first { it.listId == "tyres" }.on)
            } finally {
                db.close(); DbBackup.dropKept(dbFile); context.deleteDatabase(name)
            }
        }
    }
}
