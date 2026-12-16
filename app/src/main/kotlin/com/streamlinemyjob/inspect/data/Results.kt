package com.streamlinemyjob.inspect.data

import java.time.LocalDate

/**
 * What every Repository write returns (designs/stage-1-foundation.md 4.12): [Ok] with its value, or
 * [Refused] with a stable code and a detail. A refused write changes nothing.
 */
sealed interface Result<out T>

/**
 * The write was made. [warning] is set when it was made over a warning the caller confirmed.
 * [restored] is set when `addValue` or `addAreaList` brought back a removed value or list with the
 * same name key instead of making a new one (4.13, "`Restored(id)`"); [value] is then its id.
 */
data class Ok<out T>(val value: T, val warning: Warning? = null, val restored: Boolean = false) : Result<T>

/** The write was refused and nothing changed. */
data class Refused(val code: String, val detail: String = "") : Result<Nothing> {
    override fun toString(): String = if (detail.isEmpty()) code else "$code $detail"
}

/** A warning returned as data, for the UI to ask about (4.9, 4.12). */
sealed interface Warning

/** The vehicle's previous inspection (4.9) had a higher mileage than the one saved. */
data class PreviousMileage(val mileage: Int, val date: LocalDate) : Warning

/** How many inspections, findings and (from stage 2) photos a vehicle delete removes (4.12, stage 2 design 4.5). */
data class VehicleCounts(val inspections: Int, val findings: Int, val photos: Int = 0)

/** How many findings and photos an inspection delete removes (stage 2 design 4.5). */
data class InspectionCounts(val findings: Int, val photos: Int)

/** Which way `moveValue` and `moveList` move one step (4.13). */
enum class Direction { UP, DOWN }

/**
 * One value `offeredValues` gives (4.12, 4.13): [valueRemoved] and [listRemoved] are set only for the
 * current value of a finding that is no longer offered, which is placed first so the editor can show
 * it marked "(removed)".
 */
data class OfferedValue(
    val valueId: String, val listId: String, val name: String,
    val valueRemoved: Boolean = false, val listRemoved: Boolean = false,
) {
    val removed: Boolean get() = valueRemoved || listRemoved
}

/**
 * One list `offeredLists` gives: [removed] is set only for the list of a finding's current value
 * when that list is removed, which is placed first so the editor can show its tab marked "(removed)".
 */
data class OfferedList(val listId: String, val name: String, val removed: Boolean = false)

/** A finding with the names it shows (core's `FindingView`), for the screens (4.12, 4.17). */
data class ResolvedFinding(val finding: Finding, val view: com.streamlinemyjob.inspect.core.FindingView)

/** A dot on the drawing (4.24): fractions of its width and height, 0..1. The drawing id is the bundled drawing's. */
data class Dot(val x: Double, val y: Double)

/** What `resolveTap` says (4.24). */
sealed interface TapResult {
    /** The tap is on a region linked to an offered value. */
    data class Picked(val regionId: String, val valueId: String) : TapResult
    /** The tap is on a region that is not linked. */
    data class NotLinked(val regionId: String) : TapResult
    /** The tap is on a region linked to a removed value, or to a value in a removed list. */
    data class Removed(val regionId: String, val valueId: String) : TapResult
    /** The tap is on no region. */
    data object Outside : TapResult
}

/** The Repository's own refusal codes (4.12); the input codes are in core's `Codes`. */
object RepoCodes {
    /** A fast mode step code that is not INTERIOR, WHEELS or PANELS (version 10). */
    const val BAD_STEP = "BAD_STEP"
    /** A work sheet group, area role or alloy finish code that is not one of the allowed (version 11). */
    const val BAD_GROUP = "BAD_GROUP"
    const val BAD_ROLE = "BAD_ROLE"
    const val BAD_FINISH = "BAD_FINISH"
    /** A photo link that is not an `https://` address (stage 7 4.8). */
    const val BAD_LINK = "BAD_LINK"
    /** A vehicle note with no text. */
    const val NOTE_EMPTY = "NOTE_EMPTY"
    const val ROLE_MISMATCH = "ROLE_MISMATCH"
    const val VALUE_REMOVED = "VALUE_REMOVED"
    const val SAME_AREA_UNCONFIRMED = "SAME_AREA_UNCONFIRMED"
    const val MILEAGE_LOWER_UNCONFIRMED = "MILEAGE_LOWER_UNCONFIRMED"

    /** 4.13: a value or list name clashes with a removed one (the message says to restore that one). */
    const val NAME_TAKEN_BY_REMOVED = "NAME_TAKEN_BY_REMOVED"
    const val MOVE_AT_END = "MOVE_AT_END"
    const val LAST_DAMAGE_VALUE = "LAST_DAMAGE_VALUE"
    const val LAST_AREA_VALUE = "LAST_AREA_VALUE"

    /** Only AREA lists can be added. */
    const val ROLE_FIXED = "ROLE_FIXED"

    /** Only AREA lists can be removed (or restored). */
    const val LIST_NOT_REMOVABLE = "LIST_NOT_REMOVABLE"

    /** A restore of a value or list that is not removed (the design gives no code; see the S1.12 note). */
    const val NOT_REMOVED = "NOT_REMOVED"

    /** A move or remove of a list that is already removed (the design gives no code; see the S1.12 note). */
    const val LIST_REMOVED = "LIST_REMOVED"

    /** 4.24: `linkRegion` or `unlinkRegion` with a region id that is not in the drawing. */
    const val REGION_UNKNOWN = "REGION_UNKNOWN"

    /** 4.24: a dot coordinate outside 0..1 or not finite. */
    const val DOT_BAD = "DOT_BAD"

    /** 4.24: a dot that does not resolve to a region linked to the finding's own area value. */
    const val DOT_AREA_MISMATCH = "DOT_AREA_MISMATCH"

    /** Stage 2 design 4.5: the finding has 20 photos already. */
    const val PHOTO_LIMIT = "PHOTO_LIMIT"

    /** 4.5: the photo folder is not set or not ready; the folder screen opens instead of a text (4.12). */
    const val PHOTO_FOLDER_NOT_SET = "PHOTO_FOLDER_NOT_SET"

    /** 4.12: the folder the owner picked cannot be written (a read-only folder, one the app has no access to); the detail says why. */
    const val PHOTO_FOLDER_UNUSABLE = "PHOTO_FOLDER_UNUSABLE"

    /** 4.5: not a JPEG, empty, over the cap, a size or a quality outside the rules; the detail says which. */
    const val PHOTO_BAD = "PHOTO_BAD"

    /** 4.5: the file or the row could not be written; the detail is the exception's class. */
    const val PHOTO_WRITE = "PHOTO_WRITE"

    /** The backup copy (DbBackup): it could not be written; no copy in the picked folder; a copy that is not whole; a copy from a newer app. */
    const val BACKUP_WRITE = "BACKUP_WRITE"
    const val BACKUP_NONE = "BACKUP_NONE"
    const val BACKUP_DAMAGED = "BACKUP_DAMAGED"
    const val BACKUP_TOO_NEW = "BACKUP_TOO_NEW"

    /** The backup copy is a whole database but this version of the app could not open it; the detail says why. */
    const val BACKUP_WONT_OPEN = "BACKUP_WONT_OPEN"

    /** Turning the backup on: the picked folder already holds a backup (detail: its number of cars, or "unreadable"); nothing was saved. */
    const val BACKUP_EXISTS = "BACKUP_EXISTS"

    /** 4.5, 4.7: the camera did not hand back a shot (the capture failed); nothing is saved. */
    const val CAMERA_CAPTURE = "CAMERA_CAPTURE"

    /** 4.5: `movePhoto` to a position outside 0..n-1. */
    const val PHOTO_POSITION = "PHOTO_POSITION"

    /** The vehicle, inspection, finding, photo, list, value, person or link named by id does not exist. */
    const val NOT_FOUND = "NOT_FOUND"

    /** Stage 4 design 4.2, 4.5: a typed colour that is neither a hex code nor an RGB code. */
    const val COLOUR_BAD = "COLOUR_BAD"

    /** Stage 4 design 4.5: the logo's file name is not `logo-<uuid>.png`. */
    const val LOGO_BAD = "LOGO_BAD"

    /** Stage 4 design 4.3: the picked logo picture is over 20,000,000 bytes. */
    const val LOGO_TOO_BIG = "LOGO_TOO_BIG"

    /** Stage 4 design 4.3: the picked logo picture's longest side is under 64 pixels. */
    const val LOGO_TOO_SMALL = "LOGO_TOO_SMALL"

    /** Stage 3 design 4.5: another person has the same name key and the caller has not confirmed (choice 4); the detail is that person's name. */
    const val SAME_NAME_UNCONFIRMED = "SAME_NAME_UNCONFIRMED"

    /** 4.5: `PersonFields.internal` is null, so neither Internal nor External was picked (choice 2). */
    const val PERSON_KIND_NOT_PICKED = "PERSON_KIND_NOT_PICKED"

    /** 4.5: `linkContractor` of a person already linked to the action. */
    const val CONTRACTOR_LINKED = "CONTRACTOR_LINKED"

    /** 4.5: `unlinkContractor` or `setDefaultContractor` of a person not linked to the action. */
    const val CONTRACTOR_NOT_LINKED = "CONTRACTOR_NOT_LINKED"
}

/** One row of the Settings screen (4.16): a list with its name, role and number of active values. */
data class SettingsList(
    val id: String,
    val role: com.streamlinemyjob.inspect.core.Role,
    val name: String,
    val removed: Boolean,
    val activeValues: Int,
)

/** One value on the List editor (4.16). */
data class ListValueItem(val id: String, val name: String)

/** What the List editor shows: the list, its active values in order, and its removed values by name. */
data class ListDetail(val list: SettingsList, val active: List<ListValueItem>, val removed: List<ListValueItem>)

/** The storage report's figures (stage 2 design 4.8): see `Repository.storageFigures`. */
data class StorageFigures(val knownFiles: Int, val knownBytes: Long, val missing: Int, val unknown: Int, val reduced: Int)

// ---- Stage 3: people and who does what (designs/stage-3-phone-book.md 4.5) ----

/** What the form and imports pass for one person (raw text). [internal] is null until Internal or External has been picked (choice 2). */
data class PersonFields(
    val name: String,
    val jobTitle: String?,
    val does: String?,
    val phone: String?,
    val email: String?,
    val internal: Boolean?,
    /** "Text via WhatsApp" for this person; off by default. */
    val whatsapp: Boolean = false,
)

/** A default that changed hands because the old default left the action: [newDefaultPersonId] is now the default for [actionId] (choice 13). */
data class Promotion(val actionId: String, val newDefaultPersonId: String)

/** An action a person is linked to (an active one unless [removed]) and whether they are its default. */
data class PersonAction(val actionId: String, val name: String, val isDefault: Boolean, val removed: Boolean = false)

/** One person with the actions they are linked to, for the list: only active actions (4.5 `people()`). */
data class PersonWithActions(val person: Person, val actions: List<PersonAction>) {
    /** What 4.3's search and order work on. */
    fun entry(): com.streamlinemyjob.inspect.core.People.Entry = com.streamlinemyjob.inspect.core.People.Entry(
        person.id, person.name, person.jobTitle, person.does, person.phone, person.email, person.internal, actions.map { it.name },
    )
}

/** One contractor of an action (4.5 `contractorsFor`, `whoDoesWhat`). */
data class Contractor(val person: Person, val position: Int, val isDefault: Boolean)

/** One action of "who does what": [removed] is set for a removed action that still has links (choice 17). */
data class ActionContractors(val actionId: String, val name: String, val removed: Boolean, val contractors: List<Contractor>)

/** An action with no one linked (4.5 `actionsWithNoContractor`). */
data class ActionRef(val actionId: String, val name: String)

/** What deleting a person would do, for the dialog (4.5 `countsForPerson`): the active actions they come off, and the promotions it makes. */
data class PersonCounts(val actions: List<ActionRef>, val promotions: List<Promotion>)

/** What `importPeople` did: [added] people were written; [alreadyThere] matched someone in the phone book now; [repeated] matched an earlier row. */
data class ImportCounts(val added: Int, val alreadyThere: Int, val repeated: Int)

/** One car on the Work sheet screen (stage 7 design 4.6): [newestDate] is its newest inspection's date (`yyyy-mm-dd`). */
data class SheetEntry(val vehicleId: String, val regDisplay: String, val newestDate: String, val row: com.streamlinemyjob.inspect.core.SheetRow, val state: com.streamlinemyjob.inspect.core.ExportState)
