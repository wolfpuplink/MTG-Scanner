package com.mtgscanner.app.ui

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel

internal const val MAX_NAME = 24
internal val COLOUR_NAMES = listOf("Green", "Blue", "Purple", "Pink", "Orange", "Lime", "Red", "Yellow", "Turquoise", "White", "Grey", "Bronze")

/** A player's initial on their colour. */
@Composable
internal fun Avatar(name: String, colour: Int, size: Dp) {
    Box(Modifier.size(size).background(SeatColors[colour % SeatColors.size], CircleShape), contentAlignment = Alignment.Center) {
        Text(
            name.take(1).uppercase(), color = Ink,
            style = if (size > 40.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayersScreen(library: LibraryViewModel, onBack: () -> Unit, onOpenPlayer: (Long) -> Unit) {
    val players by library.players.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Players") }, navigationIcon = { BackButton(onBack) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, contentDescription = null) }, text = { Text("New player") },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val list = players
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "No players yet", "Add yourself and the people you play with. Pick them in the life counter to keep everyone's record.",
                )
                else -> WideList(contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(list, key = { it.id }) { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenPlayer(p.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Avatar(p.name, p.colour, 48.dp)
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (p.record.games == 0) "No games yet" else "${p.record.short} record · ${p.record.winRate}% wins",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (adding) {
        val taken = players.orEmpty()
        PlayerDialog(
            "New player", "", (SeatColors.indices - taken.map { it.colour }.toSet()).firstOrNull() ?: (taken.size % SeatColors.size),
            others = taken.map { it.name }, onSave = { name, colour -> library.addPlayer(name, colour); adding = false }, onDismiss = { adding = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(playerId: Long, library: LibraryViewModel, onBack: () -> Unit) {
    val players by library.players.collectAsStateWithLifecycle()
    val gamesFlow = remember(playerId) { library.playerGames(playerId) }
    val games by gamesFlow.collectAsStateWithLifecycle(initialValue = null)
    val player = players?.find { it.id == playerId }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (player != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(player.name, player.colour, 36.dp)
                        Text(player.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    MoreMenu("Edit player" to { editing = true }, "Delete player" to { deleting = true })
                },
            )
        },
    ) { padding ->
        val list = games
        if (list == null) Loading() else LazyColumn(Modifier.padding(padding).readable()) {
            item { RecordSummary(list.record(), onAdd = { library.addPlayerResult(playerId, it) }) }
            // Decks that are gone still count, by the name they had.
            val decks = list.filter { it.deckName != null }.groupBy { it.deckId ?: it.deckName }.values.sortedByDescending { it.size }
            if (decks.isNotEmpty()) {
                item { Heading("Decks") }
                items(decks) { played ->
                    val record = played.record()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(played.first().deckName.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${record.short} · ${record.winRate}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (list.isNotEmpty()) item { Heading("Games") }
            gameRows(list, showDeck = true, library::deleteResult)
        }
    }

    if (player != null && editing) PlayerDialog(
        "Edit player", player.name, player.colour, others = players.orEmpty().filter { it.id != playerId }.map { it.name },
        onSave = { name, colour -> library.updatePlayer(playerId, name, colour); editing = false }, onDismiss = { editing = false },
    )
    if (player != null && deleting) ConfirmDialog(
        title = "Delete “${player.name}”?",
        body = "Their record goes too. Your decks keep their own results.",
        confirmLabel = "Delete",
        onConfirm = { deleting = false; library.deletePlayer(playerId); onBack() },
        onDismiss = { deleting = false },
    )
}

@Composable
private fun Heading(text: String) = Text(
    text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
)

@Composable
private fun PlayerDialog(
    title: String, name: String, colour: Int, others: List<String>, onSave: (String, Int) -> Unit, onDismiss: () -> Unit,
) {
    var typed by remember { mutableStateOf(name) }
    var picked by remember { mutableIntStateOf(colour) }
    val taken = others.any { it.equals(typed.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    typed, { typed = it.take(MAX_NAME) }, singleLine = true, label = { Text("Name") }, isError = taken,
                    supportingText = if (taken) ({ Text("There's already a player with this name") }) else null,
                )
                ColourPicker(picked) { picked = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(typed, picked) }, enabled = typed.isNotBlank() && !taken) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Colours to choose from. Those that are [taken] show whose they are. */
@Composable
internal fun ColourPicker(
    picked: Int?, taken: Map<Int, String> = emptyMap(), ring: Color = MaterialTheme.colorScheme.onSurface, onPick: (Int) -> Unit,
) = Column {
    SeatColors.indices.chunked(6).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { i ->
                val by = taken[i]
                Box(
                    Modifier.weight(1f).selectable(i == picked, enabled = by == null, role = Role.RadioButton) { onPick(i) }
                        .semantics { contentDescription = COLOUR_NAMES[i] + if (by != null) ", taken by $by" else "" }.padding(vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(38.dp).then(if (i == picked) Modifier.border(3.dp, ring, CircleShape) else Modifier).padding(6.dp)
                            .alpha(if (by == null) 1f else 0.45f).background(SeatColors[i], CircleShape).border(1.dp, Ink.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (by != null) Text(by.take(1).uppercase(), color = Ink, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}
