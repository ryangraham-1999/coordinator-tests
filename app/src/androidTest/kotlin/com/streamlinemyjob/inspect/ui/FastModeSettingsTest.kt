package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.random.asKotlinRandom
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.FastConfig
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.openFromHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.scrollListTo
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6.5 (designs/stage-6-fast-mode.md 4.7, build step c): Settings > Fast mode. Tests switch a list, move it between steps and tick fits on the real
 * screen, and read the rules of 4.3 ([FastMode]) from the saved settings. Lists and values are picked at random from whatever the seed holds.
 */
@RunWith(AndroidJUnit4::class)
class FastModeSettingsTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun cfg(): FastConfig = container.repository().fastConfig()

    private fun open(test: String): kotlin.random.Random {
        val random = random("FastModeSettingsTest.$test")
        ScreenWalk.prepare(instrumentation.targetContext, random)
        launchHome()
        compose.openFromHome("settings")
        compose.scrollListTo("settings-scroll", "open-fast-mode")
        compose.activate("open-fast-mode")
        compose.waitForTag("fast-settings-scroll")
        return random.asKotlinRandom()
    }

    private fun scrollTo(tag: String) {
        compose.scrollListTo("fast-settings-scroll", tag)
        compose.waitForTag(tag)
    }

    private fun areaLists() = cfg().let { c -> c.lists.filter { it.role == Role.AREA && !it.removed } }

    @Test
    fun switchingAListMovesItsButtonsToSwitchedOff() {
        val r = open("switch")
        // The generated seed may have no step for a list: put a random one on a random step with the screen first.
        val list = areaLists().filter { l -> cfg().values.any { it.listId == l.id && !it.removed } }.random(r)
        val step = FastStep.entries.random(r)
        scrollTo("fast-list-step:${list.id}:${step.code}")
        compose.activate("fast-list-step:${list.id}:${step.code}")
        compose.waitLabelled("list ${list.id} on ${step.code}") { FastMode.stepOfList(list.id, cfg()) == step }
        if (!cfg().listSteps.first { it.listId == list.id }.on) {
            scrollTo("fast-list-on:${list.id}")
            compose.activate("fast-list-on:${list.id}")
            compose.waitLabelled("list ${list.id} on") { cfg().listSteps.first { it.listId == list.id }.on }
        }
        // The list must hold a live value for the buttons to show.
        assertTrue(cfg().values.any { it.listId == list.id && !it.removed })
        assertTrue(FastMode.areaOffer(step, cfg()).buttons.any { it.list.id == list.id })
        scrollTo("fast-list-on:${list.id}")
        compose.activate("fast-list-on:${list.id}")
        compose.waitLabelled("list ${list.id} off") { cfg().listSteps.first { it.listId == list.id }.on.not() }
        val off = FastMode.areaOffer(step, cfg())
        assertTrue(off.buttons.none { it.list.id == list.id })
        assertTrue(off.switchedOff.any { it.list.id == list.id })
        compose.activate("fast-list-on:${list.id}")
        compose.waitLabelled("list ${list.id} on") { cfg().listSteps.first { it.listId == list.id }.on }
        assertTrue(FastMode.areaOffer(step, cfg()).buttons.any { it.list.id == list.id })
    }

    @Test
    fun movingAListBetweenStepsAndToNone() {
        val r = open("move")
        val list = areaLists().random(r)
        for (target in FastStep.entries.shuffled(r)) {
            scrollTo("fast-list-step:${list.id}:${target.code}")
            compose.activate("fast-list-step:${list.id}:${target.code}")
            compose.waitLabelled("list ${list.id} on ${target.code}") { FastMode.stepOfList(list.id, cfg()) == target }
            val on = cfg().listSteps.first { it.listId == list.id }.on
            for (s in FastStep.entries) {
                val shown = (FastMode.areaOffer(s, cfg()).buttons.map { it.list.id } + FastMode.areaOffer(s, cfg()).switchedOff.map { it.list.id }).contains(list.id)
                assertEquals("list ${list.id} (on=$on) shown on $s with it moved to $target", s == target, shown)
            }
        }
        scrollTo("fast-list-step:${list.id}:NONE")
        compose.activate("fast-list-step:${list.id}:NONE")
        compose.waitLabelled("list ${list.id} on none") { FastMode.stepOfList(list.id, cfg()) == null }
        for (s in FastStep.entries) {
            val offer = FastMode.areaOffer(s, cfg())
            assertTrue(offer.buttons.none { it.list.id == list.id } && offer.switchedOff.none { it.list.id == list.id })
        }
    }

    @Test
    fun tickingFitsChangesWhatEachStepOffersAndUntickingAllHidesTheValue() {
        val r = open("fits")
        for (role in listOf(Role.DAMAGE, Role.ACTION)) {
            val c0 = cfg()
            // A generated seed may give the action list no values at all (the generator allows it on purpose): nothing to tick then.
            val value = c0.values.filter { v -> !v.removed && c0.lists.any { it.id == v.listId && it.role == role && !it.removed } }.randomOrNull(r) ?: continue
            for (s in FastStep.entries.shuffled(r)) {
                val had = FastMode.fits(value.id, s, cfg())
                scrollTo("fast-fit:${value.id}:${s.code}")
                compose.activate("fast-fit:${value.id}:${s.code}")
                compose.waitLabelled("fit ${value.id} ${s.code} toggled") { FastMode.fits(value.id, s, cfg()) == !had }
                val offered = if (role == Role.DAMAGE) FastMode.damageButtons(s, cfg()).map { it.id } else FastMode.fixButtons(s, cfg()).mapNotNull { it.valueId }
                assertEquals("${value.name} offered on $s", !had, value.id in offered)
            }
            // Untick every step: the value is on no step (4.3, example 3).
            for (s in FastStep.entries) {
                if (FastMode.fits(value.id, s, cfg())) {
                    scrollTo("fast-fit:${value.id}:${s.code}")
                    compose.activate("fast-fit:${value.id}:${s.code}")
                    compose.waitLabelled("fit ${value.id} ${s.code} off") { !FastMode.fits(value.id, s, cfg()) }
                }
            }
            assertTrue(FastMode.stepsOf(value.id, cfg()).isEmpty())
            for (s in FastStep.entries) {
                val offered = if (role == Role.DAMAGE) FastMode.damageButtons(s, cfg()).map { it.id } else FastMode.fixButtons(s, cfg()).mapNotNull { it.valueId }
                assertFalse(value.id in offered)
            }
        }
    }
}
