package com.chessvision.ai

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * First gate on the emulator: the app installs, launches and draws its home screen inside a real
 * Android system. Everything else (capture, reading, engine) builds on this.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    @Test
    fun homeScreenShowsItsControls() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(
                "home screen never showed 'Start capture'",
                device.wait(Until.hasObject(By.text("Start capture")), 30_000)
            )
            assertTrue(
                "home screen never showed the app title",
                device.hasObject(By.text("ChessVision AI"))
            )
        }
    }
}
