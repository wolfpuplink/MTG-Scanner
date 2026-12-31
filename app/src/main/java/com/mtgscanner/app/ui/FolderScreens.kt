package com.mtgscanner.app.ui

import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.items
import com.mtgscanner.app.data.sortedBoxes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.db.artUrl
import com.mtgscanner.app.data.matchesText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.totalCount
import com.mtgscanner.app.data.totalEur

/** The boxes that fill themselves. */
enum class Pile(val title: String) { ALL("All cards"), UNSORTED("Unsorted"), DECKS("In Decks") }

/** Every card of the collection by where it is: unsorted, in a deck, or in one of the user's own boxes. */
@Composable
internal fun BoxList(library: LibraryViewModel, all: List<CardWithQuantity>, onOpenFolder: (Long) -> Unit, onOpenPile: (Pile) -> Unit, onNew: () -> Unit) {
    val folders by library.folders.collectAsStateWithLifecycle()
    val unsorted by library.unsorted.collectAsStateWithLifecycle()
    val inDecks by library.inDecks.collectAsStateWithLifecycle()
    val sorting by library.boxSorting.collectAsStateWithLifecycle()
    val boxes = folders ?: return Loading()
    val loose = unsorted ?: return Loading()
    val used = inDecks ?: return Loading()
    // The fantasy looks have pictures of their own for boxes.
    val cardArt = LocalFantasy.current == null
    ValuePanel(totalEur(all), "${cardCount(totalCount(all))} · ${all.distinctBy { it.card.id }.size} different")
    WideList(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        gap = 12.dp, columns = boxColumns(),
    ) {
        line("all") { BoxesHeading(
            onSeeAll = if (all.isEmpty()) null else ({ onOpenPile(Pile.ALL) }),
        ) }
        item(key = "unsorted") { CardsTile(Pile.UNSORTED.title, loose) { onOpenPile(Pile.UNSORTED) } }
        item(key = "decks") { CardsTile(Pile.DECKS.title, used) { onOpenPile(Pile.DECKS) } }
        items(boxes.sortedBoxes(sorting), key = { it.id }) { f ->
            ArtTile(
                f.name, "${cardCount(f.cardCount)} · ${formatEur(f.value)}", f.coverUrl.takeIf { cardArt }, f.coverArtist.takeIf { cardArt },
                onClick = { onOpenFolder(f.id) }, variant = f.id.toInt() + 1, small = true,
            )
        }
        item(key = "new") { NewTile("New box", onNew) }
        if (all.isEmpty()) line("hint") {
            Text("Scan some cards, then move the session here. Or tap “Add” to look them up or import a list. New cards start in Unsorted.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The last in a list of tiles, to add another. */
@Composable
private fun NewTile(label: String, onClick: () -> Unit) {
    val line = MaterialTheme.colorScheme.outline
    val corner = 16.dp
    Column(
        Modifier.fillMaxWidth().heightIn(min = 132.dp).clip(RoundedCornerShape(corner)).clickable(role = Role.Button, onClick = onClick).drawBehind {
            val width = 1.5.dp.toPx()
            drawRoundRect(
                line, Offset(width / 2, width / 2), Size(size.width - width, size.height - width), CornerRadius(corner.toPx()),
                Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun CardsTile(title: String, cards: List<CardWithQuantity>, onClick: () -> Unit) {
    val cardArt = LocalFantasy.current == null
    val dearest = remember(cards) { cards.maxByOrNull { it.card.eurValue(it.foil) ?: 0.0 }?.card }
    ArtTile(
        title, "${cardCount(totalCount(cards))} · ${formatEur(totalEur(cards))}",
        artUrl(dearest?.imageUrls?.firstOrNull()).takeIf { cardArt }, dearest?.artist.takeIf { cardArt },
        onClick = onClick, variant = if (title == Pile.DECKS.title) 1 else 0, small = true,
    )
}

/** The cards of a box that fills itself. Unsorted ones can be picked and put in a box together. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PileScreen(pile: Pile, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit, onAddCards: () -> Unit) {
    val cards by when (pile) {
        Pile.ALL -> library.collection
        Pile.UNSORTED -> library.unsorted
        Pile.DECKS -> library.inDecks
    }.collectAsStateWithLifecycle()
    val tags by library.cardTags.collectAsStateWithLifecycle()
    val extras by library.extras.collectAsStateWithLifecycle()
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val tools = rememberListTools()
    val text = tools.text
    var filter by remember { mutableStateOf(CardFilter()) }
    var editing by remember { mutableStateOf(false) }
    val picking = rememberPicking()
    val all = cards
    val sorting by library.cardSorting.collectAsStateWithLifecycle()
    val found = remember(all, text, filter, tags, extras) {
        all.orEmpty().filter { it.card.matchesText(text) && filter.matches(it, tags[it.card.id].orEmpty(), extras[it.card.id]) }
    }
    val shown = rememberSorted(found, sorting)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(picking.title ?: pile.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton { if (picking.on) picking.stop() else onBack() } },
                actions = {
                    if (picking.on) PickAllButton(picking, shown)
                    else if (editing) TextButton(onClick = { editing = false }) { Text("Done") }
                    else if (!all.isNullOrEmpty()) {
                        ListActions(tools, filter.count)
                        // Taking one out of a deck here would leave the deck with a card that isn't owned.
                        if (pile != Pile.DECKS) MoreMenu(listOf("Select cards" to { picking.start() }, "Change amounts" to { editing = true }))
                    }
                },
            )
        },
        bottomBar = {
            if (picking.on) PickedBar(picking, all.orEmpty(), library, unsorted = pile == Pile.UNSORTED)
        },
        floatingActionButton = {
            if (pile != Pile.DECKS && !picking.on && !editing) ExtendedFloatingActionButton(
                onClick = onAddCards, icon = { Icon(Icons.Filled.Add, contentDescription = "Add cards") }, text = { Text("Add cards") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                all == null -> Loading()
                all.isEmpty() -> when (pile) {
                    Pile.UNSORTED -> EmptyState("Nothing to sort", "Every card in your collection is in a box or a deck.")
                    Pile.DECKS -> EmptyState("No cards in decks", "Cards you put in a deck show up here, and leave the box they were in.")
                    Pile.ALL -> EmptyState("Your collection is empty", "Scan some cards, then move the session to your collection.")
                }
                else -> {
                    SearchField(tools)
                    ValuePanel(totalEur(shown), "${cardCount(totalCount(shown))} · ${shown.distinctBy { it.card.id }.size} different")
                    WideList(state = listState(sorting), contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(shown, key = { it.key() }) { item ->
                            CardRow(
                                item.card, item.card.setLine() + extras[item.card.id]?.line(item.foil).orEmpty() + if (picking.on && item.quantity > 1) " · ×${item.quantity}" else "",
                                onClick = { if (picking.on) picking.toggle(item) else onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil), foil = item.foil, tags = tags[item.card.id].orEmpty(),
                                picked = picking.has(item),
                                onHold = if (pile == Pile.DECKS || picking.on || editing) null else ({ picking.start(item) }),
                            ) { Amount(item.quantity, editing) { library.changeCollection(item.card.id, item.foil, it) } }
                        }
                    }
                }
            }
        }
    }
    if (tools.choosing) ModalBottomSheet(onDismissRequest = { tools.choosing = false }) {
        FilterContent(
            filter, totalCount(shown), tagStatus, onChange = { filter = it }, onDownloadTags = library::updateTags,
            sort = { CardSortChips(sorting, library::sortCards) }, onDone = { tools.choosing = false }, extras = extras.values,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    folderId: Long,
    library: LibraryViewModel,
    onBack: () -> Unit,
    onOpenCard: (String) -> Unit,
    onAddCards: () -> Unit,
    onAddNew: () -> Unit,
    onImport: () -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    if (adding) AddSheet(
        "Add to this box",
        listOf(
            AddWay(Icons.Filled.Inventory2, "Choose unsorted cards", "From those you already have", onAddCards),
            AddWay(Icons.Filled.Search, "Look up new cards", "Search by name, type or what a card does", onAddNew),
            AddWay(Icons.Filled.FileOpen, "Import a list", "From a file or pasted text, such as from Moxfield", onImport),
        ),
    ) { adding = false }
    val folderFlow = remember(folderId) { library.folder(folderId) }
    val cardsFlow = remember(folderId) { library.folderCards(folderId) }
    val folder by folderFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val tags by library.cardTags.collectAsStateWithLifecycle()
    val extras by library.extras.collectAsStateWithLifecycle()
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val tools = rememberListTools()
    val text = tools.text
    var filter by remember { mutableStateOf(CardFilter()) }
    var editing by remember { mutableStateOf(false) }
    val picking = rememberPicking()
    val sorting by library.cardSorting.collectAsStateWithLifecycle()
    val found = remember(cards, text, filter, tags, extras) {
        cards.orEmpty().filter { it.card.matchesText(text) && filter.matches(it, tags[it.card.id].orEmpty(), extras[it.card.id]) }
    }
    val shown = rememberSorted(found, sorting)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(picking.title ?: folder?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (picking.on) picking.stop() else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (picking.on) PickAllButton(picking, shown)
                    else if (editing) TextButton(onClick = { editing = false }) { Text("Done") }
                    else if (!cards.isNullOrEmpty()) ListActions(tools, filter.count)
                    if (!picking.on) MoreMenu(
                        listOf(
                            if (cards.isNullOrEmpty() || editing) null else "Select cards" to { picking.start() },
                            if (cards.isNullOrEmpty() || editing) null else "Change amounts" to { editing = true },
                            "Rename box" to { renaming = true }, "Delete box" to { confirmDelete = true },
                        ),
                    )
                },
            )
        },
        bottomBar = { if (picking.on) PickedBar(picking, cards.orEmpty(), library, from = folderId) },
        floatingActionButton = {
            if (!picking.on) ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = "Add cards") },
                text = { Text("Add cards") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val list = cards
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "This box is empty",
                    "Tap “Add cards” to choose from your unsorted cards, or pick this box under “To” on the Scan tab.",
                )
                else -> {
                    SearchField(tools)
                    ValuePanel(totalEur(shown), "${cardCount(totalCount(shown))} · ${shown.distinctBy { it.card.id }.size} different")
                    WideList(state = listState(sorting), contentPadding = PaddingValues(bottom = 96.dp)) {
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
                                Amount(item.quantity, editing) { library.changeFolder(folderId, item.card.id, item.foil, it) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (tools.choosing) ModalBottomSheet(onDismissRequest = { tools.choosing = false }) {
        FilterContent(
            filter, totalCount(shown), tagStatus, onChange = { filter = it }, onDownloadTags = library::updateTags,
            sort = { CardSortChips(sorting, library::sortCards) }, onDone = { tools.choosing = false }, extras = extras.values,
        )
    }
    if (renaming) {
        NameDialog(
            title = "Rename box",
            initial = folder?.name.orEmpty(),
            confirmLabel = "Save",
            onConfirm = { library.renameFolder(folderId, it); renaming = false },
            onDismiss = { renaming = false },
            fieldLabel = "Box name",
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete “${folder?.name.orEmpty()}”?",
            body = "The cards stay in your collection, under Unsorted.",
            confirmLabel = "Delete",
            onConfirm = { confirmDelete = false; library.deleteFolder(folderId); onBack() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Picks unsorted cards for a box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToFolderScreen(folderId: Long, library: LibraryViewModel, onDone: () -> Unit, onAddNew: () -> Unit) {
    val folderFlow = remember(folderId) { library.folder(folderId) }
    val folder by folderFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by library.unsorted.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    fun toggle(item: CardWithQuantity) {
        picked = if (item.key() in picked) picked - item.key() else picked + item.key()
    }

    val list = cards
    val shown = list.orEmpty().filter {
        filter.isBlank() || it.card.name.contains(filter.trim(), ignoreCase = true) ||
            it.card.setCode.equals(filter.trim(), ignoreCase = true)
    }
    val chosen = list.orEmpty().filter { it.key() in picked }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add to ${folder?.name.orEmpty()}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (shown.isNotEmpty()) {
                        val all = shown.map { it.key() }.toSet()
                        val every = picked.containsAll(all)
                        TextButton(onClick = { picked = if (every) picked - all else picked + all }) {
                            Text(if (every) "Select none" else "Select all")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (chosen.isNotEmpty()) Button(
                onClick = { library.addToFolder(folderId, chosen); onDone() },
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            ) { Text("Add ${cardCount(totalCount(chosen))}") }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            // These are unsorted ones. Any others have to be looked up.
            OutlinedButton(onClick = onAddNew, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Text("Search for new cards") }
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "Nothing to add",
                    "Every card in your collection is already in a box or a deck.",
                )
                else -> {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        singleLine = true,
                        placeholder = { Text("Card name or set code") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    WideList {
                        items(shown, key = { it.key() }) { item ->
                            CardRow(
                                item.card,
                                item.card.setLine() + if (item.quantity > 1) " · ×${item.quantity}" else "",
                                onClick = { toggle(item) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                                picked = item.key() in picked,
                            )
                        }
                    }
                }
            }
        }
    }
}
