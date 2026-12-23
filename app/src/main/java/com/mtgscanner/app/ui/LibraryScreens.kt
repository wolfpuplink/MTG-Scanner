package com.mtgscanner.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.canBeCommander
import com.mtgscanner.app.data.collectionCsv
import com.mtgscanner.app.data.deckListText
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.totalCount
import com.mtgscanner.app.data.totalEur
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("d MMM, HH:mm", Locale.UK)
private val dateFormat = SimpleDateFormat("d MMM yyyy", Locale.UK)

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

// ---------------- History ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(library: LibraryViewModel, onOpenCard: (String) -> Unit) {
    val context = LocalContext.current
    val history by library.history.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Scan history") },
                actions = {
                    if (!history.isNullOrEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear history")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val items = history
            when {
                items == null -> Loading()
                items.isEmpty() -> EmptyState("No scans yet", "Cards you scan or search for will appear here.")
                else -> LazyColumn {
                    items(items, key = { it.historyId }) { item ->
                        CardRow(
                            card = item.card,
                            subtitle = "${item.card.setCode} #${item.card.collectorNumber} · " +
                                timeFormat.format(Date(item.scannedAt)),
                            onClick = { onOpenCard(item.card.id) },
                        ) {
                            IconButton(onClick = {
                                library.changeCollection(item.card.id, item.card.foilOnly, 1)
                                Toast.makeText(context, "Added ${item.card.name} to collection", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Filled.AddCircleOutline, contentDescription = "Add to collection")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear scan history?",
            body = "Your collection and decks aren't affected.",
            confirmLabel = "Clear",
            onConfirm = { library.clearHistory(); confirmClear = false },
            onDismiss = { confirmClear = false },
        )
    }
}

// ---------------- Collection ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(library: LibraryViewModel, onOpenCard: (String) -> Unit) {
    val context = LocalContext.current
    val collection by library.collection.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("") }
    var showFilter by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Collection") },
                actions = {
                    val cards = collection
                    if (!cards.isNullOrEmpty()) {
                        IconButton(onClick = { showFilter = !showFilter; if (!showFilter) filter = "" }) {
                            Icon(Icons.Filled.Search, contentDescription = "Filter")
                        }
                        IconButton(onClick = { shareText(context, "MTG collection", collectionCsv(cards)) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Export as CSV")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val all = collection
            when {
                all == null -> Loading()
                all.isEmpty() -> EmptyState(
                    "Your collection is empty",
                    "Scan a card and tap “Add to collection”, or set “Add to” on the Scan tab to Collection to add cards as you scan.",
                )
                else -> {
                    if (showFilter) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            singleLine = true,
                            placeholder = { Text("Filter by name") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        )
                    }
                    val shown = if (filter.isBlank()) all else all.filter { it.card.name.contains(filter.trim(), ignoreCase = true) }
                    SummaryLine("${totalCount(all)} cards · ${all.distinctBy { it.card.id }.size} unique · ≈ ${formatEur(totalEur(all))}")
                    LazyColumn {
                        items(shown, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(item.card, item.card.setLine(item.foil), onClick = { onOpenCard(item.card.id) }) {
                                QuantityStepper(
                                    item.quantity,
                                    onChange = { library.changeCollection(item.card.id, item.foil, it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Decks ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecksScreen(library: LibraryViewModel, onOpenDeck: (Long) -> Unit) {
    val decks by library.decks.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("Decks") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New deck") },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val list = decks
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "No decks yet",
                    "Create one here, or use “Add to deck…” on any card page.",
                )
                else -> LazyColumn {
                    items(list, key = { it.id }) { d ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDeck(d.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text(d.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                (DeckFormat.of(d.format)?.let { "${it.label} · " } ?: "") +
                                    "${d.cardCount} cards · created ${dateFormat.format(Date(d.createdAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (creating) {
        NameDialog(
            title = "New deck",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                creating = false
                library.createDeck(name, onOpenDeck)
            },
            onDismiss = { creating = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckDetailScreen(
    deckId: Long,
    library: LibraryViewModel,
    onBack: () -> Unit,
    onOpenCard: (String) -> Unit,
    onCheck: () -> Unit,
) {
    val context = LocalContext.current
    val deckFlow = remember(deckId) { library.deck(deckId) }
    val cardsFlow = remember(deckId) { library.deckCards(deckId) }
    val deck by deckFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(deck?.name ?: "", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val list = cards
                    if (!list.isNullOrEmpty()) {
                        IconButton(onClick = {
                            shareText(context, deck?.name ?: "Decklist", deckListText(list))
                        }) { Icon(Icons.Filled.Share, contentDescription = "Export decklist") }
                    }
                    IconButton(onClick = { renaming = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Rename deck")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete deck")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val format = DeckFormat.of(deck?.format)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FormatPicker(format, onPick = { library.setDeckFormat(deckId, it) })
                if (format != null && !cards.isNullOrEmpty()) Button(onClick = onCheck) { Text("Check deck") }
            }
            val list = cards
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "This deck is empty",
                    "On the Scan tab, choose this deck under “Add to” and scan your cards. Or use “Add to deck…” on any card’s page.",
                )
                else -> {
                    val value = list.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
                    SummaryLine("${list.sumOf { it.quantity }} cards · ≈ ${formatEur(value)}")
                    if (format?.hasCommander == true && list.none { it.commander }) {
                        SummaryLine("Tap a star to choose your commander.")
                    }
                    LazyColumn {
                        items(list, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(
                                item.card,
                                (if (item.commander) "Commander · " else "") + item.card.setLine(item.foil),
                                onClick = { onOpenCard(item.card.id) },
                            ) {
                                if (item.commander || (format != null && item.card.canBeCommander(format))) {
                                    IconButton(onClick = { library.toggleCommander(deckId, item.card.id, item.foil) }) {
                                        Icon(
                                            if (item.commander) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                            contentDescription = if (item.commander) "Remove ${item.card.name} as commander"
                                            else "Make ${item.card.name} your commander",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                QuantityStepper(
                                    item.quantity,
                                    onChange = { library.changeDeck(deckId, item.card.id, item.foil, it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (renaming) {
        NameDialog(
            title = "Rename deck",
            initial = deck?.name.orEmpty(),
            confirmLabel = "Save",
            onConfirm = { library.renameDeck(deckId, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete “${deck?.name.orEmpty()}”?",
            body = "The cards stay in your collection.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                library.deleteDeck(deckId)
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun FormatPicker(format: DeckFormat?, onPick: (DeckFormat?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(format?.label ?: "Choose format")
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (DeckFormat.entries + null).forEach { option ->
                DropdownMenuItem(
                    text = { Text(option?.label ?: "No format") },
                    onClick = { onPick(option); open = false },
                )
            }
        }
    }
}

// ---------------- Dialogs ----------------

@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    fieldLabel: String = "Deck name",
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(fieldLabel) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
