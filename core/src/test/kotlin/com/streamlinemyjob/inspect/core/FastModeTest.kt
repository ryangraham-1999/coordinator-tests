package com.streamlinemyjob.inspect.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fast mode's rules (stage 6 design 4.2 to 4.4, section 6): random lists, values, steps, switches and fits. */
class FastModeTest {
    private val rnd = TestRandom.forTest("FastModeTest")

    private fun randomConfig(): FastConfig {
        val lists = ArrayList<FastList>()
        val values = ArrayList<FastValue>()
        val n = rnd.nextInt(2, 9)
        repeat(n) { i ->
            val role = Role.entries[rnd.nextInt(3)]
            lists.add(FastList("L${rnd.nextInt(1000)}-$i", role, "List $i ${rnd.nextInt()}", rnd.nextInt(0, 6), role == Role.AREA && rnd.nextInt(5) == 0))
        }
        for (l in lists) repeat(rnd.nextInt(0, 7)) { j ->
            values.add(FastValue("${l.id}-v$j", l.id, "V ${rnd.nextInt()}", rnd.nextInt(0, 9), rnd.nextInt(4) == 0))
        }
        val steps = lists.filter { rnd.nextInt(4) != 0 }.map { FastListStep(it.id, if (rnd.nextInt(5) == 0) null else FastStep.entries[rnd.nextInt(3)], rnd.nextBoolean()) }
        val fits = HashSet<Pair<String, FastStep>>()
        for (v in values) for (s in FastStep.entries) if (rnd.nextInt(3) == 0) fits.add(v.id to s)
        return FastConfig(lists, values, steps, fits)
    }

    @Test
    fun areaButtonsAreExactlyTheSwitchedOnListsLiveValuesInOrder() {
        repeat(300) {
            val c = randomConfig()
            for (step in FastStep.entries) {
                val offer = FastMode.areaOffer(step, c)
                val expectedOn = c.lists.filter { l ->
                    l.role == Role.AREA && !l.removed && c.listSteps.any { it.listId == l.id && it.step == step && it.on }
                }.sortedBy { it.position }.flatMap { l -> c.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }
                assertEquals(expectedOn.map { it.id }, offer.buttons.map { it.value.id })
                val expectedOff = c.lists.filter { l ->
                    l.role == Role.AREA && !l.removed && c.listSteps.any { it.listId == l.id && it.step == step && !it.on }
                }.sortedBy { it.position }.map { it.id }
                assertEquals(expectedOff, offer.switchedOff.map { it.list.id })
                for (g in offer.switchedOff) {
                    assertEquals("${g.list.name} (switched off)", g.heading)
                    assertTrue(g.values.none { it.removed })
                }
                assertTrue(offer.buttons.none { it.value.removed || it.list.removed })
            }
        }
    }

    @Test
    fun switchingAListOffMovesItsValuesToTheGreyedGroup() {
        val c = randomConfig()
        val row = c.listSteps.firstOrNull { it.step != null && c.lists.any { l -> l.id == it.listId && l.role == Role.AREA && !l.removed } } ?: return
        val on = c.copy(listSteps = c.listSteps.map { if (it === row) it.copy(on = true) else it })
        val off = c.copy(listSteps = c.listSteps.map { if (it === row) it.copy(on = false) else it })
        val step = row.step!!
        assertTrue(FastMode.areaOffer(step, off).buttons.none { it.list.id == row.listId })
        assertTrue(FastMode.areaOffer(step, off).switchedOff.any { it.list.id == row.listId })
        assertTrue(FastMode.areaOffer(step, on).switchedOff.none { it.list.id == row.listId })
    }

    @Test
    fun damageAndFixButtonsAreTheFittingLiveValues() {
        repeat(300) {
            val c = randomConfig()
            for (step in FastStep.entries) {
                val damage = c.lists.filter { it.role == Role.DAMAGE && !it.removed }.sortedBy { it.position }
                    .flatMap { l -> c.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }
                    .filter { (it.id to step) in c.fits }
                assertEquals(damage.map { it.id }, FastMode.damageButtons(step, c).map { it.id })
                val fix = FastMode.fixButtons(step, c)
                assertEquals(null, fix.first().valueId)
                assertEquals("No action", fix.first().name)
                val action = c.lists.filter { it.role == Role.ACTION && !it.removed }.sortedBy { it.position }
                    .flatMap { l -> c.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }
                    .filter { (it.id to step) in c.fits }
                assertEquals(action.map { it.id }, fix.drop(1).map { it.valueId })
            }
        }
    }

    @Test
    fun aValueWithNoFitRowsIsOnNoStepAndANewValueIsOnAllThree() {
        val c = FastConfig(
            listOf(FastList("d", Role.DAMAGE, "Damage", 0, false)),
            listOf(FastValue("none", "d", "None", 0, false), FastValue("added", "d", "Water mark", 1, false)),
            emptyList(),
            FastMode.stepsForNewValue().map { "added" to it }.toSet(),
        )
        for (s in FastStep.entries) {
            assertEquals(listOf("added"), FastMode.damageButtons(s, c).map { it.id })
            assertEquals(setOf(FastStep.INTERIOR, FastStep.WHEELS, FastStep.PANELS), FastMode.stepsOf("added", c))
        }
        assertEquals(emptySet<FastStep>(), FastMode.stepsOf("none", c))
        // worked example 3: untick Wheels and Panels, then Interior
        val one = c.copy(fits = setOf("added" to FastStep.INTERIOR))
        assertEquals(listOf("added"), FastMode.damageButtons(FastStep.INTERIOR, one).map { it.id })
        assertTrue(FastMode.damageButtons(FastStep.WHEELS, one).isEmpty())
        assertTrue(FastMode.damageButtons(FastStep.INTERIOR, one.copy(fits = emptySet())).isEmpty())
    }

    @Test
    fun aListWithNoRowOrANullStepIsOnNoStep() {
        val list = FastList("new", Role.AREA, "New", 0, false)
        val v = FastValue("new-a", "new", "A", 0, false)
        for (rows in listOf(emptyList(), listOf(FastListStep("new", null, true)))) {
            val c = FastConfig(listOf(list), listOf(v), rows, emptySet())
            assertEquals(null, FastMode.stepOfList("new", c))
            for (s in FastStep.entries) {
                assertTrue(FastMode.areaOffer(s, c).buttons.isEmpty())
                assertTrue(FastMode.areaOffer(s, c).switchedOff.isEmpty())
            }
        }
    }

    @Test
    fun tabTicksFollowFindingsAndNothingFoundNotes() {
        repeat(200) {
            val findings = FastStep.entries.filter { rnd.nextBoolean() }.toSet()
            val checked = FastStep.entries.filter { rnd.nextBoolean() }.toSet()
            val ticks = FastMode.tabTicks(findings, checked)
            assertTrue(ticks.getValue(FastTab.MILEAGE))
            for (s in FastStep.entries) assertEquals(s in findings || s in checked, ticks.getValue(FastTab.entries.first { it.step == s }))
        }
    }

    @Test
    fun addFindingsOpensTheFirstStepWithNoTickAndTheLinesFollowStepOrder() {
        repeat(200) {
            val findings = FastStep.entries.filter { rnd.nextBoolean() }.toSet()
            val checked = FastStep.entries.filter { rnd.nextBoolean() }.toSet()
            val ticks = FastMode.tabTicks(findings, checked)
            val want = FastStep.entries.firstOrNull { it !in findings && it !in checked }
            assertEquals(want?.let { s -> FastTab.entries.first { it.step == s } } ?: FastTab.INTERIOR, FastMode.firstUntickedTab(ticks))
            assertEquals(FastStep.entries.filter { it in checked }.map { it.label + ": nothing found" }, FastMode.nothingFoundLines(checked).map { it.second })
        }
    }

    @Test
    fun textsAndCodes() {
        assertEquals("Step 2 of 4: Which part?", FastMode.findingStepText(2))
        assertEquals("Step 3 of 4: Damage", FastMode.findingStepText(3))
        assertEquals("Step 4 of 4: Fix", FastMode.findingStepText(4))
        assertEquals("Interior: nothing found", FastMode.nothingFoundText(FastStep.INTERIOR))
        assertEquals(FastStep.WHEELS, FastStep.fromCode("WHEELS"))
        assertEquals(null, FastStep.fromCode("MILEAGE"))
        assertEquals(null, FastStep.fromCode(null))
        assertFalse(runCatching { FastMode.findingStepText(5) }.isSuccess)
    }

    @Test
    fun theSeedMatchesTheOwnersTable() {
        val seed = Seed.parse(java.io.File("../app/src/main/assets/seed/lists.json").readText()).let { (it as Seed.Valid).seed }
        val listIds = seed.lists.map { it.id }.toSet()
        val valueIds = seed.lists.flatMap { l -> l.values.map { it.id } }.toSet()
        val (lists, fits) = FastModeSeed.rowsFor(listIds, valueIds)
        assertEquals(listOf("interior", "alloys", "tyres", "panels"), lists.map { it.first })
        assertEquals(listOf(true, true, false, true), lists.map { it.third })
        assertEquals(FastModeSeed.FITS.values.sumOf { it.size }, fits.size)
        val byValue = fits.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        fun steps(id: String) = byValue[id] ?: emptySet()
        val i = FastStep.INTERIOR; val w = FastStep.WHEELS; val p = FastStep.PANELS
        assertEquals(setOf(i, w, p), steps("damage-scratch")); assertEquals(setOf(i, w, p), steps("damage-scuff"))
        assertEquals(setOf(p), steps("damage-dent")); assertEquals(setOf(w, p), steps("damage-chip"))
        assertEquals(setOf(i, p), steps("damage-crack")); assertEquals(setOf(w), steps("damage-kerbed"))
        assertEquals(setOf(p), steps("damage-corrosion")); assertEquals(setOf(i), steps("damage-tear"))
        assertEquals(setOf(i), steps("damage-stain")); assertEquals(setOf(i), steps("damage-burn"))
        assertEquals(setOf(i, w, p), steps("damage-broken"))
        assertEquals(setOf(w), steps("action-alloy-refurb")); assertEquals(setOf(p), steps("action-smart"))
        assertEquals(setOf(p), steps("action-paint")); assertEquals(setOf(p), steps("action-pdr"))
        assertEquals(setOf(p), steps("action-windscreen")); assertEquals(setOf(w), steps("action-tyre"))
        assertEquals(setOf(i), steps("action-trim"))
        assertEquals(emptySet<FastStep>(), steps("action-valet")); assertEquals(emptySet<FastStep>(), steps("action-mechanical"))
        // every seed value id the table names exists in the bundled seed
        assertTrue(FastModeSeed.FITS.keys.all { it in valueIds })
        // a database with other lists gets no rows for ids it lacks
        assertEquals(emptyList<Any>(), FastModeSeed.rowsFor(setOf("x"), setOf("y")).first)
        assertEquals(emptyList<Any>(), FastModeSeed.rowsFor(setOf("x"), setOf("y")).second)
    }

    @Test
    fun panelsRegionsAreTappableOnlyWhenTheirValueIsASwitchedOnPanelsButton() {
        repeat(300) {
            val c = randomConfig()
            val buttons = FastMode.areaOffer(FastStep.PANELS, c).buttons.map { it.value.id }
            val allValues = c.values.map { it.id }
            // Random links: some regions point at Panels buttons, some at other values, some at nothing.
            val links = (0 until rnd.nextInt(0, 12)).associate { "R$it" to (if (rnd.nextInt(4) == 0 || allValues.isEmpty()) null else allValues[rnd.nextInt(allValues.size)]) }
            val offer = FastMode.panelsOffer(c, links)
            assertEquals(links.filter { it.value != null && it.value in buttons }.keys, offer.tappable.keys)
            assertTrue(offer.tappable.values.all { it in buttons })
            // A button is under the drawing exactly when no tappable region reaches it.
            assertEquals(buttons.filter { it !in offer.tappable.values }, offer.offDrawing.map { it.value.id })
        }
    }
}

class FastSaveLabelTest {
    @org.junit.Test
    fun tryAgainOnlyAfterAPhotoFailedAndNothingIsBeingStored() {
        for (saving in listOf(false, true)) for (failed in listOf(false, true)) {
            val label = FastMode.saveLabel(saving, failed)
            // The 12 Dec bug: the button said "Try again" while photos were still being stored.
            if (saving) org.junit.Assert.assertEquals("Saving...", label)
            else org.junit.Assert.assertEquals(if (failed) "Try again" else "Save", label)
        }
    }
}
