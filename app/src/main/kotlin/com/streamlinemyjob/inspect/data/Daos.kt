package com.streamlinemyjob.inspect.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

// DAOs over the 4.11 tables. Only the Repository, SeedLoader and DataCheck call them; the UI calls
// only the Repository (designs/stage-1-foundation.md 4.12).

@Dao
interface VehicleDao {
    @Insert fun insert(vehicle: Vehicle)
    @Update fun update(vehicle: Vehicle)
    @Query("DELETE FROM vehicle WHERE id = :id") fun delete(id: String): Int
    @Query("SELECT * FROM vehicle WHERE id = :id") fun get(id: String): Vehicle?
    @Query("SELECT * FROM vehicle ORDER BY id") fun all(): List<Vehicle>
}

@Dao
interface WorkSheetDao {
    @Query("SELECT * FROM export_damage_group ORDER BY value_id") fun damageGroups(): List<ExportDamageGroup>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putDamageGroup(row: ExportDamageGroup)
    @Query("DELETE FROM export_damage_group WHERE value_id = :valueId") fun deleteDamageGroup(valueId: String)
    @Query("SELECT * FROM export_area_list ORDER BY list_id") fun areaLists(): List<ExportAreaList>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putAreaList(row: ExportAreaList)
    @Query("DELETE FROM export_area_list WHERE list_id = :listId") fun deleteAreaList(listId: String)
    @Query("SELECT * FROM export_mark ORDER BY vehicle_id") fun marks(): List<ExportMark>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putMark(row: ExportMark)
}

@Dao
interface VehicleNoteDao {
    @Insert fun insert(note: VehicleNote)
    @Update fun update(note: VehicleNote)
    @Insert fun insertEdit(edit: VehicleNoteEdit)
    @Query("SELECT * FROM vehicle_note WHERE id = :id") fun get(id: String): VehicleNote?
    @Query("SELECT * FROM vehicle_note_edit WHERE note_id = :noteId ORDER BY replaced_at DESC, id DESC") fun editsOf(noteId: String): List<VehicleNoteEdit>
    @Query("SELECT * FROM vehicle_note_edit ORDER BY id") fun allEdits(): List<VehicleNoteEdit>
    @Query("DELETE FROM vehicle_note WHERE id = :id") fun delete(id: String): Int
    @Query("SELECT * FROM vehicle_note WHERE vehicle_id = :vehicleId ORDER BY COALESCE(updated_at, created_at) DESC, id DESC") fun forVehicle(vehicleId: String): List<VehicleNote>
    @Query("SELECT * FROM vehicle_note ORDER BY id") fun all(): List<VehicleNote>
}

@Dao
interface InspectionDao {
    @Insert fun insert(inspection: Inspection)
    @Update fun update(inspection: Inspection)
    @Query("DELETE FROM inspection WHERE id = :id") fun delete(id: String): Int
    @Query("SELECT * FROM inspection WHERE id = :id") fun get(id: String): Inspection?
    @Query("SELECT * FROM inspection WHERE vehicle_id = :vehicleId") fun forVehicle(vehicleId: String): List<Inspection>
    @Query("SELECT COUNT(*) FROM inspection WHERE vehicle_id = :vehicleId") fun countForVehicle(vehicleId: String): Int
    @Query("SELECT * FROM inspection ORDER BY id") fun all(): List<Inspection>
}

@Dao
interface TagDao {
    @Insert fun insertList(list: TagList)
    @Insert fun insertValue(value: TagValue)
    @Update fun updateList(list: TagList)
    @Update fun updateValue(value: TagValue)
    @Query("SELECT COUNT(*) FROM tag_list") fun listCount(): Int
    @Query("SELECT * FROM tag_list WHERE id = :id") fun getList(id: String): TagList?
    @Query("SELECT * FROM tag_value WHERE id = :id") fun getValue(id: String): TagValue?
    @Query("SELECT * FROM tag_value WHERE list_id = :listId") fun valuesOf(listId: String): List<TagValue>
    @Query("SELECT * FROM tag_list ORDER BY id") fun allLists(): List<TagList>
    @Query("SELECT * FROM tag_value ORDER BY id") fun allValues(): List<TagValue>
}

@Dao
interface FindingDao {
    @Insert fun insert(finding: Finding)
    @Update fun update(finding: Finding)
    @Query("DELETE FROM finding WHERE id = :id") fun delete(id: String): Int
    @Query("SELECT * FROM finding WHERE id = :id") fun get(id: String): Finding?
    @Query("SELECT * FROM finding WHERE inspection_id = :inspectionId") fun forInspection(inspectionId: String): List<Finding>
    @Query(
        "SELECT COUNT(*) FROM finding WHERE inspection_id IN (SELECT id FROM inspection WHERE vehicle_id = :vehicleId)",
    )
    fun countForVehicle(vehicleId: String): Int
    @Query("SELECT * FROM finding ORDER BY id") fun all(): List<Finding>
    /** Findings whose `no_action` is neither 0 nor 1 (`IC_ACTION_STATE`, 4.14); a Boolean column cannot show it. */
    @Query("SELECT id FROM finding WHERE no_action NOT IN (0, 1) ORDER BY id") fun badActionState(): List<String>
}

@Dao
interface RegionLinkDao {
    @Insert fun insert(link: RegionLink)
    @Query("SELECT * FROM region_link ORDER BY drawing_id, region_id") fun all(): List<RegionLink>
    @Query("SELECT * FROM region_link WHERE drawing_id = :drawingId AND region_id = :regionId")
    fun get(drawingId: String, regionId: String): RegionLink?
    @Query("UPDATE region_link SET value_id = :valueId WHERE drawing_id = :drawingId AND region_id = :regionId")
    fun setValue(drawingId: String, regionId: String, valueId: String?)
    /** Findings whose dot columns are not all NULL or all set (`IC_DOT`, 4.14); an entity cannot show a half-set dot. */
    @Query("SELECT id FROM finding WHERE (dot_x IS NULL) + (dot_y IS NULL) + (dot_drawing IS NULL) IN (1, 2) ORDER BY id")
    fun halfDots(): List<String>
}

/** The photo table (designs/stage-2-camera.md 4.4, 4.5). Only the Repository, DataCheck and the test snapshot call it. */
/** One row of [PhotoDao.countsForInspection]. */
data class FindingPhotoCount(val findingId: String, val n: Int)

@Dao
interface PhotoDao {
    @Insert fun insert(photo: Photo)
    @androidx.room.Update fun update(photo: Photo)
    @Query("SELECT * FROM photo WHERE id = :id") fun get(id: String): Photo?
    @Query("SELECT * FROM photo ORDER BY id") fun all(): List<Photo>
    @Query("SELECT * FROM photo WHERE finding_id = :findingId ORDER BY position, id") fun forFinding(findingId: String): List<Photo>
    /** Every photo of an inspection's findings, in the order the findings were made, then the photos' own order (stage 7 4.8). */
    @Query("SELECT p.* FROM photo p JOIN finding f ON f.id = p.finding_id WHERE f.inspection_id = :inspectionId ORDER BY f.created_at, f.id, p.position, p.id")
    fun forInspection(inspectionId: String): List<Photo>
    @Query("SELECT COUNT(*) FROM photo WHERE finding_id = :findingId") fun countForFinding(findingId: String): Int
    /** The number of photos of each finding of an inspection that has any (4.7, `finding-photos`). */
    @Query(
        "SELECT finding_id AS findingId, COUNT(*) AS n FROM photo WHERE finding_id IN " +
            "(SELECT id FROM finding WHERE inspection_id = :inspectionId) GROUP BY finding_id",
    )
    fun countsForInspection(inspectionId: String): List<FindingPhotoCount>

    @Query("SELECT COUNT(*) FROM photo WHERE rel_path = :relPath") fun countWithPath(relPath: String): Int
    @Query("DELETE FROM photo WHERE id = :id") fun delete(id: String): Int

    /** Moves [id] to [to] and shifts the ones in between (4.5): one of the two shifts, then [setPosition]. */
    @Query("UPDATE photo SET position = position - 1 WHERE finding_id = :findingId AND position > :from AND position <= :to")
    fun shiftDown(findingId: String, from: Int, to: Int)

    @Query("UPDATE photo SET position = position + 1 WHERE finding_id = :findingId AND position >= :to AND position < :from")
    fun shiftUp(findingId: String, from: Int, to: Int)

    @Query("UPDATE photo SET position = :position WHERE id = :id") fun setPosition(id: String, position: Int)

    /** Closes the gap a deleted photo left (4.5). */
    @Query("UPDATE photo SET position = position - 1 WHERE finding_id = :findingId AND position > :deleted")
    fun closeGap(findingId: String, deleted: Int)

    @Query("SELECT rel_path FROM photo WHERE finding_id = :findingId ORDER BY rel_path")
    fun pathsOfFinding(findingId: String): List<String>

    @Query(
        "SELECT rel_path FROM photo WHERE finding_id IN (SELECT id FROM finding WHERE inspection_id = :inspectionId) ORDER BY rel_path",
    )
    fun pathsOfInspection(inspectionId: String): List<String>

    @Query(
        "SELECT rel_path FROM photo WHERE finding_id IN (SELECT id FROM finding WHERE inspection_id IN " +
            "(SELECT id FROM inspection WHERE vehicle_id = :vehicleId)) ORDER BY rel_path",
    )
    fun pathsOfVehicle(vehicleId: String): List<String>

    @Query(
        "SELECT COUNT(*) FROM photo WHERE finding_id IN (SELECT id FROM finding WHERE inspection_id IN " +
            "(SELECT id FROM inspection WHERE vehicle_id = :vehicleId))",
    )
    fun countForVehicle(vehicleId: String): Int

    @Query("SELECT COUNT(*) FROM photo WHERE finding_id IN (SELECT id FROM finding WHERE inspection_id = :inspectionId)")
    fun countForInspection(inspectionId: String): Int

    /** Photos whose `reduced` is neither 0 nor 1 (`IC_PHOTO_FIELDS`, 4.6); a Boolean column cannot show it. */
    @Query("SELECT id FROM photo WHERE reduced NOT IN (0, 1) ORDER BY id") fun badReduced(): List<String>
}

@Dao
interface AppSettingDao {
    @Query("SELECT value FROM app_setting WHERE `key` = :key") fun get(key: String): String?
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) fun set(setting: AppSetting)
    @Query("DELETE FROM app_setting WHERE `key` = :key") fun delete(key: String)
    @Query("SELECT * FROM app_setting ORDER BY `key`") fun all(): List<AppSetting>
}

/** The person table (designs/stage-3-phone-book.md 4.4, 4.5). Only the Repository, DataCheck and the test snapshot call it. */
@Dao
interface PersonDao {
    @Insert fun insert(person: Person)
    @Update fun update(person: Person)
    @Query("DELETE FROM person WHERE id = :id") fun delete(id: String): Int
    @Query("SELECT * FROM person WHERE id = :id") fun get(id: String): Person?
    @Query("SELECT * FROM person ORDER BY id") fun all(): List<Person>
    @Query("SELECT * FROM person WHERE name_key = :nameKey ORDER BY id") fun withNameKey(nameKey: String): List<Person>

    /** People whose `internal` is neither 0 nor 1 (`IC_PERSON_FIELDS`); a Boolean column cannot show it. */
    @Query("SELECT id FROM person WHERE internal NOT IN (0, 1) ORDER BY id") fun badInternal(): List<String>
}

/** The action_contractor table (4.4, 4.5). */
@Dao
interface ContractorDao {
    @Insert fun insert(link: ActionContractor)
    @Query("SELECT * FROM action_contractor ORDER BY action_value_id, person_id") fun all(): List<ActionContractor>
    @Query("SELECT * FROM action_contractor WHERE action_value_id = :actionId ORDER BY position, person_id") fun forAction(actionId: String): List<ActionContractor>
    @Query("SELECT * FROM action_contractor WHERE person_id = :personId ORDER BY action_value_id") fun forPerson(personId: String): List<ActionContractor>
    @Query("SELECT * FROM action_contractor WHERE action_value_id = :actionId AND person_id = :personId")
    fun get(actionId: String, personId: String): ActionContractor?
    @Query("DELETE FROM action_contractor WHERE action_value_id = :actionId AND person_id = :personId")
    fun delete(actionId: String, personId: String): Int
    @Query("UPDATE action_contractor SET position = :position WHERE action_value_id = :actionId AND person_id = :personId")
    fun setPosition(actionId: String, personId: String, position: Int)
    @Query("UPDATE action_contractor SET is_default = :isDefault WHERE action_value_id = :actionId AND person_id = :personId")
    fun setDefault(actionId: String, personId: String, isDefault: Boolean)
    @Query("UPDATE action_contractor SET is_default = 0 WHERE action_value_id = :actionId") fun clearDefault(actionId: String)

    /** Links whose `is_default` is neither 0 nor 1 (`IC_CONTRACTOR_DEFAULT`). */
    @Query("SELECT action_value_id || '/' || person_id FROM action_contractor WHERE is_default NOT IN (0, 1) ORDER BY 1")
    fun badDefault(): List<String>
}

@Dao
interface InspectionTypeDao {
    @Insert fun insert(type: InspectionType)
    @Query("SELECT * FROM inspection_type ORDER BY position, name_key") fun all(): List<InspectionType>
    @Query("SELECT * FROM inspection_type WHERE id = :id") fun get(id: String): InspectionType?
    @Query("UPDATE inspection_type SET hidden = :hidden WHERE id = :id") fun setHidden(id: String, hidden: Boolean): Int
}

@Dao
interface FastModeDao {
    @Query("SELECT * FROM fast_list_step ORDER BY list_id") fun listSteps(): List<FastListStepRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putListStep(row: FastListStepRow)
    @Query("SELECT * FROM fast_value_fit ORDER BY value_id, step") fun fits(): List<FastValueFit>
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun putFit(fit: FastValueFit)
    @Query("DELETE FROM fast_value_fit WHERE value_id = :valueId AND step = :step") fun deleteFit(valueId: String, step: String)
    @Query("SELECT * FROM inspection_step_check WHERE inspection_id = :inspectionId ORDER BY step") fun checks(inspectionId: String): List<InspectionStepCheck>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putCheck(check: InspectionStepCheck)
    @Query("DELETE FROM inspection_step_check WHERE inspection_id = :inspectionId AND step = :step") fun deleteCheck(inspectionId: String, step: String)
}
