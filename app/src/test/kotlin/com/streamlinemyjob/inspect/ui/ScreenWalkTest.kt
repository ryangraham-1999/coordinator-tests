package com.streamlinemyjob.inspect.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.data.TestRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import com.streamlinemyjob.inspect.photo.DirPhotoFolder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `ScreenWalk` (designs/stage-4-home-and-theme.md 4.7, section 6 "ScreenWalk coverage"): every route of the real graph has a way to be
 * reached and is reached with generated data; a test graph with a route the walk does not know fails with `WALK_MISSING_ROUTE`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h960dp-xxxhdpi")
class ScreenWalkTest {
    @get:Rule
    val photoDir = org.junit.rules.TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun everyRouteOfTheRealGraphIsKnownAndReached() {
        val random = TestRandom.forTest(ScreenWalkTest::class.java.name + ".real")
        val world = ScreenWalk.prepare(ApplicationProvider.getApplicationContext(), random, DirPhotoFolder(photoDir.root))
        val host = WalkHost(compose)
        host.show()
        val graph = compose.runOnIdle { ScreenWalk.graphRoutes(host.nav) }
        ScreenWalk.requireAll(graph)
        // The other way too: an entry that is no longer in the graph is a walk that goes nowhere.
        assertEquals(graph.sorted(), ScreenWalk.routes.map { it.route }.sorted())
        for (entry in ScreenWalk.routes) {
            host.reach(entry, world)
            val now = compose.runOnIdle { host.nav.currentDestination?.route }
            assertEquals("the walk to ${entry.name}", entry.route, now)
        }
    }

    @Test
    fun aTestGraphWithAnUnknownRouteFailsNamingIt() {
        lateinit var routes: List<String>
        compose.setContent {
            val nav = rememberNavController()
            NavHost(nav, startDestination = Routes.VEHICLES) {
                composable(Routes.VEHICLES) { Text("vehicles") }
                composable("selftest-extra") { Text("extra") }
            }
            routes = ScreenWalk.graphRoutes(nav)
        }
        compose.waitForIdle()
        assertTrue("selftest-extra" in routes)
        try {
            ScreenWalk.requireAll(routes)
            fail("a route the walk does not know must fail")
        } catch (e: AssertionError) {
            assertEquals("WALK_MISSING_ROUTE selftest-extra", e.message)
        }
    }
}
