package com.mtgscanner.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.mtgscanner.app.UpdateState

@Composable
fun UpdateDialog(state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.downloading) onLater() },
        title = { Text("Update available") },
        text = {
            Text(
                when {
                    state.downloading -> "Downloading version ${state.update.versionName}…"
                    state.error != null -> "The download didn't work: ${state.error}"
                    else -> "Version ${state.update.versionName} is ready. Your cards, boxes and decks are kept."
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onUpdate, enabled = !state.downloading) {
                Text(if (state.error != null) "Try again" else "Update")
            }
        },
        dismissButton = { TextButton(onClick = onLater, enabled = !state.downloading) { Text("Later") } },
    )
}
