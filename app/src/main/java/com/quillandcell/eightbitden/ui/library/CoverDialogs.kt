package com.quillandcell.eightbitden.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.quillandcell.eightbitden.covers.CoverStatus

/** One-time question on first launch. "Yes" is the default (the filled button). */
@Composable
fun CoverPromptDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = {}, // must pick one: nothing goes online before an answer
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = false),
        title = { Text("Cover art") },
        text = { Text("Download cover art for your games? Only game names are sent, to fetch images. No accounts or tracking.") },
        confirmButton = { Button(onClick = { onAnswer(true) }) { Text("Yes") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("No thanks") } },
    )
}

/** Settings → Cover art: the download switch, Refresh covers and Clear cover cache. */
@Composable
fun CoverSettingsDialog(
    enabled: Boolean,
    status: CoverStatus,
    onEnabled: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cover art") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Download cover art", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Box art from the libretro-thumbnails collection on GitHub. Only the game's name is sent, in the " +
                                "image address. Each cover downloads once; automatic downloads wait for Wi-Fi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = enabled, onCheckedChange = onEnabled)
                }
                if (status.running) {
                    Text("Looking for covers… ${status.checked} of ${status.total} (${status.found} found)", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(
                        progress = { if (status.total == 0) 0f else status.checked.toFloat() / status.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh, enabled = enabled && !status.running) { Text("Refresh covers") }
                    TextButton(onClick = onClearCache) { Text("Clear cover cache") }
                }
                HorizontalDivider()
                Text(
                    "Your own picture always wins: long-press a game → Set cover… An image with the same name as the game " +
                        "file, next to it or in a \"covers\" folder, is used too. Games without art get a generated tile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
