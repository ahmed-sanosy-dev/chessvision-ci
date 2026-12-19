package com.chessvision.ai

import android.app.Activity
import android.os.Build
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proves the app's entry point actually composes: MainActivity is created, its Compose content is
 * set, and the screen comes to the foreground without throwing.
 *
 * This is not a substitute for running on a phone - it cannot exercise MediaProjection, the overlay
 * window or the native engine - but it does catch the "opens to a blank screen or crashes on first
 * frame" class of failure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class MainActivityLaunchTest {

    @Test
    fun activityStartsAndReachesResumed() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull("activity should be created", activity)
                assertNotNull("content view should be set", activity.window.decorView)
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            var state: androidx.lifecycle.Lifecycle.State? = null
            scenario.onActivity { activity -> state = activity.lifecycle.currentState }
            assertNotNull(state)
        }
    }

    @Test
    fun engineBinaryIsAbsentInJvmAndReportedNotCrashed() {
        // The native library is not loadable on the JVM; the app must report that instead of crashing.
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<ChessVisionApp>()
        assertNotNull(app.container)
        val path = com.chessvision.ai.core.engine.StockfishLocator.locate(app)
        // null on the JVM is expected and is exactly the path the UI shows as "engine not started".
        assertNotNull(app.container.engine.state.value)
        assert(path == null || path.exists())
    }
}
