package com.mtgscanner.app.ui

import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.SwapHoriz
import com.mtgscanner.app.data.db.Board
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.FileOpen
import com.mtgscanner.app.data.shoppingList
import androidx.compose.material3.rememberModalBottomSheetState
import com.mtgscanner.app.data.stillToGet
import com.mtgscanner.app.data.DECK_MARKS
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.LookStyle
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.canJoin
import com.mtgscanner.app.data.BoxOrder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.foundation.lazy.grid.items
import com.mtgscanner.app.data.wantedText
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.matchesText
import com.mtgscanner.app.data.suggestedDeckTags
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.mtgscanner.app.data.deckGroups
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.mtgscanner.app.data.db.DeckSummary
import coil.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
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
internal val dateFormat = SimpleDateFormat("d MMM yyyy", Locale.UK)

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

// ---------------- History ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit, onOpenSession: (Long) -> Unit) {
    val context = LocalContext.current
    val history by library.history.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Scan history") },
                navigationIcon = { BackButton(onBack) },
                actions = { if (tab == 1 && !history.isNullOrEmpty()) MoreMenu(listOf("Clear history" to { confirmClear = true })) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Tabs(listOf("Sessions", "All scans"), tab, onPick = { tab = it })
            val items = history
            SwipePages(tab, 2, onPick = { tab = it }) { page -> when {
                page == 0 -> SessionList(library, onOpenSession)
                items == null -> Loading()
                items.isEmpty() -> EmptyState("No scans yet", "Cards you scan or search for will appear here.")
                else -> WideList {
                    items(items, key = { it.historyId }) { item ->
                        CardRow(
                            card = item.card,
                            subtitle = "${item.card.setLine()} · ${timeFormat.format(Date(item.scannedAt))}",
                            price = item.card.eurValue,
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
            } }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear scan history?",
            body = "Your sessions, collection and decks aren't affected.",
            confirmLabel = "Clear",
            onConfirm = { library.clearHistory(); confirmClear = false },
            onDismiss = { confirmClear = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Tabs(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    PrimaryTabRow(selected) {
        labels.forEachIndexed { i, label -> Tab(selected == i, onClick = { onPick(i) }, text = { Text(label) }) }
    }
}

// ---------------- Collection ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    library: LibraryViewModel,
    onOpenCard: (String) -> Unit,
    onOpenSet: (String) -> Unit,
    onOpenFolder: (Long) -> Unit,
    onOpenPile: (Pile) -> Unit,
    onImport: () -> Unit,
    onAddCards: () -> Unit,
    /** Opened booster boxes. */
    boosters: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    val collection by library.collection.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    val tools = rememberListTools()
    val filter = tools.text
    var editing by remember { mutableStateOf(false) }
    val extras by library.extras.collectAsStateWithLifecycle()
    val chosen by library.filter.collectAsStateWithLifecycle()
    val tags by library.cardTags.collectAsStateWithLifecycle()
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val sorting by library.cardSorting.collectAsStateWithLifecycle()
    val boxSorting by library.boxSorting.collectAsStateWithLifecycle()
    val narrowed = filter.isNotBlank() || chosen.count > 0
    val found = remember(collection, filter, chosen, tags, extras) {
        collection.orEmpty().filter { it.card.matchesText(filter) && chosen.matches(it, tags[it.card.id].orEmpty(), extras[it.card.id]) }
    }
    val shown = rememberSorted(found, sorting)
    val picking = rememberPicking()
    // The boxes and sets have nothing to pick.
    LaunchedEffect(narrowed, tab) { if (!narrowed || tab != 0) picking.stop() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = { if (picking.on) PickedBar(picking, collection.orEmpty(), library) },
        floatingActionButton = {
            // It would be in the way of what was searched for.
            if (tab == 0 && !narrowed) ExtendedFloatingActionButton(
                onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, contentDescription = "Add to your collection") }, text = { Text("Add") },
            )
        },
        topBar = {
            TopAppBar(
                title = { Text(picking.title ?: "Collection") },
                navigationIcon = { if (picking.on) BackButton { picking.stop() } else MenuButton() },
                actions = {
                    val cards = collection
                    if (picking.on) PickAllButton(picking, shown)
                    else if (editing && narrowed && tab == 0) TextButton(onClick = { editing = false }) { Text("Done") }
                    else if (tab == 0 && !cards.isNullOrEmpty()) ListActions(tools, chosen.count)
                    if (tab == 0 && !picking.on) MoreMenu(
                        listOf(
                            if (narrowed && !editing) "Select cards" to { picking.start() } else null,
                            if (narrowed && !editing) "Change amounts" to { editing = true } else null,
                            if (cards.isNullOrEmpty()) null else "Export as CSV" to { shareText(context, "MTG collection", collectionCsv(cards, extras)) },
                        ),
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Tabs(listOf("Cards", "Sets", "Boosters"), tab, onPick = { tab = it })
            val all = collection
            // Leaving the page would undo what's been picked.
            SwipePages(tab, 3, onPick = { tab = it }, enabled = !picking.on) { page ->
            if (page == 0 && !all.isNullOrEmpty()) SearchField(tools)
            when {
                page == 1 -> SetList(library, onOpenSet)
                page == 2 -> boosters()
                all == null -> Loading()
                !narrowed -> BoxList(library, all, onOpenFolder, onOpenPile, onNew = { creating = true })
                else -> {
                    val what = "${totalCount(shown)} cards · ${shown.distinctBy { it.card.id }.size} different"
                    ValuePanel(totalEur(shown), what)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Filtered from ${cardCount(totalCount(all))}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { library.setFilter(CardFilter()); tools.stop() }) {
                            Text("Show all")
                        }
                    }
                    WideList(state = listState(sorting)) {
                        items(shown, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(
                                item.card,
                                item.card.setLine() + extras[item.card.id]?.line(item.foil).orEmpty() + if (picking.on && item.quantity > 1) " · ×${item.quantity}" else "",
                                onClick = { if (picking.on) picking.toggle(item) else onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                                tags = tags[item.card.id].orEmpty(),
                                picked = picking.has(item),
                                onHold = if (picking.on || editing) null else ({ picking.start(item) }),
                            ) {
                                Amount(item.quantity, editing) { library.changeCollection(item.card.id, item.foil, it) }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (adding) AddSheet(
        "Add to your collection",
        listOf(
            AddWay(Icons.Filled.Search, "Look up cards", "Search by name, type or what a card does") { onAddCards() },
            AddWay(Icons.Filled.FileOpen, "Import a list", "From a file or pasted text, such as from Moxfield") { onImport() },
            AddWay(Icons.Filled.Inventory2, "New box", "To keep some of your cards together") { creating = true },
        ),
    ) { adding = false }
    if (creating) {
        NameDialog(
            title = "New box",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { creating = false; library.createFolder(it, onOpenFolder) },
            onDismiss = { creating = false },
            fieldLabel = "Box name",
        )
    }
    if (tools.choosing) ModalBottomSheet(onDismissRequest = { tools.choosing = false }) {
        FilterContent(
            chosen, totalCount(shown), tagStatus,
            onChange = library::setFilter,
            onDownloadTags = library::updateTags,
            // What's on the page is what's sorted.
            sort = {
                if (narrowed) CardSortChips(sorting, library::sortCards)
                else SortChips(BoxOrder.entries, boxSorting, BoxOrder::label, BoxOrder::descending, library::sortBoxes)
            },
            onDone = { tools.choosing = false }, extras = extras.values,
        )
    }
}

// ---------------- Decks ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecksScreen(library: LibraryViewModel, onOpenDeck: (Long) -> Unit, onImport: () -> Unit, onOpenCard: (String) -> Unit, onCompare: () -> Unit) {
    val needs by library.deckNeeds.collectAsStateWithLifecycle()
    val spare by library.spareCounts.collectAsStateWithLifecycle()
    val toBuy = remember(needs, spare) { shoppingList(needs.orEmpty().filter { !it.isBasic }, spare).count }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    val decks by library.decks.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { library.updateBrackets() }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("Decks") }, navigationIcon = { MenuButton() }, actions = {
            if (page == 0 && decks.orEmpty().size > 1) TextButton(onClick = onCompare) { Text("Compare") }
        }) },
        floatingActionButton = {
            if (page == 0) ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = "New deck") },
                text = { Text("New deck") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Tabs(listOf("My decks", if (toBuy > 0) "Shopping list ($toBuy)" else "Shopping list"), page, onPick = { page = it })
            val list = decks
            SwipePages(page, 2, onPick = { page = it }) { shown -> when {
                shown == 1 -> ShoppingContent(library, onOpenCard)
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "No decks yet",
                    "Create one here or import a decklist. A test deck lets you try out cards before you get them.",
                )
                else -> WideList(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    gap = 12.dp,
                ) {
                    val used = list.flatMap { it.tags }.distinct().sortedBy { if (it in DECK_MARKS) "" else it }
                    val picked = tag?.takeIf { it in used }
                    if (used.isNotEmpty()) line("tags") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(used) {
                                FilterChip(it == picked, onClick = { tag = if (it == picked) null else it }, label = { Text(it) })
                            }
                        }
                    }
                    items(list.filter { picked == null || picked in it.tags }, key = { it.id }) {
                        DeckTile(it, onClick = { onOpenDeck(it.id) })
                    }
                }
            } }
        }
    }

    if (adding) AddSheet(
        "New deck",
        listOf(
            AddWay(Icons.Filled.Style, "Start an empty deck", "From cards you have, or as a test deck") { creating = true },
            AddWay(Icons.Filled.FileOpen, "Import a decklist", "Paste a list from Moxfield, Archidekt or MTG Arena") { onImport() },
        ),
    ) { adding = false }
    if (creating) {
        ModalBottomSheet(onDismissRequest = { creating = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            NewDeckContent { name, format, test ->
                creating = false
                library.createDeck(name, format, test, onOpenDeck)
            }
        }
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
    onIdeas: () -> Unit,
    onPlay: () -> Unit,
    onPlaytest: () -> Unit,
    onCompare: () -> Unit,
    /** Opens the copy that was made of this deck. */
    onCopied: (Long) -> Unit,
    onAddCards: () -> Unit,
    /** Looks for cards to keep beside the deck. */
    onAddBeside: (Board) -> Unit = {},
    onTokens: () -> Unit = {},
    onHistory: () -> Unit = {},
    onNotes: () -> Unit = {},
    /** What friends think of it. */
    reviews: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val deckFlow = remember(deckId) { library.deck(deckId) }
    val cardsFlow = remember(deckId) { library.deckCards(deckId) }
    val deck by deckFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showMissing by remember { mutableStateOf(false) }
    val spare by library.spareCounts.collectAsStateWithLifecycle()
    val test = TEST_DECK in deck?.tags.orEmpty()
    var switching by remember { mutableStateOf(false) }
    val resultsFlow = remember(deckId) { library.results(deckId) }
    val results by resultsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var showRecord by remember { mutableStateOf(false) }
    var tagging by remember { mutableStateOf(false) }
    val beside by remember(deckId) { library.sideCards(deckId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val note by remember(deckId) { library.note(deckId) }.collectAsStateWithLifecycle(initialValue = null)
    val hasSide = DeckFormat.of(deck?.format)?.hasCommander != true
    // The card in the deck that's being moved beside it.
    var movingAside by remember { mutableStateOf<DeckCardItem?>(null) }
    val cardTags by library.cardTags.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var collapsed by rememberSaveable { mutableStateOf(listOf<String>()) }
    var editing by rememberSaveable { mutableStateOf(false) }
    // A card that would take the place of the commanders there are.
    var replacing by remember { mutableStateOf<DeckCardItem?>(null) }
    val commanders = cards.orEmpty().filter { it.commander }.map { it.card }
    val columns by library.deckColumns.collectAsStateWithLifecycle()
    fun toggle(title: String) { collapsed = if (title in collapsed) collapsed - title else collapsed + title }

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
                    if (tab == 0 && !columns && !list.isNullOrEmpty()) {
                        if (editing) TextButton(onClick = { editing = false }) { Text("Done") }
                        else IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit cards") }
                    }
                    MoreMenu(
                        listOf(
                            if (list.isNullOrEmpty()) null else "Copy to a test deck" to { library.copyToTestDeck(deckId, onCopied) },
                            if (list.isNullOrEmpty()) null else "Export decklist" to { shareText(context, deck?.name ?: "Decklist", deckListText(list, beside.filter { it.board == Board.SIDE })) },
                            // Not every site knows what to do with a maybe pile.
                            if (beside.none { it.board == Board.MAYBE }) null
                            else "Export with maybes" to { shareText(context, deck?.name ?: "Decklist", deckListText(list.orEmpty(), beside)) },
                            if (deck == null || test) null else "Turn into a test deck" to { switching = true },
                            "Rename deck" to { renaming = true },
                            "Delete deck" to { confirmDelete = true },
                        ),
                    )
                },
            )
        },
        floatingActionButton = {
            if (tab < 2 && !editing && cards != null) ExtendedFloatingActionButton(
                onClick = { if (tab == 0) onAddCards() else onAddBeside(if (hasSide) Board.SIDE else Board.MAYBE) }, icon = { Icon(Icons.Filled.Add, contentDescription = "Add cards") }, text = { Text("Add cards") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val format = DeckFormat.of(deck?.format)
            val list = cards
            val grouping by library.deckGrouping.collectAsStateWithLifecycle()
            val besideCount = beside.sumOf { it.quantity }.let { if (it > 0) " ($it)" else "" }
            Tabs(listOf("Cards", (if (hasSide) "Side" else "Maybe") + besideCount, "Overview"), tab, onPick = { tab = it })
            val header = @Composable {
                DeckHeader(
                    list.orEmpty(), format, columns, grouping,
                    onColumns = library::setDeckColumns,
                    onGrouping = library::setDeckGrouping,
                    onMissing = { showMissing = true },
                    test = test, spare = spare,
                )
            }
            // In a test deck, only those there's no spare copy of are marked.
            val marked = remember(list, spare, test) {
                val get = if (test) stillToGet(list.orEmpty(), spare).associate { (it.card.id to it.foil) to it.wanted } else null
                list.orEmpty().map { if (get == null) it else it.copy(wanted = get[it.card.id to it.foil] ?: 0) }
            }
            // Works out the bracket once the deck has stopped changing.
            LaunchedEffect(list, format, deck?.bracket) {
                if (format == DeckFormat.COMMANDER && deck?.bracket == null && !list.isNullOrEmpty()) {
                    delay(2_500)
                    library.updateBracket(deckId)
                }
            }
            SwipePages(tab, 3, onPick = { tab = it }) { page -> when {
                list == null -> Loading()
                page == 1 -> BesideDeck(
                    beside, hasSide, spare,
                    onBringIn = { library.bringIn(deckId, it.card.id, it.board) },
                    onMove = { item, to -> library.moveBeside(deckId, item.card.id, item.board, to) },
                    onChange = { item, by -> library.changeSide(deckId, item.card.id, item.board, by) },
                    onOpenCard = onOpenCard,
                )
                page == 2 -> DeckOverview(
                    list, format, deck?.bracket, deck?.tags.orEmpty() - DECK_MARKS, results.record(),
                    onFormat = { library.setDeckFormat(deckId, it) },
                    onCheck = onCheck,
                    onIdeas = onIdeas,
                    onTags = { tagging = true },
                    onRecord = { showRecord = true },
                    onPlay = onPlay,
                    onPlaytest = onPlaytest,
                    onCompare = onCompare,
                    onTokens = onTokens,
                    onHistory = onHistory,
                    note = note,
                    onNotes = onNotes,
                    onBuild = if (test) ({ switching = true }) else null,
                    reviews = reviews,
                )
                list.isEmpty() -> {
                    EmptyState(
                        "This deck is empty",
                        if (test) "Tap “Add cards” to search for any card. Nothing here touches your collection."
                        else "Tap “Add cards” to search for any card, or choose this deck under “To” on the Scan tab.",
                    )
                }
                columns -> {
                    header()
                    DeckColumns(remember(marked, grouping) { deckGroups(marked, grouping) }, collapsed, ::toggle, onOpenCard)
                }
                else -> WideList(contentPadding = PaddingValues(bottom = 96.dp)) {
                    line { header() }
                    deckGroups(marked, grouping).forEach { (title, group) ->
                        line(title) {
                            GroupTitle(
                                title, group, title in collapsed, { toggle(title) },
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                        if (title !in collapsed) items(group, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(
                                item.card,
                                when (item.wanted) {
                                    0 -> ""
                                    item.quantity -> if (test) "To get · " else "Missing · "
                                    else -> "${item.wanted} ${if (test) "to get" else "missing"} · "
                                } + item.card.setLine(),
                                onClick = { onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                                tags = cardTags[item.card.id].orEmpty(),
                                onHold = { movingAside = item }, holdLabel = "Move beside the deck",
                            ) {
                                if (item.commander && !editing) Icon(
                                    Icons.Filled.Star, contentDescription = "Your commander", tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                // The stars are there while there's a commander left to choose: the first, or one that can join it.
                                else if (item.commander || ((editing || commanders.isEmpty() || canJoin(commanders, item.card)) && format != null && item.card.canBeCommander(format))) {
                                    IconButton(onClick = {
                                        if (item.commander || commanders.isEmpty() || canJoin(commanders, item.card)) library.toggleCommander(deckId, item.card.id, item.foil)
                                        else replacing = item
                                    }) {
                                        Icon(
                                            if (item.commander) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                            contentDescription = if (item.commander) "Remove ${item.card.name} as commander"
                                            else "Make ${item.card.name} your commander",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Amount(item.quantity, editing) { library.changeDeck(deckId, item.card.id, item.foil, it) }
                            }
                        }
                    }
                }
            } }
        }
    }

    movingAside?.let { item ->
        AddSheet(
            item.card.name,
            listOfNotNull(
                if (!hasSide) null else AddWay(Icons.Filled.SwapHoriz, "Move to the sideboard", "One copy, to swap in between games") { library.setAside(deckId, item.card.id, item.foil, Board.SIDE) },
                AddWay(Icons.AutoMirrored.Filled.HelpOutline, "Move to the maybe pile", "One copy, while you decide") { library.setAside(deckId, item.card.id, item.foil, Board.MAYBE) },
            ),
        ) { movingAside = null }
    }
    val missing = if (test) stillToGet(cards.orEmpty(), spare) else cards.orEmpty().filter { it.wanted > 0 }
    if (showMissing && missing.isNotEmpty()) ModalBottomSheet(onDismissRequest = { showMissing = false }) {
        MissingContent(
            missing, spare.keys, test,
            onGot = { library.gotCards(deckId, it) },
            onOpenCard = { showMissing = false; onOpenCard(it) },
            onShare = { shareText(context, "Missing from ${deck?.name}", wantedText(missing.map { it.card.name to it.wanted })) },
        )
    }
    if (showRecord) ModalBottomSheet(onDismissRequest = { showRecord = false }) {
        RecordContent(results, onAdd = { library.addResult(deckId, it) }, onDelete = library::deleteResult)
    }
    if (tagging) ModalBottomSheet(onDismissRequest = { tagging = false }) {
        DeckTagsContent(
            deck?.tags.orEmpty() - DECK_MARKS,
            suggested = remember(cards, cardTags) {
                suggestedDeckTags(cards.orEmpty().flatMap { item -> List(item.quantity) { cardTags[item.card.id].orEmpty() } })
            },
            onChange = { library.setDeckTags(deckId, deck?.tags.orEmpty().filter { t -> t in DECK_MARKS } + (it - DECK_MARKS)) },
        )
    }
    replacing?.let { item ->
        val names = commanders.map { it.name }
        ConfirmDialog(
            title = "Change your commander?",
            body = if (names.size > 1) "A deck can have two commanders at most. ${item.card.name} would replace ${names.joinToString(" and ")}."
            else "${item.card.name} can't be a second commander with ${names.joinToString()}. Both need an ability that lets them pair, such as Partner.",
            confirmLabel = "Replace",
            onConfirm = { library.toggleCommander(deckId, item.card.id, item.foil); replacing = null },
            onDismiss = { replacing = null },
        )
    }
    if (switching) {
        val total = cards.orEmpty().sumOf { it.quantity }
        val get = missing.sumOf { it.wanted }
        ConfirmDialog(
            title = if (test) "Build this deck for real?" else "Turn into a test deck?",
            body = if (test) when (get) {
                0 -> "You have every card. They move here from their boxes."
                total -> "You don't have any of these cards spare, so they'll all be listed as missing."
                else -> "You have ${total - get} of the $total cards. What you have moves here from its box, and the other $get will be listed as missing."
            }
            else "The deck stays the same, but its cards go back to your collection, under Unsorted.",
            confirmLabel = if (test) "Build it" else "Turn into a test deck",
            onConfirm = { library.setTestDeck(deckId, !test); switching = false },
            onDismiss = { switching = false },
        )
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
            body = "The cards stay in your collection." + if (results.isEmpty()) "" else " Its record goes too.",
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

/** A deck, with its commander's artwork, or failing that its dearest card's. */
@Composable
private fun DeckTile(deck: DeckSummary, onClick: () -> Unit) {
    ArtTile(
        deck.name,
        listOfNotNull(
            DeckFormat.of(deck.format)?.label,
            cardCount(deck.cardCount),
            if (deck.record.games > 0) "${deck.record.short} record" else null,
            if (deck.wanted > 0 && TEST_DECK !in deck.tags) "${deck.wanted} missing" else if (deck.record.games > 0) null else "created ${dateFormat.format(Date(deck.createdAt))}",
        ).joinToString(" · "),
        deck.coverUrl, deck.coverArtist, onClick,
        badge = deck.bracket?.takeIf { deck.format == DeckFormat.COMMANDER.key }?.let { "Bracket $it" },
        note = deck.tags.joinToString(" · ").ifEmpty { null },
        tall = true, colours = deck.colours,
    )
}

@Composable
internal fun ArtTile(
    title: String,
    subtitle: String,
    artUrl: String?,
    artist: String?,
    onClick: () -> Unit,
    badge: String? = null,
    note: String? = null,
    /** Tells tiles without a picture apart. */
    variant: Int = title.hashCode(),
    /** Leaves room for a badge and a note, so that tiles side by side match whether they have them or not. */
    tall: Boolean = false,
    /** For tiles side by side on a phone. */
    small: Boolean = false,
    /** Letters from WUBRG for the bands down the side. Empty for colourless, and null for no bands. */
    colours: String? = null,
) {
    val fantasy = LocalFantasy.current != null
    val height = if (fantasy && tall) 160.dp else 132.dp
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(MaterialTheme.shapes.large)
            .background(InkBrush)
            .then(if (artUrl == null) Modifier.tileArt(variant, small) else Modifier)
            .clickable(onClick = onClick),
    ) {
        artUrl?.let {
            AsyncImage(it, contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        // Darkens the art so the text stays readable on any picture.
        Box(Modifier.matchParentSize().background(
            if (fantasy && artUrl == null) Brush.horizontalGradient(0f to Ink.copy(alpha = 0.6f), 0.7f to Color.Transparent)
            else Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.9f))),
        ))
        val inset = if (LocalFantasy.current?.style == LookStyle.IRON) 9.dp else 0.dp
        val bands = colours?.let { bandsWidth(it) + inset }
        if (colours != null) Box(Modifier.matchParentSize().padding(vertical = inset).padding(end = inset), Alignment.CenterEnd) { ColourBands(colours) }
        TileFrame(Modifier.matchParentSize())
        // One column, so the tile grows with longer or larger text and the badge never covers the name.
        Column(
            Modifier.fillMaxWidth().heightIn(min = height).then(
                if (fantasy) Modifier.padding(start = 16.dp, top = 16.dp, end = bands?.plus(2.dp) ?: 16.dp, bottom = 16.dp)
                else Modifier.padding(start = 10.dp, top = 10.dp, end = bands?.plus(2.dp) ?: 10.dp, bottom = 10.dp),
            ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth().padding(end = if (bands == null) 0.dp else 6.dp), Arrangement.SpaceBetween) {
                if (badge != null) FoilTag(badge, Modifier.padding(end = 8.dp), large = true) else Spacer(Modifier)
                // Scryfall asks for the artist to be named wherever cropped art is shown.
                artist?.let {
                    Text(
                        "Art: $it",
                        style = MaterialTheme.typography.labelSmall,
                        color = OnInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .background(Ink.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)) {
                Text(
                    title,
                    style = if (small) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    color = OnInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnInk.copy(alpha = 0.85f),
                )
                note?.let {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = OnInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun FormatPicker(format: DeckFormat?, onPick: (DeckFormat?) -> Unit) {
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
