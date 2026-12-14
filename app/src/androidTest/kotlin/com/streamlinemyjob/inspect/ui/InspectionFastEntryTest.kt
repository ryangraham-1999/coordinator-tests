package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.assertTextEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.testdata.PointSampler
import com.streamlinemyjob.inspect.ui.DrawingTestSupport.drawing
import com.streamlinemyjob.inspect.ui.DrawingTestSupport.has
import com.streamlinemyjob.inspect.ui.DrawingTestSupport.tapUnits
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.snapshot
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import com.streamlinemyjob.inspect.TestHooks
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6.9 (designs/stage-6-fast-mode.md 4.8, build step g): the inspection screen's side of fast mode. The nothing-found lines under the mileage, the
 * bottom button "Add findings" opening fast mode on the first step with no tick, and a tap on a car part opening fast mode on the part's step with
 * no finding added (no dot). The area lists are put on steps through the repository, so no test depends on a list's name.
 */
@RunWith(AndroidJUnit4::class)
class InspectionFastEntryTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private fun route(): String? {
        var r: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { r = TestHooks.nav()?.currentDestination?.route }
        return r
    }

    private fun tabOnScreen(): FastStep? =
        FastStep.entries.firstOrNull { has(compose, "fast-step:${it.code}") }

    @Test
    fun tappingACarPartAddsDamageToThatPartWithoutPickingItAgain() {
        val random = random("InspectionFastEntryTest.damage")
        DrawingTestSupport.setUp(random, generated = true)
        val repo = container.repository()
        val (vehicle, inspection) = DrawingTestSupport.vehicleWithInspection(random)
        val linked = DrawingTestSupport.linkedAndOffered()
        val valueList = repo.fastConfig().values.associate { it.id to it.listId }
        // Every linked list on Interior with every damage type fitting, so the tap has a step and the Damage step has buttons.
        valueList.values.filter { it in linked.values.mapNotNull { v -> valueList[v] } }.distinct().forEach {
            repo.setFastListStep(it, FastStep.INTERIOR.code)
            repo.setFastListOn(it, true)
        }
        repo.fastConfig().let { c -> c.values.filter { v -> c.lists.any { it.id == v.listId && !it.removed && (it.role == com.streamlinemyjob.inspect.core.Role.DAMAGE || it.role == com.streamlinemyjob.inspect.core.Role.ACTION) } && !v.removed } }
            .forEach { repo.setFastValueFit(it.id, FastStep.INTERIOR.code, true) }
        TestHooks.usePhotoFolder(com.streamlinemyjob.inspect.photo.TestDocumentsProvider.treeUri(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext, sub = "Photos/Coordinator"))
        val before = snapshot().findings.map { it.id }.toSet()
        launch().use {
            openInspection(vehicle, inspection)
            val region = linked.keys.shuffled(random).first()
            val area = linked.getValue(region)
            val point = PointSampler.inside(random, drawing, region)
            tapUnits(compose, point.x, point.y)
            // The photo step opens (a photo is optional), then straight to Damage: no Which part? step.
            compose.waitForTag("pending-next")
            assertTrue(route()!!.startsWith("fast-finding/"))
            compose.click("pending-next")
            compose.waitForTag("fast-damage")
            assertTrue("no part buttons", !has(compose, "fast-part"))
            val damage = FastMode.damageButtons(FastStep.INTERIOR, repo.fastConfig()).first()
            compose.click("damage:${damage.id}")
            compose.waitForTag("fast-fix")
            compose.click("fix:none")
            compose.click("fast-save")
            compose.waitLabelled("back on fast mode (now ${route()})") { route()?.startsWith("fast/") == true }
            val saved = repo.findingsForInspection(inspection).first { it.id !in before }
            assertEquals(area, saved.areaValueId)
            assertEquals(damage.id, saved.damageValueId)
        }
    }

    private fun openInspection(vehicleId: String, inspectionId: String) {
        compose.click("vehicle-row:$vehicleId")
        compose.click("inspection-row:$inspectionId")
        compose.waitForTag("finding-add")
        container.classicAddFinding = false
        // The screen read the flag when it was composed; leave and come back so it shows the fast mode way.
        InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack() }
        compose.click("inspection-row:$inspectionId")
        compose.waitForTag("finding-add")
    }

    @Test
    fun nothingFoundLinesAndAddFindingsOpenTheFirstStepWithNoTick() {
        val random = random("InspectionFastEntryTest.button")
        DrawingTestSupport.setUp(random, generated = false)
        val repo = container.repository()
        val (vehicle, inspection) = DrawingTestSupport.vehicleWithInspection(random)
        launch().use {
            openInspection(vehicle, inspection)
            compose.onNodeWithTagText("finding-add", "Add findings")
            // Nothing recorded: no lines, and the button opens Interior.
            assertTrue(FastStep.entries.none { has(compose, "nothing-found:${it.code}") })
            compose.click("finding-add")
            compose.waitForTag("fast-step:${FastStep.INTERIOR.code}")
            assertEquals(Routes.FAST, route())
            InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack() }
            compose.waitForTag("finding-add")

            // Interior and Panels recorded: two lines in step order, and the button opens Wheels.
            repo.setStepChecked(inspection, FastStep.PANELS.code, true)
            repo.setStepChecked(inspection, FastStep.INTERIOR.code, true)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack() }
            compose.click("inspection-row:$inspection")
            compose.waitForTag("nothing-found:${FastStep.INTERIOR.code}").assertTextEquals(FastMode.nothingFoundText(FastStep.INTERIOR))
            compose.waitForTag("nothing-found:${FastStep.PANELS.code}").assertTextEquals(FastMode.nothingFoundText(FastStep.PANELS))
            assertTrue(!has(compose, "nothing-found:${FastStep.WHEELS.code}"))
            compose.click("finding-add")
            compose.waitForTag("fast-step:${FastStep.WHEELS.code}")

            // All three recorded: Interior again.
            repo.setStepChecked(inspection, FastStep.WHEELS.code, true)
            // Fast mode is on top of the inspection screen here: Back twice reaches the car's screen.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack(); TestHooks.nav()!!.popBackStack() }
            compose.click("inspection-row:$inspection")
            compose.waitForTag("nothing-found:${FastStep.WHEELS.code}")
            compose.click("finding-add")
            compose.waitForTag("fast-step:${FastStep.INTERIOR.code}")
        }
    }

    @Test
    fun tappingACarPartOpensFastModeOnItsStepAndStartsAFinding() {
        val random = random("InspectionFastEntryTest.tap")
        DrawingTestSupport.setUp(random, generated = true)
        val repo = container.repository()
        val (vehicle, inspection) = DrawingTestSupport.vehicleWithInspection(random)
        // Every area list with a linked, offered region goes to a step round robin; one list is taken off every step.
        val linked = DrawingTestSupport.linkedAndOffered()
        val valueList = repo.fastConfig().values.associate { it.id to it.listId }
        val lists = linked.values.mapNotNull { valueList[it] }.distinct().sorted()
        assertTrue("no linked area list", lists.isNotEmpty())
        // With two or more linked lists the last one is taken off every step; with one, every tap must open fast mode.
        val offStep = if (lists.size >= 2) lists.last() else null
        lists.forEachIndexed { i, l ->
            repo.setFastListStep(l, if (l == offStep) null else FastStep.entries[i % FastStep.entries.size].code)
            repo.setFastListOn(l, true)
        }
        val before = snapshot().findings.size
        launch().use {
            openInspection(vehicle, inspection)
            for (region in linked.keys.shuffled(random).take(4)) {
                val list = valueList.getValue(linked.getValue(region))
                val point = PointSampler.inside(random, drawing, region)
                tapUnits(compose, point.x, point.y)
                if (list == offStep) {
                    // A part on no step does nothing.
                    compose.waitLabelled("a settle") { true }
                    assertEquals(Routes.INSPECTION, route())
                } else {
                    val want = FastStep.entries[lists.indexOf(list) % FastStep.entries.size]
                    // 14 Dec: the tap also starts a damage finding on the part, on top of fast mode (no photo folder here, so the folder step comes first).
                    compose.waitLabelled("the finding started on top (now ${route()})") { route()?.startsWith("fast-finding/") == true || route()?.startsWith("photo-folder") == true }
                    InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack() }
                    compose.waitForTag("fast-step:${want.code}")
                    InstrumentationRegistry.getInstrumentation().runOnMainSync { TestHooks.nav()!!.popBackStack() }
                    compose.waitForTag("finding-add")
                }
            }
            // A tap in a gap (off the car) does nothing here as well.
            tapUnits(compose, 500.0, 60.0)
            assertEquals(Routes.INSPECTION, route())
            assertEquals("no finding was added", before, snapshot().findings.size)
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onNodeWithTagText(tag: String, text: String) {
        waitForTag(tag).assertTextEquals(text)
    }
}
