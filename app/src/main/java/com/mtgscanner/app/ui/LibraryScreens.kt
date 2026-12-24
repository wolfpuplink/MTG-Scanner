package com.mtgscanner.app.ui

import com.mtgscanner.app.data.wantedText
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.matchesText
import com.mtgscanner.app.data.suggestedDeckTags
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.mtgscanner.app.data.deckGroups
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.mtgscanner.app.data.db.DeckSummary
import coil.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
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
fun HistoryScreen(library: LibraryViewModel, onOpenCard: (String) -> Unit, onOpenSession: (Long) -> Unit) {
    val context = LocalContext.current
    val history by library.history.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Scan history") },
                navigationIcon = { MenuButton() },
                actions = {
                    if (tab == 1 && !history.isNullOrEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear history")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Tabs(listOf("Sessions", "All scans"), tab, onPick = { tab = it })
            val items = history
            when {
                tab == 0 -> SessionList(library, onOpenSession)
                items == null -> Loading()
                items.isEmpty() -> EmptyState("No scans yet", "Cards you scan or search for will appear here.")
                else -> LazyColumn {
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
            }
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
) {
    val context = LocalContext.current
    val collection by library.collection.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var showFilter by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val chosen by library.filter.collectAsStateWithLifecycle()
    val tags by library.cardTags.collectAsStateWithLifecycle()
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val shown = remember(collection, filter, chosen, tags) {
        collection.orEmpty().filter { it.card.matchesText(filter) && chosen.matches(it, tags[it.card.id].orEmpty()) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Collection") },
                navigationIcon = { MenuButton() },
                actions = {
                    if (tab == 0) TextButton(onClick = onImport) { Text("Import") }
                    val cards = collection
                    if (tab == 0 && !cards.isNullOrEmpty()) {
                        IconButton(onClick = { showFilter = !showFilter; if (!showFilter) filter = "" }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { choosing = true }) {
                            BadgedBox(badge = { if (chosen.count > 0) Badge { Text("${chosen.count}") } }) {
                                Icon(Icons.Filled.FilterList, contentDescription = "Filter")
                            }
                        }
                        IconButton(onClick = { shareText(context, "MTG collection", collectionCsv(cards)) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Export as CSV")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (tab == 0 && !showFilter && chosen.count == 0) ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = "New box") },
                text = { Text("New box") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Tabs(listOf("Cards", "Sets"), tab, onPick = { tab = it })
            val all = collection
            when {
                tab == 1 -> SetList(library, onOpenSet)
                all == null -> Loading()
                !showFilter && chosen.count == 0 -> BoxList(library, all, onOpenFolder, onOpenPile)
                else -> {
                    if (showFilter) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            singleLine = true,
                            placeholder = { Text("Name or type, such as Elf") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        )
                    }
                    val narrowed = chosen.count > 0 || filter.isNotBlank()
                    val what = "${totalCount(shown)} cards · ${shown.distinctBy { it.card.id }.size} different"
                    ValuePanel(totalEur(shown), what)
                    if (narrowed) Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Filtered from ${cardCount(totalCount(all))}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { library.setFilter(CardFilter()); filter = ""; showFilter = false }) {
                            Text("Show all")
                        }
                    }
                    LazyColumn {
                        items(shown, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(
                                item.card,
                                item.card.setLine(),
                                onClick = { onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                                tags = tags[item.card.id].orEmpty(),
                            ) {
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
    if (choosing) ModalBottomSheet(onDismissRequest = { choosing = false }) {
        FilterContent(
            chosen, totalCount(shown), tagStatus,
            onChange = library::setFilter,
            onDownloadTags = library::updateTags,
        )
    }
}

// ---------------- Decks ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecksScreen(library: LibraryViewModel, onOpenDeck: (Long) -> Unit, onImport: () -> Unit) {
    val decks by library.decks.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { library.updateBrackets() }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("Decks") }, navigationIcon = { MenuButton() }, actions = {
            TextButton(onClick = onImport) { Text("Import") }
        }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = "New deck") },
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
                    "Create one here, import a decklist, or use “Add to deck…” on any card page.",
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val used = list.flatMap { it.tags }.distinct().sorted()
                    val picked = tag?.takeIf { it in used }
                    if (used.isNotEmpty()) item(key = "tags") {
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
    onIdeas: () -> Unit,
    onPlay: () -> Unit,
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
    val spareNames by library.spareNames.collectAsStateWithLifecycle()
    val resultsFlow = remember(deckId) { library.results(deckId) }
    val results by resultsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var showRecord by remember { mutableStateOf(false) }
    var tagging by remember { mutableStateOf(false) }
    val cardTags by library.cardTags.collectAsStateWithLifecycle()
    var collapsed by rememberSaveable { mutableStateOf(listOf<String>()) }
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
            val list = cards
            val columns by library.deckColumns.collectAsStateWithLifecycle()
            val grouping by library.deckGrouping.collectAsStateWithLifecycle()
            val header = @Composable {
                reviews()
                DeckHeader(
                    list.orEmpty(), format, deck?.bracket, deck?.tags.orEmpty(), columns, grouping,
                    onFormat = { library.setDeckFormat(deckId, it) },
                    onColumns = library::setDeckColumns,
                    onGrouping = library::setDeckGrouping,
                    onCheck = onCheck,
                    onIdeas = onIdeas,
                    onTags = { tagging = true },
                    onMissing = { showMissing = true },
                    record = results.record(),
                    onRecord = { showRecord = true },
                    onPlay = onPlay,
                )
            }
            // Works out the bracket once the deck has stopped changing.
            LaunchedEffect(list, format, deck?.bracket) {
                if (format == DeckFormat.COMMANDER && deck?.bracket == null && !list.isNullOrEmpty()) {
                    delay(2_500)
                    library.updateBracket(deckId)
                }
            }
            when {
                list == null -> Loading()
                list.isEmpty() -> {
                    header()
                    EmptyState(
                        "This deck is empty",
                        "On the Scan tab, choose this deck under “To” and scan your cards. Or use “Add to deck…” on any card’s page.",
                    )
                }
                columns -> {
                    header()
                    DeckColumns(remember(list, grouping) { deckGroups(list, grouping) }, collapsed, ::toggle, onOpenCard)
                }
                else -> LazyColumn {
                    item { header() }
                    deckGroups(list, grouping).forEach { (title, group) ->
                        item(key = title) {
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
                                    item.quantity -> "Missing · "
                                    else -> "${item.wanted} missing · "
                                } + item.card.setLine(),
                                onClick = { onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                                tags = cardTags[item.card.id].orEmpty(),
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

    val missing = cards.orEmpty().filter { it.wanted > 0 }
    if (showMissing && missing.isNotEmpty()) ModalBottomSheet(onDismissRequest = { showMissing = false }) {
        MissingContent(
            missing, spareNames,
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
            deck?.tags.orEmpty(),
            suggested = remember(cards, cardTags) {
                suggestedDeckTags(cards.orEmpty().flatMap { item -> List(item.quantity) { cardTags[item.card.id].orEmpty() } })
            },
            onChange = { library.setDeckTags(deckId, it) },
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
            if (deck.wanted > 0) "${deck.wanted} missing" else if (deck.record.games > 0) null else "created ${dateFormat.format(Date(deck.createdAt))}",
        ).joinToString(" · "),
        deck.coverUrl, deck.coverArtist, onClick,
        badge = deck.bracket?.takeIf { deck.format == DeckFormat.COMMANDER.key }?.let { "Bracket $it" },
        note = deck.tags.joinToString(" · ").ifEmpty { null },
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
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(MaterialTheme.shapes.large)
            .background(InkBrush)
            .clickable(onClick = onClick),
    ) {
        artUrl?.let {
            AsyncImage(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        // Darkens the art so the text stays readable on any picture.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.9f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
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
        badge?.let { FoilTag(it, Modifier.align(Alignment.TopStart).padding(10.dp), large = true) }
        // Scryfall asks for the artist to be named wherever cropped art is shown.
        artist?.let {
            Text(
                "Art: $it",
                style = MaterialTheme.typography.labelSmall,
                color = OnInk,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Ink.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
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
