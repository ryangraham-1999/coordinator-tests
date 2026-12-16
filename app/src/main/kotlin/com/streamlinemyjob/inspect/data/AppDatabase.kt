package com.streamlinemyjob.inspect.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The app's database (designs/stage-1-foundation.md 4.11): file `smj.db`, version 12 (15 Dec: fixes Powerpolish and Touch In added, Kerbed removed; no schema change), version 11 (work sheet export, stage 7: `vehicle.photo_link`, `vehicle.alloy_finish`, tables `export_damage_group`, `export_area_list`, `export_mark`), version 10 (fast mode, stage 6: tables `fast_list_step`, `fast_value_fit`, `inspection_step_check`), version 9 (vehicle notes: tables `vehicle_note` and `vehicle_note_edit`), version 8 (inspection types: table `inspection_type`, `inspection.type_id`), version 7 (phone book tidy: `person.does` is now "Who answers", wiped once; no schema change), version 6 (S4.8b: `finding.damage_value_id` may be NULL, `photo.stamp_damage_id`; version 5 is stage 3 design 4.4: `person` and `action_contractor`; version 4 is stage 2 design 4.4: `photo` and `app_setting`; version 3 is 4.23, version 2 is 4.29, version 1 is 4.11), schema
 * exported to `app/schemas/` and committed. Foreign keys are switched on explicitly when it opens.
 * From stage 2 on, every version change needs a migration and an upgrade test (RULES.md).
 */
@Database(
    entities = [Vehicle::class, Inspection::class, TagList::class, TagValue::class, Finding::class, RegionLink::class, Photo::class, AppSetting::class, Person::class, ActionContractor::class, InspectionType::class, VehicleNote::class, VehicleNoteEdit::class, FastListStepRow::class, FastValueFit::class, InspectionStepCheck::class, ExportDamageGroup::class, ExportAreaList::class, ExportMark::class],
    version = 12,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun inspectionDao(): InspectionDao
    abstract fun tagDao(): TagDao
    abstract fun findingDao(): FindingDao
    abstract fun regionLinkDao(): RegionLinkDao
    abstract fun photoDao(): PhotoDao
    abstract fun appSettingDao(): AppSettingDao
    abstract fun personDao(): PersonDao
    abstract fun contractorDao(): ContractorDao
    abstract fun inspectionTypeDao(): InspectionTypeDao
    abstract fun vehicleNoteDao(): VehicleNoteDao
    abstract fun fastModeDao(): FastModeDao
    abstract fun workSheetDao(): WorkSheetDao

    companion object {
        const val FILE_NAME = "smj.db"

        /** Switches SQLite foreign keys on for every connection Room opens (4.11). */
        val FOREIGN_KEYS_ON = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.execSQL("PRAGMA foreign_keys = ON")
            }

            /** A new database starts with the two starting inspection types (an upgrade gets them from MIGRATION_7_8). */
            override fun onCreate(db: SupportSQLiteDatabase) {
                INSPECTION_TYPE_SEED.forEach { db.execSQL(it) }
            }
        }

        /**
         * Builds the database on its file [name] (default `smj.db`) with foreign keys on. The caller
         * then runs [SeedLoader.loadIfEmpty] once. Tests pass [allowMainThread] (Robolectric runs
         * tests on the main thread); the app never does.
         */
        fun build(context: Context, name: String = FILE_NAME, allowMainThread: Boolean = false): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addCallback(FOREIGN_KEYS_ON)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                .apply { if (allowMainThread) allowMainThreadQueries() }
                .build()
    }
}
