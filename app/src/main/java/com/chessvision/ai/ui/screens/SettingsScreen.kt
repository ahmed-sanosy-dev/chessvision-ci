package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.components.StatRow
import com.chessvision.ai.ui.theme.ChessColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, onOpenLicenses: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val engine by vm.engineState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("Settings", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Engine")
                Spacer(Modifier.height(8.dp))
                Text(
                    "Each search gets a time budget, so a verdict lands a moment after a move. The depth cap only stops a fast phone from over-thinking.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text("Analysis time", fontSize = 13.sp, color = ChessColors.TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (ms in listOf(250, 500, 1000, 2000)) {
                        val selected = settings.analyzeTimeMs == ms
                        if (selected) {
                            Button(
                                onClick = { vm.setAnalyzeTime(ms) },
                                colors = ButtonDefaults.buttonColors(containerColor = ChessColors.Mint, contentColor = ChessColors.Ink),
                            ) { Text("${ms} ms") }
                        } else {
                            OutlinedButton(onClick = { vm.setAnalyzeTime(ms) }) { Text("${ms} ms") }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                SliderRow(
                    label = "Depth cap",
                    value = settings.engineDepth.toFloat(),
                    range = 6f..30f,
                    steps = 23,
                    valueText = "${settings.engineDepth}",
                ) { vm.setDepth(it.roundToInt()) }
                SliderRow(
                    label = "Threads",
                    value = settings.engineThreads.toFloat(),
                    range = 1f..8f,
                    steps = 6,
                    valueText = "${settings.engineThreads}",
                ) { vm.setThreads(it.roundToInt()) }
                SliderRow(
                    label = "Hash (MB)",
                    value = settings.engineHashMb.toFloat(),
                    range = 16f..256f,
                    steps = 14,
                    valueText = "${settings.engineHashMb}",
                ) { vm.setHash(it.roundToInt()) }
                StatRow("Engine state", if (engine.running) "running" else "stopped")
                StatRow("Binary", engine.binaryPath ?: "not resolved")
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { vm.startEngine() }) { Text(stringResource(R.string.start_restart_engine)) }
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Review mode")
                Spacer(Modifier.height(6.dp))
                Text(
                    "ChessVision is a training and review tool. Training mode is off by default and you turn it on " +
                        "for one session at a time from the home screen; the live-play guard is off by default too, and " +
                        "when you turn it on, suggestions pause by themselves while moves arrive at game pace.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                SwitchRow("Live-play guard", settings.liveGuardEnabled) { vm.setLiveGuard(it) }
                SwitchRow("Show best move in overlay", settings.showBestMove) { vm.setShowBestMove(it) }
                SwitchRow("Auto-analyse after the board settles", settings.autoAnalyze) { vm.setAutoAnalyze(it) }
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Capture")
                Spacer(Modifier.height(6.dp))
                SliderRow(
                    label = "Frames per second",
                    value = settings.captureFps.toFloat(),
                    range = 1f..4f,
                    steps = 2,
                    valueText = "${settings.captureFps}",
                ) { vm.setCaptureFps(it.roundToInt()) }
                SwitchRow("Floating overlay", settings.overlayEnabled) { vm.setOverlayEnabled(it) }
                SliderRow(
                    label = "Review threshold",
                    value = settings.confidenceThreshold,
                    range = 0.3f..0.9f,
                    steps = 11,
                    valueText = "${(settings.confidenceThreshold * 100).roundToInt()}%",
                ) { vm.setConfidenceThreshold(it) }
            }
        }

        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("Recognition learning")
                Spacer(Modifier.height(6.dp))
                Text(
                    vm.templateSummary(),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = ChessColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.learnFromLiveFrame() }) { Text(stringResource(R.string.learn_from_live_board)) }
                    OutlinedButton(onClick = { vm.clearTemplates() }) { Text(stringResource(R.string.clear)) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(onClick = onOpenLicenses, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.licences_attribution))
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, color = ChessColors.TextSecondary)
            Spacer(Modifier.weight(1f))
            Text(valueText, fontSize = 13.sp, color = ChessColors.TextPrimary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = ChessColors.TextPrimary)
        Spacer(Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
