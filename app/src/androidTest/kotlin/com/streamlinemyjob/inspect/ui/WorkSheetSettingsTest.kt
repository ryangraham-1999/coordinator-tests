package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.core.AreaRole
import com.streamlinemyjob.inspect.core.DamageGroup
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.core.SheetCar
import com.streamlinemyjob.inspect.core.SheetFinding
import com.streamlinemyjob.inspect.core.WorkSheet
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.asKotlinRandom

/**
 * S7.5 (designs/stage-7-work-sheet-export.md choice 5, build step c): Settings > Work sheet export. Taps on the real screen move damage types and
 * area lists, and the row built from the saved settings follows. Lists and values are picked at random from whatever the seed holds.
 */
@RunWith(AndroidJUnit4::class)
class WorkSheetSettingsTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun rules() = container.repository().workSheetRules()

    private fun open(test: String): kotlin.random.Random {
        val random = random("WorkSheetSettingsTest.$test")
        ScreenWalk.prepare(instrumentation.targetContext, random)
        launchHome()
        compose.openFromHome("settings")
        compose.scrollListTo("settings-scroll", "open-work-sheet-settings")
        compose.activate("open-work-sheet-settings")
        compose.waitForTag("sheet-settings-scroll")
        return random.asKotlinRandom()
    }

    private fun scrollTo(tag: String) {
        compose.scrollListTo("sheet-settings-scroll", tag)
        compose.waitForTag(tag)
    }

    private fun damageValues() = container.repository().fastConfig().let { c ->
        val lists = c.lists.filter { it.role == Role.DAMAGE && !it.removed }.map { it.id }.toSet()
        c.values.filter { it.listId in lists && !it.removed }
    }

    private fun areaLists() = container.repository().fastConfig().lists.filter { it.role == Role.AREA && !it.removed }

    /** The row for a car with one finding of [damageId] in an ordinary area list, built from the saved settings. */
    private fun rowFor(damageId: String, listId: String): List<String> {
        val f = SheetFinding(listId, "Part", damageId, "Dent", false, emptyList())
        return WorkSheet.buildRow(SheetCar("AB12CDE", null, null, listOf(f)), rules()).cells
    }

    @Test
    fun aDamageTypeMovesBetweenPowerpolishTouchInAndNoneAndTheRowFollows() {
        val r = open("damage")
        val v = damageValues().random(r)
        val plainList = areaLists().first { rules().areaRoles[it.id] == null }.id
        val order = listOf(DamageGroup.POWERPOLISH, DamageGroup.TOUCH_IN, null).shuffled(r)
        for (target in order) {
            val tag = "sheet-damage:${v.id}:${target?.name ?: "NONE"}"
            scrollTo(tag)
            compose.activate(tag)
            compose.waitLabelled("damage ${v.id} to $target") { rules().damageGroups[v.id] == target }
            val cells = rowFor(v.id, plainList)
            assertEquals(target == DamageGroup.POWERPOLISH, cells[2].isNotEmpty())
            assertEquals(target == DamageGroup.TOUCH_IN, cells[3].isNotEmpty())
            assertEquals(target == null, cells[5].isNotEmpty())
            assertEquals(if (target == null) "" else WorkSheet.VALET, cells[1])
        }
    }

    @Test
    fun anAreaListMovesBetweenAlloysNotOnTheSheetAndByDamageAndTheRowFollows() {
        val r = open("area")
        val list = areaLists().random(r)
        val damage = damageValues().random(r).id
        for (target in listOf(AreaRole.ALLOYS, AreaRole.OFF, null).shuffled(r)) {
            val tag = "sheet-area:${list.id}:${target?.name ?: "NONE"}"
            scrollTo(tag)
            compose.activate(tag)
            compose.waitLabelled("list ${list.id} to $target") { rules().areaRoles[list.id] == target }
            val cells = rowFor(damage, list.id)
            assertEquals(target == AreaRole.ALLOYS, cells[8].isNotEmpty())
            val onSheet = cells.drop(1).any { it.isNotEmpty() }
            assertEquals(target != AreaRole.OFF, onSheet)
        }
    }

    @Test
    fun aDamageTypeAddedLaterStartsOnNone() {
        val random = random("WorkSheetSettingsTest.added")
        ScreenWalk.prepare(instrumentation.targetContext, random)
        val list = container.repository().fastConfig().lists.first { it.role == Role.DAMAGE && !it.removed }.id
        val id = (container.repository().addValue(list, "Zzz test mark") as Ok).value
        assertNull(rules().damageGroups[id])
        launchHome()
        compose.openFromHome("settings")
        compose.scrollListTo("settings-scroll", "open-work-sheet-settings")
        compose.activate("open-work-sheet-settings")
        compose.waitForTag("sheet-settings-scroll")
        scrollTo("sheet-damage:$id:NONE")
        compose.onNodeWithTag("sheet-damage:$id:NONE").assertIsSelected()
        val plainList = areaLists().first { rules().areaRoles[it.id] == null }.id
        val cells = rowFor(id, plainList)
        assertTrue(cells[5].isNotEmpty() && cells[2].isEmpty() && cells[3].isEmpty())
    }
}
