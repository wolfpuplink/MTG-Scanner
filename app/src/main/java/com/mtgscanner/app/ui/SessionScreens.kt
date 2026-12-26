package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.OutlinedButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

/** The Sessions part of the scan history. */
@Composable
internal fun SessionList(library: LibraryViewModel, onOpenSession: (Long) -> Unit) {
    val sessions by library.sessions.collectAsStateWithLifecycle()
    val list = sessions
    when {
        list == null -> Loading()
        list.isEmpty() -> EmptyState(
            "No sessions yet",
            "Cards you scan are kept together as a session, which you can move to a deck, box or your collection in one go.",
        )
        else -> WideList(
            contentPadding = PaddingValues(16.dp),
            gap = 12.dp,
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

    // Null unless cards are being picked.
    var selection by remember { mutableStateOf<Set<Long>?>(null) }
    val picked = selection.orEmpty()
    BackHandler(selection != null) { selection = null }
    var moving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(selection?.let { if (it.isEmpty()) "Choose cards" else "${it.size} chosen" } ?: session?.title() ?: "Session", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { if (selection != null) selection = null else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val ids = cards.orEmpty().map { it.sessionCardId }.toSet()
                    if (selection != null) TextButton(onClick = { selection = if (picked == ids) emptySet() else ids }) {
                        Text(if (picked == ids) "Select none" else "Select all")
                    } else {
                        if (session?.isOpen() == true) TextButton(onClick = { library.finishSession(sessionId) }) { Text("End session") }
                        if (session != null) MoreMenu("Select cards" to { selection = emptySet() }, "Delete session" to { confirmDelete = true })
                    }
                },
            )
        },
        bottomBar = {
            val all = cards.orEmpty().size
            if (all > 0 && (selection == null || picked.isNotEmpty())) Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp),
            ) {
                if (picked.isNotEmpty()) OutlinedButton(onClick = { confirmDelete = true }) { Text("Remove") }
                Button(onClick = { moving = true }, modifier = Modifier.weight(1f)) {
                    Text(if (picked.isEmpty()) "Move all $all to…" else "Move ${picked.size} selected to…")
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val list = cards
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState("Nothing in this session", "Its cards have been removed.")
                else -> {
                    val value = list.sumOf { it.card.eurValue(it.foil) ?: 0.0 }
                    val unfiled = list.count { !it.filing.owned }
                    ValuePanel(
                        value, cardCount(list.size),
                        note = if (unfiled == 0) "All put away" else "$unfiled not put away yet",
                    )
                    WideList(Modifier.weight(1f)) {
                        items(list, key = { it.sessionCardId }) { item ->
                            CardRow(
                                item.card,
                                "${item.card.setLine()} · ${item.whereabouts()}",
                                onClick = {
                                    if (selection == null) onOpenCard(item.card.id)
                                    else selection = if (item.sessionCardId in picked) picked - item.sessionCardId else picked + item.sessionCardId
                                },
                                picked = if (selection == null) null else item.sessionCardId in picked,
                                onHold = if (selection != null) null else ({ selection = setOf(item.sessionCardId) }),
                                price = item.card.eurValue(item.foil),
                                // The Foil chip already says so.
                            ) {
                                FilterChip(
                                    selected = item.foil,
                                    onClick = { library.setSessionFoil(item, !item.foil) },
                                    enabled = !item.card.foilOnly,
                                    label = { Text("Foil") },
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
        fun move(to: AddTarget) {
            library.moveSession(sessionId, chosen.map { it.sessionCardId }, to.filing(), whole = chosen.size == list.size)
            selection = null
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
        )
    }
    if (confirmDelete && picked.isNotEmpty()) {
        ConfirmDialog(
            title = "Remove ${cardCount(picked.size)}?",
            body = "They're also taken out of the deck, box or collection this session put them in.",
            confirmLabel = "Remove",
            onConfirm = { library.removeFromSession(picked); selection = null; confirmDelete = false },
            onDismiss = { confirmDelete = false },
        )
    } else if (confirmDelete) {
        ConfirmDialog(
            title = "Delete this session?",
            body = "Cards you've already put in a deck, box or your collection stay there. The rest are forgotten.",
            confirmLabel = "Delete",
            onConfirm = { confirmDelete = false; library.deleteSession(sessionId); onBack() },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun SessionCardItem.whereabouts(): String =
    deckName ?: folderName ?: if (filing.owned) "Collection" else "Not put away"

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
) {
    var naming by remember { mutableStateOf<String?>(null) } // "box" or "deck"
    naming?.let { kind ->
        NameDialog(
            title = "New $kind",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { if (kind == "deck") onNewDeck(it) else onNewFolder(it) },
            onDismiss = { naming = null },
            fieldLabel = if (kind == "deck") "Deck name" else "Box name",
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp)) {
                    if (collection) item { PlaceRow(Icons.Filled.Inventory2, "Collection, unsorted") { onPick(AddTarget.Collection) } }
                    items(folders, key = { "f${it.id}" }) {
                        PlaceRow(Icons.Filled.Folder, it.name) { onPick(AddTarget.InFolder(it.id, it.name)) }
                    }
                    item { PlaceRow(Icons.Filled.Add, "New box…") { naming = "box" } }
                    if (decks != null) {
                        items(decks, key = { "d${it.id}" }) {
                            PlaceRow(Icons.Filled.Style, it.name) { onPick(AddTarget.InDeck(it.id, it.name)) }
                        }
                        item { PlaceRow(Icons.Filled.Add, "New deck…") { naming = "deck" } }
                    }
                }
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
