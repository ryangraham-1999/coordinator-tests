package com.streamlinemyjob.inspect.data

import com.streamlinemyjob.inspect.core.ActionChoice
import com.streamlinemyjob.inspect.core.AlloyFinish
import com.streamlinemyjob.inspect.core.WorkSheetText
import com.streamlinemyjob.inspect.core.AreaRole
import com.streamlinemyjob.inspect.core.DamageGroup
import com.streamlinemyjob.inspect.core.SheetCar
import com.streamlinemyjob.inspect.core.SheetFinding
import com.streamlinemyjob.inspect.core.WorkSheet
import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.core.Dates
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.FastList
import com.streamlinemyjob.inspect.core.FastListStep
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.FastValue
import com.streamlinemyjob.inspect.core.Drawing
import com.streamlinemyjob.inspect.core.FindingText
import com.streamlinemyjob.inspect.core.FindingView
import com.streamlinemyjob.inspect.core.Hit
import com.streamlinemyjob.inspect.core.Mileage
import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.core.PeopleCsv
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.core.Reg
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.Text
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.photo.PhotoFolder
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/**
 * The one class over the DAOs (designs/stage-1-foundation.md 4.12): vehicles, inspections and
 * findings. Every write validates first and returns [Ok] or [Refused]; a refused write changes
 * nothing. Every write, its checks included, runs in one transaction. Times come from [clock]. List
 * editing (4.13) and `offeredValues` are below the findings.
 *
 * [drawing] is the bundled drawing (4.20): taps, dots and region links (4.24) need it; a repository made
 * without one refuses to touch them (throws) because every dot is resolved against a drawing.
 *
 * [folder] is the photo folder (designs/stage-2-camera.md 4.5, 4.12): photo calls need it, and the deletes of a finding, an
 * inspection and a vehicle remove the files of the photos that go with them. A repository made without one refuses
 * `addPhoto` with `PHOTO_FOLDER_NOT_SET` and has no file to remove.
 *
 * Calls block: the UI calls them off the main thread.
 */
class Repository(
    private val db: AppDatabase,
    private val clock: Clock,
    private val drawing: Drawing? = null,
    private val folder: PhotoFolder? = null,
    /** `filesDir/theme/`, where the logo file lives (stage 4 design 4.3, 4.5); `resetTheme` empties it. Null in tests that have no files. */
    private val logoDir: java.io.File? = null,
    /** Called after every theme write with the theme as stored (`ThemeState.set`, 4.5), so every screen changes at once. */
    private val onTheme: (ThemeSettings) -> Unit = {},
) {
    private val vehicles = db.vehicleDao()
    private val inspections = db.inspectionDao()
    private val tags = db.tagDao()
    private val findings = db.findingDao()
    private val links = db.regionLinkDao()
    private val photos = db.photoDao()
    private val settings = db.appSettingDao()
    private val persons = db.personDao()
    private val contractors = db.contractorDao()
    private val vehicleNotes = db.vehicleNoteDao()
    private val types = db.inspectionTypeDao()
    private val fast = db.fastModeDao()
    private val sheet = db.workSheetDao()

    private fun newId(): String = UUID.randomUUID().toString()

    private fun <T> write(block: () -> Result<T>): Result<T> = db.runInTransaction<Result<T>> { block() }

    /**
     * As [write] for a delete that takes photos with it (4.5): [paths] reads, in the same transaction, the `rel_path`s of the photos
     * that will go; after the commit, and only if it was made, their files are deleted. A file that is already gone is not an error,
     * and a file that cannot be deleted stays behind as an unknown file (harmless; the storage report counts it).
     */
    private fun <T> writeRemovingFiles(paths: () -> List<String>, block: () -> Result<T>): Result<T> {
        var gone: List<String> = emptyList()
        val result = db.runInTransaction<Result<T>> {
            gone = paths()
            block()
        }
        if (result is Ok) removeFiles(gone)
        return result
    }

    private fun removeFiles(relPaths: List<String>) {
        val f = folder ?: return
        for (path in relPaths) {
            try {
                f.delete(path)
            } catch (e: java.io.IOException) {
                // The row is already gone; a file left behind is an unknown file, never a row without a file (4.5).
            }
        }
    }

    // ---- Vehicles ----

    /** 4.8 rules; `REG_TAKEN` carries the existing vehicle's id as its detail. */
    fun addVehicle(rawReg: String): Result<String> = write {
        when (val reg = Reg.checkNew(rawReg, vehicles.all().associate { it.regKey to it.id })) {
            is Reg.Refused -> refused(reg)
            is Reg.Ok -> {
                val id = newId()
                vehicles.insert(Vehicle(id, reg.display, reg.key, clock.millis()))
                Ok(id)
            }
        }
    }

    /** As [addVehicle]; a key equal to the vehicle's own current key is fine (changing only spacing). */
    fun renameVehicle(id: String, rawReg: String): Result<String> = write {
        val vehicle = vehicles.get(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        val others = vehicles.all().filter { it.id != id }.associate { it.regKey to it.id }
        when (val reg = Reg.checkNew(rawReg, others)) {
            is Reg.Refused -> refused(reg)
            is Reg.Ok -> {
                vehicles.update(vehicle.copy(regDisplay = reg.display, regKey = reg.key))
                Ok(id)
            }
        }
    }

    /** Deletes the vehicle; its inspections and findings go with it (foreign key cascade). */
    fun deleteVehicle(id: String): Result<String> = writeRemovingFiles({ photos.pathsOfVehicle(id) }) {
        if (vehicles.delete(id) == 0) Refused(RepoCodes.NOT_FOUND, id) else Ok(id)
    }

    /** Deletes several vehicles in one go (Cars list selection); each goes with its inspections, findings and photos. Ones already gone are skipped. */
    fun deleteVehicles(ids: Collection<String>): Result<Int> = writeRemovingFiles({ ids.flatMap { photos.pathsOfVehicle(it) } }) {
        Ok(ids.count { vehicles.delete(it) > 0 })
    }

    /** What [deleteVehicles] would remove: the sums of [countsForVehicle]. */
    fun countsForVehicles(ids: Collection<String>): VehicleCounts {
        val all = ids.map { countsForVehicle(it) }
        return VehicleCounts(all.sumOf { it.inspections }, all.sumOf { it.findings }, all.sumOf { it.photos })
    }

    /** What [deleteVehicle] would remove, for the screen to show first. */
    fun countsForVehicle(id: String): VehicleCounts =
        VehicleCounts(inspections.countForVehicle(id), findings.countForVehicle(id), photos.countForVehicle(id))

    /** What [deleteInspection] would remove (4.5): the findings and the photos on them. */
    fun countsForInspection(id: String): InspectionCounts =
        InspectionCounts(findings.forInspection(id).size, photos.countForInspection(id))

    fun vehicle(id: String): Vehicle? = vehicles.get(id)

    /** The vehicle's notes, newest first. */
    fun notesForVehicle(vehicleId: String): List<VehicleNote> = vehicleNotes.forVehicle(vehicleId)

    /** Adds a note to the vehicle, stamped with the clock's time now. Empty (after cleaning) or over the note limit is refused. */
    fun addVehicleNote(vehicleId: String, rawText: String): Result<String> = write {
        if (vehicles.get(vehicleId) == null) return@write Refused(RepoCodes.NOT_FOUND, vehicleId)
        val note = com.streamlinemyjob.inspect.core.Text.checkNote(rawText)
        val text = note.cleaned ?: return@write Refused(RepoCodes.NOTE_EMPTY, "")
        note.problem?.let { return@write Refused(it.code, it.detail) }
        val id = newId()
        vehicleNotes.insert(VehicleNote(id, vehicleId, text, clock.millis()))
        Ok(id)
    }

    /**
     * Changes a note's text. The time shown becomes now; the earlier text is kept in `vehicle_note_edit`. The same text again changes nothing.
     */
    fun editVehicleNote(id: String, rawText: String): Result<String> = write {
        val old = vehicleNotes.get(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        val note = com.streamlinemyjob.inspect.core.Text.checkNote(rawText)
        val text = note.cleaned ?: return@write Refused(RepoCodes.NOTE_EMPTY, "")
        note.problem?.let { return@write Refused(it.code, it.detail) }
        if (text == old.text) return@write Ok(id)
        val now = clock.millis()
        vehicleNotes.insertEdit(VehicleNoteEdit(newId(), id, old.text, old.shownAt, now))
        vehicleNotes.update(old.copy(text = text, updatedAt = now))
        Ok(id)
    }

    /** The earlier versions of a note, newest first (stored, not yet shown anywhere). */
    fun editsOfVehicleNote(id: String): List<VehicleNoteEdit> = vehicleNotes.editsOf(id)

    fun deleteVehicleNote(id: String): Result<String> = write {
        if (vehicleNotes.delete(id) == 0) Refused(RepoCodes.NOT_FOUND, id) else Ok(id)
    }

    /**
     * 4.8 search: vehicles whose reg key contains the query's key (empty matches all; a bad
     * character matches none). Sorted by latest inspection date, newest first; then vehicles with
     * no inspection by `created_at`, newest first; ties by reg key.
     */
    fun searchVehicles(query: String): List<Vehicle> {
        val key = Reg.searchKey(query) ?: return emptyList()
        val latest = inspections.all().groupBy { it.vehicleId }.mapValues { (_, list) -> list.maxOf { it.date } }
        val (inspected, never) = vehicles.all().filter { it.regKey.contains(key) }.partition { it.id in latest }
        return inspected.sortedWith(compareByDescending<Vehicle> { latest.getValue(it.id) }.thenBy { it.regKey }) +
            never.sortedWith(compareByDescending<Vehicle> { it.createdAt }.thenBy { it.regKey })
    }

    // ---- Inspections ----

    /**
     * 4.9 rules. A mileage lower than the previous inspection's is `MILEAGE_LOWER_UNCONFIRMED`
     * (detail `<mileage> <yyyy-mm-dd>` of the previous one) unless [confirmedLower]; then it is saved
     * and the warning comes back as data on [Ok].
     */
    fun addInspection(vehicleId: String, rawDate: String, rawMileage: String, confirmedLower: Boolean = false, typeId: String? = null): Result<String> = write {
        if (vehicles.get(vehicleId) == null) return@write Refused(RepoCodes.NOT_FOUND, vehicleId)
        if (typeId != null && types.get(typeId) == null) return@write Refused(RepoCodes.NOT_FOUND, typeId)
        val createdAt = clock.millis()
        checkInspection(vehicleId, rawDate, rawMileage, createdAt, null, confirmedLower) { date, mileage, warning ->
            val id = newId()
            inspections.insert(Inspection(id, vehicleId, Dates.toStored(date), mileage, createdAt, typeId))
            Ok(id, warning)
        }
    }

    /** As [addInspection], for an existing inspection; its own `created_at` places it among the others. */
    fun editInspection(id: String, rawDate: String, rawMileage: String, confirmedLower: Boolean = false, typeId: String? = null): Result<String> = write {
        val old = inspections.get(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (typeId != null && types.get(typeId) == null) return@write Refused(RepoCodes.NOT_FOUND, typeId)
        checkInspection(old.vehicleId, rawDate, rawMileage, old.createdAt, id, confirmedLower) { date, mileage, warning ->
            inspections.update(old.copy(date = Dates.toStored(date), mileage = mileage, typeId = typeId))
            Ok(id, warning)
        }
    }

    private inline fun checkInspection(
        vehicleId: String, rawDate: String, rawMileage: String, createdAt: Long, excludingId: String?,
        confirmedLower: Boolean, save: (LocalDate, Int, Warning?) -> Result<String>,
    ): Result<String> {
        val date = when (val d = Dates.parse(rawDate, LocalDate.now(clock))) {
            is Dates.Refused -> return Refused(d.problem.code, d.problem.detail)
            is Dates.Ok -> d.date
        }
        val mileage = when (val m = Mileage.parse(rawMileage)) {
            is Mileage.Refused -> return Refused(m.problem.code, m.problem.detail)
            is Mileage.Ok -> m.miles
        }
        val previous = previousMileage(vehicleId, date, createdAt, excludingId)
        val warning = previous?.takeIf { mileage < it.mileage }
        if (warning != null && !confirmedLower) {
            return Refused(RepoCodes.MILEAGE_LOWER_UNCONFIRMED, "${warning.mileage} ${Dates.toStored(warning.date)}")
        }
        return save(date, mileage, warning)
    }

    /**
     * The vehicle's previous inspection (4.9): the latest by (date, created time) strictly before
     * ([date], [createdAt]), leaving out [excludingInspectionId]. Null when there is none.
     */
    fun previousMileage(vehicleId: String, date: LocalDate, createdAt: Long, excludingInspectionId: String?): PreviousMileage? {
        val stored = Dates.toStored(date)
        return inspections.forVehicle(vehicleId)
            .filter { it.id != excludingInspectionId }
            .filter { it.date < stored || (it.date == stored && it.createdAt < createdAt) }
            .maxWithOrNull(compareBy<Inspection> { it.date }.thenBy { it.createdAt })
            ?.let { PreviousMileage(it.mileage, Dates.fromStored(it.date)) }
    }

    /** Deletes the inspection; its findings go with it (foreign key cascade). */
    fun deleteInspection(id: String): Result<String> = writeRemovingFiles({ photos.pathsOfInspection(id) }) {
        if (inspections.delete(id) == 0) Refused(RepoCodes.NOT_FOUND, id) else Ok(id)
    }

    fun inspection(id: String): Inspection? = inspections.get(id)

    // ---- Inspection types (version 8): only added and hidden, never renamed or deleted ----

    /** Every type in order, hidden ones included (Settings shows them all; the inspection form offers the visible ones). */
    fun inspectionTypes(): List<InspectionType> = types.all()

    /** The name of an inspection's type, or null when none was chosen. */
    fun inspectionTypeName(typeId: String?): String? = typeId?.let { types.get(it)?.name }

    /** Adds a type at the end. The same name as a hidden type shows that one again (`Ok(id, restored = true)`); as a visible one is `NAME_TAKEN`. */
    fun addInspectionType(rawName: String): Result<String> = write {
        val name = Text.checkName(rawName)
        name.problems.firstOrNull()?.let { return@write Refused(it.code, it.detail) }
        val all = types.all()
        val same = all.firstOrNull { it.nameKey == name.key }
        when {
            same == null -> {
                val id = newId()
                types.insert(InspectionType(id, name.cleaned, name.key, (all.maxOfOrNull { it.position } ?: -1) + 1))
                Ok(id)
            }
            same.hidden -> {
                types.setHidden(same.id, false)
                Ok(same.id, restored = true)
            }
            else -> Refused(Codes.NAME_TAKEN, same.id)
        }
    }

    /** Hides or shows a type. Inspections already using a hidden type keep it. */
    fun setInspectionTypeHidden(id: String, hidden: Boolean): Result<String> = write {
        if (types.setHidden(id, hidden) == 0) Refused(RepoCodes.NOT_FOUND, id) else Ok(id)
    }

    // ---- Fast mode (version 10, stage 6 design 4.2) ----

    /** Everything fast mode's rules read ([FastMode]): lists, values, `fast_list_step` and `fast_value_fit`. */
    fun fastConfig(): FastConfig {
        val lists = tags.allLists()
        return FastConfig(
            lists = lists.map { FastList(it.id, it.role, it.name, it.position, it.removed) },
            values = lists.flatMap { l -> tags.valuesOf(l.id) }.map { FastValue(it.id, it.listId, it.name, it.position, it.removed) },
            listSteps = fast.listSteps().map { FastListStep(it.listId, FastStep.fromCode(it.step), it.on) },
            fits = fast.fits().mapNotNull { f -> FastStep.fromCode(f.step)?.let { f.valueId to it } }.toSet(),
        )
    }

    /** Puts an area list on a step ([step] null = on no step) keeping its switch; a new row starts switched on. `BAD_STEP` for any other code. */
    fun setFastListStep(listId: String, step: String?): Result<String> = write {
        if (step != null && FastStep.fromCode(step) == null) return@write Refused(RepoCodes.BAD_STEP, step)
        val list = tags.getList(listId) ?: return@write Refused(RepoCodes.NOT_FOUND, listId)
        if (list.role != Role.AREA) return@write Refused(RepoCodes.ROLE_MISMATCH, listId)
        val old = fast.listSteps().firstOrNull { it.listId == listId }
        fast.putListStep(FastListStepRow(listId, step, old?.on ?: true))
        Ok(listId)
    }

    /** Switches an area list on or off in fast mode (a list with no row gets one on no step). */
    fun setFastListOn(listId: String, on: Boolean): Result<String> = write {
        val list = tags.getList(listId) ?: return@write Refused(RepoCodes.NOT_FOUND, listId)
        if (list.role != Role.AREA) return@write Refused(RepoCodes.ROLE_MISMATCH, listId)
        val old = fast.listSteps().firstOrNull { it.listId == listId }
        fast.putListStep(FastListStepRow(listId, old?.step, on))
        Ok(listId)
    }

    /** Ticks or unticks a step for a damage or action value. `BAD_STEP` for any other code. */
    fun setFastValueFit(valueId: String, step: String, fits: Boolean): Result<String> = write {
        if (FastStep.fromCode(step) == null) return@write Refused(RepoCodes.BAD_STEP, step)
        val value = tags.getValue(valueId) ?: return@write Refused(RepoCodes.NOT_FOUND, valueId)
        if (tags.getList(value.listId)?.role == Role.AREA) return@write Refused(RepoCodes.ROLE_MISMATCH, valueId)
        if (fits) fast.putFit(FastValueFit(valueId, step)) else fast.deleteFit(valueId, step)
        Ok(valueId)
    }

    /**
     * The step each finding of an inspection belongs to (stage 6 design 4.4): the step its area's list is on, or null when that list is on no
     * step. Keyed by finding id.
     */
    fun fastStepsOfFindings(inspectionId: String): Map<String, FastStep?> {
        val config = fastConfig()
        val listOfValue = config.values.associate { it.id to it.listId }
        return findingsForInspection(inspectionId).associate { f ->
            f.id to listOfValue[f.areaValueId]?.let { FastMode.stepOfList(it, config) }
        }
    }

    /** The step the area list of [valueId] is on (stage 6 design 4.8: a tap on a car part), or null when the value is unknown or its list is on no step. */
    fun fastStepOfValue(valueId: String): FastStep? {
        val config = fastConfig()
        val listId = config.values.firstOrNull { it.id == valueId }?.listId ?: return null
        return FastMode.stepOfList(listId, config)
    }

    /** The steps of an inspection recorded as checked with nothing found. */
    fun checkedSteps(inspectionId: String): Set<FastStep> =
        fast.checks(inspectionId).mapNotNull { FastStep.fromCode(it.step) }.toSet()

    /** Records (or removes) "<step>: nothing found" on an inspection. `BAD_STEP` for any other code. */
    fun setStepChecked(inspectionId: String, step: String, checked: Boolean): Result<String> = write {
        if (FastStep.fromCode(step) == null) return@write Refused(RepoCodes.BAD_STEP, step)
        if (inspections.get(inspectionId) == null) return@write Refused(RepoCodes.NOT_FOUND, inspectionId)
        if (checked) fast.putCheck(InspectionStepCheck(inspectionId, step, clock.millis())) else fast.deleteCheck(inspectionId, step)
        Ok(inspectionId)
    }

    // ---- Work sheet export (stage 7 design 4.3, 4.5) ----

    /** The owner's work sheet settings, as the row builder reads them. A row with an unknown code is ignored. */
    fun workSheetRules(): WorkSheet.Rules = WorkSheet.Rules(
        sheet.damageGroups().mapNotNull { r -> DamageGroup.entries.firstOrNull { it.name == r.grp }?.let { r.valueId to it } }.toMap(),
        sheet.areaLists().mapNotNull { r -> AreaRole.entries.firstOrNull { it.name == r.role }?.let { r.listId to it } }.toMap(),
    )

    /** Puts a damage value in `POWERPOLISH` or `TOUCH_IN`; [group] null = body work (no row). `BAD_GROUP` for any other code, `ROLE_MISMATCH` for a value that is not a damage. */
    fun setExportDamageGroup(valueId: String, group: String?): Result<String> = write {
        if (group != null && DamageGroup.entries.none { it.name == group }) return@write Refused(RepoCodes.BAD_GROUP, group)
        val value = tags.getValue(valueId) ?: return@write Refused(RepoCodes.NOT_FOUND, valueId)
        if (tags.getList(value.listId)?.role != Role.DAMAGE) return@write Refused(RepoCodes.ROLE_MISMATCH, valueId)
        if (group == null) sheet.deleteDamageGroup(valueId) else sheet.putDamageGroup(ExportDamageGroup(valueId, group))
        Ok(valueId)
    }

    /** Sets what an area list does on the sheet: `ALLOYS` or `OFF`; [role] null = by damage type (no row). `BAD_ROLE` for any other code, `ROLE_MISMATCH` for a list that is not an area list. */
    fun setExportAreaRole(listId: String, role: String?): Result<String> = write {
        if (role != null && AreaRole.entries.none { it.name == role }) return@write Refused(RepoCodes.BAD_ROLE, role)
        val list = tags.getList(listId) ?: return@write Refused(RepoCodes.NOT_FOUND, listId)
        if (list.role != Role.AREA) return@write Refused(RepoCodes.ROLE_MISMATCH, listId)
        if (role == null) sheet.deleteAreaList(listId) else sheet.putAreaList(ExportAreaList(listId, role))
        Ok(listId)
    }

    /**
     * Sets a car's photo link (stage 7 4.8): only an `https://` address with no spaces is kept ([WorkSheet.checkLink]), else `BAD_LINK`. Null or blank text clears it.
     * A new link or none makes the car "changed since last export" on its own, because the link is column M of the row.
     */
    fun setPhotoLink(vehicleId: String, link: String?): Result<String> = write {
        val v = vehicles.get(vehicleId) ?: return@write Refused(RepoCodes.NOT_FOUND, vehicleId)
        val kept = if (link == null || link.isBlank()) null else WorkSheet.checkLink(link) ?: return@write Refused(RepoCodes.BAD_LINK, link)
        vehicles.update(v.copy(photoLink = kept))
        Ok(vehicleId)
    }

    /** Sets a car's alloy finish, `DC` or `SIL`; null clears it. `BAD_FINISH` for any other code. */
    fun setAlloyFinish(vehicleId: String, finish: String?): Result<String> = write {
        if (finish != null && AlloyFinish.entries.none { it.name == finish }) return@write Refused(RepoCodes.BAD_FINISH, finish)
        val v = vehicles.get(vehicleId) ?: return@write Refused(RepoCodes.NOT_FOUND, vehicleId)
        vehicles.update(v.copy(alloyFinish = finish))
        Ok(vehicleId)
    }

    /** The row last exported for each car, by vehicle id. */
    fun exportMarks(): Map<String, ExportMark> = sheet.marks().associateBy { it.vehicleId }

    /** Records that these rows were exported now: vehicle id to row hash. A car missing from the database is skipped. */
    fun markExported(hashes: Map<String, String>): Result<Int> = write {
        val now = clock.millis()
        var n = 0
        for ((id, hash) in hashes.entries.sortedBy { it.key }) {
            if (vehicles.get(id) == null) continue
            sheet.putMark(ExportMark(id, now, hash))
            n++
        }
        Ok(n)
    }

    /**
     * One car as the row builder reads it: its newest inspection (newest date, then newest `created_at`, then id) and that inspection's findings
     * in the order they were added. A fix's people are its default person's name (none for no fix, or a fix with no default). Null for an unknown car.
     */
    fun sheetCar(vehicleId: String): SheetCar? = db.runInTransaction<SheetCar?> {
        val v = vehicles.get(vehicleId) ?: return@runInTransaction null
        val newest = inspections.forVehicle(vehicleId).sortedWith(compareByDescending<Inspection> { it.date }.thenByDescending { it.createdAt }.thenByDescending { it.id }).firstOrNull()
        val values = tags.allValues().associateBy { it.id }
        val peopleById = persons.all().associateBy { it.id }
        val items = newest?.let { insp ->
            findings.forInspection(insp.id).sortedWith(compareBy<Finding> { it.createdAt }.thenBy { it.id }).map { f ->
                val area = values.getValue(f.areaValueId)
                val fixName = f.actionValueId?.let { values[it]?.name }
                val fixPeople = f.actionValueId?.let { a ->
                    contractors.forAction(a).filter { it.isDefault }.mapNotNull { peopleById[it.personId]?.name }
                } ?: emptyList()
                SheetFinding(area.listId, area.name, f.damageValueId, f.damageValueId?.let { values[it]?.name }, f.noAction, fixPeople, fixName)
            }
        } ?: emptyList()
        SheetCar(v.regKey, AlloyFinish.entries.firstOrNull { it.name == v.alloyFinish }, v.photoLink, items)
    }

    /**
     * The cars with at least one inspection, newest inspection first (then reg), each with the row it would export now and where it stands
     * (stage 7 design 4.6). [zone] turns the stored export time into the phone's date and time.
     */
    fun workSheetEntries(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<SheetEntry> = db.runInTransaction<List<SheetEntry>> {
        val rules = workSheetRules()
        val marks = sheet.marks().associateBy { it.vehicleId }
        vehicles.all().mapNotNull { v ->
            val newest = inspections.forVehicle(v.id).maxWithOrNull(compareBy<Inspection> { it.date }.thenBy { it.createdAt }.thenBy { it.id }) ?: return@mapNotNull null
            val row = WorkSheet.buildRow(sheetCar(v.id)!!, rules)
            val mark = marks[v.id]?.let { java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(it.exportedAt), zone) to it.rowHash }
            SheetEntry(v.id, v.regDisplay, newest.date, row, WorkSheetText.stateOf(row.hash, mark))
        }.sortedWith(compareByDescending<SheetEntry> { it.newestDate }.thenBy { it.row.regKey })
    }

    /** Every photo of the car's newest inspection (newest date, then newest `created_at`), in the order the findings were made. */
    fun photosForNewestInspection(vehicleId: String): List<Photo> = db.runInTransaction<List<Photo>> {
        val newest = inspections.forVehicle(vehicleId).maxWithOrNull(compareBy<Inspection> { it.date }.thenBy { it.createdAt }.thenBy { it.id })
        if (newest == null) emptyList() else photos.forInspection(newest.id)
    }

    /** The rows to export for [vehicleIds] as they are now, sorted by reg key, each with its vehicle id. A car without an inspection or unknown is skipped. */
    fun workSheetRowsFor(vehicleIds: Set<String>): List<Pair<String, com.streamlinemyjob.inspect.core.SheetRow>> = db.runInTransaction<List<Pair<String, com.streamlinemyjob.inspect.core.SheetRow>>> {
        val rules = workSheetRules()
        vehicleIds.mapNotNull { id ->
            if (inspections.countForVehicle(id) == 0) return@mapNotNull null
            sheetCar(id)?.let { id to WorkSheet.buildRow(it, rules) }
        }.sortedBy { it.second.regKey.uppercase(java.util.Locale.ROOT) }
    }

    /** A vehicle's inspections: newest date first, then newest `created_at`. */
    fun inspectionsForVehicle(vehicleId: String): List<Inspection> =
        inspections.forVehicle(vehicleId).sortedWith(
            compareByDescending<Inspection> { it.date }.thenByDescending { it.createdAt }.thenBy { it.id },
        )

    // ---- Findings ----

    /**
     * 4.12 (C3, C4): the area, damage and (if a `Value`) action values must be of their role
     * (`ROLE_MISMATCH area|damage|action`) and offered (`VALUE_REMOVED <id>`); the note follows 4.7;
     * a null [damageValueId] saves "damage not picked yet" (S4.8b: only "Take photo" saves one; Save still asks for a damage type);
     * another finding in the inspection on the same area value is `SAME_AREA_UNCONFIRMED <its id>`
     * unless [confirmedSameArea]. `NoAction` and `NotChosen` are stored as 4.29 says and never refused.
     * [dot] (4.24): null saves no dot; otherwise it must pass [DOT_BAD] and [DOT_AREA_MISMATCH] after the
     * rules above.
     */
    fun addFinding(
        inspectionId: String, areaValueId: String, damageValueId: String?, action: ActionChoice,
        rawNote: String?, confirmedSameArea: Boolean, dot: Dot? = null,
    ): Result<String> = write {
        if (inspections.get(inspectionId) == null) return@write Refused(RepoCodes.NOT_FOUND, inspectionId)
        checkFinding(null, inspectionId, areaValueId, damageValueId, action, rawNote, confirmedSameArea, dot) { note ->
            val id = newId()
            val now = clock.millis()
            findings.insert(
                Finding(
                    id, inspectionId, areaValueId, damageValueId, action.valueId(), action == ActionChoice.NoAction, note, now, now,
                    dot?.x, dot?.y, dot?.let { drawing().id },
                ),
            )
            clearNothingFound(inspectionId, areaValueId)
            Ok(id)
        }
    }

    /**
     * As [addFinding], for an existing finding, except each value may also be the finding's own
     * current value for that place even if that value is removed (4.13). Changing to a different
     * removed value is `VALUE_REMOVED`. [dot] is the dot the finding has after the edit (4.24): null removes
     * it, so a caller that keeps a finding's dot passes the finding's own dot back. If the area value and
     * the dot are both unchanged the dot is not checked again (the owner may have re-linked that region
     * since); if either changed, [addFinding]'s dot rules apply.
     */
    fun editFinding(
        id: String, areaValueId: String, damageValueId: String?, action: ActionChoice,
        rawNote: String?, confirmedSameArea: Boolean, dot: Dot? = null,
    ): Result<String> = write {
        val old = findings.get(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        checkFinding(old, old.inspectionId, areaValueId, damageValueId, action, rawNote, confirmedSameArea, dot) { note ->
            findings.update(
                old.copy(
                    areaValueId = areaValueId, damageValueId = damageValueId, actionValueId = action.valueId(),
                    noAction = action == ActionChoice.NoAction,
                    note = note, updatedAt = clock.millis(),
                    dotX = dot?.x, dotY = dot?.y, dotDrawing = dot?.let { d -> if (old.sameDot(d)) old.dotDrawing else drawing().id },
                ),
            )
            clearNothingFound(old.inspectionId, areaValueId)
            Ok(id)
        }
    }

    /** A finding whose area is on a fast mode step takes that step's "nothing found" note off the inspection (no note, nothing to do). */
    private fun clearNothingFound(inspectionId: String, areaValueId: String) {
        val config = fastConfig()
        val listId = config.values.firstOrNull { it.id == areaValueId }?.listId ?: return
        val step = FastMode.stepOfList(listId, config) ?: return
        fast.deleteCheck(inspectionId, step.code)
    }

    private inline fun checkFinding(
        old: Finding?, inspectionId: String, areaValueId: String, damageValueId: String?, action: ActionChoice,
        rawNote: String?, confirmedSameArea: Boolean, dot: Dot?, save: (String?) -> Result<String>,
    ): Result<String> {
        val slots = listOfNotNull(
            Triple(Role.AREA, areaValueId, old?.areaValueId),
            damageValueId?.let { Triple(Role.DAMAGE, it, old?.damageValueId) },
            action.valueId()?.let { Triple(Role.ACTION, it, old?.actionValueId) },
        )
        val resolved = slots.map { (role, valueId, current) ->
            val value = tags.getValue(valueId)
            val list = value?.let { tags.getList(it.listId) }
            if (value == null || list == null || list.role != role) {
                return Refused(RepoCodes.ROLE_MISMATCH, role.name.lowercase())
            }
            Triple(value, list, current)
        }
        for ((value, list, current) in resolved) {
            val offered = !value.removed && !list.removed
            if (!offered && value.id != current) return Refused(RepoCodes.VALUE_REMOVED, value.id)
        }
        val note = Text.checkNote(rawNote)
        note.problem?.let { return Refused(it.code, it.detail) }
        if (!confirmedSameArea && warnSameArea()) {
            val other = findings.forInspection(inspectionId)
                .filter { it.id != old?.id && it.areaValueId == areaValueId }
                .minWithOrNull(compareBy<Finding> { it.createdAt }.thenBy { it.id })
            if (other != null) return Refused(RepoCodes.SAME_AREA_UNCONFIRMED, other.id)
        }
        if (dot != null) checkDot(old, areaValueId, dot)?.let { return it }
        return save(note.cleaned)
    }

    /** 4.24's dot rules; null when the dot is fine. An unchanged area and dot on an edit are not checked again. */
    private fun checkDot(old: Finding?, areaValueId: String, dot: Dot): Refused? {
        if (old != null && old.areaValueId == areaValueId && old.sameDot(dot)) return null
        if (!dot.x.isFinite() || !dot.y.isFinite() || dot.x < 0.0 || dot.x > 1.0 || dot.y < 0.0 || dot.y > 1.0) {
            return Refused(RepoCodes.DOT_BAD, "${dot.x} ${dot.y}")
        }
        val tap = resolveTap(dot.x, dot.y)
        if (tap !is TapResult.Picked || tap.valueId != areaValueId) return Refused(RepoCodes.DOT_AREA_MISMATCH, tap.toString())
        return null
    }

    private fun Finding.sameDot(d: Dot): Boolean = dotX == d.x && dotY == d.y && dotDrawing == drawing().id

    private fun drawing(): Drawing = drawing ?: throw IllegalStateException("This Repository was made without a drawing")

    // ---- Taps and region links (4.24) ----

    /**
     * What a tap at the dot ([dotX], [dotY], fractions 0..1 of the drawing) does: [TapResult.Picked] when it
     * resolves to a region linked to an offered value, [TapResult.NotLinked], [TapResult.Removed] (the value,
     * or its list, is removed) or [TapResult.Outside] (no region). Points outside 0..1 or not finite are Outside.
     */
    fun resolveTap(dotX: Double, dotY: Double): TapResult = db.runInTransaction<TapResult> {
        val d = drawing()
        val region = (if (dotX.isFinite() && dotY.isFinite()) Hit.resolveDot(d, dotX, dotY) else null)
            ?: return@runInTransaction TapResult.Outside
        val valueId = links.get(d.id, region)?.valueId ?: return@runInTransaction TapResult.NotLinked(region)
        val value = tags.getValue(valueId)
        val list = value?.let { tags.getList(it.listId) }
        if (value == null || list == null || value.removed || list.removed) TapResult.Removed(region, valueId)
        else TapResult.Picked(region, valueId)
    }

    /**
     * The area as 4.17 writes it, `<list name>[ (removed)] › <area name>[ (removed)]`, for the finding editor's status line
     * (4.25), or null if there is no such value. Works for removed values too.
     */
    fun areaLabel(valueId: String): String? = db.runInTransaction<String?> {
        val value = tags.getValue(valueId) ?: return@runInTransaction null
        val list = tags.getList(value.listId) ?: return@runInTransaction null
        fun marked(name: String, removed: Boolean) = if (removed) name + FindingText.REMOVED else name
        marked(list.name, list.removed) + " › " + marked(value.name, value.removed)
    }

    /** Every region of the drawing with the value it picks, or null for not linked (4.24). */
    fun regionLinks(): Map<String, String?> {
        val d = drawing()
        return links.all().filter { it.drawingId == d.id }.associate { it.regionId to it.valueId }
    }

    /**
     * Links [regionId] to the area value [valueId] (4.24). Refused, changing nothing: `REGION_UNKNOWN` (not a region of the
     * drawing), `ROLE_MISMATCH area` (not a value of an area list), `VALUE_REMOVED` (the value or its list is removed).
     * Linking a region to the value it already has is `Ok` and changes nothing.
     */
    fun linkRegion(regionId: String, valueId: String): Result<String> = write {
        val d = drawing()
        if (d.regions.none { it.id == regionId }) return@write Refused(RepoCodes.REGION_UNKNOWN, regionId)
        val value = tags.getValue(valueId)
        val list = value?.let { tags.getList(it.listId) }
        if (value == null || list == null || list.role != Role.AREA) return@write Refused(RepoCodes.ROLE_MISMATCH, "area")
        if (value.removed || list.removed) return@write Refused(RepoCodes.VALUE_REMOVED, valueId)
        setLink(d.id, regionId, valueId)
        Ok(regionId)
    }

    /** Sets [regionId] to not linked (4.24): `REGION_UNKNOWN` as above; a region that is not linked stays so (`Ok`). */
    fun unlinkRegion(regionId: String): Result<String> = write {
        val d = drawing()
        if (d.regions.none { it.id == regionId }) return@write Refused(RepoCodes.REGION_UNKNOWN, regionId)
        setLink(d.id, regionId, null)
        Ok(regionId)
    }

    private fun setLink(drawingId: String, regionId: String, valueId: String?) {
        val row = links.get(drawingId, regionId)
        when {
            row == null -> links.insert(RegionLink(drawingId, regionId, valueId))
            row.valueId != valueId -> links.setValue(drawingId, regionId, valueId)
        }
    }

    private fun ActionChoice.valueId(): String? = (this as? ActionChoice.Value)?.valueId

    fun deleteFinding(id: String): Result<String> = writeRemovingFiles({ photos.pathsOfFinding(id) }) {
        if (findings.delete(id) == 0) Refused(RepoCodes.NOT_FOUND, id) else Ok(id)
    }

    fun finding(id: String): Finding? = findings.get(id)

    /**
     * Fast mode's same-area check (stage 6 design 4.6): the earliest finding of the inspection on [areaValueId], or null when there is none or the
     * same-area warning is switched off. The same rule `checkFinding` applies at Save.
     */
    fun sameAreaFinding(inspectionId: String, areaValueId: String): ResolvedFinding? = db.runInTransaction<ResolvedFinding?> {
        if (!warnSameArea()) return@runInTransaction null
        findingsForInspection(inspectionId).firstOrNull { it.areaValueId == areaValueId }?.let { ResolvedFinding(it, view(it)) }
    }

    /** An inspection's findings, by `created_at`. */
    fun findingsForInspection(inspectionId: String): List<Finding> =
        findings.forInspection(inspectionId).sortedWith(compareBy<Finding> { it.createdAt }.thenBy { it.id })

    // ---- Photos (stage 2 design 4.5) ----

    /**
     * 4.5: saves one photo on a finding. Refused, with the database and the folder as they were: `NOT_FOUND` (no such finding),
     * `PHOTO_LIMIT` (it has 20), `PHOTO_FOLDER_NOT_SET` (the folder is not ready), `PHOTO_BAD` (not a JPEG, empty, over
     * [Photos.MAX_BYTES], a long side outside 1..[Photos.LONG_SIDE], a short side under 1, or a quality outside
     * [Photos.MIN_QUALITY]..[Photos.START_QUALITY]), `PHOTO_WRITE` (the file could not be written, or the row could not be saved; no
     * file is left). The file is written and renamed before its row exists, so a crash between the two leaves an unknown file, never
     * a row without a file. `rel_path` is made by 4.12's rule from the vehicle's reg key, the inspection's date, the area's name and
     * the clock's time, and is made unique against the folder and the `photo` table.
     */
    fun addPhoto(
        findingId: String, jpeg: ByteArray, width: Int, height: Int, quality: Int, reduced: Boolean,
        stampEndPx: Int? = null, stampFontPx: Int? = null,
    ): Result<String> {
        val planned = db.runInTransaction<Any> {
            val finding = findings.get(findingId) ?: return@runInTransaction Refused(RepoCodes.NOT_FOUND, findingId)
            if (photos.countForFinding(findingId) >= Photos.MAX_PER_FINDING) {
                return@runInTransaction Refused(RepoCodes.PHOTO_LIMIT, findingId)
            }
            val f = folder
            if (f == null || !f.isReady()) return@runInTransaction Refused(RepoCodes.PHOTO_FOLDER_NOT_SET)
            val bad = photoBad(jpeg, width, height, quality)
            if (bad != null) return@runInTransaction Refused(RepoCodes.PHOTO_BAD, bad)
            val inspection = inspections.get(finding.inspectionId)!!
            val vehicle = vehicles.get(inspection.vehicleId)!!
            val area = tags.getValue(finding.areaValueId)!!
            val name = Photos.fileName(
                vehicle.regKey, Dates.fromStored(inspection.date), area.name, LocalTime.ofInstant(clock.instant(), clock.zone),
            ) { candidate ->
                val path = Photos.relPath(vehicle.regKey, candidate)
                photos.countWithPath(path) > 0 || f.exists(path)
            }
            Photos.relPath(vehicle.regKey, name)
        }
        if (planned is Refused) return planned
        val relPath = planned as String
        val f = folder!!
        try {
            f.write(relPath, jpeg)
        } catch (e: Exception) {
            removePart(f, relPath)
            return Refused(RepoCodes.PHOTO_WRITE, e.javaClass.simpleName)
        }
        val id = newId()
        return try {
            db.runInTransaction<Result<String>> {
                if (findings.get(findingId) == null) {
                    throw IllegalStateException("finding gone")
                }
                val finding = findings.get(findingId)!!
                photos.insert(
                    Photo(
                        id, findingId, photos.countForFinding(findingId), relPath, width, height, jpeg.size, quality, reduced, clock.millis(),
                        stampDamageId = finding.damageValueId, stampEndPx = stampEndPx, stampFontPx = stampFontPx,
                    ),
                )
                Ok(id)
            }
        } catch (e: Exception) {
            try {
                f.delete(relPath)
            } catch (ignored: java.io.IOException) {
                // The file stays as an unknown file; the refusal below still says the photo was not saved.
            }
            Refused(RepoCodes.PHOTO_WRITE, e.javaClass.simpleName)
        }
    }

    private fun removePart(f: PhotoFolder, relPath: String) {
        try {
            f.delete(relPath + PhotoFolder.PART)
        } catch (e: java.io.IOException) {
            // Nothing more can be done here; the sweep removes it on the next start (4.6).
        }
    }

    /** Why [jpeg] and its numbers are not a photo `addPhoto` accepts (4.5), or null. */
    private fun photoBad(jpeg: ByteArray, width: Int, height: Int, quality: Int): String? = when {
        jpeg.isEmpty() -> "empty"
        jpeg.size < 2 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte() -> "not a jpeg"
        jpeg.size > Photos.MAX_BYTES -> "over ${Photos.MAX_BYTES} bytes"
        minOf(width, height) < 1 -> "short side under 1"
        maxOf(width, height) !in 1..Photos.LONG_SIDE -> "long side outside 1..${Photos.LONG_SIDE}"
        quality !in Photos.MIN_QUALITY..Photos.START_QUALITY -> "quality outside ${Photos.MIN_QUALITY}..${Photos.START_QUALITY}"
        else -> null
    }

    /**
     * 4.5: moves the photo to [toPosition] (0..n-1) and shifts the others to keep 0..n-1. Files are not touched or renamed.
     * Refused `NOT_FOUND` (no such photo), `PHOTO_POSITION` (out of range).
     */
    fun movePhoto(photoId: String, toPosition: Int): Result<String> = write {
        val photo = photos.get(photoId) ?: return@write Refused(RepoCodes.NOT_FOUND, photoId)
        val count = photos.countForFinding(photo.findingId)
        if (toPosition !in 0 until count) return@write Refused(RepoCodes.PHOTO_POSITION, toPosition.toString())
        if (toPosition > photo.position) photos.shiftDown(photo.findingId, photo.position, toPosition)
        if (toPosition < photo.position) photos.shiftUp(photo.findingId, photo.position, toPosition)
        photos.setPosition(photoId, toPosition)
        Ok(photoId)
    }

    /**
     * 4.5: deletes the photo's row and renumbers the rest in one transaction; after it commits, the file is deleted. A crash in
     * between leaves an unknown file. Refused `NOT_FOUND`.
     */
    fun deletePhoto(photoId: String): Result<String> {
        var path: String? = null
        val result = write {
            val photo = photos.get(photoId) ?: return@write Refused(RepoCodes.NOT_FOUND, photoId)
            photos.delete(photoId)
            photos.closeGap(photo.findingId, photo.position)
            path = photo.relPath
            Ok(photoId)
        }
        if (result is Ok) removeFiles(listOfNotNull(path))
        return result
    }

    /** One photo by its id, or null (the photo viewer, 4.7). */
    fun photo(photoId: String): Photo? = photos.get(photoId)

    /**
     * The storage report's figures (4.8), read from the folder and the `photo` table together, never from the table alone: [knownFiles] and
     * [knownBytes] are the files in the folder that a row points to and their lengths, [missing] the rows whose file is not there,
     * [unknown] the other files in the folder (the app's own `.part` leftovers are not counted, they are swept), [reduced] the rows saved
     * smaller to fit. Null when the folder is not ready. Blocks, and throws [java.io.IOException] if the folder cannot be listed.
     */
    fun storageFigures(): StorageFigures? {
        val f = folder ?: return null
        if (!f.isReady()) return null
        val rows = photos.all()
        val listed = f.list()
        val onDisk = listed.associate { it.relPath to it.length }
        val known = rows.filter { it.relPath in onDisk }
        val knownPaths = known.mapTo(HashSet()) { it.relPath }
        return StorageFigures(
            knownFiles = known.size,
            knownBytes = known.sumOf { onDisk.getValue(it.relPath) },
            missing = rows.size - known.size,
            unknown = listed.count { it.relPath !in knownPaths && !it.relPath.endsWith(PhotoFolder.PART) },
            reduced = rows.count { it.reduced },
        )
    }

    /** A finding's photos by `position` (4.5). */
    fun photosForFinding(findingId: String): List<Photo> = photos.forFinding(findingId)

    fun photoCount(findingId: String): Int = photos.countForFinding(findingId)

    /** How many photos each finding of the inspection has, for the findings that have any (4.7, C9). */
    fun photoCountsForInspection(inspectionId: String): Map<String, Int> =
        photos.countsForInspection(inspectionId).associate { it.findingId to it.n }

    /**
     * What the stamp on a new photo of the finding says (4.13): the reg as typed, the inspection's date and the area's list and
     * value names as they are now, without "(removed)" marks; null if the finding does not exist.
     */
    fun stampInfo(findingId: String): com.streamlinemyjob.inspect.photo.PhotoEncoder.StampInfo? = db.runInTransaction<com.streamlinemyjob.inspect.photo.PhotoEncoder.StampInfo?> {
        val finding = findings.get(findingId) ?: return@runInTransaction null
        val inspection = inspections.get(finding.inspectionId) ?: return@runInTransaction null
        val vehicle = vehicles.get(inspection.vehicleId) ?: return@runInTransaction null
        val area = tags.getValue(finding.areaValueId) ?: return@runInTransaction null
        val list = tags.getList(area.listId) ?: return@runInTransaction null
        val damage = finding.damageValueId?.let { tags.getValue(it) }
        com.streamlinemyjob.inspect.photo.PhotoEncoder.StampInfo(
            vehicle.regDisplay, Dates.fromStored(inspection.date), list.name, area.name, damage?.name, damage?.id,
        )
    }

    /**
     * S4.8b: the finding's photos whose stamp does not show the finding's damage type (none yet, or one it was changed from) and can
     * have its damage section drawn again (their stamp's end and font were kept, so taken from version 6 on), in position order;
     * empty while the finding has no damage type, or if it does not exist.
     */
    fun photosToLabel(findingId: String): List<Photo> = db.runInTransaction<List<Photo>> {
        val damage = findings.get(findingId)?.damageValueId ?: return@runInTransaction emptyList()
        photos.forFinding(findingId).filter { it.stampDamageId != damage && it.stampEndPx != null && it.stampFontPx != null }.sortedBy { it.position }
    }

    /**
     * S4.8b: replaces photo [photoId]'s file with [jpeg], the same picture with its stamp's damage section showing damage
     * [stampDamageId] ([stampEndPx] is where the rest of the stamp's text ends, as before). The new file is written under a new name first (the folder never overwrites a file), the
     * photo's row then points at it, and only then is the old file deleted, so a failure at any point leaves the photo whole (the old
     * file, or the new one). Refuses as `addPhoto` does; `NOT_FOUND` if the photo is gone or was changed meanwhile.
     */
    fun replaceStampedPhoto(
        photoId: String, jpeg: ByteArray, width: Int, height: Int, quality: Int, reduced: Boolean, stampDamageId: String, stampEndPx: Int?,
    ): Result<String> {
        val planned = db.runInTransaction<Any> {
            val photo = photos.get(photoId) ?: return@runInTransaction Refused(RepoCodes.NOT_FOUND, photoId)
            val finding = findings.get(photo.findingId) ?: return@runInTransaction Refused(RepoCodes.NOT_FOUND, photo.findingId)
            val f = folder
            if (f == null || !f.isReady()) return@runInTransaction Refused(RepoCodes.PHOTO_FOLDER_NOT_SET)
            val bad = photoBad(jpeg, width, height, quality)
            if (bad != null) return@runInTransaction Refused(RepoCodes.PHOTO_BAD, bad)
            val inspection = inspections.get(finding.inspectionId)!!
            val vehicle = vehicles.get(inspection.vehicleId)!!
            val area = tags.getValue(finding.areaValueId)!!
            val name = Photos.fileName(
                vehicle.regKey, Dates.fromStored(inspection.date), area.name, LocalTime.ofInstant(Instant.ofEpochMilli(photo.takenAt), clock.zone),
            ) { candidate ->
                val path = Photos.relPath(vehicle.regKey, candidate)
                photos.countWithPath(path) > 0 || f.exists(path)
            }
            photo to Photos.relPath(vehicle.regKey, name)
        }
        if (planned is Refused) return planned
        @Suppress("UNCHECKED_CAST")
        val (old, relPath) = planned as Pair<Photo, String>
        val f = folder!!
        try {
            f.write(relPath, jpeg)
        } catch (e: Exception) {
            removePart(f, relPath)
            return Refused(RepoCodes.PHOTO_WRITE, e.javaClass.simpleName)
        }
        val updated = try {
            db.runInTransaction<Boolean> {
                val now = photos.get(photoId)
                if (now == null || now.relPath != old.relPath || now.stampDamageId != old.stampDamageId) return@runInTransaction false
                photos.update(
                    now.copy(
                        relPath = relPath, width = width, height = height, bytes = jpeg.size, quality = quality, reduced = reduced,
                        stampDamageId = stampDamageId, stampEndPx = stampEndPx,
                    ),
                )
                true
            }
        } catch (e: Exception) {
            false
        }
        if (!updated) {
            try { f.delete(relPath) } catch (e: Exception) { }
            return Refused(RepoCodes.NOT_FOUND, photoId)
        }
        try { f.delete(old.relPath) } catch (e: Exception) { }
        return Ok(photoId)
    }

    /** The picked photo folder's tree URI string, or null if none is set (4.5, 4.12). */
    fun photoFolder(): String? = settings.get(AppSetting.PHOTO_FOLDER)

    /** Saves the picked photo folder's tree URI string (4.5, 4.12). */
    fun setPhotoFolder(treeUri: String): Result<String> = write {
        settings.set(AppSetting(AppSetting.PHOTO_FOLDER, treeUri))
        Ok(treeUri)
    }

    /** Unsets the photo folder (4.9, `TestHooks.clearPhotoFolder`). Files already in the folder are not touched. */
    fun clearPhotoFolder(): Result<String> = write {
        settings.delete(AppSetting.PHOTO_FOLDER)
        Ok("")
    }

    /** The picked backup folder's tree URI string, or null while the backup copy is off ([DbBackup]). */
    fun backupFolder(): String? = settings.get(AppSetting.BACKUP_FOLDER)

    /** Saves the picked backup folder's tree URI string, which turns the backup copy on. */
    fun setBackupFolder(treeUri: String): Result<String> = write {
        settings.set(AppSetting(AppSetting.BACKUP_FOLDER, treeUri))
        Ok(treeUri)
    }

    /** Turns the backup copy off. The copy already in the folder is not touched. */
    fun clearBackupFolder(): Result<String> = write {
        settings.delete(AppSetting.BACKUP_FOLDER)
        Ok("")
    }

    // ---- Theme (stage 4 design 4.5) ----

    /** Whether saving a finding on an area that already has one asks first. On unless Settings turned it off. */
    fun warnSameArea(): Boolean = settings.get(WARN_SAME_AREA_KEY) != "off"

    fun setWarnSameArea(on: Boolean) {
        write { settings.set(AppSetting(WARN_SAME_AREA_KEY, if (on) "on" else "off")); Ok(on) }
    }

    private fun readTheme(): ThemeSettings.Read =
        ThemeSettings.from(settings.all().filter { it.key in ThemeSettings.KEYS }.associate { it.key to it.value })

    /** The theme as stored, with the defaults for a missing or bad row (`DataCheck` reports a bad one, `IC_THEME_VALUE`). */
    fun theme(): ThemeSettings = readTheme().settings

    /** The keys whose stored value breaks its rule (4.5), for `DataCheck`. */
    fun badThemeKeys(): List<String> = readTheme().badKeys

    private fun <T> themeWrite(block: () -> Result<T>): Result<T> {
        val result = write(block)
        if (result is Ok) onTheme(theme())
        return result
    }

    fun setThemeMode(mode: ThemeMode): Result<ThemeMode> = themeWrite {
        settings.set(AppSetting(ThemeSettings.MODE, mode.stored))
        Ok(mode)
    }

    /**
     * Sets the primary or secondary accent from [text] as typed or as the picker gives it. Refuses `COLOUR_BAD`; a colour that is not one of
     * the 12 swatches is put first in "Your colours" (at most 8, no repeats).
     */
    fun setAccent(which: ThemeSettings.Accent, text: String): Result<Int> = themeWrite {
        val colour = ThemeColours.parseColour(text) ?: return@themeWrite Refused(RepoCodes.COLOUR_BAD, text.trim())
        val key = if (which == ThemeSettings.Accent.PRIMARY) ThemeSettings.PRIMARY else ThemeSettings.SECONDARY
        settings.set(AppSetting(key, ThemeColours.formatHex(colour)))
        if (!ThemeColours.isSwatch(colour)) {
            val custom = ThemeSettings.withCustom(readTheme().settings.custom, colour)
            settings.set(AppSetting(ThemeSettings.CUSTOM, custom.joinToString(",") { ThemeColours.formatHex(it) }))
        }
        Ok(colour)
    }

    /** Sets the company name (4.5): cleaned; empty after cleaning deletes the row; over 40 code points or a control character is refused. */
    fun setCompany(text: String): Result<String?> = themeWrite {
        val c = ThemeSettings.checkCompany(text)
        c.problems.firstOrNull()?.let { return@themeWrite Refused(it.code, it.detail) }
        if (c.cleaned.isEmpty()) {
            settings.delete(ThemeSettings.COMPANY)
            Ok(null)
        } else {
            settings.set(AppSetting(ThemeSettings.COMPANY, c.cleaned))
            Ok(c.cleaned)
        }
    }

    /** Records the logo file [fileName] (`logo-<uuid>.png`), as `LogoStore` does after it has written the file (stage 4 design 4.3). */
    fun setLogo(fileName: String): Result<String> = themeWrite {
        if (!ThemeSettings.isLogoName(fileName)) return@themeWrite Refused(RepoCodes.LOGO_BAD, fileName)
        settings.set(AppSetting(ThemeSettings.LOGO, fileName))
        Ok(fileName)
    }

    fun clearLogo(): Result<String> = themeWrite {
        settings.delete(ThemeSettings.LOGO)
        Ok("")
    }

    /** Deletes the six theme rows and the logo file(s): the owner's theme is the default again. */
    fun resetTheme(): Result<String> {
        val result = themeWrite {
            ThemeSettings.KEYS.forEach { settings.delete(it) }
            Ok("")
        }
        if (result is Ok) logoDir?.listFiles()?.forEach { it.delete() }
        return result
    }

    // ---- Offered values (4.12) ----

    /**
     * The active values of active lists of [role], in list order then value order. If [currentValueId]
     * is a value of that role that is no longer offered (it, or its list, is removed), it is placed
     * first with its removed flags set, so the editor can show it as the current choice.
     */
    fun offeredValues(role: Role, currentValueId: String? = null): List<OfferedValue> = db.runInTransaction<List<OfferedValue>> {
        val lists = tags.allLists().filter { it.role == role && !it.removed }.sortedBy { it.position }
        val values = tags.allValues().filter { !it.removed }.groupBy { it.listId }
        val offered = lists.flatMap { l ->
            values[l.id].orEmpty().sortedBy { it.position }.map { OfferedValue(it.id, l.id, it.name) }
        }
        val current = currentValueId?.let { tags.getValue(it) }
        val currentList = current?.let { tags.getList(it.listId) }
        if (current != null && currentList != null && currentList.role == role && (current.removed || currentList.removed)) {
            listOf(OfferedValue(current.id, current.listId, current.name, current.removed, currentList.removed)) + offered
        } else {
            offered
        }
    }

    /**
     * The active lists of [role], in list order, plus the list of [currentValueId] first and marked
     * removed if that list is removed (the area-list tabs of the finding editor, 4.16).
     */
    fun offeredLists(role: Role, currentValueId: String? = null): List<OfferedList> = db.runInTransaction<List<OfferedList>> {
        val lists = tags.allLists().filter { it.role == role && !it.removed }.sortedBy { it.position }
            .map { OfferedList(it.id, it.name) }
        val currentList = currentValueId?.let { tags.getValue(it) }?.let { tags.getList(it.listId) }
        if (currentList != null && currentList.role == role && currentList.removed) {
            listOf(OfferedList(currentList.id, currentList.name, removed = true)) + lists
        } else {
            lists
        }
    }

    // ---- Settings screens (4.16) ----

    /**
     * Every list for the Settings screen: active area lists in order, then removed area lists, then the
     * damage list, then the action list. Each with its number of active values.
     */
    fun settingsLists(): List<SettingsList> = db.runInTransaction<List<SettingsList>> {
        val values = tags.allValues().filter { !it.removed }.groupingBy { it.listId }.eachCount()
        fun row(l: TagList) = SettingsList(l.id, l.role, l.name, l.removed, values[l.id] ?: 0)
        val lists = tags.allLists()
        val area = lists.filter { it.role == Role.AREA }
        area.filter { !it.removed }.sortedBy { it.position }.map(::row) +
            area.filter { it.removed }.sortedBy { it.nameKey }.map(::row) +
            lists.filter { it.role == Role.DAMAGE }.sortedBy { it.position }.map(::row) +
            lists.filter { it.role == Role.ACTION }.sortedBy { it.position }.map(::row)
    }

    /** One list for the List editor: its active values in order and its removed values by name; null if it does not exist. */
    fun listDetail(id: String): ListDetail? = db.runInTransaction<ListDetail?> {
        val list = tags.getList(id) ?: return@runInTransaction null
        val values = tags.valuesOf(id)
        val active = values.filter { !it.removed }.sortedBy { it.position }
        ListDetail(
            SettingsList(list.id, list.role, list.name, list.removed, active.size),
            active.map { ListValueItem(it.id, it.name) },
            values.filter { it.removed }.sortedBy { it.nameKey }.map { ListValueItem(it.id, it.name) },
        )
    }

    // ---- Findings with their names (4.17) ----

    /** An inspection's findings, by `created_at`, each with the names it shows now. */
    fun resolvedFindingsForInspection(inspectionId: String): List<ResolvedFinding> = db.runInTransaction<List<ResolvedFinding>> {
        findingsForInspection(inspectionId).map { ResolvedFinding(it, view(it)) }
    }

    /** One finding with the names it shows now, or null if it does not exist. */
    fun resolvedFinding(id: String): ResolvedFinding? = db.runInTransaction<ResolvedFinding?> {
        findings.get(id)?.let { ResolvedFinding(it, view(it)) }
    }

    private fun view(f: Finding): FindingView {
        val area = tags.getValue(f.areaValueId)!!
        val areaList = tags.getList(area.listId)!!
        val damage = f.damageValueId?.let { tags.getValue(it)!! }
        val action = f.actionValueId?.let { tags.getValue(it)!! }
        return FindingView(
            areaListName = areaList.name, areaListRemoved = areaList.removed,
            areaName = area.name, areaRemoved = area.removed,
            damageName = damage?.name, damageRemoved = damage?.removed ?: false,
            actionName = action?.name, actionRemoved = action?.removed ?: false, noAction = f.noAction,
            note = f.note,
        )
    }

    // ---- List editing: values (4.13, C5, C6) ----

    /**
     * 4.7 name rules. An active value in the list with the same key is `NAME_TAKEN`; a removed one is
     * restored (to the end of the active values, keeping its name) and the result is `Ok(id, restored =
     * true)`; otherwise a new value (UUID id) goes at the end.
     */
    fun addValue(listId: String, rawName: String): Result<String> = write {
        if (tags.getList(listId) == null) return@write Refused(RepoCodes.NOT_FOUND, listId)
        val name = Text.checkName(rawName)
        name.problems.firstOrNull()?.let { return@write Refused(it.code, it.detail) }
        val values = tags.valuesOf(listId)
        val same = values.firstOrNull { it.nameKey == name.key }
        val end = values.count { !it.removed }
        when {
            same == null -> {
                val id = newId()
                tags.insertValue(TagValue(id, listId, name.cleaned, name.key, end))
                // fast mode (choice 6): a damage or fix added later shows on every step until the owner unticks one
                if (tags.getList(listId)?.role != Role.AREA) FastMode.stepsForNewValue().forEach { fast.putFit(FastValueFit(id, it.code)) }
                Ok(id)
            }
            !same.removed -> Refused(Codes.NAME_TAKEN, same.id)
            else -> {
                tags.updateValue(same.copy(removed = false, position = end))
                Ok(same.id, restored = true)
            }
        }
    }

    /**
     * 4.7. The same key as the value itself (a case change only) is fine; the same key as another
     * active value is `NAME_TAKEN`, as a removed one `NAME_TAKEN_BY_REMOVED` (restore that one instead).
     */
    fun renameValue(id: String, rawName: String): Result<String> = write {
        val value = tags.getValue(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        val name = Text.checkName(rawName)
        name.problems.firstOrNull()?.let { return@write Refused(it.code, it.detail) }
        val clash = tags.valuesOf(value.listId).firstOrNull { it.id != id && it.nameKey == name.key }
        if (clash != null) {
            return@write Refused(if (clash.removed) RepoCodes.NAME_TAKEN_BY_REMOVED else Codes.NAME_TAKEN, clash.id)
        }
        tags.updateValue(value.copy(name = name.cleaned, nameKey = name.key))
        Ok(id)
    }

    /** Swaps the value with its neighbour among the list's active values; the ends are `MOVE_AT_END`. */
    fun moveValue(id: String, direction: Direction): Result<String> = write {
        val value = tags.getValue(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (value.removed) return@write Refused(RepoCodes.VALUE_REMOVED, id)
        val active = tags.valuesOf(value.listId).filter { !it.removed }.sortedBy { it.position }
        val from = active.indexOfFirst { it.id == id }
        val to = if (direction == Direction.UP) from - 1 else from + 1
        if (to !in active.indices) return@write Refused(RepoCodes.MOVE_AT_END, id)
        tags.updateValue(active[from].copy(position = active[to].position))
        tags.updateValue(active[to].copy(position = active[from].position))
        Ok(id)
    }

    /**
     * Sets `removed` and renumbers the list's remaining active values 0..n-1. Refused if it would leave
     * the damage list with no active value (`LAST_DAMAGE_VALUE`) or no active value in any active area
     * list (`LAST_AREA_VALUE`). The action list may be emptied.
     */
    fun removeValue(id: String): Result<String> = write {
        val value = tags.getValue(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (value.removed) return@write Refused(RepoCodes.VALUE_REMOVED, id)
        val list = tags.getList(value.listId) ?: return@write Refused(RepoCodes.NOT_FOUND, value.listId)
        val active = tags.valuesOf(list.id).filter { !it.removed }
        if (list.role == Role.DAMAGE && active.size == 1) return@write Refused(RepoCodes.LAST_DAMAGE_VALUE, id)
        if (list.role == Role.AREA && !list.removed && activeAreaValues(excludingValueId = id) == 0) {
            return@write Refused(RepoCodes.LAST_AREA_VALUE, id)
        }
        tags.updateValue(value.copy(removed = true))
        active.filter { it.id != id }.sortedBy { it.position }.forEachIndexed { i, v ->
            if (v.position != i) tags.updateValue(v.copy(position = i))
        }
        Ok(id)
    }

    /**
     * Sets `removed = 0` and puts the value at the end of the active values. Refused if its name key
     * now clashes with an active value (`NAME_TAKEN`); the (list, key) index makes that unreachable
     * today, but the rule is kept as the design words it.
     */
    fun restoreValue(id: String): Result<String> = write {
        val value = tags.getValue(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (!value.removed) return@write Refused(RepoCodes.NOT_REMOVED, id)
        val siblings = tags.valuesOf(value.listId).filter { it.id != id && !it.removed }
        siblings.firstOrNull { it.nameKey == value.nameKey }?.let { return@write Refused(Codes.NAME_TAKEN, it.id) }
        tags.updateValue(value.copy(removed = false, position = siblings.size))
        Ok(id)
    }

    /** Active values in active area lists, leaving out [excludingValueId] and the values of [excludingListId]. */
    private fun activeAreaValues(excludingValueId: String? = null, excludingListId: String? = null): Int {
        val lists = tags.allLists().filter { it.role == Role.AREA && !it.removed && it.id != excludingListId }.map { it.id }.toSet()
        return tags.allValues().count { !it.removed && it.listId in lists && it.id != excludingValueId }
    }

    // ---- List editing: lists (4.13) ----

    /** 4.7. List name keys are unique across all lists, active and removed: a clash is `NAME_TAKEN`. */
    fun renameList(id: String, rawName: String): Result<String> = write {
        val list = tags.getList(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        val name = Text.checkName(rawName)
        name.problems.firstOrNull()?.let { return@write Refused(it.code, it.detail) }
        tags.allLists().firstOrNull { it.id != id && it.nameKey == name.key }?.let { return@write Refused(Codes.NAME_TAKEN, it.id) }
        tags.updateList(list.copy(name = name.cleaned, nameKey = name.key))
        Ok(id)
    }

    /**
     * Adds a new AREA list at the end, with no values. Same key as a removed area list: that list is
     * restored instead (`Ok(id, restored = true)`). Only AREA lists can be added (`ROLE_FIXED`).
     */
    fun addAreaList(rawName: String): Result<String> = addList(Role.AREA, rawName)

    /** [addAreaList] with the role as an argument, so that `ROLE_FIXED` has a way to be reached. */
    fun addList(role: Role, rawName: String): Result<String> = write {
        if (role != Role.AREA) return@write Refused(RepoCodes.ROLE_FIXED, role.name)
        val name = Text.checkName(rawName)
        name.problems.firstOrNull()?.let { return@write Refused(it.code, it.detail) }
        val lists = tags.allLists()
        val same = lists.firstOrNull { it.nameKey == name.key }
        val end = lists.count { it.role == Role.AREA && !it.removed }
        when {
            same == null -> {
                val id = newId()
                tags.insertList(TagList(id, Role.AREA, name.cleaned, name.key, end))
                Ok(id)
            }
            same.role == Role.AREA && same.removed -> {
                tags.updateList(same.copy(removed = false, position = end))
                Ok(same.id, restored = true)
            }
            else -> Refused(Codes.NAME_TAKEN, same.id)
        }
    }

    /** Swaps the list with its neighbour among the active lists of the same role. */
    fun moveList(id: String, direction: Direction): Result<String> = write {
        val list = tags.getList(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (list.removed) return@write Refused(RepoCodes.LIST_REMOVED, id)
        val active = tags.allLists().filter { it.role == list.role && !it.removed }.sortedBy { it.position }
        val from = active.indexOfFirst { it.id == id }
        val to = if (direction == Direction.UP) from - 1 else from + 1
        if (to !in active.indices) return@write Refused(RepoCodes.MOVE_AT_END, id)
        tags.updateList(active[from].copy(position = active[to].position))
        tags.updateList(active[to].copy(position = active[from].position))
        Ok(id)
    }

    /**
     * AREA lists only (`LIST_NOT_REMOVABLE`). Refused if no active value would remain in any active
     * area list (`LAST_AREA_VALUE`). Its values keep their own `removed` flags; while the list is
     * removed none of them is offered.
     */
    fun removeAreaList(id: String): Result<String> = write {
        val list = tags.getList(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (list.role != Role.AREA) return@write Refused(RepoCodes.LIST_NOT_REMOVABLE, id)
        if (list.removed) return@write Refused(RepoCodes.LIST_REMOVED, id)
        if (activeAreaValues(excludingListId = id) == 0) return@write Refused(RepoCodes.LAST_AREA_VALUE, id)
        tags.updateList(list.copy(removed = true))
        tags.allLists().filter { it.role == Role.AREA && !it.removed && it.id != id }
            .sortedBy { it.position }.forEachIndexed { i, l -> if (l.position != i) tags.updateList(l.copy(position = i)) }
        Ok(id)
    }

    /** Puts a removed area list back at the end of the area lists. */
    fun restoreAreaList(id: String): Result<String> = write {
        val list = tags.getList(id) ?: return@write Refused(RepoCodes.NOT_FOUND, id)
        if (list.role != Role.AREA) return@write Refused(RepoCodes.LIST_NOT_REMOVABLE, id)
        if (!list.removed) return@write Refused(RepoCodes.NOT_REMOVED, id)
        val end = tags.allLists().count { it.role == Role.AREA && !it.removed }
        tags.updateList(list.copy(removed = false, position = end))
        Ok(id)
    }

    // ---- People and who does what (designs/stage-3-phone-book.md 4.5) ----

    private class Valid(val checked: People.Checked, val internal: Boolean)

    /** The cleaned fields of a person, or the refusal: field rules first (4.2), then Internal or External (choice 2). */
    private fun validFields(fields: PersonFields): Pair<Valid?, Refused?> {
        // An External entry may have no name when it has a company name (a shared company line): the company name stands in as the name.
        val named = if (fields.internal == false && fields.name.isBlank() && !fields.jobTitle.isNullOrBlank()) fields.copy(name = fields.jobTitle) else fields
        val checked = People.checkPerson(named.name, named.jobTitle, named.does, named.phone, named.email)
        checked.problems.firstOrNull()?.let { return null to Refused(it.code, it.detail) }
        val internal = fields.internal ?: return null to Refused(RepoCodes.PERSON_KIND_NOT_PICKED)
        return Valid(checked, internal) to null
    }

    /** The actions people can do, in list order: values of the ACTION list that are active (not removed, in a list that is not removed). */
    private fun activeActions(): List<TagValue> {
        val actionLists = tags.allLists().filter { it.role == Role.ACTION && !it.removed }.sortedBy { it.position }
        return actionLists.flatMap { l -> tags.valuesOf(l.id).filter { !it.removed }.sortedBy { it.position } }
    }

    /** A refusal for an action id that is not an active ACTION value (`NOT_FOUND`, `ROLE_MISMATCH`, `VALUE_REMOVED`), else null. */
    private fun checkActive(actionId: String): Refused? {
        val value = tags.getValue(actionId) ?: return Refused(RepoCodes.NOT_FOUND, actionId)
        val list = tags.getList(value.listId) ?: return Refused(RepoCodes.NOT_FOUND, actionId)
        if (list.role != Role.ACTION) return Refused(RepoCodes.ROLE_MISMATCH, "action")
        if (value.removed || list.removed) return Refused(RepoCodes.VALUE_REMOVED, actionId)
        return null
    }

    /** Active ACTION values among [actionIds], in list order; or the first refusal. */
    private fun checkActionIds(actionIds: Set<String>): Pair<List<TagValue>, Refused?> {
        for (id in actionIds.sorted()) checkActive(id)?.let { return emptyList<TagValue>() to it }
        return activeActions().filter { it.id in actionIds } to null
    }

    private fun sameName(nameKey: String, exceptId: String?): Person? =
        persons.withNameKey(nameKey).firstOrNull { it.id != exceptId }

    fun addPerson(fields: PersonFields, actionIds: Set<String>, confirmedSameName: Boolean): Result<String> = write {
        val (valid, refusal) = validFields(fields)
        if (refusal != null) return@write refusal
        val c = valid!!.checked
        val key = com.streamlinemyjob.inspect.core.Text.key(c.name)
        if (!confirmedSameName) sameName(key, null)?.let { return@write Refused(RepoCodes.SAME_NAME_UNCONFIRMED, it.name) }
        val (actions, bad) = checkActionIds(actionIds)
        if (bad != null) return@write bad
        val id = newId()
        val now = clock.millis()
        persons.insert(Person(id, c.name, key, c.jobTitle, c.does, c.phone, c.email, valid.internal, now, now, fields.whatsapp))
        for (a in actions) linkInTransaction(a.id, id)
        Ok(id)
    }

    /**
     * As [addPerson] for an existing person (the same-name check leaves the person out); the links become [actionIds] among the
     * active actions: newly ticked ones are linked, unticked ones are unlinked with promotion. A link to a removed action is left
     * as it is (choice 17). Returns the promotions the unticking made.
     */
    fun editPerson(personId: String, fields: PersonFields, actionIds: Set<String>, confirmedSameName: Boolean): Result<List<Promotion>> = write {
        val old = persons.get(personId) ?: return@write Refused(RepoCodes.NOT_FOUND, personId)
        val (valid, refusal) = validFields(fields)
        if (refusal != null) return@write refusal
        val c = valid!!.checked
        val key = com.streamlinemyjob.inspect.core.Text.key(c.name)
        if (!confirmedSameName) sameName(key, personId)?.let { return@write Refused(RepoCodes.SAME_NAME_UNCONFIRMED, it.name) }
        val (wanted, bad) = checkActionIds(actionIds)
        if (bad != null) return@write bad
        persons.update(
            old.copy(
                name = c.name, nameKey = key, jobTitle = c.jobTitle, does = c.does, phone = c.phone, email = c.email,
                internal = valid.internal, updatedAt = clock.millis(), whatsapp = fields.whatsapp,
            ),
        )
        val linked = contractors.forPerson(personId).map { it.actionValueId }.toSet()
        val active = activeActions()
        val promotions = ArrayList<Promotion>()
        for (a in active) if (a.id in linked && a.id !in actionIds) unlinkInTransaction(a.id, personId)?.let { promotions += it }
        for (a in wanted) if (a.id !in linked) linkInTransaction(a.id, personId)
        Ok(promotions)
    }

    /** Unlinks every action of the person (with promotion), then deletes them. Returns the promotions made. */
    fun deletePerson(personId: String): Result<List<Promotion>> = write {
        if (persons.get(personId) == null) return@write Refused(RepoCodes.NOT_FOUND, personId)
        val promotions = ArrayList<Promotion>()
        for (link in orderedLinks(personId)) unlinkInTransaction(link.actionValueId, personId)?.let { promotions += it }
        persons.delete(personId)
        Ok(promotions)
    }

    /** The person's links in a fixed order: active actions in list order, then removed ones by id. */
    private fun orderedLinks(personId: String): List<ActionContractor> {
        val links = contractors.forPerson(personId)
        val order = activeActions().withIndex().associate { (i, v) -> v.id to i }
        return links.sortedWith(compareBy({ order[it.actionValueId] ?: Int.MAX_VALUE }, { it.actionValueId }))
    }

    /** 4.5 `linkContractor`: appended at position n; the first link of an action is its default (choice 12). */
    fun linkContractor(actionId: String, personId: String): Result<String> = write {
        if (tags.getValue(actionId) == null || persons.get(personId) == null) return@write Refused(RepoCodes.NOT_FOUND, if (tags.getValue(actionId) == null) actionId else personId)
        checkActive(actionId)?.let { return@write it }
        if (contractors.get(actionId, personId) != null) return@write Refused(RepoCodes.CONTRACTOR_LINKED, "$actionId $personId")
        linkInTransaction(actionId, personId)
        Ok(personId)
    }

    private fun linkInTransaction(actionId: String, personId: String) {
        val n = contractors.forAction(actionId).size
        contractors.insert(ActionContractor(actionId, personId, n, n == 0))
    }

    /** 4.5 `unlinkContractor`: allowed on a removed action. Returns the promotion made, if any. */
    fun unlinkContractor(actionId: String, personId: String): Result<Promotion?> = write {
        if (tags.getValue(actionId) == null) return@write Refused(RepoCodes.NOT_FOUND, actionId)
        if (persons.get(personId) == null) return@write Refused(RepoCodes.NOT_FOUND, personId)
        if (contractors.get(actionId, personId) == null) return@write Refused(RepoCodes.CONTRACTOR_NOT_LINKED, "$actionId $personId")
        Ok(unlinkInTransaction(actionId, personId))
    }

    /** Deletes the link, closes the gap in positions, and promotes the person now first if the default left. */
    private fun unlinkInTransaction(actionId: String, personId: String): Promotion? {
        val link = contractors.get(actionId, personId) ?: return null
        contractors.delete(actionId, personId)
        val rest = contractors.forAction(actionId)
        rest.forEachIndexed { i, l -> if (l.position != i) contractors.setPosition(actionId, l.personId, i) }
        if (link.isDefault && rest.isNotEmpty()) {
            contractors.setDefault(actionId, rest[0].personId, true)
            return Promotion(actionId, rest[0].personId)
        }
        return null
    }

    /** 4.5 `setDefaultContractor`: allowed on a removed action; setting the one who is already the default changes nothing. */
    fun setDefaultContractor(actionId: String, personId: String): Result<String> = write {
        if (tags.getValue(actionId) == null) return@write Refused(RepoCodes.NOT_FOUND, actionId)
        if (persons.get(personId) == null) return@write Refused(RepoCodes.NOT_FOUND, personId)
        val link = contractors.get(actionId, personId) ?: return@write Refused(RepoCodes.CONTRACTOR_NOT_LINKED, "$actionId $personId")
        if (!link.isDefault) {
            // selftest anchor: clear the old default
            contractors.clearDefault(actionId)
            contractors.setDefault(actionId, personId, true)
        }
        Ok(personId)
    }

    /**
     * 4.5 `importPeople`: one transaction, all or nothing. Every row is checked first (a refusal is the first bad row's code, with
     * `row <n>` and its detail, n counting from 1) and nothing is written then. People already in the phone book as it is now, or
     * repeated by an earlier row, are not added (4.6's duplicate rule). The rest are added with no links and the same `created_at`.
     */
    fun importPeople(rows: List<PersonFields>): Result<ImportCounts> = write {
        val checked = ArrayList<Valid>()
        for ((i, row) in rows.withIndex()) {
            val (valid, refusal) = validFields(row)
            if (refusal != null) return@write Refused(refusal.code, "row ${i + 1}" + if (refusal.detail.isEmpty()) "" else " ${refusal.detail}")
            checked += valid!!
        }
        val book = ArrayList(persons.all().map { PeopleCsv.PersonKey(it.name, it.phone, it.email) })
        val now = clock.millis()
        var added = 0
        var already = 0
        var repeated = 0
        val fromFile = ArrayList<PeopleCsv.PersonKey>()
        for (v in checked) {
            val c = v.checked
            val key = PeopleCsv.PersonKey(c.name, c.phone, c.email)
            if (PeopleCsv.isDuplicate(key, book)) { already++; continue }
            if (PeopleCsv.isDuplicate(key, fromFile)) { repeated++; continue }
            fromFile += key
            persons.insert(Person(newId(), c.name, com.streamlinemyjob.inspect.core.Text.key(c.name), c.jobTitle, c.does, c.phone, c.email, v.internal, now, now))
            added++
        }
        Ok(ImportCounts(added, already, repeated))
    }

    fun person(id: String): Person? = persons.get(id)

    /** Every person in 4.3's order, each with the active actions they are linked to and whether default on each. */
    fun people(): List<PersonWithActions> = db.runInTransaction<List<PersonWithActions>> {
        val values = tags.allValues().associateBy { it.id }
        val byPerson = contractors.all().groupBy { it.personId }
        val order = activeActions().withIndex().associate { (i, v) -> v.id to i }
        persons.all().map { p ->
            val actions = byPerson[p.id].orEmpty().filter { it.actionValueId in order }
                .sortedBy { order.getValue(it.actionValueId) }
                .map { PersonAction(it.actionValueId, values.getValue(it.actionValueId).name, it.isDefault) }
            PersonWithActions(p, actions)
        }.sortedBy { People.sortKey(it.entry()) }
    }

    /** The people linked to [actionId]: the default first, then by position. */
    fun contractorsFor(actionId: String): List<Contractor> = db.runInTransaction<List<Contractor>> {
        val byId = persons.all().associateBy { it.id }
        contractors.forAction(actionId).map { Contractor(byId.getValue(it.personId), it.position, it.isDefault) }
            .sortedWith(compareByDescending<Contractor> { it.isDefault }.thenBy { it.position })
    }

    /** Every action [personId] is linked to, active ones in list order, then removed ones (marked) by name. */
    fun actionsFor(personId: String): List<PersonAction> = db.runInTransaction<List<PersonAction>> {
        val values = tags.allValues().associateBy { it.id }
        val order = activeActions().withIndex().associate { (i, v) -> v.id to i }
        contractors.forPerson(personId).map {
            val v = values.getValue(it.actionValueId)
            PersonAction(it.actionValueId, v.name, it.isDefault, removed = it.actionValueId !in order)
        }.sortedWith(compareBy({ it.removed }, { order[it.actionId] ?: 0 }, { com.streamlinemyjob.inspect.core.Text.key(it.name) }, { it.actionId }))
    }

    /** Every active action in list order with its contractors, then every removed action that has links, marked removed. */
    fun whoDoesWhat(): List<ActionContractors> = db.runInTransaction<List<ActionContractors>> {
        val byId = persons.all().associateBy { it.id }
        val values = tags.allValues().associateBy { it.id }
        val links = contractors.all().groupBy { it.actionValueId }
        fun rows(actionId: String) = links[actionId].orEmpty().sortedBy { it.position }
            .map { Contractor(byId.getValue(it.personId), it.position, it.isDefault) }
            .sortedWith(compareByDescending<Contractor> { it.isDefault }.thenBy { it.position })
        val active = activeActions()
        val activeIds = active.map { it.id }.toSet()
        active.map { ActionContractors(it.id, it.name, false, rows(it.id)) } +
            links.keys.filter { it !in activeIds }.sortedWith(compareBy({ com.streamlinemyjob.inspect.core.Text.key(values.getValue(it).name) }, { it }))
                .map { ActionContractors(it, values.getValue(it).name, true, rows(it)) }
    }

    /** The active actions with no one linked, in list order (reported, not dropped). */
    fun actionsWithNoContractor(): List<ActionRef> = db.runInTransaction<List<ActionRef>> {
        val linked = contractors.all().map { it.actionValueId }.toSet()
        activeActions().filter { it.id !in linked }.map { ActionRef(it.id, it.name) }
    }

    /** For the delete dialog: the active actions the person would come off, and the promotions deleting them would make. */
    fun countsForPerson(personId: String): PersonCounts = db.runInTransaction<PersonCounts> {
        val order = activeActions().withIndex().associate { (i, v) -> v.id to i }
        val mine = contractors.forPerson(personId)
        val actions = activeActions().filter { a -> mine.any { it.actionValueId == a.id } }.map { ActionRef(it.id, it.name) }
        val promotions = mine.filter { it.isDefault }.mapNotNull { link ->
            val others = contractors.forAction(link.actionValueId).filter { it.personId != personId }
            others.firstOrNull()?.let { Promotion(link.actionValueId, it.personId) }
        }.sortedWith(compareBy({ order[it.actionId] ?: Int.MAX_VALUE }, { it.actionId }))
        PersonCounts(actions, promotions)
    }

    private fun refused(reg: Reg.Refused): Refused =
        if (reg.problem.code == Codes.REG_TAKEN) Refused(Codes.REG_TAKEN, reg.existingVehicleId ?: "")
        else Refused(reg.problem.code, reg.problem.detail)
}

/** app_setting key for the same-area warning switch: "off" hides the warning, anything else (or no row) shows it. */
const val WARN_SAME_AREA_KEY = "warn_same_area"
