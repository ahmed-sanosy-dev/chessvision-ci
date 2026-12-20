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
                    "This app bundles Stockfish, the open-source chess engine, as a native library.\n" +
                        "Copyright (C) 2004-2026 the Stockfish developers (see AUTHORS).\n" +
                        "Licensed under the GNU General Public License, version 3.\n" +
                        "Source: https://github.com/official-stockfish/Stockfish\n" +
                        "ChessVision AI itself is distributed under the GPLv3 so the bundled engine's terms are honoured.",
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
                    "The board detector and piece recogniser implement techniques from OpenCV " +
                        "(integral images, Otsu-style thresholding, normalised cross-correlation). " +
                        "OpenCV is licensed under the Apache License 2.0.\n" +
                        "Source: https://github.com/opencv/opencv",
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
                    "Legal-move generation and FEN handling follow the rules used by chess.js, " +
                        "Copyright (c) 2025 Jeff Hlywa, BSD-2-Clause licence. The Kotlin implementation " +
                        "here is original code written for this project.\n" +
                        "Source: https://github.com/jhlywa/chess.js",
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
                    "Reviewed for reference: https://github.com/ChessMenthol/ChessMenthol. " +
                        "That repository could not be reached during development, so no code from it is included.",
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
                    "Compose, Room, Lifecycle, Navigation and Activity are Apache License 2.0, " +
                        "Copyright The Android Open Source Project.",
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
