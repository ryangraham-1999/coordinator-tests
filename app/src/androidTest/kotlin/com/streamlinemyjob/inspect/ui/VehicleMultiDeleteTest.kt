package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamlinemyjob.inspect.data.Ok
import com.streamlinemyjob.inspect.testdata.RegGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.click
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.reset
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launch
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForNoTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Cars list: hold a car to start selecting, tap more, Delete removes all the ticked cars after one question. */
@RunWith(AndroidJUnit4::class)
class VehicleMultiDeleteTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    @get:Rule(order = 1)
    val closeApp = CloseAppRule()

    /** The tick marks sit inside the row's merged semantics, so they are only found in the unmerged tree. */
    private fun waitUnmerged(tag: String) = compose.waitUntil(ScreenTestSupport.WAIT_MS) {
        compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun step(n: Int, ids: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { throw AssertionError("step $n ($ids): ${e.message}", e) }
    }

    @Test
    fun holdSelectAndDeleteSeveralCars() {
        reset()
        val gen = RegGenerator(random("${VehicleMultiDeleteTest::class.qualifiedName}.hold"))
        val repo = container.repository()
        val ids = HashSet<String>()
        while (ids.size < 4) {
            val r = repo.addVehicle(gen.next().typed)
            if (r is Ok) ids += r.value
        }
        val (a, b, c, d) = ids.toList()
        launch().use {
            step(1, "a=$a b=$b c=$c") { compose.waitForTag("vehicle-row:$a") }
            // A hold starts selecting; a plain tap then ticks instead of opening the car.
            compose.onNodeWithTag("vehicle-row:$a").performTouchInput { longClick() }
            step(2, "a=$a b=$b c=$c") { waitUnmerged("vehicle-ticked:$a") }
            step(3, "a=$a b=$b c=$c") { compose.click("vehicle-row:$b") }
            step(4, "a=$a b=$b c=$c") { waitUnmerged("vehicle-ticked:$b") }
            step(5, "a=$a b=$b c=$c") { waitUnmerged("vehicle-unticked:$c") }
            // Tapping a ticked car unticks it; tick it again.
            step(6, "a=$a b=$b c=$c") { compose.click("vehicle-row:$b") }
            step(7, "a=$a b=$b c=$c") { waitUnmerged("vehicle-unticked:$b") }
            step(8, "a=$a b=$b c=$c") { compose.click("vehicle-row:$b") }
            step(9, "a=$a b=$b c=$c") { waitUnmerged("vehicle-ticked:$b") }

            // Cancel on the question keeps everything.
            step(10, "a=$a b=$b c=$c") { compose.click("vehicle-select-delete") }
            step(11, "a=$a b=$b c=$c") { compose.waitForTag("delete-text") }
            step(12, "a=$a b=$b c=$c") { compose.click("cancel") }
            step(13, "a=$a b=$b c=$c") { compose.waitForNoTag("delete-text") }
            assertEquals(4, repo.searchVehicles("").size)

            step(14, "a=$a b=$b c=$c") { compose.click("vehicle-select-delete") }
            step(15, "a=$a b=$b c=$c") { compose.waitForTag("confirm") }
            step(16, "a=$a b=$b c=$c") { compose.click("confirm") }
            step(17, "a=$a b=$b c=$c") { compose.waitForNoTag("vehicle-row:$a") }
            step(18, "a=$a b=$b c=$c") { compose.waitForNoTag("vehicle-row:$b") }
            step(19, "a=$a b=$b c=$c") { compose.waitForTag("vehicle-new") }
            step(20, "a=$a b=$b c=$c") { compose.waitForTag("vehicle-row:$c") }
            step(21, "a=$a b=$b c=$c") { compose.waitForTag("vehicle-row:$d") }
            assertEquals(setOf(c, d), repo.searchVehicles("").map { it.id }.toSet())
        }
    }

    @Test
    fun cancelLeavesSelecting() {
        reset()
        val gen = RegGenerator(random("${VehicleMultiDeleteTest::class.qualifiedName}.cancel"))
        val repo = container.repository()
        val id = (repo.addVehicle(gen.next().typed) as Ok).value
        launch().use {
            compose.waitForTag("vehicle-row:$id")
            compose.onNodeWithTag("vehicle-row:$id").performTouchInput { longClick() }
            compose.waitForTag("vehicle-select-cancel")
            compose.click("vehicle-select-cancel")
            compose.waitForTag("vehicle-new")
            compose.waitForTag("vehicle-row:$id")
            assertEquals(1, repo.searchVehicles("").size)
        }
    }
}
