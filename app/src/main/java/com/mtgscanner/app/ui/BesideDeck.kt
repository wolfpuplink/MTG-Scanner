package com.mtgscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckEdit
import com.mtgscanner.app.data.DeckToken
import com.mtgscanner.app.data.MAX_NOTE
import com.mtgscanner.app.data.SIDEBOARD_SIZE
import com.mtgscanner.app.data.deckEdits
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.SideCardItem
import kotlinx.coroutines.flow.first
import java.text.DateFormat
import java.util.Date

/** The sideboard and the cards still being considered. */
@Composable
internal fun BesideDeck(
    cards: List<SideCardItem>,
    /** Whether the deck's format has a sideboard. */
    hasSide: Boolean,
    /** Copies that no deck uses, by name. */
    spare: Map<String, Int>,
    onBringIn: (SideCardItem) -> Unit,
    onMove: (SideCardItem, Board) -> Unit,
    onChange: (SideCardItem, Int) -> Unit,
    onOpenCard: (String) -> Unit,
) {
    if (cards.isEmpty()) return EmptyState(
        if (hasSide) "Nothing beside this deck" else "No maybes yet",
        (if (hasSide) "Keep your sideboard here, and cards you're still thinking about." else "Keep cards here while you decide.") +
            " They don't count as part of the deck. You can also hold a card in the deck to move it here.",
    )
    WideList(contentPadding = PaddingValues(bottom = 96.dp)) {
        Board.entries.forEach { board ->
            val held = cards.filter { it.board == board }
            if (held.isEmpty() && (board == Board.MAYBE || !hasSide)) return@forEach
            val count = held.sumOf { it.quantity }
            line(board.name) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        board.label + if (board == Board.SIDE && hasSide) " ($count of $SIDEBOARD_SIZE)" else " ($count)",
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            items(held, key = { "${it.board} ${it.card.id}" }) { item ->
                CardRow(
                    item.card, spare[item.card.name]?.let { "You have $it spare" } ?: "No spare copy", onClick = { onOpenCard(item.card.id) },
                    price = item.card.eurValue(item.card.foilOnly), foil = item.card.foilOnly,
                ) {
                    Amount(item.quantity, editing = false) {}
                    val other = if (board == Board.SIDE) Board.MAYBE else Board.SIDE
                    MoreMenu(
                        *listOfNotNull(
                            "Put in the deck" to { onBringIn(item) },
                            if (other == Board.SIDE && !hasSide) null else "Move to ${other.label.lowercase()}" to { onMove(item, other) },
                            "Add one" to { onChange(item, 1) },
                            (if (item.quantity > 1) "Take one away" else "Remove") to { onChange(item, -1) },
                        ).toTypedArray(),
                        label = "Options for ${item.card.name}",
                    )
                }
            }
        }
    }
}

/** Writes about a deck. It's saved when the page is left, too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckNotesScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(deckId) { if (text == null) text = library.note(deckId).first().orEmpty() }
    fun leave() { text?.let { library.setNote(deckId, it) }; onBack() }
    BackHandler(onBack = ::leave)
    Scaffold(
        topBar = { TopAppBar(title = { Text("Deck notes") }, navigationIcon = { BackButton(::leave) }, actions = { TextButton(onClick = ::leave) { Text("Save") } }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().readable().padding(16.dp)) {
            OutlinedTextField(
                text.orEmpty(), { text = it.take(MAX_NOTE) }, Modifier.fillMaxWidth().weight(1f), enabled = text != null,
                placeholder = { Text("How it plays, combos to look for, hands worth keeping…") },
            )
        }
    }
}

/** What was put in and taken out, and going back to how the deck was. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckHistoryScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val rows by remember(deckId) { library.deckChanges(deckId) }.collectAsStateWithLifecycle(null)
    val edits = remember(rows) { rows?.let(::deckEdits) }
    var going by remember { mutableStateOf<DeckEdit?>(null) }
    Scaffold(topBar = { TopAppBar(title = { Text("Deck history") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                edits == null -> Loading()
                edits.isEmpty() -> EmptyState("No changes yet", "Cards you add or take out are listed here, and you can go back to how the deck was before.")
                else -> WideList(contentPadding = PaddingValues(16.dp), gap = 12.dp) {
                    items(edits, key = { it.since }) { edit -> Edit(edit, onOpenCard, onGoBack = { going = edit }) }
                }
            }
        }
    }
    going?.let { edit ->
        val later = edits.orEmpty().count { it.at > edit.at }
        ConfirmDialog(
            title = "Go back to before this?",
            body = (if (later == 0) "Undoes these changes." else "Undoes these changes and ${if (later == 1) "the one" else "the $later"} made since.") +
                " Cards that come back use your spare copies, or are listed as missing.",
            confirmLabel = "Go back",
            onConfirm = { library.goBack(deckId, edit.since); going = null },
            onDismiss = { going = null },
        )
    }
}

private const val SHOWN = 8

@Composable
private fun Edit(edit: DeckEdit, onOpenCard: (String) -> Unit, onGoBack: () -> Unit) = Section {
    var all by rememberSaveable(edit.since) { mutableStateOf(false) }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(time.format(Date(edit.at)), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(if (edit.added > 0) "${edit.added} added" else null, if (edit.cut > 0) "${edit.cut} cut" else null).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onGoBack, Modifier.semantics { contentDescription = "Go back to before ${time.format(Date(edit.at))}" }) { Text("Go back") }
    }
    (if (all) edit.changes else edit.changes.take(SHOWN)).forEach { change ->
        Row(Modifier.fillMaxWidth().clickable { onOpenCard(change.card.id) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (change.delta > 0) "+${change.delta}" else "−${-change.delta}", Modifier.width(40.dp), fontWeight = FontWeight.Bold,
                color = if (change.delta > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(change.card.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (!all && edit.changes.size > SHOWN) TextButton(onClick = { all = true }) { Text("Show ${edit.changes.size - SHOWN} more") }
}

/** The tokens to bring along. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckTokensScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    var tokens by remember { mutableStateOf<List<DeckToken>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(deckId, attempt) {
        failed = false
        tokens = library.deckTokens(deckId).also { failed = it == null }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Tokens") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding)) {
            val list = tokens
            when {
                failed -> Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Text("Couldn't look them up. Check your connection and try again.")
                    OutlinedButton(onClick = { attempt++ }) { Text("Try again") }
                }
                list == null -> Loading()
                list.isEmpty() -> EmptyState("No tokens needed", "None of this deck's cards make tokens or emblems.")
                else -> WideList(contentPadding = PaddingValues(bottom = 32.dp)) {
                    line("head") {
                        Text(
                            "What this deck can make. You'll find them in Playtest too.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(list, key = { it.card.id }) { TokenRow(it) { onOpenCard(it.card.id) } }
                }
            }
        }
    }
}

@Composable
internal fun TokenRow(token: DeckToken, onClick: () -> Unit) {
    val size = if (token.card.power != null) "${token.card.power}/${token.card.toughness} " else ""
    CardRow(token.card, "${size}from ${token.makers.joinToString()}", onClick = onClick)
}
