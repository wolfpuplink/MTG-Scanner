package com.mtgscanner.app.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ModalBottomSheet
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.Reviews
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.CardTag
import com.mtgscanner.app.data.Rivalry
import com.mtgscanner.app.sync.SharedCollection
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Card
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.mtgscanner.app.sync.Share
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.FriendsManager
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.DeckGrouping
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.deckColours
import com.mtgscanner.app.data.deckGroups
import com.mtgscanner.app.data.db.artUrl
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.matchesText
import com.mtgscanner.app.data.totalCount
import com.mtgscanner.app.data.totalEur
import com.mtgscanner.app.sync.SharedCard
import com.mtgscanner.app.sync.SharedDeck
import java.io.IOException

/** Something of a friend's, on its way or not. */
private sealed interface Fetched<out T> {
    data object Waiting : Fetched<Nothing>
    data object NotShared : Fetched<Nothing>
    data object Failed : Fetched<Nothing>
    data class Here<T>(val value: T) : Fetched<T>
}

private suspend fun <T : Any> fetch(get: suspend () -> T?): Fetched<T> = try {
    get()?.let { Fetched.Here(it) } ?: Fetched.NotShared
} catch (e: IOException) {
    Fetched.Failed
}

/** A friend's collection and decks, to look at. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendScreen(
    uid: String, friends: FriendsManager, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit,
    onReviews: (owner: String, deck: String) -> Unit,
) {
    val state by friends.state.collectAsStateWithLifecycle()
    val name = state.friends.find { it.uid == uid }?.name ?: "Friend"
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deckId by rememberSaveable { mutableStateOf<String?>(null) }
    val collection by produceState<Fetched<SharedCollection>>(Fetched.Waiting, uid) { value = fetch { friends.collectionOf(uid) } }
    val decks by produceState<Fetched<List<SharedDeck>>>(Fetched.Waiting, uid) { value = fetch { friends.decksOf(uid) } }
    val deck = (decks as? Fetched.Here)?.value?.find { it.id == deckId }
    BackHandler(deck != null) { deckId = null }
    // The part of the collection that's open, such as a box.
    var place by rememberSaveable { mutableStateOf<String?>(null) }
    val opened = (collection as? Fetched.Here)?.value?.places()?.find { it.first == place }
    BackHandler(opened != null) { place = null }
    val rivalries by remember(friends) { friends.rivalries }.collectAsStateWithLifecycle(null)
    val rivalry = rivalries?.let { it[uid] ?: Rivalry(name, emptyList()) }
    val tools = rememberListTools()
    // How many filters are on, once there's something to filter.
    var filters by remember { mutableStateOf<Int?>(null) }
    val reviews by produceState<Reviews?>(null, uid) { value = try { friends.reviews.of(uid) } catch (e: IOException) { null } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(deck?.name ?: opened?.second ?: name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { BackButton { if (deck != null) deckId = null else if (opened != null) place = null else onBack() } },
            actions = { if (tab == 0 && deck == null) filters?.let { ListActions(tools, it) } },
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (deck != null) {
                val said = reviews?.of(deck.id)
                ReviewsLine(said?.summary?.let { "$it · Rate or comment" } ?: "Rate or comment", said?.moods) { onReviews(uid, deck.id) }
                FriendDeck(deck, friends, onOpenCard)
                return@Column
            }
            if (opened == null) Tabs(listOf("Collection", "Decks", "Rivalry", "Sharing"), tab, onPick = { tab = it })
            // Swiping from a box would lose it.
            SwipePages(tab, 4, onPick = { tab = it }, enabled = opened == null) { page ->
            if (page == 0) Shown(collection, "collection", name) { shared ->
                if (shared.cards.isEmpty()) EmptyState("No cards yet", "$name's collection is empty.")
                else FriendCollection(shared, opened?.first, friends, library, tools, { filters = it }, onOpenPlace = { place = it }, onOpenCard)
            } else if (page == 2) RivalryContent(name, rivalry, library)
            else if (page == 3) state.friends.find { it.uid == uid && it.accepted }?.let { friend ->
                Column(Modifier.padding(16.dp)) {
                    Text("What $name can see of yours", style = MaterialTheme.typography.titleMedium)
                    SharingSwitch("My collection", Share.COLLECTION in friend.shares) { if (!state.working) friends.setSharing(uid, Share.COLLECTION, it) }
                    SharingSwitch("My decks and their record", Share.DECKS in friend.shares) { if (!state.working) friends.setSharing(uid, Share.DECKS, it) }
                    if (Share.DECKS in friend.shares) Text(
                        "To keep a deck to yourself, turn off “Show to friends” on its Overview.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            } else Shown(decks, "decks", name) { list ->
                if (list.isEmpty()) EmptyState("No decks yet", "$name hasn't made any decks.")
                else FriendDecks(list, reviews, friends) { deckId = it }
            }
            }
        }
    }
}

@Composable
internal fun SharingSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f))
    Switch(on, onCheckedChange = null)
}

@Composable
private fun <T> Shown(fetched: Fetched<T>, what: String, name: String, content: @Composable (T) -> Unit) = when (fetched) {
    Fetched.Waiting -> Loading()
    Fetched.NotShared -> EmptyState("Not shared", "$name doesn't share their $what with you.")
    Fetched.Failed -> EmptyState("Couldn't connect", "Check your connection and open this again.")
    is Fetched.Here -> content(fetched.value)
}

/** The same as the user's own decks, with the commander's artwork once it's known. */
@Composable
private fun FriendDecks(decks: List<SharedDeck>, reviews: Reviews?, friends: FriendsManager, onOpen: (String) -> Unit) {
    val (known, _) = details(remember(decks) { decks.flatMap(SharedDeck::faces) }, friends)
    WideList(contentPadding = PaddingValues(16.dp), gap = 12.dp) {
        items(decks, key = { it.id }) { deck ->
            val faces = deck.faces().mapNotNull { known[it.id] }
            val cover = faces.firstOrNull { it.imageUrls.isNotEmpty() }
            ArtTile(
                deck.name,
                listOfNotNull(DeckFormat.of(deck.format)?.label, cardCount(deck.cards.sumOf { it.quantity }), deck.record?.let { "${it.short} record" }).joinToString(" · "),
                artUrl(cover?.imageUrls?.firstOrNull()), cover?.artist, { onOpen(deck.id) },
                note = reviews?.of(deck.id)?.summary, tall = true,
                colours = faces.flatMap { it.colorIdentity.orEmpty().toList() }.toSet().let { c -> "WUBRG".filter { it in c } }.takeIf { faces.isNotEmpty() },
            )
        }
    }
}

/** Only commanders say what a deck looks like. The others would take downloading every card of it. */
private fun SharedDeck.faces() = cards.filter { it.commander }

/** Card details as they come in from Scryfall. They're kept on the phone, so it's quick the next time. */
@Composable
private fun details(cards: List<SharedCard>, friends: FriendsManager): Pair<Map<String, Card>, String?> {
    val found by produceState<Pair<Map<String, Card>, String?>?>(null, cards) {
        val wanted = cards.map { it.id }.toSet()
        try {
            var last = emptyMap<String, Card>()
            friends.cardDetails(wanted).collect { last = it; value = it to "Getting card details, ${wanted.size - it.size} to go…".takeIf { _ -> last.size < wanted.size } }
            // Some may be unknown to Scryfall.
            value = last to (wanted.size - last.size).takeIf { it > 0 }?.let { "${cardCount(it)} couldn't be found." }
        } catch (e: IOException) {
            value = value.let { (it?.first ?: emptyMap()) to "Some card details couldn't be downloaded. Open this again to retry." }
        }
    }
    return found ?: (emptyMap<String, Card>() to "Getting card details…")
}

private const val ALL = "all"

/** A key, a title and the cards of each part of a collection. Only the whole of it if it's from an older version. */
private fun SharedCollection.places(): List<Triple<String, String, List<SharedCard>>> =
    listOf(Triple(ALL, Pile.ALL.title, cards)) + if (boxes == null) emptyList() else listOf(
        Triple("unsorted", Pile.UNSORTED.title, unsorted), Triple("decks", Pile.DECKS.title, inDecks.orEmpty()),
    ) + boxes.mapIndexed { i, box -> Triple("box $i", box.name, box.cards) }

/** The friend's boxes, or the cards in one of them. Searching or filtering looks through everything that's open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendCollection(
    shared: SharedCollection, place: String?, friends: FriendsManager, library: LibraryViewModel, tools: ListTools, onFilters: (Int) -> Unit,
    onOpenPlace: (String) -> Unit, onOpenCard: (String) -> Unit,
) {
    val (known, note) = details(shared.cards, friends)
    val text = tools.text
    var filter by remember { mutableStateOf(CardFilter()) }
    LaunchedEffect(filter.count) { onFilters(filter.count) }
    val tags by produceState(emptyMap<String, List<CardTag>>(), known) { value = friends.tagsOf(known.values) }
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val places = remember(shared, known) {
        shared.places().map { (key, title, cards) ->
            Triple(key, title, cards.mapNotNull { c -> known[c.id]?.let { CardWithQuantity(it, c.foil, c.quantity) } }.sortedBy { it.card.name })
        }
    }
    val open = places.find { it.first == place } ?: places.first()
    val narrowed = text.isNotBlank() || filter.count > 0
    val sorting by library.cardSorting.collectAsStateWithLifecycle()
    val found = remember(open, text, filter, tags) {
        open.third.filter { it.card.matchesText(text) && filter.matches(it, tags[it.card.id].orEmpty()) }
    }
    val shown = rememberSorted(found, sorting)
    val boxes = place == null && places.size > 1 && !narrowed
    SearchField(tools)
    ValuePanel(totalEur(shown), "${cardCount(totalCount(shown))} · ${shown.distinctBy { it.card.id }.size} different")
    note?.let { SummaryLine(it) }
    if (boxes) WideList(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), gap = 12.dp, columns = boxColumns(),
    ) {
        line { BoxesHeading(onSeeAll = { onOpenPlace(ALL) }) }
        items(places.drop(1), key = { it.first }) { (key, title, cards) -> CardsTile(title, cards) { onOpenPlace(key) } }
    } else WideList(state = listState(sorting)) {
        items(shown, key = { "${it.card.id} ${it.foil}" }) {
            CardRow(
                it.card, it.card.setLine(), onClick = { onOpenCard(it.card.id) }, price = it.card.eurValue(it.foil), foil = it.foil,
                tags = tags[it.card.id].orEmpty(),
            ) { Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium) }
        }
    }
    if (tools.choosing) ModalBottomSheet(onDismissRequest = { tools.choosing = false }) {
        FilterContent(
            filter, totalCount(shown), tagStatus, onChange = { filter = it }, onDownloadTags = library::updateTags,
            sort = if (boxes) null else ({ CardSortChips(sorting, library::sortCards) }), onDone = { tools.choosing = false },
        )
    }
}

@Composable
private fun FriendDeck(deck: SharedDeck, friends: FriendsManager, onOpenCard: (String) -> Unit) {
    val (known, note) = details(deck.cards, friends)
    val cards = remember(deck, known) {
        deck.cards.mapNotNull { c -> known[c.id]?.let { DeckCardItem(it, c.foil, c.quantity, c.commander) } }.sortedBy { it.card.name }
    }
    ValuePanel(
        cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity },
        listOfNotNull(cardCount(deck.cards.sumOf { it.quantity }), DeckFormat.of(deck.format)?.label).joinToString(" · "),
        colours = deckColours(cards),
    )
    note?.let { SummaryLine(it) }
    WideList {
        deckGroups(cards, DeckGrouping.TYPE).forEach { (title, group) ->
            line(title) { SummaryLine("$title (${group.sumOf { it.quantity }})") }
            items(group, key = { "${it.card.id} ${it.foil} ${it.commander}" }) {
                CardRow(it.card, it.card.setLine(), onClick = { onOpenCard(it.card.id) }, price = it.card.eurValue(it.foil), foil = it.foil) {
                    if (it.quantity > 1) Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
