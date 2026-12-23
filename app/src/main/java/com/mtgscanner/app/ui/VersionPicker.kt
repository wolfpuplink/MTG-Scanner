package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.Printing
import com.mtgscanner.app.data.thumbUrl

/** Lists every version of [card] to choose from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersionPicker(
    card: Card,
    load: suspend (cardName: String) -> List<Printing>?,
    onPick: (Printing) -> Unit,
    onDismiss: () -> Unit,
) {
    var versions by remember { mutableStateOf<List<Printing>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(card.name, attempt) {
        failed = false
        versions = load(card.name)?.takeIf { it.isNotEmpty() }
        failed = versions == null
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val list = versions
        when {
            list != null -> VersionList(card, list, onPick)
            failed -> Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Couldn't load the versions. Check your connection and try again.")
                Button(onClick = { attempt++ }) { Text("Try again") }
            }
            else -> Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() }
        }
    }
}

@Composable
internal fun VersionList(current: Card, versions: List<Printing>, onPick: (Printing) -> Unit) {
    var filter by remember { mutableStateOf("") }
    // Versions from the same set are the likeliest mix-ups, so they come first.
    val ordered = remember(versions, current.setCode) { versions.sortedByDescending { it.card.setCode == current.setCode } }
    val words = filter.trim().split(" ")
    val shown = ordered.filter { p ->
        val text = "${p.card.setName} ${p.card.setCode} ${p.card.collectorNumber} ${p.year} ${p.details.joinToString(" ")}"
        words.all { text.contains(it, ignoreCase = true) }
    }

    Column(Modifier.fillMaxHeight(0.9f)) {
        Text(
            "Versions of ${current.name}",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (versions.size > 8) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                label = { Text("Filter by set, number or year") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (shown.isEmpty()) Text("No version matches.", Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.card.id }) { VersionRow(it, it.card.id == current.id, onClick = { onPick(it) }) }
        }
    }
}

@Composable
private fun VersionRow(version: Printing, isCurrent: Boolean, onClick: () -> Unit) {
    val card = version.card
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Big enough to tell the artwork and frame apart.
        AsyncImage(
            model = card.thumbUrl,
            contentDescription = null,
            modifier = Modifier.width(76.dp).height(106.dp).clip(RoundedCornerShape(5.dp)),
        )
        Column(Modifier.weight(1f)) {
            Text(card.setName, fontWeight = FontWeight.Medium)
            Text(
                listOfNotNull("${card.setCode} #${card.collectorNumber}", version.year).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (version.details.isNotEmpty()) {
                Text(version.details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                listOfNotNull(card.priceEur?.let { "€$it" }, card.priceEurFoil?.let { "€$it foil" })
                    .joinToString(" · ").ifEmpty { "No price" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isCurrent) {
                Text("Current", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
