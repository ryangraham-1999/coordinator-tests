package com.streamlinemyjob.inspect.data

import com.streamlinemyjob.inspect.core.FastModeSeed
import com.streamlinemyjob.inspect.core.WorkSheetSeed
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 to 2 (designs/stage-1-foundation.md 4.29), hand-written so the SQL is reviewed. Adds the
 * `no_action` flag, then marks every finding that was saved with no action as "No action": until this
 * version the app had no way to say "not chosen yet", so each of them was a deliberate "No action".
 * Room runs a migration inside one transaction.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE finding ADD COLUMN no_action INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE finding SET no_action = 1 WHERE action_value_id IS NULL")
    }
}

/**
 * Version 2 to 3 (designs/stage-1-foundation.md 4.23, 4.27), hand-written so the SQL is reviewed. Adds the
 * three dot columns to `finding`, the `vehicle_type` column to `vehicle` and `tag_list` (every existing
 * row becomes `car`), and the `region_link` table with its index, written as Room's exported `3.json`
 * writes them. No data changes: every finding has no dot and keeps its action state. The region links
 * themselves are made by [RegionLinkLoader] the first time the version 3 database opens.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE finding ADD COLUMN dot_x REAL")
        db.execSQL("ALTER TABLE finding ADD COLUMN dot_y REAL")
        db.execSQL("ALTER TABLE finding ADD COLUMN dot_drawing TEXT")
        db.execSQL("ALTER TABLE vehicle ADD COLUMN vehicle_type TEXT NOT NULL DEFAULT 'car'")
        db.execSQL("ALTER TABLE tag_list ADD COLUMN vehicle_type TEXT NOT NULL DEFAULT 'car'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `region_link` (`drawing_id` TEXT NOT NULL, `region_id` TEXT NOT NULL, `value_id` TEXT, " +
                "PRIMARY KEY(`drawing_id`, `region_id`), FOREIGN KEY(`value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_region_link_value_id` ON `region_link` (`value_id`)")
    }
}

/**
 * Version 3 to 4 (designs/stage-2-camera.md 4.4), hand-written so the SQL is reviewed. Adds the `photo` table with its two
 * indexes (one unique, on `rel_path`) and the `app_setting` table, written as Room's exported `4.json` writes them. No other
 * table changes and no data changes: after it both new tables are empty.
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `photo` (`id` TEXT NOT NULL, `finding_id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`rel_path` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `bytes` INTEGER NOT NULL, " +
                "`quality` INTEGER NOT NULL, `reduced` INTEGER NOT NULL, `taken_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`finding_id`) REFERENCES `finding`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_finding_id` ON `photo` (`finding_id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_photo_rel_path` ON `photo` (`rel_path`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `app_setting` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
    }
}

/**
 * Version 4 to 5 (designs/stage-3-phone-book.md 4.4), hand-written so the SQL is reviewed. Adds the `person` table with its index
 * and the `action_contractor` table with its index, written as Room's exported `5.json` writes them. No other table changes and no
 * data changes: after it both new tables are empty.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `person` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `name_key` TEXT NOT NULL, " +
                "`job_title` TEXT, `does` TEXT, `phone` TEXT, `email` TEXT, `internal` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_person_name_key` ON `person` (`name_key`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `action_contractor` (`action_value_id` TEXT NOT NULL, `person_id` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `is_default` INTEGER NOT NULL, PRIMARY KEY(`action_value_id`, `person_id`), " +
                "FOREIGN KEY(`action_value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`person_id`) REFERENCES `person`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_action_contractor_person_id` ON `action_contractor` (`person_id`)")
    }
}

/**
 * Version 5 to 6 (S4.8b, designs/stage-4-home-and-theme.md 4.9a), hand-written so the SQL is reviewed. `finding.damage_value_id` may now
 * be NULL (a finding saved by "Take photo" before its damage type is picked). SQLite cannot drop a NOT NULL, so the table is made
 * again as Room's exported `6.json` writes it, every row copied unchanged, the old table dropped and the new one renamed (SQLite's
 * own steps for a table change). Foreign keys are still off here (they are switched on when the database opens, after the
 * migration), so dropping the old table does not delete any photo. `photo` gets `stamp_damage_id`, `stamp_end_px` and
 * `stamp_font_px`, NULL for every photo so far (none of their stamps shows a damage type, and where their text ends was not kept, so
 * the damage is never added to them).
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `finding_new` (`id` TEXT NOT NULL, `inspection_id` TEXT NOT NULL, `area_value_id` TEXT NOT NULL, " +
                "`damage_value_id` TEXT, `action_value_id` TEXT, `no_action` INTEGER NOT NULL DEFAULT 0, `note` TEXT, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `dot_x` REAL, `dot_y` REAL, `dot_drawing` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`inspection_id`) REFERENCES `inspection`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`area_value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`damage_value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`action_value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "INSERT INTO `finding_new` (`id`, `inspection_id`, `area_value_id`, `damage_value_id`, `action_value_id`, `no_action`, `note`, " +
                "`created_at`, `updated_at`, `dot_x`, `dot_y`, `dot_drawing`) SELECT `id`, `inspection_id`, `area_value_id`, `damage_value_id`, " +
                "`action_value_id`, `no_action`, `note`, `created_at`, `updated_at`, `dot_x`, `dot_y`, `dot_drawing` FROM `finding`",
        )
        db.execSQL("DROP TABLE `finding`")
        db.execSQL("ALTER TABLE `finding_new` RENAME TO `finding`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_finding_inspection_id` ON `finding` (`inspection_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_finding_area_value_id` ON `finding` (`area_value_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_finding_damage_value_id` ON `finding` (`damage_value_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_finding_action_value_id` ON `finding` (`action_value_id`)")
        db.execSQL("ALTER TABLE `photo` ADD COLUMN `stamp_damage_id` TEXT")
        db.execSQL("ALTER TABLE `photo` ADD COLUMN `stamp_end_px` INTEGER")
        db.execSQL("ALTER TABLE `photo` ADD COLUMN `stamp_font_px` INTEGER")
    }
}

/**

 * Version 6 to 7 (phone book tidy): `person` gets `whatsapp` (0 for everyone: the Text button opens the phone's texts until the switch is
 * turned on for a person). Otherwise no schema change. The `person.does` column, once the "What they do" text, is now "Who answers"
 * (the names behind a shared company line, External people only); the old text is wiped once so the new box starts empty (the owner's
 * choice). Everything else is untouched.
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE `person` SET `does` = NULL")
        db.execSQL("ALTER TABLE `person` ADD COLUMN `whatsapp` INTEGER NOT NULL DEFAULT 0")
    }
}

/** The two starting inspection types, as SQL (used by a new database and by [MIGRATION_7_8]). */
val INSPECTION_TYPE_SEED: List<String> = listOf(
    "INSERT OR IGNORE INTO `inspection_type` (`id`, `name`, `name_key`, `position`, `hidden`) VALUES ('type-part-exchange', 'Part exchange', 'part exchange', 0, 0)",
    "INSERT OR IGNORE INTO `inspection_type` (`id`, `name`, `name_key`, `position`, `hidden`) VALUES ('type-motability', 'Motability', 'motability', 1, 0)",
)

/** Version 7 to 8 (inspection types): the `inspection_type` table with Part exchange and Motability, and `inspection.type_id` (empty for every old inspection). */
val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `inspection_type` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `name_key` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `hidden` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_inspection_type_name_key` ON `inspection_type` (`name_key`)")
        INSPECTION_TYPE_SEED.forEach { db.execSQL(it) }
        db.execSQL("ALTER TABLE `inspection` ADD COLUMN `type_id` TEXT")
    }
}

/** Version 8 to 9 (vehicle notes): the new tables `vehicle_note` (a note on a whole vehicle, with the time it was added or last changed) and `vehicle_note_edit` (the earlier versions of an edited note). Nothing else changes. */
val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `vehicle_note` (`id` TEXT NOT NULL, `vehicle_id` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`vehicle_id`) REFERENCES `vehicle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_note_vehicle_id` ON `vehicle_note` (`vehicle_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `vehicle_note_edit` (`id` TEXT NOT NULL, `note_id` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                "`written_at` INTEGER NOT NULL, `replaced_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`note_id`) REFERENCES `vehicle_note`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_note_edit_note_id` ON `vehicle_note_edit` (`note_id`)")
    }
}

/**
 * Version 9 to 10 (fast mode, stage 6 design 4.2): the tables `fast_list_step`, `fast_value_fit` and `inspection_step_check`, seeded from
 * [FastModeSeed] for the lists and values the database has (a removed one is seeded the same way; one that does not exist gets no row).
 * Every finding, inspection and list is kept.
 */
val MIGRATION_9_10: Migration = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `fast_list_step` (`list_id` TEXT NOT NULL, `step` TEXT, `on` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`list_id`), " +
                "FOREIGN KEY(`list_id`) REFERENCES `tag_list`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `fast_value_fit` (`value_id` TEXT NOT NULL, `step` TEXT NOT NULL, PRIMARY KEY(`value_id`, `step`), " +
                "FOREIGN KEY(`value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `inspection_step_check` (`inspection_id` TEXT NOT NULL, `step` TEXT NOT NULL, `checked_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`inspection_id`, `step`), FOREIGN KEY(`inspection_id`) REFERENCES `inspection`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        val listIds = HashSet<String>()
        db.query("SELECT `id` FROM `tag_list`").use { while (it.moveToNext()) listIds.add(it.getString(0)) }
        val valueIds = HashSet<String>()
        db.query("SELECT `id` FROM `tag_value`").use { while (it.moveToNext()) valueIds.add(it.getString(0)) }
        val (lists, fits) = FastModeSeed.rowsFor(listIds, valueIds)
        for ((id, step, on) in lists) {
            db.execSQL("INSERT OR IGNORE INTO `fast_list_step` (`list_id`, `step`, `on`) VALUES (?, ?, ?)", arrayOf<Any?>(id, step.code, if (on) 1 else 0))
        }
        for ((id, step) in fits) {
            db.execSQL("INSERT OR IGNORE INTO `fast_value_fit` (`value_id`, `step`) VALUES (?, ?)", arrayOf<Any?>(id, step.code))
        }
    }
}

/**
 * Version 10 to 11 (work sheet export, stage 7 design 4.3): `vehicle.photo_link` and `vehicle.alloy_finish` (empty for every car), and the tables
 * `export_damage_group`, `export_area_list` and `export_mark`, the first two seeded from [WorkSheetSeed] for the values and lists the database has
 * (a removed one counts; one that does not exist gets no row). No `export_mark` rows, so every inspected car starts as changed. Every row is kept.
 */
val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `vehicle` ADD COLUMN `photo_link` TEXT")
        db.execSQL("ALTER TABLE `vehicle` ADD COLUMN `alloy_finish` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `export_damage_group` (`value_id` TEXT NOT NULL, `grp` TEXT NOT NULL, PRIMARY KEY(`value_id`), " +
                "FOREIGN KEY(`value_id`) REFERENCES `tag_value`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `export_area_list` (`list_id` TEXT NOT NULL, `role` TEXT NOT NULL, PRIMARY KEY(`list_id`), " +
                "FOREIGN KEY(`list_id`) REFERENCES `tag_list`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `export_mark` (`vehicle_id` TEXT NOT NULL, `exported_at` INTEGER NOT NULL, `row_hash` TEXT NOT NULL, PRIMARY KEY(`vehicle_id`), " +
                "FOREIGN KEY(`vehicle_id`) REFERENCES `vehicle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        val listIds = HashSet<String>()
        db.query("SELECT `id` FROM `tag_list`").use { while (it.moveToNext()) listIds.add(it.getString(0)) }
        val valueIds = HashSet<String>()
        db.query("SELECT `id` FROM `tag_value`").use { while (it.moveToNext()) valueIds.add(it.getString(0)) }
        val (groups, roles) = WorkSheetSeed.rowsFor(listIds, valueIds)
        for ((id, g) in groups) db.execSQL("INSERT OR IGNORE INTO `export_damage_group` (`value_id`, `grp`) VALUES (?, ?)", arrayOf<Any?>(id, g.name))
        for ((id, r) in roles) db.execSQL("INSERT OR IGNORE INTO `export_area_list` (`list_id`, `role`) VALUES (?, ?)", arrayOf<Any?>(id, r.name))
    }
}

/**
 * Version 11 to 12 (work sheet change, 15 Dec): the fixes Powerpolish and Touch In are added to the "actions" list (skipped when a fix of that name is
 * already there, removed or not; a removed one is brought back), they fit the Wheels and Panels steps, and the damage type Kerbed is marked removed.
 * No table changes. Every finding is kept.
 */
val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        var end = 0
        db.query("SELECT COUNT(*) FROM `tag_value` WHERE `list_id` = 'actions' AND `removed` = 0").use { if (it.moveToNext()) end = it.getInt(0) }
        for ((id, name) in listOf("action-powerpolish" to "Powerpolish", "action-touch-in" to "Touch In")) {
            val key = name.lowercase()
            var existing: String? = null
            db.query("SELECT `id` FROM `tag_value` WHERE `list_id` = 'actions' AND `name_key` = ?", arrayOf<Any?>(key)).use { if (it.moveToNext()) existing = it.getString(0) }
            val valueId = existing ?: id
            if (existing == null) {
                var listThere = false
                db.query("SELECT 1 FROM `tag_list` WHERE `id` = 'actions'").use { listThere = it.moveToNext() }
                if (!listThere) return
                db.execSQL("INSERT INTO `tag_value` (`id`, `list_id`, `name`, `name_key`, `position`, `removed`) VALUES (?, 'actions', ?, ?, ?, 0)", arrayOf<Any?>(id, name, key, end))
                end++
                for (step in listOf("WHEELS", "PANELS")) db.execSQL("INSERT OR IGNORE INTO `fast_value_fit` (`value_id`, `step`) VALUES (?, ?)", arrayOf<Any?>(valueId, step))
            } else {
                db.execSQL("UPDATE `tag_value` SET `removed` = 0, `position` = ? WHERE `id` = ? AND `removed` = 1", arrayOf<Any?>(end, valueId))
            }
        }
        db.execSQL("UPDATE `tag_value` SET `removed` = 1 WHERE `id` = 'damage-kerbed'")
    }
}
