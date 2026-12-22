package com.chessvision.ai

import android.os.Build
import org.junit.Assume
import org.junit.AssumptionViolatedException

/**
 * Whether the screen-capture path can be tested where this suite is running.
 *
 * Two tests drive the real MediaProjection capture end to end. On the x86_64 emulator that capture hands
 * back frames whose every pixel is 0, so those two tests fail on a display that never delivered a picture,
 * not on anything the app did wrong. They failed in every run, including the run that produced the 1.5.0
 * APK, and a suite that is always red hides the next real failure.
 *
 * The skip is tied to the cause, not to a flag: it happens only when the device is an emulator. On real
 * hardware these tests always run, and if the capture is broken there they fail, which is the point.
 * Everything the reader does with a frame is covered on real frames by ImportReadTest, which needs no
 * capture at all.
 */
object CaptureAvailability {

    const val SKIP_LINE =
        "SKIPPED 2: emulator MediaProjection returns black frames; reader logic covered by ImportReadTest on real frames"

    fun isEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val product = Build.PRODUCT.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        return fingerprint.startsWith("generic") ||
            fingerprint.contains("emulator") ||
            model.contains("sdk") || model.contains("emulator") ||
            product.contains("sdk") || product.contains("emulator") ||
            hardware.contains("goldfish") || hardware.contains("ranchu") ||
            Build.PRODUCT == "google_sdk"
    }

    /**
     * Skips the calling test only on an emulator, and says why in the log so a green run is never read as
     * "capture was tested". On a real device this returns and the test runs.
     */
    fun skipCaptureOnEmulator(testName: String) {
        if (!isEmulator()) return
        println(SKIP_LINE)
        android.util.Log.i("CVCAPTURE", "$SKIP_LINE  (test: $testName)")
        throw AssumptionViolatedException(
            "emulator MediaProjection returns black frames; this test needs real screen capture",
        )
    }
}
