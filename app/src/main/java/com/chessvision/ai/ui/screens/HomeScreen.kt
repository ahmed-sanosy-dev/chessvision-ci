package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.ui.components.Badge
import com.chessvision.ai.ui.components.DividerLine
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.components.StatRow
import com.chessvision.ai.ui.theme.ChessColors

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onToggleOverlay: () -> Unit,
    onImport: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenCorners: () -> Unit,
    onSetTraining: (Boolean) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLicenses: () -> Unit,
) {
    val capture by vm.visionState.captureFlow.collectAsState()
    val training by vm.training.collectAsState()
    var trainingWarning by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (trainingWarning && capture.active) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { trainingWarning = false },
            title = { Text(stringResource(R.string.enable_training_analysis)) },
            text = { Text(stringResource(R.string.training_warning)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { trainingWarning = false; onSetTraining(true) }) { Text(stringResource(R.string.enable_training)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { trainingWarning = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    androidx.compose.runtime.LaunchedEffect(capture.active) { if (!capture.active) trainingWarning = false }
    val engine by vm.engineState.collectAsState()
    val settings by vm.settings.collectAsState()
    val guideImage by vm.guideImage.collectAsState()
    val hasGuideFrame by vm.hasGuideFrame.collectAsState()
    androidx.compose.runtime.LaunchedEffect(capture.active) { if (capture.active) vm.advanceGuide(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        SetupGuidePanel(
            step = settings.setupStep,
            hasFrame = hasGuideFrame,
            hasGuideImage = guideImage != null,
            captureActive = capture.active,
            startCapture = onStartCapture,
            selectFrame = vm::selectGuideFrame,
            openCorners = onOpenCorners,
            openReview = onOpenReview,
            skip = vm::skipGuide,
        )
        Text("ChessVision AI", style = androidx.compose.material3.MaterialTheme.typography.displaySmall, color = ChessColors.TextPrimary)
        Text(
            stringResource(R.string.home_subtitle),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(18.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (capture.active) ChessColors.Mint else ChessColors.Outline),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (capture.active) stringResource(R.string.screen_capture_active) else stringResource(R.string.screen_capture_off),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = ChessColors.TextPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    if (capture.active) Badge(stringResource(R.string.live_badge), ChessColors.Mint)
                }
                Spacer(Modifier.height(10.dp))
                StatRow(stringResource(R.string.frames_analysed), "${capture.framesProcessed}")
                StatRow(
                    stringResource(R.string.last_frame),
                    if (capture.lastFrameAt == 0L) "-" else "${capture.lastFrameMillis} ms",
                )
                StatRow(stringResource(R.string.floating_overlay), if (capture.overlayVisible) stringResource(R.string.visible) else stringResource(R.string.hidden))
                StatRow(stringResource(R.string.engine), if (engine.running) stringResource(R.string.stockfish_ready) else stringResource(R.string.engine_not_started))
                capture.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = ChessColors.Danger, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (capture.active) {
                        Button(
                            onClick = onStopCapture,
                            colors = ButtonDefaults.buttonColors(containerColor = ChessColors.SurfaceHigh, contentColor = ChessColors.TextPrimary),
                        ) { Text(stringResource(R.string.stop_capture)) }
                    } else {
                        Button(
                            onClick = onStartCapture,
                            colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
                        ) { Text(stringResource(R.string.start_capture)) }
                    }
                    // The floating panel and the arrow need "Display over other apps". Without it, tapping
                    // "show overlay" used to do nothing at all, which reads as a broken button: the state line
                    // now says the permission is missing and the button opens the screen that grants it.
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val canDrawOverlays = android.provider.Settings.canDrawOverlays(context)
                    OutlinedButton(
                        onClick = {
                            if (canDrawOverlays) {
                                onToggleOverlay()
                            } else {
                                context.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:${context.packageName}"),
                                    )
                                )
                            }
                        },
                    ) {
                        Text(
                            if (!canDrawOverlays) stringResource(R.string.overlay_permission_needed)
                            else if (capture.overlayVisible) stringResource(R.string.hide_overlay)
                            else stringResource(R.string.show_overlay),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.training_mode))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.label_training_body),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        // The state has to read the same whether or not capture is running: the old text said
                        // stringResource(R.string.label_on_this_session) while the switch was disabled and training was off (report U-2).
                        if (training) stringResource(R.string.training_on_session) else stringResource(R.string.training_off),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = if (training) ChessColors.Amber else ChessColors.Mint,
                    )
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Switch(
                        checked = training,
                        enabled = capture.active,
                        onCheckedChange = { requested -> if (requested) trainingWarning = true else onSetTraining(false) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.review_and_training))
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.label_review_built_for),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    com.chessvision.ai.core.guard.GuardCopy.homeSummary(
                        androidx.compose.ui.platform.LocalContext.current,
                        settings.liveGuardEnabled,
                    ),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = if (settings.liveGuardEnabled) ChessColors.Mint else ChessColors.Amber,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.import_screenshot)) }
            OutlinedButton(onClick = onOpenReview, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.review_board)) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenHistory, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.history)) }
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.settings)) }
        }

        Spacer(Modifier.height(18.dp))
        DividerLine()
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.local_processing),
            fontSize = 11.sp,
            color = ChessColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.label_licences_footer),
            fontSize = 11.sp,
            color = ChessColors.TextSecondary,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        OutlinedButton(onClick = onOpenLicenses) { Text(stringResource(R.string.licences_attribution)) }
        Spacer(Modifier.height(24.dp))
    }
}
