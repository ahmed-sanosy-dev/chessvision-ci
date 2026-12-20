package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.components.SectionLabel
import com.chessvision.ai.ui.theme.ChessColors

/**
 * In-app attribution. Stockfish is GPLv3 and is shipped inside this APK, so the notice has to be
 * reachable from the app itself, not only from the README.
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.label_licences), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
        Spacer(Modifier.height(12.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_stockfish))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.licence_stockfish_body),
                    fontSize = 12.sp,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_computer_vision))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.licence_opencv_body),
                    fontSize = 12.sp,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel(stringResource(R.string.label_move_rules))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.licence_chessjs_body),
                    fontSize = 12.sp,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("ChessMenthol")
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.licence_chessmenthol_body),
                    fontSize = 12.sp,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Panel(modifier = Modifier.fillMaxWidth()) {
            Column {
                SectionLabel("AndroidX")
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.licence_androidx_body),
                    fontSize = 12.sp,
                    color = ChessColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "Full licence texts ship with the project source in the LICENSES/ directory.",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = ChessColors.TextSecondary,
        )
        Spacer(Modifier.height(24.dp))
        androidx.compose.material3.OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        Spacer(Modifier.height(24.dp))
    }
}
