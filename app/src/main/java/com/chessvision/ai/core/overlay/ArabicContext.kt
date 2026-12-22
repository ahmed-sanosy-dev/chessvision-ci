package com.chessvision.ai.core.overlay

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The context the floating card must be built from.
 *
 * The app forces Arabic in `attachBaseContext`, which covers every Activity and every context derived from
 * the application. A service does not get that: the system hands it a context built from the application's
 * base, so the card built by the overlay service came out in the device's language. Measured on the emulator,
 * whose locale is English: the card read "no analysis", "tap analyze", "review", "app", "analyze" while every
 * screen in the app was Arabic.
 */
fun Context.withArabicLocale(): Context {
    val locale = Locale("ar", "EG")
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(locale)
    configuration.setLayoutDirection(locale)
    return createConfigurationContext(configuration)
}
