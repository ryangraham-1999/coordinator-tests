package com.streamlinemyjob.inspect.data

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import com.streamlinemyjob.inspect.testdata.DataGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import com.streamlinemyjob.inspect.testdata.Snapshot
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
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Database version 5 to 6 (S4.8b, designs/stage-4-home-and-theme.md 4.9a): `finding.damage_value_id` may be NULL, and `photo` has
 * `stamp_damage_id`, `stamp_end_px` and `stamp_font_px`. Version 5 databases are made from generated snapshots (the confirmed seed
 * and a generated seed, 100 findings each, with dots, all three action states, photos, people and contractors), filled by plain SQL,
 * migrated to 6 and validated against `6.json`. Every row reads back unchanged (the `finding` table is made again, so this proves
 * every finding and every photo survives it: dropping the old table must not delete photos through the foreign key), the new photo
 * columns are NULL, the foreign keys hold, and after the upgrade a finding can be saved with no damage type.
 */
@RunWith(RobolectricTestRunner::class)
class DamageLaterMigrationTest {
    private val random = TestRandom.forTest(DamageLaterMigrationTest::class.java.name)
    private val dirs = ArrayList<File>()

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun cleanUp() {
        dirs.forEach { it.deleteRecursively() }
    }

    private fun generated(seedText: String): Snapshot {
        val dir = Files.createTempDirectory("damage-later-migration").toFile().also { dirs += it }
        val folder = DirPhotoFolder(dir)
        TestDb(seedText, folder = folder).use { t ->
            val start = Instant.now().truncatedTo(ChronoUnit.MILLIS)
            val port = RepositoryAdapter(t.db, t.drawing, folder)
            if (seedText != ConfirmedSeed.text) Mutation.relink(random, port)
            DataGenerator.generate(random, port, findings = FINDINGS, start = start, drawing = t.drawing, photos = true)
            return t.snapshot().copy(photoFiles = emptyMap())
        }
    }

    private fun fill5(db: SupportSQLiteDatabase, s: Snapshot) {
        for (v in s.vehicles) {
            db.execSQL("INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES (?, ?, ?, ?, ?)", arrayOf<Any?>(v.id, v.regDisplay, v.regKey, v.createdAt, v.vehicleType))
        }
        for (i in s.inspections) {
            db.execSQL("INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES (?, ?, ?, ?, ?)", arrayOf<Any?>(i.id, i.vehicleId, i.date, i.mileage, i.createdAt))
        }
        for (l in s.lists) {
            db.execSQL(
                "INSERT INTO tag_list (id, role, name, name_key, position, removed, vehicle_type) VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(l.id, l.role.name, l.name, l.nameKey, l.position, if (l.removed) 1 else 0, l.vehicleType),
            )
        }
        for (v in s.values) {
            db.execSQL(
                "INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(v.id, v.listId, v.name, v.nameKey, v.position, if (v.removed) 1 else 0),
            )
        }
        for (f in s.findings) {
            db.execSQL(
                "INSERT INTO finding (id, inspection_id, area_value_id, damage_value_id, action_value_id, no_action, note, " +
                    "created_at, updated_at, dot_x, dot_y, dot_drawing) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(f.id, f.inspectionId, f.areaValueId, f.damageValueId, f.actionValueId, if (f.noAction) 1 else 0, f.note, f.createdAt, f.updatedAt, f.dotX, f.dotY, f.dotDrawing),
            )
        }
        for (r in s.regionLinks) {
            db.execSQL("INSERT INTO region_link (drawing_id, region_id, value_id) VALUES (?, ?, ?)", arrayOf<Any?>(r.drawingId, r.regionId, r.valueId))
        }
        for (p in s.photos) {
            db.execSQL(
                "INSERT INTO photo (id, finding_id, position, rel_path, width, height, bytes, quality, reduced, taken_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(p.id, p.findingId, p.position, p.relPath, p.width, p.height, p.bytes, p.quality, if (p.reduced) 1 else 0, p.takenAt),
            )
        }
        for ((k, v) in s.settings) db.execSQL("INSERT INTO app_setting (`key`, value) VALUES (?, ?)", arrayOf<Any?>(k, v))
        for (p in s.persons) {
            db.execSQL(
                "INSERT INTO person (id, name, name_key, job_title, does, phone, email, internal, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(p.id, p.name, p.nameKey, p.jobTitle, p.does, p.phone, p.email, if (p.internal) 1 else 0, p.createdAt, p.updatedAt),
            )
        }
        for (c in s.contractors) {
            db.execSQL(
                "INSERT INTO action_contractor (action_value_id, person_id, position, is_default) VALUES (?, ?, ?, ?)",
                arrayOf<Any?>(c.actionValueId, c.personId, c.position, if (c.isDefault) 1 else 0),
            )
        }
    }

    private fun check5to6(seedText: String) {
        val before = generated(seedText)
        assertTrue("the data has photos", before.photos.isNotEmpty())
        assertTrue("the data has dots", before.findings.any { it.dotX != null })
        val name = "damage-later-migration-${UUID.randomUUID()}.db"
        try {
            helper.createDatabase(name, 5).use { fill5(it, before) }
            helper.runMigrationsAndValidate(name, 6, true, MIGRATION_5_6).use { db ->
                db.query("SELECT COUNT(*) FROM photo WHERE stamp_damage_id IS NOT NULL OR stamp_end_px IS NOT NULL OR stamp_font_px IS NOT NULL").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("the new photo columns are NULL", 0, c.getInt(0))
                }
                db.query("PRAGMA foreign_key_check").use { c -> assertEquals("foreign keys hold after the upgrade", 0, c.count) }
            }
            val db = AppDatabase.build(context, name, allowMainThread = true)
            try {
                assertEquals("clean after the upgrade", emptyList<Violation>(), DataCheck.run(db, ConfirmedDrawing.drawing))
                val after = Snapshot.read(db)
                Snapshot.assertSame(before, after, "version 5 to 6: snapshot differs")
                db.photoDao().all().forEach { p ->
                    assertNull(p.stampDamageId)
                    assertNull(p.stampEndPx)
                }
                // After the upgrade a finding can be stored with no damage type ("damage not picked yet").
                val any = after.findings.first()
                val repo = Repository(db, TickingClock(), ConfirmedDrawing.drawing)
                val saved = repo.addFinding(any.inspectionId, any.areaValueId, null, ActionChoice.NotChosen, null, confirmedSameArea = true)
                assertTrue("saved: $saved", saved is Ok)
                assertNull(db.findingDao().get((saved as Ok).value)!!.damageValueId)
                assertEquals("still clean", emptyList<Violation>(), DataCheck.run(db, ConfirmedDrawing.drawing))
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun confirmedSeedUpgradesFrom5() = check5to6(ConfirmedSeed.text)

    @Test
    fun generatedSeedUpgradesFrom5() = check5to6(SeedGenerator.generate(random, ConfirmedSeed.listNames))

    private companion object {
        const val FINDINGS = 100
    }
}
