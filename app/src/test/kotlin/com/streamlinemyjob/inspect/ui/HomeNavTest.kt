package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.data.TestRandom
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Taps on the real home menu (generated cars and inspections present): every tile, after Cars and Back, lands on its own screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class HomeNavTest {
    @get:Rule
    val photoDir = org.junit.rules.TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    private lateinit var host: WalkHost

    private fun route() = compose.runOnIdle { host.nav.currentDestination?.route }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { host.nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun cars_back_workSheet_opensTheWorkSheet() {
        ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), TestRandom.forTest(HomeNavTest::class.java.name + ".a"), DirPhotoFolder(photoDir.root))
        host = WalkHost(compose)
        host.show()
        assertEquals(Routes.HOME, route())
        tap("home-tile:cars")
        assertEquals(Routes.VEHICLES, route())
        back()
        tap("home-tile:work-sheet")
        assertEquals(Routes.WORK_SHEET, route())
    }

    @Test
    fun everyTileAfterEveryOtherTileLandsOnItsOwnScreen() {
        ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), TestRandom.forTest(HomeNavTest::class.java.name + ".b"), DirPhotoFolder(photoDir.root))
        host = WalkHost(compose)
        host.show()
        for (first in HomeItems) for (second in HomeItems) {
            tap("home-tile:${first.id}")
            assertEquals(first.route, route())
            back()
            tap("home-tile:${second.id}")
            assertEquals(second.route, route())
            back()
        }
    }

    @Test
    fun deeperTripsThroughCarsAndInspectionsStillComeHomeToTheRightTile() {
        val world = ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), TestRandom.forTest(HomeNavTest::class.java.name + ".d"), DirPhotoFolder(photoDir.root))
        host = WalkHost(compose)
        host.show()
        tap("home-tile:cars")
        tap("vehicle-row:${world.vehicleId}")
        assertEquals(Routes.VEHICLE, route())
        tap("inspection-row:${world.inspectionId}")
        assertEquals(Routes.INSPECTION, route())
        compose.runOnUiThread { host.nav.popBackStack() }
        compose.waitForIdle()
        compose.runOnUiThread { host.nav.popBackStack() }
        compose.waitForIdle()
        compose.runOnUiThread { host.nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.HOME, route())
        tap("home-tile:work-sheet")
        assertEquals(Routes.WORK_SHEET, route())
    }
}
