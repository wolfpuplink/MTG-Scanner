package com.mtgscanner.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckNeed
import com.mtgscanner.app.data.ShoppingList
import com.mtgscanner.app.data.ToBuy
import com.mtgscanner.app.data.first
import com.mtgscanner.app.data.shoppingList
import com.mtgscanner.app.data.wantedText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val UNDO_MS = 10_000L

/** Every card the decks still need, in one list. */
@Composable
fun ShoppingScreen(library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val all by library.deckNeeds.collectAsStateWithLifecycle()
    val spare by library.spareCounts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var basics by rememberSaveable { mutableStateOf(false) }
    var byName by rememberSaveable { mutableStateOf(false) }
    var without by rememberSaveable { mutableStateOf(arrayListOf<Long>()) }
    var bought by remember { mutableStateOf(emptyList<DeckNeed>()) }
    // One at a time, so that a double tap doesn't buy a card twice.
    var busy by remember { mutableStateOf(false) }

    val needs = all
    val list = remember(needs, spare, basics, without) {
        shoppingList(needs.orEmpty().filter { (basics || !it.isBasic) && it.deckId !in without }, spare)
    }
    fun change(step: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { step() } finally { busy = false } }
    }
    fun got(cards: List<DeckNeed>) = change { bought = library.buy(cards) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shopping list") },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (list.buy.isNotEmpty()) {
                        IconButton(onClick = { shareText(context, "Shopping list", wantedText(list.buy.sorted(byName).map { it.card.name to it.count })) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share list")
                        }
                        MoreMenu((if (byName) "Sort by price" else "Sort by name") to { byName = !byName })
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                needs == null -> Loading()
                needs.isEmpty() -> EmptyState("Nothing to buy", "Cards your decks are missing show up here. Build a test deck or import a decklist to start one.")
                else -> {
                    WideList(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                        line("total") {
                            val unknown = list.buy.filter { it.price == null }.sumOf { it.count }
                            ValuePanel(list.value, "${cardCount(list.count)} to get", note = if (unknown > 0) "${cardCount(unknown)} without a price" else null)
                        }
                        line("choices") { Choices(needs, basics, { basics = !basics }, without) { id -> without = ArrayList(if (id in without) without - id else without + id) } }
                        if (list.have.isNotEmpty()) {
                            line("have") { Heading("You already have these", "Spare copies that these decks can use.") }
                            items(list.have, key = { "have ${it.deckId} ${it.card.id} ${it.foil}" }) { need ->
                                CardRow(need.card, listOfNotNull(if (need.count > 1) "${need.count} copies" else null, "For ${need.deckName}").joinToString(" · "), onClick = { onOpenCard(need.card.id) }, foil = need.foil) {
                                    TextButton(onClick = { change { library.useSpares(need) } }, enabled = !busy) { Text("Use my copy") }
                                }
                            }
                            if (list.buy.isNotEmpty()) line("buy") { Heading("To buy", null) }
                        }
                        items(list.buy.sorted(byName), key = { it.card.name }) { item ->
                            CardRow(
                                item.card, listOfNotNull(if (item.count > 1) "${item.count} copies" else null, "For ${item.decks.joinToString()}").joinToString(" · "),
                                onClick = { onOpenCard(item.card.id) }, price = item.price, foil = item.foil,
                            ) { GotButton(item, !busy, ::got) }
                        }
                        if (list.buy.isEmpty() && list.have.isEmpty()) line("none") { Heading("Nothing to buy here", "Your spare copies cover it, or it's switched off above.") }
                    }
                    Bought(bought, onUndo = { val back = bought; change { library.undoBuy(back); bought = emptyList() } }, onDone = { bought = emptyList() })
                }
            }
        }
    }
}

private fun List<ToBuy>.sorted(byName: Boolean) =
    if (byName) sortedBy { it.card.name.lowercase() } else sortedWith(compareByDescending<ToBuy> { it.price ?: 0.0 }.thenBy { it.card.name })

@Composable
private fun Heading(title: String, detail: String?) = Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What the list is made from: basic lands, and each deck when there's more than one. */
@Composable
private fun Choices(needs: List<DeckNeed>, basics: Boolean, onBasics: () -> Unit, without: List<Long>, onDeck: (Long) -> Unit) {
    val decks = needs.distinctBy { it.deckId }
    val lands = needs.filter { it.isBasic }.sumOf { it.count }
    if (decks.size < 2 && lands == 0) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        if (lands > 0) FilterChip(basics, onClick = onBasics, label = { Text("Basic lands ($lands)") })
        if (decks.size > 1) decks.forEach { d -> FilterChip(d.deckId !in without, onClick = { onDeck(d.deckId) }, label = { Text(d.deckName) }) }
    }
}

@Composable
private fun GotButton(item: ToBuy, enabled: Boolean, onGot: (List<DeckNeed>) -> Unit) = Box {
    var choosing by remember { mutableStateOf(false) }
    TextButton(onClick = { if (item.count == 1) onGot(item.needs) else choosing = true }, enabled = enabled) { Text("Got it") }
    DropdownMenu(choosing, onDismissRequest = { choosing = false }) {
        DropdownMenuItem(text = { Text("Got 1") }, onClick = { choosing = false; onGot(item.first(1)) })
        DropdownMenuItem(text = { Text("Got all ${item.count}") }, onClick = { choosing = false; onGot(item.needs) })
    }
}

/** Says where the cards went, for as long as they can be taken back. */
@Composable
private fun Bought(cards: List<DeckNeed>, onUndo: () -> Unit, onDone: () -> Unit) {
    if (cards.isEmpty()) return
    LaunchedEffect(cards) { delay(UNDO_MS); onDone() }
    val count = cards.sumOf { it.count }
    val places = cards.map { if (it.test) "Unsorted" else it.deckName }.distinct().joinToString()
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${if (count > 1) "$count × " else ""}${cards.first().card.name} added to $places", Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onUndo) { Text("Undo") }
        }
    }
}

/** Leads to the list from the decks. */
@Composable
internal fun ShoppingBanner(list: ShoppingList, onOpen: () -> Unit) = Surface(
    onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(Icons.Filled.ShoppingCart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("Shopping list", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${cardCount(list.count)} · ${formatEur(list.value)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
