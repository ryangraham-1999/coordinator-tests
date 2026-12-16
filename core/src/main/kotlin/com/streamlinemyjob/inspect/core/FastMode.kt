package com.streamlinemyjob.inspect.core

/**
 * Fast mode's rules (designs/stage-6-fast-mode.md 4.2 to 4.4), as plain functions over plain data so they are tested without a phone.
 * Nothing here knows a list id or a value name: which lists and values show on a step comes from the data passed in
 * (the `fast_list_step` and `fast_value_fit` tables). The starting rows of those tables are in [FastModeSeed], used only by
 * the migration and the seed loader.
 */

/** The three steps that store things (Mileage is the inspection form, not stored). [code] is what the database holds. */
enum class FastStep(val code: String, val label: String) {
    INTERIOR("INTERIOR", "Interior"),
    WHEELS("WHEELS", "Wheels"),
    PANELS("PANELS", "Panels"),
    ;

    companion object {
        /** The step with this stored code, or null for anything else (the repository refuses it as `BAD_STEP`). */
        fun fromCode(code: String?): FastStep? = entries.firstOrNull { it.code == code }
    }
}

/** A tab on the fast mode screen: Mileage first, then the three steps (4.4). */
enum class FastTab(val step: FastStep?, val label: String) {
    MILEAGE(null, "Mileage"),
    INTERIOR(FastStep.INTERIOR, FastStep.INTERIOR.label),
    WHEELS(FastStep.WHEELS, FastStep.WHEELS.label),
    PANELS(FastStep.PANELS, FastStep.PANELS.label),
}

data class FastList(val id: String, val role: Role, val name: String, val position: Int, val removed: Boolean)

data class FastValue(val id: String, val listId: String, val name: String, val position: Int, val removed: Boolean)

/** A row of `fast_list_step`: [step] null means the list is on no step; [on] is the list's switch. */
data class FastListStep(val listId: String, val step: FastStep?, val on: Boolean)

/** Everything the rules read: the lists and values, `fast_list_step` and `fast_value_fit`. */
data class FastConfig(
    val lists: List<FastList>,
    val values: List<FastValue>,
    val listSteps: List<FastListStep>,
    /** `fast_value_fit` rows as (value id, step). */
    val fits: Set<Pair<String, FastStep>>,
)

/** One tappable area button: a value and the list it belongs to. */
data class AreaButton(val list: FastList, val value: FastValue)

/** A list on the step that is switched off: shown greyed under [heading], not tappable. */
data class SwitchedOffGroup(val list: FastList, val values: List<FastValue>) {
    val heading: String get() = FastMode.switchedOffHeading(list.name)
}

data class AreaOffer(val buttons: List<AreaButton>, val switchedOff: List<SwitchedOffGroup>)

/** A Fix button; [valueId] null is "No action". */
data class FixButton(val valueId: String?, val name: String)

/**
 * What the Panels step's Which part? screen shows (design 4.6): [tappable] maps each region of the drawing whose linked value is a Panels button
 * to that value; every other region is drawn greyed. [offDrawing] are the Panels buttons no region reaches ("Not on the drawing").
 */
data class PanelsOffer(val tappable: Map<RegionId, String>, val offDrawing: List<AreaButton>)

object FastMode {
    const val NO_ACTION = "No action"
    const val FINDING_STEP_COUNT = 4

    private val FINDING_STEP_NAMES = listOf("Photo", "Which part?", "Damage", "Fix")

    fun switchedOffHeading(listName: String): String = "$listName (switched off)"

    /** The step an area list is on, or null when it has no row or a null step (4.2). */
    fun stepOfList(listId: String, config: FastConfig): FastStep? =
        config.listSteps.firstOrNull { it.listId == listId }?.step

    /** The area lists (not removed) on [step], in list order. */
    private fun areaListsOn(step: FastStep, config: FastConfig): List<Pair<FastList, FastListStep>> =
        config.lists
            .filter { it.role == Role.AREA && !it.removed }
            .mapNotNull { list -> config.listSteps.firstOrNull { it.listId == list.id && it.step == step }?.let { list to it } }
            .sortedBy { it.first.position }

    private fun liveValues(list: FastList, config: FastConfig): List<FastValue> =
        config.values.filter { it.listId == list.id && !it.removed }.sortedBy { it.position }

    /**
     * 4.3 area buttons: the values (not removed) of every area list on [step] that is switched on, in list order then value order;
     * lists on the step but switched off come separately, to show greyed.
     */
    fun areaOffer(step: FastStep, config: FastConfig): AreaOffer {
        val on = ArrayList<AreaButton>()
        val off = ArrayList<SwitchedOffGroup>()
        for ((list, row) in areaListsOn(step, config)) {
            val values = liveValues(list, config)
            if (row.on) values.forEach { on.add(AreaButton(list, it)) } else off.add(SwitchedOffGroup(list, values))
        }
        return AreaOffer(on, off)
    }

    /**
     * 4.6 Panels: [links] is every region's linked value (null = not linked). A region is tappable only when its value is one of the
     * Panels step's switched-on buttons; a Panels button no tappable region reaches goes under the drawing.
     */
    fun panelsOffer(config: FastConfig, links: Map<RegionId, String?>): PanelsOffer {
        val buttons = areaOffer(FastStep.PANELS, config).buttons
        val ids = buttons.map { it.value.id }.toSet()
        val tappable = links.entries.mapNotNull { (region, value) -> if (value != null && value in ids) region to value else null }.toMap()
        val reached = tappable.values.toSet()
        return PanelsOffer(tappable, buttons.filter { it.value.id !in reached })
    }

    /** The region a tap at ([x], [y]) drawing units picks on the Panels step: its value id, or null (a gap, or a greyed region). */
    fun panelsTap(drawing: Drawing, offer: PanelsOffer, x: Double, y: Double): String? =
        Hit.resolve(drawing, x, y)?.let { offer.tappable[it] }

    /** True when the value has a `fast_value_fit` row for [step]; no rows at all means it fits no step. */
    fun fits(valueId: String, step: FastStep, config: FastConfig): Boolean = (valueId to step) in config.fits

    private fun fitting(role: Role, step: FastStep, config: FastConfig): List<FastValue> =
        config.lists.filter { it.role == role && !it.removed }.sortedBy { it.position }
            .flatMap { list -> liveValues(list, config) }
            .filter { fits(it.id, step, config) }

    /** 4.3 Damage buttons: the damage values (not removed) that fit [step], in list order then value order. */
    fun damageButtons(step: FastStep, config: FastConfig): List<FastValue> = fitting(Role.DAMAGE, step, config)

    /** 4.3 Fix buttons: "No action" always first, then the action values that fit [step]. */
    fun fixButtons(step: FastStep, config: FastConfig): List<FixButton> =
        listOf(FixButton(null, NO_ACTION)) + fitting(Role.ACTION, step, config).map { FixButton(it.id, it.name) }

    /** The steps a value is offered on. */
    fun stepsOf(valueId: String, config: FastConfig): Set<FastStep> =
        FastStep.entries.filter { fits(valueId, it, config) }.toSet()

    /** A value added later in Settings gets rows for all three steps (choice 6). */
    fun stepsForNewValue(): List<FastStep> = FastStep.entries.toList()

    /**
     * 4.4 tab ticks: Mileage always ticks (the inspection exists); a step ticks when it has a finding added in fast mode
     * ([stepsWithFindings]) or a nothing-found note ([stepsChecked]).
     */
    fun tabTicks(stepsWithFindings: Set<FastStep>, stepsChecked: Set<FastStep>): Map<FastTab, Boolean> =
        FastTab.entries.associateWith { tab ->
            val step = tab.step
            step == null || step in stepsWithFindings || step in stepsChecked
        }

    /**
     * The tab "Add findings" on the inspection screen opens (4.8): the first step tab with no tick, or Interior when every step is ticked.
     */
    fun firstUntickedTab(ticks: Map<FastTab, Boolean>): FastTab =
        FastTab.entries.firstOrNull { it.step != null && ticks[it] != true } ?: FastTab.INTERIOR

    /** The nothing-found lines the inspection screen shows under the mileage (4.8): one per recorded step, in step order. */
    fun nothingFoundLines(stepsChecked: Set<FastStep>): List<Pair<FastStep, String>> =
        FastStep.entries.filter { it in stepsChecked }.map { it to nothingFoundText(it) }

    /** "Step n of 4: <name>" for the finding steps n = 1 (Photo) to 4 (Fix). */
    fun findingStepText(n: Int): String {
        require(n in 1..FINDING_STEP_COUNT) { "finding step $n" }
        return "Step $n of $FINDING_STEP_COUNT: ${FINDING_STEP_NAMES[n - 1]}"
    }

    /**
     * The Fix screen's Save button text. "Try again" only when a photo has failed and nothing is being stored now: while the finding and its
     * photos are being stored (also right after the finding row exists) it reads "Saving...", never "Try again" (ryan, 12 Dec 2026).
     */
    fun saveLabel(saving: Boolean, photoFailed: Boolean): String = when {
        saving -> "Saving..."
        photoFailed -> "Try again"
        else -> "Save"
    }

    /** The note recorded for a step checked with nothing found, for example "Interior: nothing found". */
    fun nothingFoundText(step: FastStep): String = "${step.label}: nothing found"
}

/**
 * The starting rows of the fast mode tables (4.2, 4.3 as settled by the owner in S6.2). The ids are the seed's list and value ids;
 * they appear only here, for the migration and the seed loader, never in a screen.
 */
object FastModeSeed {
    /** (list id, step, on): tyres start switched off. */
    val LIST_STEPS: List<Triple<String, FastStep, Boolean>> = listOf(
        Triple("interior", FastStep.INTERIOR, true),
        Triple("alloys", FastStep.WHEELS, true),
        Triple("tyres", FastStep.WHEELS, false),
        Triple("panels", FastStep.PANELS, true),
    )

    private val I = FastStep.INTERIOR
    private val W = FastStep.WHEELS
    private val P = FastStep.PANELS

    /** value id to the steps it fits; a value left out (Valet, Mechanical check) fits none. */
    val FITS: Map<String, Set<FastStep>> = mapOf(
        "damage-scratch" to setOf(I, W, P),
        "damage-scuff" to setOf(I, W, P),
        "damage-dent" to setOf(P),
        "damage-chip" to setOf(W, P),
        "damage-crack" to setOf(I, P),
        "damage-corrosion" to setOf(P),
        "damage-tear" to setOf(I),
        "damage-stain" to setOf(I),
        "damage-burn" to setOf(I),
        "damage-broken" to setOf(I, W, P),
        "action-alloy-refurb" to setOf(W),
        "action-smart" to setOf(P),
        "action-paint" to setOf(P),
        "action-pdr" to setOf(P),
        "action-windscreen" to setOf(P),
        "action-tyre" to setOf(W),
        "action-trim" to setOf(I),
        "action-powerpolish" to setOf(W, P),
        "action-touch-in" to setOf(W, P),
    )

    /** The seed rows for a database that has exactly these lists and values (a removed one still counts: it stays hidden as now). */
    fun rowsFor(listIds: Set<String>, valueIds: Set<String>): Pair<List<Triple<String, FastStep, Boolean>>, List<Pair<String, FastStep>>> {
        val lists = LIST_STEPS.filter { it.first in listIds }
        val fits = FITS.filterKeys { it in valueIds }.flatMap { (id, steps) -> FastStep.entries.filter { it in steps }.map { id to it } }
        return lists to fits
    }
}
