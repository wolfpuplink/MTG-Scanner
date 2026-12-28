package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.CARD_LABELS
import com.mtgscanner.app.data.CardExtras
import com.mtgscanner.app.data.Condition
import com.mtgscanner.app.data.Language
import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.db.FinishQuantity
import com.mtgscanner.app.data.text

/** What the owner noted about a card's copies, and its labels. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun CopyNotes(
    cardId: String, owned: List<FinishQuantity>, extras: CardExtras, allLabels: List<String>,
    onDetail: (old: CopyDetail?, new: CopyDetail?) -> Unit, onLabel: (String, Boolean) -> Unit,
) {
    // Null while closed. The old detail is null for a new one.
    var editing by remember { mutableStateOf<Pair<CopyDetail?, CopyDetail>?>(null) }
    var labelling by remember { mutableStateOf(false) }
    fun free(foil: Boolean) = (owned.find { it.foil == foil }?.quantity ?: 0) - extras.details.filter { it.foil == foil }.sumOf { it.quantity }

    if (owned.isNotEmpty()) Section {
        val open = owned.firstOrNull { free(it.foil) > 0 }?.foil
        Heading("Condition and language", if (open == null) null else "Add", "Add a condition or language") {
            editing = null to CopyDetail(cardId, open ?: false, "", "", 1)
        }
        if (extras.details.isEmpty()) Faint("Such as Played, or German.")
        extras.details.forEach { d ->
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change") { editing = d to d }.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text("${d.quantity} × ${d.text}", Modifier.weight(1f))
                if (d.foil) FoilTag()
            }
        }
    }
    Section {
        Heading("Labels", if (extras.labels.isEmpty()) "Add" else "Edit", "Change labels") { labelling = true }
        if (extras.labels.isEmpty()) Faint("Such as Signed or Favourite. You can filter your collection by them.")
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { extras.labels.forEach { TagPill(it) } }
    }

    editing?.let { (old, new) ->
        ModalBottomSheet(onDismissRequest = { editing = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CopyDetailContent(
                old, new, finishes = owned.map { it.foil }.filter { free(it) > 0 || old?.foil == it },
                room = { foil -> free(foil) + if (old?.foil == foil) old.quantity else 0 },
            ) { onDetail(old, it); editing = null }
        }
    }
    if (labelling) ModalBottomSheet(onDismissRequest = { labelling = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LabelContent(extras.labels, allLabels, onLabel)
    }
}

@Composable
private fun Heading(title: String, action: String?, label: String, onAction: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
    if (action != null) TextButton(onClick = onAction, Modifier.semantics { contentDescription = label }) { Text(action) }
}

@Composable
private fun Faint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Hands [onDone] what was chosen, or null to have nothing noted. */
@Composable
internal fun CopyDetailContent(old: CopyDetail?, start: CopyDetail, finishes: List<Boolean>, room: (foil: Boolean) -> Int, onDone: (CopyDetail?) -> Unit) {
    var condition by remember { mutableStateOf(start.condition) }
    var language by remember { mutableStateOf(start.language) }
    var foil by remember { mutableStateOf(start.foil) }
    var count by remember { mutableIntStateOf(start.quantity) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
        Text("Condition and language", style = MaterialTheme.typography.headlineSmall)
        if (finishes.distinct().size > 1) Chips("Finish") {
            listOf(false to "Normal", true to "Foil").forEach { (value, label) -> Chip(label, foil == value) { foil = value; count = count.coerceAtMost(room(value)) } }
        }
        Chips("Condition") { Condition.entries.forEach { c -> Chip(c.label, condition == c.name) { condition = if (condition == c.name) "" else c.name } } }
        Chips("Language") { Language.entries.forEach { l -> Chip(l.label, language == l.code) { language = if (language == l.code) "" else l.code } } }
        if (room(foil) > 1) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("How many are like this", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            QuantityStepper(count, { count = (count + it).coerceIn(1, room(foil)) }, minimum = 1)
        }
        Faint("Prices shown in the app don't change with this.")
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (old != null) OutlinedButton(onClick = { onDone(null) }, Modifier.weight(1f)) { Text("Remove") }
            Button(
                onClick = { onDone(CopyDetail(start.cardId, foil, condition, language, count)) }, Modifier.weight(1f),
                enabled = condition.isNotEmpty() || language.isNotEmpty(),
            ) { Text("Save") }
        }
    }
}

@Composable
internal fun LabelContent(labels: List<String>, all: List<String>, onLabel: (String, Boolean) -> Unit) {
    var own by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 20.dp),
    ) {
        Text("Labels", style = MaterialTheme.typography.headlineSmall)
        Chips("Choose any") { (CARD_LABELS + all + labels).distinct().forEach { Chip(it, it in labels) { onLabel(it, it !in labels) } } }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            OutlinedTextField(own, { own = it.take(30) }, Modifier.weight(1f), singleLine = true, label = { Text("Your own label") })
            TextButton(onClick = { onLabel(own, true); own = "" }, enabled = own.isNotBlank()) { Text("Add") }
        }
    }
}
