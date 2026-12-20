package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chessvision.ai.core.capture.SetupGuide
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.theme.ChessColors

@Composable
fun SetupGuidePanel(
    step: Int, hasFrame: Boolean, hasGuideImage: Boolean, captureActive: Boolean,
    startCapture: () -> Unit, selectFrame: () -> Unit, openCorners: () -> Unit,
    openReview: () -> Unit, skip: () -> Unit,
) {
    if (step == 5) return
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Panel(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                if (step == 4) {
                    Text("خلاص! افتح وضع التدريب للتحليل في التدريب الفردي فقط.", color = ChessColors.Mint)
                    TextButton(onClick = skip) { Text("تم") }
                } else {
                    Text("إعداد الرقعة لأول مرة", color = ChessColors.TextPrimary)
                    val titles = listOf("١. ابدأ التصوير", "٢. افتح رقعة الشطرنج، وبعدين ارجع", "٣. حدد أركان الرقعة", "٤. علّمه الرقعة")
                    val buttons = listOf(stringResource(R.string.label_start_capture), stringResource(R.string.label_use_this_screen), stringResource(R.string.label_corners), stringResource(R.string.label_board_review))
                    val actions = listOf(startCapture, if (captureActive || hasFrame) selectFrame else startCapture, openCorners, openReview)
                    for (i in titles.indices) {
                        Spacer(Modifier.height(8.dp))
                        Text((if (i < step) "✓ " else "") + titles[i], color = ChessColors.TextPrimary)
                        if (i >= step) {
                            val ready = when (i) { 1 -> hasFrame || !captureActive; 2, 3 -> hasGuideImage; else -> true }
                            Button(enabled = SetupGuide.canRun(step, i, ready), onClick = actions[i]) {
                                Text(if (i == 1 && !hasFrame && !captureActive) stringResource(R.string.label_start_capture) else buttons[i])
                            }
                        }
                    }
                    if (step == 1 && captureActive && !hasFrame) Text("لو الرقعة ما ظهرتش، افتح الأركان واختار لقطة من الصور.", color = ChessColors.TextSecondary)
                    TextButton(onClick = skip) { Text(stringResource(R.string.skip)) }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}
