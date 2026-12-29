package com.mtgscanner.app.ui

import com.mtgscanner.app.data.db.Board
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.TagStatus
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.DeckLimits
import com.mtgscanner.app.data.FoundCards
import com.mtgscanner.app.data.Printing
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.data.canBeCommander
import com.mtgscanner.app.data.canJoin
import com.mtgscanner.app.data.cardQuery
import com.mtgscanner.app.data.deckColours
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.totalCount
import kotlinx.coroutines.delay

internal const val TYPING_MS = 450L

/** Finds any card there is by name, and puts it in a deck, a box or the collection. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCardsScreen(
    deckId: Long?,
    folderId: Long?,
    library: LibraryViewModel,
    onBack: () -> Unit,
    /** Where beside the deck to put them at first. Null for in the deck. */
    beside: Board? = null,
    /** Null if Scryfall couldn't be reached. */
    search: suspend (text: String, query: String) -> FoundCards? = library::searchCards,
) {
    val deckFlow = remember(deckId) { library.deck(deckId ?: 0) }
    val deckCardsFlow = remember(deckId) { library.deckCards(deckId ?: 0) }
    val folderFlow = remember(folderId) { library.folder(folderId ?: 0) }
    val deck by deckFlow.collectAsStateWithLifecycle(null)
    val deckCards by deckCardsFlow.collectAsStateWithLifecycle(null)
    val folder by folderFlow.collectAsStateWithLifecycle(null)
    val collection by library.collection.collectAsStateWithLifecycle()

    var text by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(CardFilter()) }
    var filtering by remember { mutableStateOf(false) }
    var fits by rememberSaveable { mutableStateOf(true) }
    // Null until chosen: a new Commander deck starts with its commander.
    var leading by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var board by rememberSaveable { mutableStateOf(beside) }
    val sideFlow = remember(deckId) { library.sideCards(deckId ?: 0) }
    val sideCards by sideFlow.collectAsStateWithLifecycle(emptyList())
    var toGet by rememberSaveable { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Card?>(null) }
    // "id foil name" for each copy added to the collection or a box on this page, so that only those can be taken back.
    var added by rememberSaveable { mutableStateOf(arrayListOf<String>()) }

    val inDeck = deckCards.orEmpty()
    val format = DeckFormat.of(deck?.format)
    val test = TEST_DECK in deck?.tags.orEmpty()
    val commanders = inDeck.filter { it.commander }.map { it.card }
    val needsLeader = format?.hasCommander == true && commanders.isEmpty()
    val leadersOnly = board == null && needsLeader && (leading ?: inDeck.isEmpty())
    val limits = format?.takeIf { fits }?.let {
        DeckLimits(it, if (commanders.isEmpty()) null else deckColours(inDeck), leadersOnly)
    }
    val ready = deckId == null || (deck != null && deckCards != null)
    val query = if (ready) cardQuery(text, filter, limits) else null

    var found by remember { mutableStateOf<FoundCards?>(null) }
    var looking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, attempt) {
        failed = false
        if (query == null) { found = null; looking = false; return@LaunchedEffect }
        looking = true
        // Waits for the typing to stop.
        delay(TYPING_MS)
        val result = search(text, query)
        failed = result == null
        found = result
        looking = false
    }

    fun countOf(card: Card) =
        if (board != null) sideCards.filter { it.board == board && it.card.name == card.name }.sumOf { it.quantity }
        else if (deckId != null) inDeck.filter { it.card.name == card.name }.sumOf { it.quantity } else added.count { it.endsWith(" ${card.name}") }
    fun add(card: Card, foil: Boolean) {
        val side = board
        if (deckId != null && side != null) library.addBeside(deckId, card, side)
        else if (deckId != null) {
            val leads = format != null && card.canBeCommander(format) && ((leadersOnly && commanders.isEmpty()) || (leading == true && canJoin(commanders, card)))
            library.addToDeck(deckId, card, foil, owned = !test && !toGet, commander = leads)
        } else {
            library.addNew(card, foil, folderId)
            added = ArrayList(added + "${card.id} $foil ${card.name}")
        }
    }
    fun addAnother(card: Card) {
        // Another of what's there already, rather than a second version.
        val aside = board?.let { b -> sideCards.firstOrNull { it.board == b && it.card.name == card.name } }
        if (board != null) return add(aside?.card ?: card, false)
        val same = inDeck.firstOrNull { deckId != null && it.card.name == card.name }
        if (same == null) add(card, card.foilOnly) else add(same.card, same.foil)
    }
    fun takeBack(card: Card) {
        val side = board
        if (deckId != null && side != null) {
            sideCards.lastOrNull { it.board == side && it.card.name == card.name }?.let { library.changeSide(deckId, it.card.id, side, -1) }
            return
        }
        if (deckId != null) inDeck.lastOrNull { it.card.name == card.name }?.let { library.changeDeck(deckId, it.card.id, it.foil, -1) }
        else added.lastOrNull { it.endsWith(" ${card.name}") }?.let { last ->
            val (id, foil) = last.split(" ")
            library.takeBackNew(id, foil == "true", folderId)
            added = ArrayList(added).apply { removeAt(lastIndexOf(last)) }
        }
    }

    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add to ${if (deckId != null) deck?.name.orEmpty() else if (folderId != null) folder?.name.orEmpty() else "collection"}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { filtering = true }) {
                        BadgedBox(badge = { if (filter.count > 0) Badge { Text("${filter.count}") } }) { Icon(Icons.Filled.Tune, contentDescription = "Filter") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            OutlinedTextField(
                text, { text = it }, singleLine = true, placeholder = { Text("Card name or type") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).focusRequester(focus),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (text.isEmpty()) null else ({
                    IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
                }),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
            )
            // A deck with a format has something to look through from the start.
            LaunchedEffect(Unit) { if (deckId == null) focus.requestFocus() }
            if (deckId != null) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp),
            ) {
                if (needsLeader && board == null) FilterChip(leadersOnly, onClick = { leading = !leadersOnly; if (!leadersOnly) fits = true }, label = { Text("Commanders") })
                if (format != null) FilterChip(fits, onClick = { fits = !fits }, label = { Text("Fits this deck") })
                if (!test && board == null) FilterChip(toGet, onClick = { toGet = !toGet }, label = { Text("I don't have these yet") })
                Board.entries.filter { it == Board.MAYBE || format?.hasCommander != true }.forEach { b ->
                    FilterChip(board == b, onClick = { board = if (board == b) null else b }, label = { Text(if (b == Board.MAYBE) "To the maybe pile" else "To the sideboard") })
                }
            }
            val note = when {
                deckId == null -> "Adds new copies to your collection" + if (folderId != null) ", in this box." else ", under Unsorted."
                board != null -> "Added cards go beside the deck, and don't count as part of it."
                test -> "Test deck: your collection stays as it is."
                toGet -> "Added cards are listed as missing until you get them."
                else -> "Uses your spare copies. Any you don't have are added to your collection."
            }
            Text(note, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val cards = found?.cards
            when {
                query == null -> if (ready) EmptyState("Find any card", "Type a name such as Sol Ring, or a type such as Elf. You can also start from the filters at the top.") else Loading()
                failed -> Column(
                    Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Couldn't search. Check your connection and try again.")
                    Button(onClick = { attempt++ }) { Text("Try again") }
                }
                cards == null -> Loading()
                cards.isEmpty() -> if (looking) Loading() else EmptyState(
                    "No cards found", if (limits != null && text.isNotBlank()) "Check the spelling, or turn off “Fits this deck” to see every card." else "Check the spelling, or take off a filter.",
                )
                else -> WideList(contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (needsLeader && leadersOnly) line("lead") { Hint("Choose your commander. After that you'll see cards in its colours.") }
                    items(cards, key = { it.id }) { card ->
                        val count = countOf(card)
                        val owned = collection.orEmpty().filter { it.card.name == card.name }
                        CardRow(
                            card, listOfNotNull(if (owned.isEmpty()) null else "You have ${totalCount(owned)}", card.typeLine).joinToString(" · "),
                            onClick = { opened = card }, price = card.eurValue(card.foilOnly), foil = card.foilOnly,
                        ) {
                            if (count > 0) QuantityStepper(count, onChange = { if (it > 0) addAnother(card) else takeBack(card) })
                            else FilledTonalIconButton(onClick = { addAnother(card) }) { Icon(Icons.Filled.Add, contentDescription = "Add ${card.name}") }
                        }
                    }
                    val total = found?.total ?: 0
                    if (total > cards.size) line("more") { Hint("These are the ${cards.size} most played of $total. Type more or add a filter to see others.") }
                }
            }
        }
    }

    opened?.let { card ->
        CardToAdd(card, library::versions, onAdd = { version, foil -> add(version, foil); opened = null }, onDismiss = { opened = null })
    }
    if (filtering) ModalBottomSheet(onDismissRequest = { filtering = false }) {
        // Scryfall has the tags, so there's nothing to download.
        FilterContent(filter, found?.total ?: 0, TagStatus(ready = true), onChange = { filter = it }, onDownloadTags = {}, onDone = { filtering = false })
    }
}

@Composable
private fun Hint(text: String) = Text(
    text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A closer look at a card, with its version and finish to choose. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardToAdd(found: Card, versions: suspend (String) -> List<Printing>?, onAdd: (Card, Boolean) -> Unit, onDismiss: () -> Unit) {
    var card by remember(found.id) { mutableStateOf(found) }
    // Only known once a version has been picked from the list.
    var hasFoil by remember(found.id) { mutableStateOf(true) }
    var foil by remember(found.id) { mutableStateOf(found.foilOnly) }
    var choosing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(card.imageUrls.firstOrNull(), contentDescription = null, Modifier.width(230.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(11.dp)))
            Text(card.name, style = MaterialTheme.typography.headlineSmall)
            Text(
                listOfNotNull(card.setName, "#${card.collectorNumber}", card.eurValue(foil)?.let(::formatEur)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            card.oracleText?.let { ManaText(it, MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(foil, onClick = { foil = !foil }, enabled = hasFoil && !card.foilOnly, label = { Text("Foil") })
                OutlinedButton(onClick = { choosing = true }) { Text("Choose version") }
            }
            Button(onClick = { onAdd(card, foil) }, modifier = Modifier.fillMaxWidth()) { Text("Add") }
        }
    }
    if (choosing) VersionPicker(
        card, versions, onPick = { card = it.card; hasFoil = it.hasFoil; foil = it.finish(foil); choosing = false }, onDismiss = { choosing = false },
    )
}
