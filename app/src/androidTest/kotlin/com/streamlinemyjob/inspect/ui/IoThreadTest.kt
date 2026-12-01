package com.streamlinemyjob.inspect.ui

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The photo viewer crash after S4.8b ("Must run runDetachLifecycle() ...", "Detected multithreaded access to SnapshotStateObserver"): under the
 * phone tests' compose rule a screen's own coroutine (produceState, LaunchedEffect) runs on an unconfined test dispatcher, and after
 * `io { }` it carried on on the IO thread, so the screen recomposed and changed there while the main thread drew it. `io` must bring a
 * coroutine started on the main thread back to the main thread, whatever its dispatcher; called off the main thread it just runs the block.
 */
@RunWith(AndroidJUnit4::class)
class IoThreadTest {
    private val main: Thread = Looper.getMainLooper().thread

    @Test
    fun aScreenCoroutineOnAnUnconfinedTestDispatcherComesBackOnTheMainThreadAfterIo() {
        repeat(RUNS) { run ->
            val ranOn = AtomicReference<Thread>()
            val after = AtomicReference<Thread>()
            val result = AtomicReference<Int>()
            val done = CountDownLatch(1)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                // The same kind of dispatcher the compose test rule gives a screen's coroutines.
                CoroutineScope(UnconfinedTestDispatcher()).launch {
                    result.set(io { ranOn.set(Thread.currentThread()); Thread.sleep(5); run * 2 })
                    after.set(Thread.currentThread())
                    done.countDown()
                }
            }
            assertTrue("run $run finished", done.await(10, TimeUnit.SECONDS))
            assertNotSame("run $run: the block ran off the main thread", main, ranOn.get())
            assertSame("run $run: carried on on ${after.get().name}, not the main thread", main, after.get())
            assertEquals(run * 2, result.get())
        }
    }

    @Test
    fun calledOffTheMainThreadItStaysOffIt() {
        val ranOn = AtomicReference<Thread>()
        val value = runBlocking { io { ranOn.set(Thread.currentThread()); 42 } }
        assertEquals(42, value)
        assertNotSame(main, ranOn.get())
        assertNotSame(main, Thread.currentThread())
    }

    private companion object {
        const val RUNS = 20
    }
}
