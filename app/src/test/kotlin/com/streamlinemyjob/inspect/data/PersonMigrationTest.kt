package com.streamlinemyjob.inspect.data

import android.content.Context
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.testdata.DataGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import com.streamlinemyjob.inspect.testdata.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assert.fail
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
 * Database version 4 to 5 (designs/stage-3-phone-book.md 4.4, section 6 `PersonMigrationTest`): version 4 databases are made from
 * generated snapshots (the confirmed seed and a generated seed, 100 findings each, with dots, all three action states, photos and a
 * setting), filled by plain SQL, migrated to 5 and validated against `5.json`. Every version 4 row reads back unchanged; `person` and
 * `action_contractor` are empty; a version 1 database migrated 1 to 2 to 3 to 4 to 5 reads back as it did before. A `MIGRATION_4_5`
 * without the index on `person.name_key` fails validation against `5.json`.
 */
@RunWith(RobolectricTestRunner::class)
class PersonMigrationTest {
    private val random = TestRandom.forTest(PersonMigrationTest::class.java.name)
    private val dirs = ArrayList<File>()

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val drawing = ConfirmedDrawing.drawing
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun cleanUp() {
        dirs.forEach { it.deleteRecursively() }
    }

    /** A snapshot of generated data with dots and photos (version 4 had both), made through the repository on a current database. */
    private fun generatedWithPhotos(seedText: String): Snapshot {
        val dir = Files.createTempDirectory("person-migration").toFile().also { dirs += it }
        val folder = DirPhotoFolder(dir)
        TestDb(seedText, folder = folder).use { t ->
            val start = Instant.now().truncatedTo(ChronoUnit.MILLIS)
            val port = RepositoryAdapter(t.db, t.drawing, folder)
            if (seedText != ConfirmedSeed.text) Mutation.relink(random, port)
            DataGenerator.generate(random, port, findings = FINDINGS, start = start, drawing = t.drawing, photos = true)
            return t.snapshot()
        }
    }

    /** As the stage 2 test: the data of a database made before dots existed. */
    private fun generatedWithoutDots(seedText: String): Snapshot {
        TestDb(seedText).use { t ->
            val start = Instant.now().truncatedTo(ChronoUnit.MILLIS)
            DataGenerator.generate(random, RepositoryAdapter(t.db), findings = FINDINGS, start = start)
            return t.snapshot().copy(regionLinks = emptyList())
        }
    }

    private fun fillCommon(db: SupportSQLiteDatabase, s: Snapshot, version: Int) {
        for (v in s.vehicles) {
            if (version >= 3) {
                db.execSQL(
                    "INSERT INTO vehicle (id, reg_display, reg_key, created_at, vehicle_type) VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any?>(v.id, v.regDisplay, v.regKey, v.createdAt, v.vehicleType),
                )
            } else {
                db.execSQL(
                    "INSERT INTO vehicle (id, reg_display, reg_key, created_at) VALUES (?, ?, ?, ?)",
                    arrayOf<Any?>(v.id, v.regDisplay, v.regKey, v.createdAt),
                )
            }
        }
        for (i in s.inspections) {
            db.execSQL(
                "INSERT INTO inspection (id, vehicle_id, date, mileage, created_at) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>(i.id, i.vehicleId, i.date, i.mileage, i.createdAt),
            )
        }
        for (l in s.lists) {
            if (version >= 3) {
                db.execSQL(
                    "INSERT INTO tag_list (id, role, name, name_key, position, removed, vehicle_type) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(l.id, l.role.name, l.name, l.nameKey, l.position, if (l.removed) 1 else 0, l.vehicleType),
                )
            } else {
                db.execSQL(
                    "INSERT INTO tag_list (id, role, name, name_key, position, removed) VALUES (?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(l.id, l.role.name, l.name, l.nameKey, l.position, if (l.removed) 1 else 0),
                )
            }
        }
        for (v in s.values) {
            db.execSQL(
                "INSERT INTO tag_value (id, list_id, name, name_key, position, removed) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(v.id, v.listId, v.name, v.nameKey, v.position, if (v.removed) 1 else 0),
            )
        }
    }

    /** Writes [s] into a version 4 database: as version 3, plus its photo rows and settings. */
    private fun fill4(db: SupportSQLiteDatabase, s: Snapshot) {
        fillCommon(db, s, 3)
        for (f in s.findings) {
            db.execSQL(
                "INSERT INTO finding (id, inspection_id, area_value_id, damage_value_id, action_value_id, no_action, note, " +
                    "created_at, updated_at, dot_x, dot_y, dot_drawing) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    f.id, f.inspectionId, f.areaValueId, f.damageValueId, f.actionValueId, if (f.noAction) 1 else 0, f.note,
                    f.createdAt, f.updatedAt, f.dotX, f.dotY, f.dotDrawing,
                ),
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
    }

    /** Writes [s] into a version 1 database: its `finding` has no `no_action` and no dot columns. */
    private fun fill1(db: SupportSQLiteDatabase, s: Snapshot) {
        fillCommon(db, s, 1)
        for (f in s.findings) {
            db.execSQL(
                "INSERT INTO finding (id, inspection_id, area_value_id, damage_value_id, action_value_id, note, created_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(f.id, f.inspectionId, f.areaValueId, f.damageValueId, f.actionValueId, f.note, f.createdAt, f.updatedAt),
            )
        }
    }

    /** Upgrades the database [name] of version [from] to 5 through [migrations], opens it like the app does, and reads it back. */
    private fun migrateAndRead(name: String, from: Int, migrations: List<Migration>, fill: (SupportSQLiteDatabase) -> Unit): Snapshot {
        try {
            helper.createDatabase(name, from).use { fill(it) }
            helper.runMigrationsAndValidate(name, 5, true, *migrations.toTypedArray()).use { db ->
                for (table in listOf("person", "action_contractor")) {
                    db.query("SELECT COUNT(*) FROM $table").use { c ->
                        assertTrue(c.moveToFirst())
                        assertEquals("$table is empty after the upgrade", 0, c.getInt(0))
                    }
                }
            }
            val db = AppDatabase.build(context, name, allowMainThread = true)
            try {
                if (from < 3) RegionLinkLoader.run(db, drawing, ConfirmedDrawing.links)
                assertEquals("clean after the upgrade", emptyList<Violation>(), DataCheck.run(db, drawing))
                return Snapshot.read(db)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun check4to5(seedText: String) {
        val before = generatedWithPhotos(seedText)
        assertTrue("the data has dots", before.findings.any { it.dotX != null })
        assertTrue("the data has photos", before.photos.isNotEmpty())
        val withoutAction = before.findings.filter { it.actionValueId == null }
        assertTrue("both \"No action\" and \"not chosen yet\" are in the data", withoutAction.map { it.noAction }.toSet() == setOf(true, false))
        // A generated seed may have an empty action list (one in sixty-one do): then no finding can have an action.
        val offeredActions = before.values.count { v -> !v.removed && before.lists.first { it.id == v.listId }.let { it.role == Role.ACTION && !it.removed } }
        if (offeredActions > 0) assertTrue("some finding has an action", before.findings.any { it.actionValueId != null })
        assertTrue("every region has a row", before.regionLinks.size == drawing.regions.size)
        // The folder files are not in the database; the snapshot read here has none, so drop them from the expectation.
        val expected = before.copy(photoFiles = emptyMap(), settings = before.settings + (AppSetting.PHOTO_FOLDER to "content://tree/x"))
        val after = migrateAndRead("person-migration-${UUID.randomUUID()}.db", 4, listOf(MIGRATION_4_5)) { fill4(it, expected) }
        Snapshot.assertSame(expected, after, "version 4 to 5: snapshot differs")
        assertEquals(emptyList<Snapshot.PersonRow>(), after.persons)
        assertEquals(emptyList<Snapshot.ContractorRow>(), after.contractors)
    }

    @Test
    fun confirmedSeedUpgradesFrom4() = check4to5(ConfirmedSeed.text)

    @Test
    fun generatedSeedUpgradesFrom4() = check4to5(SeedGenerator.generate(random, ConfirmedSeed.listNames))

    private fun expectedLinks(s: Snapshot): List<Snapshot.RegionLinkRow> {
        val areaValues = s.values.filter { v -> s.lists.first { it.id == v.listId }.role == Role.AREA }.map { it.id }.toSet()
        val start = ConfirmedDrawing.links.links.associate { it.region to it.value }
        return drawing.regions.map { r -> Snapshot.RegionLinkRow(drawing.id, r.id, start[r.id]?.takeIf { it in areaValues }) }
            .sortedWith(compareBy({ it.drawingId }, { it.regionId }))
    }

    private fun check1to5(seedText: String) {
        val before = generatedWithoutDots(seedText)
        val expected = before.copy(findings = before.findings.map { it.copy(noAction = it.actionValueId == null) })
        val after = migrateAndRead(
            "person-migration-${UUID.randomUUID()}.db", 1, listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5),
        ) { fill1(it, before) }
        Snapshot.assertSame(expected.copy(regionLinks = expectedLinks(expected)), after, "version 1 to 5: snapshot differs")
    }

    @Test
    fun confirmedSeedUpgradesFrom1ThroughEveryVersion() = check1to5(ConfirmedSeed.text)

    @Test
    fun generatedSeedUpgradesFrom1ThroughEveryVersion() = check1to5(SeedGenerator.generate(random, ConfirmedSeed.listNames))

    @Test
    fun aMigrationWithoutThePersonIndexFailsValidationAgainst5Json() {
        val before = generatedWithPhotos(ConfirmedSeed.text).let { it.copy(photoFiles = emptyMap()) }
        val wrong = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `person` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `name_key` TEXT NOT NULL, " +
                        "`job_title` TEXT, `does` TEXT, `phone` TEXT, `email` TEXT, `internal` INTEGER NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                // the index `index_person_name_key` is missing on purpose
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `action_contractor` (`action_value_id` TEXT NOT NULL, `person_id` TEXT NOT NULL, " +
                        "`position` INTEGER NOT NULL, `is_default` INTEGER NOT NULL, PRIMARY KEY(`action_value_id`, `person_id`), " +
                        "FOREIGN KEY(`action_value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                        "FOREIGN KEY(`person_id`) REFERENCES `person`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_action_contractor_person_id` ON `action_contractor` (`person_id`)")
            }
        }
        val name = "person-migration-${UUID.randomUUID()}.db"
        try {
            helper.createDatabase(name, 4).use { fill4(it, before) }
            try {
                helper.runMigrationsAndValidate(name, 5, true, wrong).close()
                fail("a migration without the person index must fail validation against 5.json")
            } catch (e: IllegalStateException) {
                assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("person"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private companion object {
        const val FINDINGS = 100
    }
}
