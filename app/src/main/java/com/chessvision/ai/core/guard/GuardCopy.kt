package com.chessvision.ai.core.guard

/**
 * The one sentence the home screen shows about the live-play guard.
 *
 * Kept out of the composable so it can be asserted against the setting: the text has to describe
 * what the switch actually does, and the switch is off by default.
 */
object GuardCopy {

    fun homeSummary(liveGuardEnabled: Boolean): String = if (liveGuardEnabled) {
        "Live-play guard is on: suggestions pause automatically when moves arrive at game pace, " +
            "and come back after two quiet minutes or when you tap resume."
    } else {
        "Live-play guard is off. Suggestions keep updating during fast play and nothing is paused automatically."
    }
}
