package com.streamlinemyjob.inspect.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

/**
 * Database version 6 to 7 (phone book tidy): no schema change; the old "What they do" text in `person.does` is wiped once, for
 * Internal and External people alike, and every other person field stays; the new `whatsapp` switch is off for everyone. Validated against `7.json`.
 */
@RunWith(RobolectricTestRunner::class)
class WhoAnswersMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun theOldWhatTheyDoTextIsWipedAndNothingElseChanges() {
        val name = "who-answers-migration-${UUID.randomUUID()}.db"
        helper.createDatabase(name, 6).use { db ->
            for ((i, kind) in listOf(1, 0, 0).withIndex()) {
                db.execSQL(
                    "INSERT INTO person (id, name, name_key, job_title, does, phone, email, internal, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>("p$i", "Person $i", "person $i", "Title $i", if (i == 2) null else "Smart repair $i", "0770090012$i", null, kind, 1L, 2L),
                )
            }
        }
        helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7).use { db ->
            db.query("SELECT COUNT(*) FROM person WHERE whatsapp = 0").use { c -> c.moveToFirst(); assertEquals("whatsapp is off for everyone", 3, c.getInt(0)) }
            db.query("SELECT id, name, job_title, does, phone, internal FROM person ORDER BY id").use { c ->
                assertEquals(3, c.count)
                var i = 0
                while (c.moveToNext()) {
                    assertEquals(listOf("p$i", "Person $i", "Title $i", null, "0770090012$i"), listOf(c.getString(0), c.getString(1), c.getString(2), if (c.isNull(3)) null else c.getString(3), c.getString(4)))
                    i++
                }
            }
        }
    }
}
