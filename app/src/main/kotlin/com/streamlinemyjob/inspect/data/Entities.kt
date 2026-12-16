package com.streamlinemyjob.inspect.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.streamlinemyjob.inspect.core.Role

// Database schema, version 1 (designs/stage-1-foundation.md 4.11). All ids are TEXT: UUID strings
// for anything made in the app, seed ids for seeded lists and values. Times are epoch milliseconds UTC.

@Entity(tableName = "vehicle", indices = [Index(value = ["reg_key"], unique = true)])
data class Vehicle(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "reg_display") val regDisplay: String,
    @ColumnInfo(name = "reg_key") val regKey: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** The vehicle's type (4.27, version 3): a lowercase word; only `car` has a drawing and lists in stage 1. */
    @ColumnInfo(name = "vehicle_type", defaultValue = "'car'") val vehicleType: String = DEFAULT_VEHICLE_TYPE,
    /** The car's photo folder link on the work sheet export (stage 7, version 11); null when not set. */
    @ColumnInfo(name = "photo_link") val photoLink: String? = null,
    /** `DC` or `SIL`, once per car (stage 7, version 11); null when not set. */
    @ColumnInfo(name = "alloy_finish") val alloyFinish: String? = null,
)

/** A note on the whole vehicle (version 9). [createdAt] is the time it was added (epoch millis UTC); a note is never edited, so it stays true. */
@Entity(
    tableName = "vehicle_note",
    foreignKeys = [ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicle_id")],
)
data class VehicleNote(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** When the text was last changed (epoch millis UTC); null for a note never edited. */
    @ColumnInfo(name = "updated_at") val updatedAt: Long? = null,
) {
    /** The time shown for the note: when it was last changed, else when it was added. */
    val shownAt: Long get() = updatedAt ?: createdAt
}

/** An earlier version of a vehicle note, kept when the note is edited (version 9). Stored only; no screen shows it yet. */
@Entity(
    tableName = "vehicle_note_edit",
    foreignKeys = [ForeignKey(entity = VehicleNote::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("note_id")],
)
data class VehicleNoteEdit(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "note_id") val noteId: String,
    /** The text before the edit. */
    val text: String,
    /** When this text was written: the note's `updated_at`, or its `created_at` for the first version. */
    @ColumnInfo(name = "written_at") val writtenAt: Long,
    /** When it was replaced by the edit. */
    @ColumnInfo(name = "replaced_at") val replacedAt: Long,
)

/** The type every vehicle and list has until the owner changes it (4.27). */
const val DEFAULT_VEHICLE_TYPE = "car"

@Entity(
    tableName = "inspection",
    foreignKeys = [
        ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("vehicle_id")],
)
data class Inspection(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    /** `yyyy-mm-dd` (4.9). */
    val date: String,
    /** 0..999,999 (4.9). */
    val mileage: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** The inspection type picked for it ([InspectionType.id]); null when none was chosen (version 8). */
    @ColumnInfo(name = "type_id") val typeId: String? = null,
)

/** A kind of inspection the owner can pick (version 8). Types are only added and hidden, never renamed or deleted. */
@Entity(tableName = "inspection_type", indices = [Index(value = ["name_key"], unique = true)])
data class InspectionType(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "name_key") val nameKey: String,
    val position: Int,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
) {
    companion object {
        const val PART_EXCHANGE_ID = "type-part-exchange"
        const val MOTABILITY_ID = "type-motability"
    }
}

@Entity(tableName = "tag_list", indices = [Index(value = ["name_key"], unique = true)])
data class TagList(
    @PrimaryKey val id: String,
    /** AREA, DAMAGE or ACTION, stored as its name. */
    val role: Role,
    val name: String,
    @ColumnInfo(name = "name_key") val nameKey: String,
    /** Order among lists of the same role. */
    val position: Int,
    /** Only AREA lists may be removed. */
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
    /** The vehicle type this list belongs to (4.27, version 3). */
    @ColumnInfo(name = "vehicle_type", defaultValue = "'car'") val vehicleType: String = DEFAULT_VEHICLE_TYPE,
)

@Entity(
    tableName = "tag_value",
    foreignKeys = [
        ForeignKey(entity = TagList::class, parentColumns = ["id"], childColumns = ["list_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("list_id"), Index(value = ["list_id", "name_key"], unique = true)],
)
data class TagValue(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "list_id") val listId: String,
    val name: String,
    @ColumnInfo(name = "name_key") val nameKey: String,
    /** Order of active values in the list; a removed value's position means nothing. */
    val position: Int,
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
)

@Entity(
    tableName = "finding",
    foreignKeys = [
        ForeignKey(entity = Inspection::class, parentColumns = ["id"], childColumns = ["inspection_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["area_value_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["damage_value_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["action_value_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("inspection_id"), Index("area_value_id"), Index("damage_value_id"), Index("action_value_id")],
)
data class Finding(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "inspection_id") val inspectionId: String,
    @ColumnInfo(name = "area_value_id") val areaValueId: String,
    /** NULL while the damage type is not picked yet (S4.8b, version 6): a finding saved by "Take photo" before its damage type. */
    @ColumnInfo(name = "damage_value_id") val damageValueId: String?,
    @ColumnInfo(name = "action_value_id") val actionValueId: String?,
    /** 1 = "No action" chosen on purpose; NULL action and 0 = not chosen yet (4.29). Never 1 with an action. */
    @ColumnInfo(name = "no_action", defaultValue = "0") val noAction: Boolean,
    /** 1..500 code points, or NULL for no note (4.7). */
    val note: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** The dot (4.23, version 3): fractions 0..1 of the drawing's width and height; all three NULL or all three set. */
    @ColumnInfo(name = "dot_x") val dotX: Double? = null,
    @ColumnInfo(name = "dot_y") val dotY: Double? = null,
    /** The id of the drawing the dot is on (C20). */
    @ColumnInfo(name = "dot_drawing") val dotDrawing: String? = null,
)

/**
 * What a region of a drawing picks (4.23, 4.27): keyed by the drawing's id and the region's id. A NULL
 * [valueId] means not linked. Rows are never deleted: unlinking sets [valueId] to NULL.
 */
@Entity(
    tableName = "region_link",
    primaryKeys = ["drawing_id", "region_id"],
    foreignKeys = [
        ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["value_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("value_id")],
)
data class RegionLink(
    @ColumnInfo(name = "drawing_id") val drawingId: String,
    @ColumnInfo(name = "region_id") val regionId: String,
    @ColumnInfo(name = "value_id") val valueId: String?,
)

/**
 * One photo saved on one finding (designs/stage-2-camera.md 4.4, version 4): one row here plus one file in the
 * photo folder. [relPath] is the path inside the folder (`<reg key>/<file name>`, 4.12), stored when the photo is
 * saved and never worked out again, because the reg, date and area it is made from can change later (C16).
 * [position] is 0..n-1 within the finding; 0 is shown first. [quality] is 60..85; [reduced] is 4.3 step 5.
 */
@Entity(
    tableName = "photo",
    foreignKeys = [
        ForeignKey(entity = Finding::class, parentColumns = ["id"], childColumns = ["finding_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("finding_id"), Index(value = ["rel_path"], unique = true)],
)
data class Photo(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "finding_id") val findingId: String,
    val position: Int,
    @ColumnInfo(name = "rel_path") val relPath: String,
    /** Pixels, as stored. */
    val width: Int,
    val height: Int,
    /** The file's length. */
    val bytes: Int,
    val quality: Int,
    /** 0 or 1 (4.3 step 5). */
    val reduced: Boolean,
    /** Epoch ms UTC, from the Repository's clock. */
    @ColumnInfo(name = "taken_at") val takenAt: Long,
    /**
     * The damage value its stamp shows (S4.8b, version 6), or NULL for a stamp with no damage (taken before the damage type was
     * picked, or before version 6). When the finding is saved with a damage type this photo's stamp does not show, the stamp's damage
     * section (its last part) is drawn again with it; nothing else of the stamp changes.
     */
    @ColumnInfo(name = "stamp_damage_id") val stampDamageId: String? = null,
    /**
     * Where the stamp's text before its damage section ends, in pixels from the photo's left edge (S4.8b, version 6): the damage
     * section starts here. NULL for photos stamped before version 6.
     */
    @ColumnInfo(name = "stamp_end_px") val stampEndPx: Int? = null,
    /** The stamp's font size in pixels (S4.8b, version 6); NULL for photos stamped before version 6. */
    @ColumnInfo(name = "stamp_font_px") val stampFontPx: Int? = null,
)

/** A small key/value setting (4.4, version 4). Stage 2 has one key, [PHOTO_FOLDER]. */
@Entity(tableName = "app_setting")
data class AppSetting(
    @PrimaryKey val key: String,
    val value: String,
) {
    companion object {
        /** The picked photo folder's tree URI string (4.12): the only URI the database stores. */
        const val PHOTO_FOLDER = "photo_folder"

        /** The picked backup folder's tree URI string ([DbBackup]); no row means the backup copy is off. */
        const val BACKUP_FOLDER = "backup_folder"
    }
}

/**
 * One person in the phone book (designs/stage-3-phone-book.md 4.4, version 5). Every text field is stored as cleaned (4.2);
 * an optional field with nothing in it is NULL, never an empty string. [nameKey] is `Text.key(name)`, stored so the list can
 * be sorted by the database and `DataCheck` can check it. [internal] is 1 for Internal, 0 for External; it is never unset.
 */
@Entity(tableName = "person", indices = [Index("name_key")])
data class Person(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "name_key") val nameKey: String,
    @ColumnInfo(name = "job_title") val jobTitle: String?,
    val does: String?,
    val phone: String?,
    val email: String?,
    val internal: Boolean,
    /** Epoch ms UTC, from the Repository's clock. */
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** 1 when the Text button opens a WhatsApp chat instead of the phone's texts (version 7); 0 by default. */
    @ColumnInfo(name = "whatsapp", defaultValue = "0") val whatsapp: Boolean = false,
)

/**
 * "Who does what" (4.4, 4.5): one person linked to one ACTION value. [position] is 0..n-1 within the action, in the order
 * linked; [isDefault] is 1 on exactly one link of every action that has links. The Repository keeps both; `DataCheck` reads them.
 */
@Entity(
    tableName = "action_contractor",
    primaryKeys = ["action_value_id", "person_id"],
    foreignKeys = [
        ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["action_value_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Person::class, parentColumns = ["id"], childColumns = ["person_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("person_id")],
)
data class ActionContractor(
    @ColumnInfo(name = "action_value_id") val actionValueId: String,
    @ColumnInfo(name = "person_id") val personId: String,
    val position: Int,
    @ColumnInfo(name = "is_default") val isDefault: Boolean,
)

/**
 * Fast mode: which step an area list is on and whether it is switched on (version 10, stage 6 design 4.2). [step] is `INTERIOR`, `WHEELS`
 * or `PANELS`, or null for a list on no step; a list with no row is also on no step.
 */
@Entity(
    tableName = "fast_list_step",
    foreignKeys = [ForeignKey(entity = TagList::class, parentColumns = ["id"], childColumns = ["list_id"], onDelete = ForeignKey.CASCADE)],
)
data class FastListStepRow(
    @PrimaryKey @ColumnInfo(name = "list_id") val listId: String,
    val step: String?,
    @ColumnInfo(defaultValue = "1") val on: Boolean = true,
)

/** Fast mode: a damage or action value fits a step (version 10). A value with no rows fits no step. */
@Entity(
    tableName = "fast_value_fit",
    primaryKeys = ["value_id", "step"],
    foreignKeys = [ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["value_id"], onDelete = ForeignKey.CASCADE)],
)
data class FastValueFit(
    @ColumnInfo(name = "value_id") val valueId: String,
    val step: String,
)

/** Fast mode: a step of an inspection was checked and had nothing found (version 10). [checkedAt] is epoch millis UTC. */
@Entity(
    tableName = "inspection_step_check",
    primaryKeys = ["inspection_id", "step"],
    foreignKeys = [ForeignKey(entity = Inspection::class, parentColumns = ["id"], childColumns = ["inspection_id"], onDelete = ForeignKey.CASCADE)],
)
data class InspectionStepCheck(
    @ColumnInfo(name = "inspection_id") val inspectionId: String,
    val step: String,
    @ColumnInfo(name = "checked_at") val checkedAt: Long,
)

/** Work sheet export (stage 7, version 11): which column group a damage type goes to, `POWERPOLISH` or `TOUCH_IN`. No row = body work. */
@Entity(
    tableName = "export_damage_group",
    foreignKeys = [ForeignKey(entity = TagValue::class, parentColumns = ["id"], childColumns = ["value_id"], onDelete = ForeignKey.CASCADE)],
)
data class ExportDamageGroup(
    @PrimaryKey @ColumnInfo(name = "value_id") val valueId: String,
    val grp: String,
)

/** Work sheet export (version 11): what an area list does on the sheet, `ALLOYS` or `OFF`. No row = by damage type. */
@Entity(
    tableName = "export_area_list",
    foreignKeys = [ForeignKey(entity = TagList::class, parentColumns = ["id"], childColumns = ["list_id"], onDelete = ForeignKey.CASCADE)],
)
data class ExportAreaList(
    @PrimaryKey @ColumnInfo(name = "list_id") val listId: String,
    val role: String,
)

/** Work sheet export (version 11): the row last exported for a car; [exportedAt] is epoch millis UTC, [rowHash] is `WorkSheet.hash`. */
@Entity(
    tableName = "export_mark",
    foreignKeys = [ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE)],
)
data class ExportMark(
    @PrimaryKey @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "exported_at") val exportedAt: Long,
    @ColumnInfo(name = "row_hash") val rowHash: String,
)
