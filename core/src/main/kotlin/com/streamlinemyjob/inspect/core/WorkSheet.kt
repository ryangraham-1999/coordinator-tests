package com.streamlinemyjob.inspect.core

import java.security.MessageDigest
import java.util.Locale

/** Where a damage type goes on the work sheet (designs/stage-7-work-sheet-export.md 4.3). No entry = body work. */
enum class DamageGroup { POWERPOLISH, TOUCH_IN }

/** What an area list does on the work sheet (4.3). No entry = by damage type. */
enum class AreaRole { ALLOYS, OFF }

/** The alloy finish of a car, set once per car (4.3, 4.8a). */
enum class AlloyFinish(val text: String) { DC("DC"), SIL("Sil") }

/**
 * One finding of the car's newest inspection, as plain values (4.5). Ids come from the owner's lists and are
 * only looked up in [WorkSheet.Rules]; no name or id is fixed in the code.
 *
 * [damageName] is null while the damage is not picked. [noAction] is "No action" chosen on purpose (left off the
 * sheet); a finding with no fix and no [noAction] is "Action not chosen yet" and still goes on. [fixPeople] are the
 * names of the default people of the finding's fix (none when there is no fix or the fix has no default person).
 */
data class SheetFinding(
    val areaListId: String,
    val partName: String,
    val damageId: String?,
    val damageName: String?,
    val noAction: Boolean,
    val fixPeople: List<String>,
    /** The name of the finding's fix; null when it has none (the fix names Powerpolish and Touch In decide a scratch's column). */
    val fixName: String? = null,
)

/** One car with the findings of its newest inspection (empty when it has none). */
data class SheetCar(
    val regKey: String,
    val alloyFinish: AlloyFinish?,
    val photoLink: String?,
    val findings: List<SheetFinding>,
)

/** One built row: [cells] has exactly one entry per column of [WorkSheet.COLUMNS]; "" is an empty cell. */
data class SheetRow(val regKey: String, val cells: List<String>, val alloyFinishMissing: Boolean) {
    /** SHA-256 of the cells joined by U+001F (4.5). */
    val hash: String get() = WorkSheet.hash(cells)
    val photoLink: String? get() = cells[WorkSheet.PHOTO_LINK_INDEX].ifEmpty { null }
}

/** The work sheet's column list and the rules that build one car's row (designs/stage-7-work-sheet-export.md 4.2, 4.5). */
object WorkSheet {
    /** What fills a column. */
    enum class Source { REG, VALET, POWERPOLISH, TOUCH_IN, BODY_WORK_PEOPLE, BODY_WORK, EMPTY, ALLOYS, PHOTO_LINK }

    data class Column(val heading: String, val source: Source)

    /** The one place the heading text and order live (4.2). */
    val COLUMNS: List<Column> = listOf(
        Column("REG", Source.REG),
        Column("WORK REQUIRED FROM", Source.VALET),
        Column("Powerpolish", Source.POWERPOLISH),
        Column("Touch In", Source.TOUCH_IN),
        Column("WORK REQUIRED FROM", Source.BODY_WORK_PEOPLE),
        Column("BODY WORK REQ.", Source.BODY_WORK),
        Column("BW SENT", Source.EMPTY),
        Column("BW COMP.", Source.EMPTY),
        Column("ALLOYS REQ.", Source.ALLOYS),
        Column("ALLOYS SENT.", Source.EMPTY),
        Column("ALLOYS Expected", Source.EMPTY),
        Column("ALLOYS COMP.", Source.EMPTY),
        Column("Photo Link", Source.PHOTO_LINK),
    )

    val PHOTO_LINK_INDEX: Int = COLUMNS.indexOfFirst { it.source == Source.PHOTO_LINK }

    const val VALET = "Valet"
    const val SEPARATOR = ", "
    const val HASH_SEPARATOR = '\u001F'

    /** The owner's settings the row builder reads (Settings > Work sheet export). */
    data class Rules(
        val damageGroups: Map<String, DamageGroup>,
        val areaRoles: Map<String, AreaRole>,
        /** Fix name (trimmed, lower case) to column, for the damages in [byFixDamages]; fixed, not a setting. */
        val fixGroups: Map<String, DamageGroup> = WorkSheetSeed.FIX_GROUPS,
        val byFixDamages: Set<String> = WorkSheetSeed.BY_FIX_DAMAGES,
    )

    /** Body work text: `<fix> - <damage> - <part>`, leaving out what is not picked (ryan 15 Dec). */
    fun bodyWorkText(f: SheetFinding): String =
        listOfNotNull(f.fixName?.takeIf { it.isNotBlank() }, f.damageName?.takeIf { it.isNotBlank() }, f.partName).joinToString(" - ")

    const val BODY_WORK_SEPARATOR = "; "

    private fun groupOf(f: SheetFinding, rules: Rules): DamageGroup? {
        val id = f.damageId ?: return null
        rules.damageGroups[id]?.let { return it }
        return if (id in rules.byFixDamages) f.fixName?.let { rules.fixGroups[it.trim().lowercase(Locale.ROOT)] } else null
    }

    /** `<part> <damage>`, the damage in lower case; just the part when no damage is picked (4.5). */
    fun findingText(f: SheetFinding): String =
        if (f.damageName.isNullOrEmpty()) f.partName else f.partName + " " + f.damageName.lowercase(Locale.ROOT)

    private fun distinct(list: List<String>) = LinkedHashSet(list).toList()

    fun buildRow(car: SheetCar, rules: Rules): SheetRow {
        val powerpolish = ArrayList<String>()
        val touchIn = ArrayList<String>()
        val bodyWork = ArrayList<String>()
        val people = ArrayList<String>()
        val alloys = ArrayList<String>()
        for (f in car.findings) {
            if (f.noAction) continue // choice 10
            when (rules.areaRoles[f.areaListId]) {
                AreaRole.OFF -> continue // rule 0
                AreaRole.ALLOYS -> {
                    val finish = car.alloyFinish
                    alloys += if (finish == null) f.partName else finish.text + " - " + f.partName
                    continue
                }
                null -> Unit
            }
            when (groupOf(f, rules)) {
                DamageGroup.POWERPOLISH -> powerpolish += findingText(f)
                DamageGroup.TOUCH_IN -> touchIn += findingText(f)
                null -> {
                    bodyWork += bodyWorkText(f)
                    people += f.fixPeople
                }
            }
        }
        val cells = COLUMNS.map { c ->
            when (c.source) {
                Source.REG -> car.regKey
                Source.VALET -> if (powerpolish.isNotEmpty() || touchIn.isNotEmpty()) VALET else ""
                Source.POWERPOLISH -> powerpolish.joinToString(SEPARATOR)
                Source.TOUCH_IN -> touchIn.joinToString(SEPARATOR)
                Source.BODY_WORK_PEOPLE -> distinct(people).joinToString(SEPARATOR)
                Source.BODY_WORK -> bodyWork.joinToString(BODY_WORK_SEPARATOR)
                Source.ALLOYS -> distinct(alloys).joinToString(SEPARATOR)
                Source.PHOTO_LINK -> car.photoLink ?: ""
                Source.EMPTY -> ""
            }
        }
        val missing = car.alloyFinish == null && alloys.isNotEmpty()
        return SheetRow(car.regKey, cells, missing)
    }

    /** Rows for the ticked cars, sorted A to Z by reg key, ignoring case (the key already has no spaces). */
    fun buildRows(cars: List<SheetCar>, rules: Rules): List<SheetRow> =
        cars.map { buildRow(it, rules) }.sortedBy { it.regKey.uppercase(Locale.ROOT) }

    private val LINK = Regex("https://[^\\s/][^\\s]*")

    /** A pasted photo link (4.8): the text with its ends trimmed when it starts `https://` and has an address after it and no spaces; else null ("Not a web link"). */
    fun checkLink(typed: String): String? = typed.trim().takeIf { LINK.matches(it) }

    fun hash(cells: List<String>): String =
        MessageDigest.getInstance("SHA-256")
            .digest(cells.joinToString(HASH_SEPARATOR.toString()).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** The work sheet settings a database starts with (designs/stage-7-work-sheet-export.md 4.3): ids appear here and in the migration only. */
object WorkSheetSeed {
    val DAMAGE_GROUPS: List<Pair<String, DamageGroup>> = listOf("damage-scuff" to DamageGroup.POWERPOLISH, "damage-chip" to DamageGroup.TOUCH_IN)
    /** Scuff is always Powerpolish and Chip always Touch In (the DAMAGE_GROUPS above; no screen changes them). A scratch goes by its fix: the fix named Powerpolish or Touch In, names compared trimmed and in lower case (ryan 15 Dec). */
    val FIX_GROUPS: Map<String, DamageGroup> = mapOf("powerpolish" to DamageGroup.POWERPOLISH, "touch in" to DamageGroup.TOUCH_IN)
    val BY_FIX_DAMAGES: Set<String> = setOf("damage-scratch")
    val AREA_ROLES: List<Pair<String, AreaRole>> = listOf("alloys" to AreaRole.ALLOYS, "interior" to AreaRole.OFF)

    /** The seed rows for a database that has exactly these lists and values (a removed one still counts); a seed id that does not exist gets no row. */
    fun rowsFor(listIds: Set<String>, valueIds: Set<String>): Pair<List<Pair<String, DamageGroup>>, List<Pair<String, AreaRole>>> =
        DAMAGE_GROUPS.filter { it.first in valueIds } to AREA_ROLES.filter { it.first in listIds }
}

/** Where a car stands on the Work sheet screen (stage 7 design 4.6): [at] is when its row was last exported. */
sealed interface ExportState {
    data object NotExported : ExportState
    data class Exported(val at: java.time.LocalDateTime) : ExportState
    data class Changed(val at: java.time.LocalDateTime) : ExportState

    /** Whether "Tick changed since last export" ticks this car: never exported, or its row differs from the one exported (choice 7). */
    val needsExport: Boolean get() = this !is Exported
}

/** The words and names of the Work sheet screen and its file (stage 7 design 2, 4.6). */
object WorkSheetText {
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    private fun day(t: java.time.LocalDateTime) = "%d %s".format(t.dayOfMonth, MONTHS[t.monthValue - 1])

    private fun time(t: java.time.LocalDateTime) = "%02d:%02d".format(t.hour, t.minute)

    /** "Not exported yet", "Exported 14 Dec 13:05" or "Changed since exported 14 Dec". */
    fun state(s: ExportState): String = when (s) {
        ExportState.NotExported -> "Not exported yet"
        is ExportState.Exported -> "Exported ${day(s.at)} ${time(s.at)}"
        is ExportState.Changed -> "Changed since exported ${day(s.at)}"
    }

    /** The export file's name: `Work sheet 14-Dec 13-05.xlsx`. */
    fun fileName(now: java.time.LocalDateTime): String =
        "Work sheet %02d-%s %02d-%02d.xlsx".format(now.dayOfMonth, MONTHS[now.monthValue - 1], now.hour, now.minute)

    const val PASTE_HELP = "How to paste at work: copy the rows (not the headings). In your sheet: right-click > Paste Special > tick Skip blanks > OK."

    /** [state] for a car: [mark] is (when exported, the hash of the row exported), null when never exported. */
    fun stateOf(rowHash: String, mark: Pair<java.time.LocalDateTime, String>?): ExportState = when {
        mark == null -> ExportState.NotExported
        mark.second == rowHash -> ExportState.Exported(mark.first)
        else -> ExportState.Changed(mark.first)
    }
}
