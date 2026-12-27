package com.mtgscanner.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.DeckFormat

/** Names a new deck, and asks whether it's of real cards or to try out. */
@Composable
internal fun NewDeckContent(onCreate: (name: String, format: DeckFormat?, test: Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var format by rememberSaveable { mutableStateOf<DeckFormat?>(DeckFormat.COMMANDER) }
    var test by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("New deck", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Deck name") }, modifier = Modifier.fillMaxWidth())
        FormatPicker(format, onPick = { format = it })
        Kind("Real deck", "For cards you have. They move here from their boxes.", !test) { test = false }
        Kind("Test deck", "Try out any cards before you get them. Your collection stays as it is.", test) { test = true }
        Button(onClick = { onCreate(name, format, test) }, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Create") }
    }
}

@Composable
private fun Kind(title: String, detail: String, chosen: Boolean, onChoose: () -> Unit) = Surface(
    Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
) {
    Row(
        Modifier.selectable(chosen, role = Role.RadioButton, onClick = onChoose).padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(chosen, onClick = null, Modifier.padding(8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
