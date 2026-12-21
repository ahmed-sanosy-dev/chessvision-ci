package com.chessvision.ai.core.guide

/**
 * The first-run instruction on the Live tab, shown while screen capture is off.
 *
 * Measured on the device and on the JVM: with only the built-in templates the reader returns nothing for a
 * real game frame ("Black has 0 kings"), and the emulator hands over blank frames. A person opening this app
 * for the first time cannot be expected to work out the order (teach the theme once, then open the game, then
 * start capture) from the buttons alone, so the order is written on the screen.
 *
 * Kept as a plain rule with no Android or Compose types so the JVM harness can test it
 * (tools/FirstRunGuideTest.java). The words live in res/values/strings_ui.xml and res/values-ar/strings_ui.xml.
 */
object FirstRunGuide {

    /** Numbered steps. Each one has a matching first_run_step_N string in both resource files. */
    const val STEP_COUNT = 6

    /**
     * Shown only while capture is off: once capture runs, the Live tab has real state to show and a
     * first-run list above it would push the board off the screen.
     *
     * The order is capture first, teaching second, because the teach card only exists while capture is
     * running (LiveScreen shows it under `capture.active && !taught`). The first version of this list put
     * teaching before capture, which asked the user to press a button that was not on the screen.
     */
    fun shouldShow(captureActive: Boolean): Boolean = !captureActive
}
