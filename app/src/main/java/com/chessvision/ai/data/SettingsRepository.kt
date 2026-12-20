package com.chessvision.ai.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Threads to give the engine: every core up to four, which is what a phone can actually feed. */
fun defaultEngineThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

/** User-facing analysis and capture preferences. */
data class AppSettings(
    /** Depth the search may not pass; the time budget normally ends the search first. */
    val engineDepth: Int = 22,
    val engineThreads: Int = defaultEngineThreads(),
    val engineHashMb: Int = 64,
    /** Milliseconds each search may spend. This, not the depth, decides how fast a verdict appears. */
    val analyzeTimeMs: Int = 500,
    val autoAnalyze: Boolean = true,
    val analyzeDelayMs: Long = 1500,
    val overlayEnabled: Boolean = true,
    val showBestMove: Boolean = true,
    /**
     * Frames per second taken from the projection.
     *
     * One frame a second was the default, and with a change tracker that wants the same reading twice and
     * an engine that needs half a second, the arrow landed three seconds or more after the move (report
     * R-1). Four a second keeps the delay near half a second without asking the reader to work flat out.
     */
    val captureFps: Int = 4,
    val reviewModeAcknowledged: Boolean = false,
    /** Off by default: analysis is the point of the app, and the first-run notice says so. */
    val liveGuardEnabled: Boolean = false,
    val confidenceThreshold: Float = 0.60f,
    /** Corners the user set by hand, "x0,y0,x1,y1,x2,y2,x3,y3"; empty means auto-detect. */
    val manualQuad: String = "",
    val setupStep: Int = 0,
)

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("chessvision_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        engineDepth = prefs.getInt("engineDepth", 22),
        engineThreads = prefs.getInt("engineThreads", defaultEngineThreads()),
        engineHashMb = prefs.getInt("engineHashMb", 64),
        analyzeTimeMs = prefs.getInt("analyzeTimeMs", 500),
        autoAnalyze = prefs.getBoolean("autoAnalyze", true),
        analyzeDelayMs = prefs.getLong("analyzeDelayMs", 1500),
        overlayEnabled = prefs.getBoolean("overlayEnabled", true),
        showBestMove = prefs.getBoolean("showBestMove", true),
        captureFps = prefs.getInt("captureFps", 4),
        reviewModeAcknowledged = prefs.getBoolean("reviewModeAcknowledged", false),
        liveGuardEnabled = prefs.getBoolean("liveGuardEnabled", false),
        confidenceThreshold = prefs.getFloat("confidenceThreshold", 0.60f),
        manualQuad = prefs.getString("manualQuad", "") ?: "",
        setupStep = prefs.getInt("setupStep", 0).coerceIn(0, 5),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putInt("engineDepth", next.engineDepth)
            .putInt("engineThreads", next.engineThreads)
            .putInt("engineHashMb", next.engineHashMb)
            .putInt("analyzeTimeMs", next.analyzeTimeMs)
            .putBoolean("autoAnalyze", next.autoAnalyze)
            .putLong("analyzeDelayMs", next.analyzeDelayMs)
            .putBoolean("overlayEnabled", next.overlayEnabled)
            .putBoolean("showBestMove", next.showBestMove)
            .putInt("captureFps", next.captureFps)
            .putBoolean("reviewModeAcknowledged", next.reviewModeAcknowledged)
            .putBoolean("liveGuardEnabled", next.liveGuardEnabled)
            .putString("manualQuad", next.manualQuad)
            .putInt("setupStep", next.setupStep)
            .putFloat("confidenceThreshold", next.confidenceThreshold)
            .apply()
        _settings.value = next
    }
}
