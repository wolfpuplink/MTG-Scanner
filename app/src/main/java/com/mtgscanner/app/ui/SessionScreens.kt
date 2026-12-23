package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AddTarget
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.db.FolderSummary
import com.mtgscanner.app.data.db.SessionCardItem
import com.mtgscanner.app.data.db.SessionSummary
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.filing
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val sessionFormat = SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK)

internal fun cardCount(n: Int) = if (n == 1) "1 card" else "$n cards"

private fun SessionSummary.title() = sessionFormat.format(Date(session.startedAt))

/** The Sessions part of the History tab. */
@Composable
internal fun SessionList(library: LibraryViewModel, onOpenSession: (Long) -> Unit) {
    val sessions by library.sessions.collectAsStateWithLifecycle()
    val list = sessions
    when {
        list == null -> Loading()
        list.isEmpty() -> EmptyState(
            "No sessions yet",
            "Cards you scan are kept together as a session, which you can move to a deck, folder or your collection in one go.",
        )
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list, key = { it.session.id }) { s ->
                Card(onClick = { onOpenSession(s.session.id) }, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.title(), style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOfNotNull(
                                    cardCount(s.cardCount),
                                    if (s.unfiled == 0) "all put away" else "${s.unfiled} to put away",
                                    "still open".takeIf { s.isOpen() },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            formatEur(s.value),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(sessionId: Long, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val cardsFlow = remember(sessionId) { library.sessionCards(sessionId) }
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    val sessions by library.sessions.collectAsStateWithLifecycle()
    val decks by library.decks.collectAsStateWithLifecycle()
    val folders by library.folders.collectAsStateWithLifecycle()
    val session = sessions?.find { it.session.id == sessionId }

    var picked by remember { mutableStateOf(emptySet<Long>()) }
    var moving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session?.title() ?: "Session", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (session?.isOpen() == true && picked.isEmpty()) {
                        TextButton(onClick = { library.finishSession(sessionId) }) { Text("End session") }
                    }
                    if (session != null) IconButton(onClick = { confirmDelete = true }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = if (picked.isEmpty()) "Delete session" else "Remove selected cards",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val list = cards
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState("Nothing in this session", "Its cards have been removed.")
                else -> {
                    val value = list.sumOf { it.card.eurValue(it.foil) ?: 0.0 }
                    val unfiled = list.count { !it.filing.owned && it.filing.deckId == null }
                    ValuePanel(
                        value, cardCount(list.size),
                        note = if (unfiled == 0) "All put away" else "$unfiled not put away yet",
                    )
                    Button(
                        onClick = { moving = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(if (picked.isEmpty()) "Move all ${list.size} to…" else "Move ${picked.size} selected to…")
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(list, key = { it.sessionCardId }) { item ->
                            CardRow(
                                item.card,
                                "${item.card.setLine()} · ${item.whereabouts()}",
                                onClick = { onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                // The Foil chip already says so.
                            ) {
                                FilterChip(
                                    selected = item.foil,
                                    onClick = { library.setSessionFoil(item, !item.foil) },
                                    enabled = !item.card.foilOnly,
                                    label = { Text("Foil") },
                                )
                                Checkbox(
                                    checked = item.sessionCardId in picked,
                                    onCheckedChange = {
                                        picked = if (it) picked + item.sessionCardId else picked - item.sessionCardId
                                    },
                                    modifier = Modifier.semantics { contentDescription = "Select ${item.card.name}" },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val list = cards.orEmpty()
    if (moving) {
        val chosen = if (picked.isEmpty()) list else list.filter { it.sessionCardId in picked }
        val scope = rememberCoroutineScope()
        var keepOwned by remember { mutableStateOf(chosen.any { it.filing.owned }) }
        fun move(to: AddTarget) {
            library.moveSession(sessionId, chosen.map { it.sessionCardId }, to.filing(keepOwned), whole = chosen.size == list.size)
            picked = emptySet()
            moving = false
        }
        DestinationDialog(
            title = "Move ${cardCount(chosen.size)} to",
            collection = true,
            folders = folders.orEmpty(),
            decks = decks.orEmpty(),
            onPick = ::move,
            onNewFolder = { name -> scope.launch { move(AddTarget.InFolder(library.newFolder(name), name)) } },
            onNewDeck = { name -> scope.launch { move(AddTarget.InDeck(library.newDeck(name), name)) } },
            onDismiss = { moving = false },
        ) {
            Row(
                Modifier.fillMaxWidth().clickable { keepOwned = !keepOwned },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = keepOwned, onCheckedChange = { keepOwned = it })
                Text("Count deck cards in my collection too", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (confirmDelete && picked.isNotEmpty()) {
        ConfirmDialog(
            title = "Remove ${cardCount(picked.size)}?",
            body = "They're also taken out of the deck, folder or collection this session put them in.",
            confirmLabel = "Remove",
            onConfirm = { library.removeFromSession(picked); picked = emptySet(); confirmDelete = false },
            onDismiss = { confirmDelete = false },
        )
    } else if (confirmDelete) {
        ConfirmDialog(
            title = "Delete this session?",
            body = "Cards you've already put in a deck, folder or your collection stay there. The rest are forgotten.",
            confirmLabel = "Delete",
            onConfirm = { confirmDelete = false; library.deleteSession(sessionId); onBack() },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun SessionCardItem.whereabouts(): String = listOfNotNull(
    deckName,
    folderName ?: "Collection".takeIf { filing.owned },
).joinToString(" + ").ifEmpty { "Not put away" }

/** Lists the places cards can go. New folders and decks are named in a second dialog. */
@Composable
internal fun DestinationDialog(
    title: String,
    collection: Boolean,
    folders: List<FolderSummary>,
    /** Null leaves decks out. */
    decks: List<DeckSummary>?,
    onPick: (AddTarget) -> Unit,
    onNewFolder: (String) -> Unit,
    onNewDeck: (String) -> Unit = {},
    onDismiss: () -> Unit,
    footer: @Composable () -> Unit = {},
) {
    var naming by remember { mutableStateOf<String?>(null) } // "folder" or "deck"
    naming?.let { kind ->
        NameDialog(
            title = "New $kind",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { if (kind == "deck") onNewDeck(it) else onNewFolder(it) },
            onDismiss = { naming = null },
            fieldLabel = if (kind == "deck") "Deck name" else "Folder name",
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp)) {
                    if (collection) item { PlaceRow(Icons.Filled.Inventory2, "Collection") { onPick(AddTarget.Collection) } }
                    items(folders, key = { "f${it.id}" }) {
                        PlaceRow(Icons.Filled.Folder, it.name) { onPick(AddTarget.InFolder(it.id, it.name)) }
                    }
                    item { PlaceRow(Icons.Filled.Add, "New folder…") { naming = "folder" } }
                    if (decks != null) {
                        items(decks, key = { "d${it.id}" }) {
                            PlaceRow(Icons.Filled.Style, it.name) { onPick(AddTarget.InDeck(it.id, it.name)) }
                        }
                        item { PlaceRow(Icons.Filled.Add, "New deck…") { naming = "deck" } }
                    }
                }
                footer()
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlaceRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
