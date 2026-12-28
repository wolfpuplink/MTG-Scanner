package com.mtgscanner.app.ui

import com.mtgscanner.app.data.db.Board
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.DeckImport
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.deckColours
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckImportScreen(library: LibraryViewModel, onBack: () -> Unit, onImported: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf<DeckImport?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Import deck") },
                navigationIcon = { BackButton { if (read != null) read = null else onBack() } },
            )
        },
    ) { padding ->
        val list = read
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (list != null) {
                DeckImportPreview(list, busy) { name, format, ownAll, ownBasics, test ->
                    busy = true
                    scope.launch { onImported(library.importDeck(name, format, list.cards, ownAll, ownBasics, test, list.beside)) }
                }
                return@Column
            }
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Copy the decklist as text from Moxfield, Archidekt, MTG Arena or anywhere else, then paste it here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("1 Sol Ring\n1 Command Tower (C21) 284\n24 Forest") },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { clipboard.getText()?.let { text = it.text; error = null } },
                        modifier = Modifier.weight(1f),
                    ) { Text("Paste") }
                    Button(
                        onClick = {
                            busy = true
                            scope.launch {
                                val result = library.readDeckList(text)
                                when {
                                    result == null -> error = "Couldn't look the cards up. Check your connection and try again."
                                    result.cards.isEmpty() ->
                                        error = if ("http" in text) "Links don't work here. Open the deck and copy its list as text."
                                        else "No cards found in that text."
                                    else -> read = result
                                }
                                busy = false
                            }
                        },
                        enabled = text.isNotBlank() && !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Read list")
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeckImportPreview(
    list: DeckImport,
    busy: Boolean,
    onImport: (name: String, format: DeckFormat?, ownAll: Boolean, ownBasics: Boolean, test: Boolean) -> Unit,
) {
    val count = list.cards.sumOf { it.quantity }
    val leader = list.cards.filter { it.commander }
    var name by rememberSaveable { mutableStateOf(leader.joinToString(" & ") { it.card.name.substringBefore(" // ") }.ifEmpty { "Imported deck" }) }
    var format by remember { mutableStateOf(if (leader.isNotEmpty() || count == 100) DeckFormat.COMMANDER else null) }
    var ownAll by rememberSaveable { mutableStateOf(false) }
    var ownBasics by rememberSaveable { mutableStateOf(true) }
    var test by rememberSaveable { mutableStateOf(false) }

    val wanted = list.plan.filter { it.wanted > 0 }
    val basics = wanted.filter { it.isBasic }.sumOf { it.wanted }
    val missing = if (test) emptyList() else wanted.filter { !ownAll && !(ownBasics && it.isBasic) }
    val missingCount = missing.sumOf { it.wanted }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                ValuePanel(
                    list.plan.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }, cardCount(count),
                    colours = deckColours(list.plan.map { DeckCardItem(it.card, it.foil, it.quantity, it.commander) }),
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Deck name") }, modifier = Modifier.fillMaxWidth())
                    FormatPicker(format, onPick = { format = it })
                    if (list.notFound.isNotEmpty()) Text(
                        "Not found, so left out: ${list.notFound.joinToString()}", color = MaterialTheme.colorScheme.error,
                    )
                    list.corrected.forEach { (typed, card) -> Text("Read “$typed” as $card") }
                    Board.entries.forEach { board ->
                        val beside = list.beside.filter { it.board == board }.sumOf { it.quantity }
                        if (beside > 0) Text("${board.label}: ${cardCount(beside)}")
                    }
                    if (list.leftOut > 0) Text("Left out ${cardCount(list.leftOut)} that ${if (list.leftOut == 1) "isn't" else "aren't"} part of a deck, such as tokens.")
                    Choice("Only try it out", "Makes a test deck, which leaves your collection as it is", test) { test = it }
                    if (basics > 0 && !test) Choice("I have the basic lands", "Adds $basics to your collection", ownBasics || ownAll, !ownAll) { ownBasics = it }
                    if (!test && wanted.size > wanted.count { it.isBasic }) {
                        Choice("I have every card in this list", "Adds the ones you're missing to your collection", ownAll) { ownAll = it }
                    }
                    Text(
                        if (test) "The deck will show which cards you'd still have to get."
                        else if (missing.isEmpty()) "You have every card."
                        else "You have ${count - missingCount} of $count. The other $missingCount " +
                            "(${formatEur(missing.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.wanted })}) " +
                            "will be marked as missing in the deck, and won't count as part of your collection.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(missing, key = { "${it.card.id} ${it.foil}" }) {
                CardRow(it.card, "Missing ${it.wanted}", onClick = {}, price = it.card.eurValue(it.foil), foil = it.foil)
            }
        }
        Button(
            onClick = { onImport(name, format, ownAll, ownBasics, test) },
            enabled = !busy && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text("Import ${cardCount(count)}") }
    }
}

@Composable
private fun Choice(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

/** The cards a deck still needs. */
@Composable
internal fun MissingContent(
    cards: List<DeckCardItem>,
    /** Names of cards with a copy that no deck uses. */
    spare: Set<String>,
    /** Whether the deck is only being tried out. Its cards can't be got one at a time. */
    test: Boolean = false,
    onGot: (List<DeckCardItem>) -> Unit,
    onOpenCard: (String) -> Unit,
    onShare: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) ConfirmDialog(
        title = "Got them all?",
        body = "Adds ${cardCount(cards.sumOf { it.wanted })} to your collection, apart from any you already have spare.",
        confirmLabel = "Got them all",
        onConfirm = { confirming = false; onGot(cards) },
        onDismiss = { confirming = false },
    )
    LazyColumn(Modifier.navigationBarsPadding()) {
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (test) "Cards to get" else "Missing cards", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (test) "You don't have a spare copy of these. Once you do, build the deck for real from its overview."
                    else "Tap “Got it” once you have a card, or scan it into this deck. Either adds it to your collection.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) { Text("Share list") }
                    if (!test) OutlinedButton(onClick = { confirming = true }, modifier = Modifier.weight(1f)) { Text("Got them all") }
                }
            }
        }
        items(cards.sortedByDescending { it.card.eurValue(it.foil) ?: 0.0 }, key = { "${it.card.id} ${it.foil}" }) { item ->
            CardRow(
                item.card,
                if (item.wanted > 1) "${item.wanted} ${if (test) "to get" else "missing"} · ${item.card.setLine()}" else item.card.setLine(),
                onClick = { onOpenCard(item.card.id) },
                price = item.card.eurValue(item.foil),
                foil = item.foil,
            ) {
                if (!test) TextButton(onClick = { onGot(listOf(item)) }) { Text(if (item.card.name in spare) "Use my copy" else "Got it") }
            }
        }
    }
}
