package com.chessvision.ai

import android.Manifest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * First gate on the emulator: the app installs, launches and draws its home screen inside a real
 * Android system. Everything else (capture, reading, engine) builds on this.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var device: UiDevice

    @Before
    fun prepareDevice() {
        device = UiDevice.getInstance(instrumentation)
        val automation = instrumentation.uiAutomation
        // A runtime permission dialog was covering the home screen on the first run (measured on
        // the emulator: GrantPermissionsActivity appeared and paused the activity).
        runCatching {
            automation.executeShellCommand(
                "pm grant com.chessvision.ai.debug ${Manifest.permission.POST_NOTIFICATIONS}"
            ).close()
        }
        runCatching {
            automation.executeShellCommand(
                "appops set com.chessvision.ai.debug SYSTEM_ALERT_WINDOW allow"
            ).close()
        }
        dismissSystemDialog()
    }

    /** Clicks through a permission dialog if one is up. */
    private fun dismissSystemDialog() {
        for (label in listOf("Allow", "While using the app", "OK", "Got it")) {
            val node = device.findObject(By.text(label))
            if (node != null) {
                node.click()
                device.waitForIdle()
                return
            }
        }
    }

    @Test
    fun homeScreenShowsItsControls() {
        ActivityScenario.launch(MainActivity::class.java).use {
            dismissSystemDialog()
            assertTrue(
                "home screen never showed the app title",
                device.wait(Until.hasObject(By.text("ChessVision AI")), 60_000)
            )
            // The app UI is Arabic now; the labels are checked in both languages so the smoke test
            // measures the screen, not the locale (measured: this test failed with "showed neither the
            // first-run guide nor a capture button" once the Arabic strings landed).
            val hasStart = device.hasObject(By.text("Start capture")) ||
                device.hasObject(By.text("ابدأ الالتقاط"))
            val hasStop = device.hasObject(By.text("Stop capture")) ||
                device.hasObject(By.text("إيقاف الالتقاط"))
            val hasGuide = device.hasObject(By.text("إعداد الرقعة لأول مرة"))
            assertTrue(
                "home screen showed neither the first-run guide nor a capture button",
                hasStart || hasStop || hasGuide
            )
        }
    }
}
