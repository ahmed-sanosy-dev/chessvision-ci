package com.chessvision.ai.ui.screens

import com.chessvision.ai.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessvision.ai.MainViewModel
import com.chessvision.ai.ui.components.EmptyState
import com.chessvision.ai.ui.components.Panel
import com.chessvision.ai.ui.theme.ChessColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Row model for the history list. */
data class HistoryEntry(
    val id: Long,
    val title: String,
    val fen: String,
    val moveCount: Int,
    val updatedAt: Long,
    val source: String,
)

@Composable
fun HistoryScreen(vm: MainViewModel, onOpenEntry: (Long) -> Unit) {
    val history by vm.history.collectAsState()
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(stringResource(R.string.label_history), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = ChessColors.TextPrimary)
        Text(
            stringResource(R.string.label_saved_reviews_local),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = ChessColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        if (history.isEmpty()) {
            EmptyState(stringResource(R.string.label_nothing_saved), stringResource(R.string.label_analyse_board_save))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(history) { entry ->
                    Panel(modifier = Modifier.fillMaxWidth().clickable { onOpenEntry(entry.id) }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.title, color = ChessColors.TextPrimary, fontSize = 14.sp)
                                Spacer(Modifier.weight(1f))
                                Text(entry.source, color = ChessColors.TextSecondary, fontSize = 11.sp)
                            }
                            Text(
                                SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(entry.updatedAt)),
                                color = ChessColors.TextSecondary,
                                fontSize = 11.sp,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                entry.fen,
                                color = ChessColors.Mint,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.stored_moves_count, entry.moveCount), color = ChessColors.TextSecondary, fontSize = 11.sp)
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(onClick = { vm.deleteGame(entry.id) }) { Text(stringResource(R.string.delete)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
