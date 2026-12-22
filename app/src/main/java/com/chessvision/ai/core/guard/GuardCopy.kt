package com.chessvision.ai.core.guard

import android.content.Context
import com.chessvision.ai.R

/**
 * The one sentence the home screen shows about the live-play guard.
 *
 * It lives here so it can be asserted against the setting, and it reads from the Arabic resources: it used to be
 * an English literal, which is the one thing an Arabic-first screen must not show.
 */
object GuardCopy {

    fun homeSummary(context: Context, liveGuardEnabled: Boolean): String = context.getString(
        if (liveGuardEnabled) R.string.guard_on_body else R.string.guard_off_body,
    )
}
