package com.streamlinemyjob.inspect.ui

import android.app.Activity
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Closes every activity the test left open, after the test and before the compose rule tears down. Use it as the rule just inside the compose rule
 * (`@get:Rule(order = 0)` compose, `@get:Rule(order = 1)` this).
 *
 * Why: the v1 compose rule ends with `frameClockCoroutineScope.runTest {}`, which runs a frame that is still waiting ON THE TEST THREAD, and that
 * frame lays out every screen still showing. If the app is still open, the main thread can be laying out the same screen at that moment, and Compose
 * stops with "performMeasureAndLayout called during measure layout" (seen on FastDamageFixTest, 14 Dec 2026, stack through
 * AndroidComposeUiTestEnvironment.withTestCoroutines). With the app closed first there is no screen left to lay out twice. The app itself never runs
 * that test frame clock, so this cannot happen on a phone.
 */
class CloseAppRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } finally {
                closeAll()
            }
        }
    }

    private fun closeAll() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = System.nanoTime() + 10_000L * 1_000_000
        while (System.nanoTime() < deadline) {
            var open: List<Activity> = emptyList()
            instrumentation.runOnMainSync {
                val monitor = ActivityLifecycleMonitorRegistry.getInstance()
                open = Stage.entries.filter { it != Stage.DESTROYED }.flatMap { monitor.getActivitiesInStage(it) }
                open.forEach { if (!it.isFinishing) it.finish() }
            }
            if (open.isEmpty()) return
            instrumentation.waitForIdleSync()
            Thread.sleep(20)
        }
    }
}
