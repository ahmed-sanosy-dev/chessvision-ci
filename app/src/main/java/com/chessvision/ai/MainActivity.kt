package com.chessvision.ai

import androidx.compose.ui.unit.sp
import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.chessvision.ai.core.capture.CaptureService
import com.chessvision.ai.ui.screens.CalibrateScreen
import com.chessvision.ai.ui.screens.HistoryScreen
import com.chessvision.ai.ui.screens.HomeScreen
import com.chessvision.ai.ui.screens.LicensesScreen
import com.chessvision.ai.ui.screens.LiveScreen
import com.chessvision.ai.ui.screens.ReviewScreen
import com.chessvision.ai.ui.screens.SettingsScreen
import com.chessvision.ai.ui.theme.ChessColors
import com.chessvision.ai.ui.theme.ChessVisionTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /**
     * The app is Arabic-first: the screens render from `values-ar` and the layout runs right to left,
     * whatever the device locale is. Latin digits stay in FEN, evaluation and depth (they are chess
     * notation, not prose); dates and times are Arabic.
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        val locale = java.util.Locale("ar", "EG")
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private val vm: MainViewModel by viewModels()

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            try {
                ContextCompat.startForegroundService(this, CaptureService.startIntent(this, result.resultCode, data))
                vm.onCaptureStarted()
            } catch (t: Throwable) {
                vm.setMessage(getString(R.string.capture_start_failed, t.message ?: ""))
            }
        } else {
            vm.setMessage(getString(R.string.capture_denied))
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.setMessage(
                    if (Settings.canDrawOverlays(this)) getString(R.string.overlay_granted)
                    else getString(R.string.overlay_needed)
                )
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { vm.importScreenshot(it) }
    }

    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onStart() {
        vm.setCaptureForeground(true)
        super.onStart()
    }

    override fun onStop() {
        super.onStop()
        vm.setCaptureForeground(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.startEngine()
        // Debug builds only: open a picture straight through the app's own import pipeline, so the evidence
        // run can photograph import -> read -> review -> engine without the system photo picker (which does
        // not survive an unattended emulator run). The read itself is the shipping reader on a real frame.
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) {
            intent?.getStringExtra("import_frame_path")?.let { path ->
                lifecycleScope.launch {
                    // The template bank loads from assets in a coroutine at startup; importing before it is
                    // ready reads nothing (measured on the emulator as "the reader returned nothing").
                    delay(6_000)
                    vm.importScreenshot(Uri.fromFile(java.io.File(path)))
                }
            }
        }
        setContent {
            ChessVisionTheme {
                Surface(color = ChessColors.Ink, modifier = Modifier.fillMaxSize()) {
                    ChessVisionRoot(
                        vm = vm,
                        onStartCapture = ::startCapture,
                        onStopCapture = ::stopCapture,
                        onToggleOverlay = ::toggleOverlay,
                        onImport = { importLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                    FirstRunNotice(vm)
                }
            }
        }
    }

    private fun startCapture() {
        val settings = vm.settings.value
        if (settings.overlayEnabled && !Settings.canDrawOverlays(this)) {
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        val intent = manager.createScreenCaptureIntent()
        projectionLauncher.launch(intent)
    }

    private fun stopCapture() {
        startService(CaptureService.commandIntent(this, CaptureService.ACTION_STOP))
        vm.onCaptureStopped()
    }

    private fun toggleOverlay() {
        startService(CaptureService.commandIntent(this, CaptureService.ACTION_TOGGLE_OVERLAY))
    }
}

/**
 * Said once, before anything else: analysis runs by default, and using it in a rated or
 * competitive game breaks that game's rules. The switch to pause suggestions lives in Settings.
 */
@Composable
private fun FirstRunNotice(vm: MainViewModel) {
    val settings by vm.settings.collectAsState()
    if (settings.reviewModeAcknowledged) return
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.training_review_only)) },
        text = {
            Text(
                stringResource(R.string.review_mode_notice)
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.acknowledgeReviewMode() }) { Text(stringResource(R.string.understand)) }
        },
    )
}

@Composable
private fun ChessVisionRoot(
    vm: MainViewModel,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onToggleOverlay: () -> Unit,
    onImport: () -> Unit,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val message by vm.message.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearMessage()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME

    Scaffold(
        containerColor = ChessColors.Ink,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = ChessColors.Surface) {
                for (item in Routes.items) {
                    NavigationBarItem(
                        selected = currentRoute == item.route,
                        onClick = {
                            if (currentRoute != item.route) {
                                navController.navigate(item.route) {
                                    popUpTo(Routes.HOME) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Text(item.glyph) },
                        // Six items on a phone leave about 60 dp for each label, and the Arabic labels are
                        // longer than the English ones, so they were being cut mid-word (report U-6).
                        label = {
                            Text(
                                stringResource(item.label),
                                color = if (currentRoute == item.route) ChessColors.Mint else ChessColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            NavHost(navController = navController, startDestination = Routes.HOME) {
                composable(Routes.HOME) {
                    HomeScreen(
                        vm = vm,
                        onStartCapture = onStartCapture,
                        onStopCapture = onStopCapture,
                        onToggleOverlay = onToggleOverlay,
                        onImport = onImport,
                        onOpenReview = { navController.navigate(Routes.REVIEW) },
                        onOpenCorners = { navController.navigate(Routes.CALIBRATE) },
                        onSetTraining = { requested ->
                            context.startService(CaptureService.trainingIntent(context, requested))
                        },
                        onOpenHistory = { navController.navigate(Routes.HISTORY) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenLicenses = { navController.navigate(Routes.LICENSES) },
                    )
                }
                composable(Routes.LIVE) {
                    LiveScreen(
                        vm = vm,
                        onStartCapture = onStartCapture,
                        onStopCapture = onStopCapture,
                        onOpenReview = { navController.navigate(Routes.REVIEW) },
                    )
                }
                composable(Routes.CALIBRATE) {
                    CalibrateScreen(vm = vm, onImport = onImport, onOpenReview = { navController.navigate(Routes.REVIEW) })
                }
                composable(Routes.REVIEW) {
                    ReviewScreen(vm = vm, onBack = { navController.popBackStack() })
                }
                composable(Routes.HISTORY) {
                    val sessionLabel = stringResource(R.string.session_number, 0)
                    HistoryScreen(vm = vm, onOpenEntry = { id ->
                        vm.setMessage(sessionLabel.replace("0", id.toString()))
                    })
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(vm = vm, onOpenLicenses = { navController.navigate(Routes.LICENSES) })
                }
                composable(Routes.LICENSES) {
                    LicensesScreen(onBack = { navController.popBackStack() })
                }
            }
        }
    }
}

object Routes {
    const val HOME = "home"
    const val LIVE = "live"
    const val REVIEW = "review"
    const val HISTORY = "history"
    const val CALIBRATE = "calibrate"
    const val SETTINGS = "settings"
    const val LICENSES = "licenses"

    data class Item(val route: String, @androidx.annotation.StringRes val label: Int, val glyph: String)

    val items = listOf(
        Item(HOME, R.string.nav_home, "\u2302"),
        Item(LIVE, R.string.nav_live, "\u25C9"),
        Item(REVIEW, R.string.nav_review, "\u265E"),
        Item(CALIBRATE, R.string.nav_corners, "\u2316"),
        Item(HISTORY, R.string.nav_history, "\u2637"),
        Item(SETTINGS, R.string.nav_settings, "\u2699"),
    )
}
