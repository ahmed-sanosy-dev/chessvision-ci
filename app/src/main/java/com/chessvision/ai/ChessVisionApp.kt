package com.chessvision.ai

import android.app.Application
import com.chessvision.ai.core.capture.FrameProcessor
import com.chessvision.ai.core.capture.VisionState
import com.chessvision.ai.core.engine.EngineRepository
import com.chessvision.ai.core.guard.ReviewGuard
import com.chessvision.ai.core.guard.TrainingController
import com.chessvision.ai.core.vision.BoardQuad
import com.chessvision.ai.core.vision.TemplateBank
import com.chessvision.ai.data.ChessVisionDatabase
import com.chessvision.ai.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency container. The app is one module with a handful of long-lived objects, so a
 * plain container keeps the wiring visible instead of hiding it behind a framework.
 */
class AppContainer(application: Application) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database: ChessVisionDatabase = ChessVisionDatabase.get(application)
    val settings = SettingsRepository(application)
    val visionState = VisionState()
    val guard = ReviewGuard()

    /** In memory only: a restart always comes back with live analysis off. */
    val training = TrainingController()

    /** One bank for the whole process: the reader, the UI and persistence all use this object. */
    val templateBank: TemplateBank = TemplateBank()

    val frameProcessor: FrameProcessor by lazy {
        FrameProcessor(
            templateBank,
            visionState,
            guard,
            settings,
            guardEnabledProvider = { settings.settings.value.liveGuardEnabled },
            manualQuadProvider = { parseQuad(settings.settings.value.manualQuad) },
        )
    }

    /** "x0,y0,x1,y1,x2,y2,x3,y3" -> quad, or null when the user has not set corners. */
    fun parseQuad(text: String): BoardQuad? {
        if (text.isBlank()) return null
        val parts = text.split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size != 8) return null
        return BoardQuad(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5], parts[6], parts[7])
    }
    val engine = EngineRepository(application, settings)

    init {
        scope.launch {
            runCatching {
                application.assets.open(com.chessvision.ai.core.vision.SyntheticTemplates.ASSET)
                    .use { com.chessvision.ai.core.vision.SyntheticTemplates.load(it.readBytes()) }
            }
        }
        scope.launch {
            runCatching {
                val stored = database.templates().latest()
                if (stored != null) {
                    templateBank.replaceWith(TemplateBank.decode(stored.payload))
                    loadedTheme = stored.theme
                }
            }
        }
    }

    /** The theme whose bank is currently in the reader, so a new theme's bank is loaded once per change. */
    @Volatile
    var loadedTheme: String = ""

    fun persistTemplates(theme: String = loadedTheme) {
        val payload = templateBank.encode()
        val key = theme
        loadedTheme = key
        scope.launch {
            runCatching {
                database.templates().save(
                    com.chessvision.ai.data.TemplateEntity(
                        theme = key,
                        payload = payload,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    /** Loads the bank taught for [theme], if one exists. Returns whether a bank was found. */
    /** The templates stored for a theme, decoded, without disturbing the bank the reader is using. */
    suspend fun storedBankFor(theme: String): TemplateBank? =
        runCatching { database.templates().load(theme) }.getOrNull()?.let { TemplateBank.decode(it.payload) }

    suspend fun loadTemplatesFor(theme: String): Boolean {
        if (theme == loadedTheme) return true
        val stored = runCatching { database.templates().load(theme) }.getOrNull() ?: return false
        templateBank.replaceWith(TemplateBank.decode(stored.payload))
        loadedTheme = theme
        return true
    }

    /** How many templates are stored for each theme, newest first. */
    suspend fun templateThemeSummary(): List<Pair<String, Int>> =
        runCatching {
            database.templates().themes().mapNotNull { theme ->
                val row = database.templates().load(theme) ?: return@mapNotNull null
                theme to TemplateBank.decode(row.payload).counts().values.sum()
            }
        }.getOrDefault(emptyList())

    /**
     * Re-reads the stored templates into the one bank the reader uses.
     *
     * Kept as a named action instead of an empty stub: the report found this function doing nothing while
     * the UI claimed the templates had been reloaded.
     */
    fun reloadTemplatesIntoProcessor() {
        scope.launch {
            runCatching {
                val stored = database.templates().latest() ?: return@runCatching
                templateBank.replaceWith(TemplateBank.decode(stored.payload))
            }
        }
    }
}

class ChessVisionApp : Application() {
    lateinit var container: AppContainer
        private set

    /**
     * The app is Arabic-first everywhere, not only inside the Activity. MainActivity wraps its own base
     * context, which covers Compose, but the ViewModel reads its messages from the application context and
     * that one was still on the device locale: on an English-locale phone the snackbars came out English while
     * the screens were Arabic (measured on the emulator: "No templates learned yet" under Arabic labels).
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        val locale = java.util.Locale("ar", "EG")
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
