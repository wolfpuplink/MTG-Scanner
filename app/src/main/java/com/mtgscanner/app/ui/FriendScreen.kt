package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.Reviews
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.CardTag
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
    val reviews by produceState<Reviews?>(null, uid) { value = try { friends.reviews.of(uid) } catch (e: IOException) { null } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(deck?.name ?: opened?.second ?: name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { BackButton { if (deck != null) deckId = null else if (opened != null) place = null else onBack() } },
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (deck != null) {
                ReviewsLine(reviews?.of(deck.id)?.summary?.let { "$it · Rate or comment" } ?: "Rate or comment") { onReviews(uid, deck.id) }
                FriendDeck(deck, friends, onOpenCard)
                return@Column
            }
            if (opened == null) state.friends.find { it.uid == uid && it.accepted }?.let { friend ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("What $name can see of yours", style = MaterialTheme.typography.titleSmall)
                        SharingSwitch("My collection", Share.COLLECTION in friend.shares) { if (!state.working) friends.setSharing(uid, Share.COLLECTION, it) }
                        SharingSwitch("My decks", Share.DECKS in friend.shares) { if (!state.working) friends.setSharing(uid, Share.DECKS, it) }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            if (opened == null) Tabs(listOf("Collection", "Decks"), tab, onPick = { tab = it })
            if (tab == 0) Shown(collection, "collection", name) { shared ->
                if (shared.cards.isEmpty()) EmptyState("No cards yet", "$name's collection is empty.")
                else FriendCollection(shared, opened?.first, friends, library, onOpenPlace = { place = it }, onOpenCard)
            } else Shown(decks, "decks", name) { list ->
                if (list.isEmpty()) EmptyState("No decks yet", "$name hasn't made any decks.")
                else LazyColumn { items(list, key = { it.id }) { DeckLine(it, reviews?.of(it.id)?.summary) { deckId = it.id } } }
            }
        }
    }
}

@Composable
private fun SharingSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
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

@Composable
private fun DeckLine(deck: SharedDeck, reviews: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(deck.name, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(DeckFormat.of(deck.format)?.label, cardCount(deck.cards.sumOf { it.quantity })).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        reviews?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
    }
}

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
    shared: SharedCollection, place: String?, friends: FriendsManager, library: LibraryViewModel,
    onOpenPlace: (String) -> Unit, onOpenCard: (String) -> Unit,
) {
    val (known, note) = details(shared.cards, friends)
    var text by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(CardFilter()) }
    var filtering by remember { mutableStateOf(false) }
    val tags by produceState(emptyMap<String, List<CardTag>>(), known) { value = friends.tagsOf(known.values) }
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val places = remember(shared, known) {
        shared.places().map { (key, title, cards) ->
            Triple(key, title, cards.mapNotNull { c -> known[c.id]?.let { CardWithQuantity(it, c.foil, c.quantity) } }.sortedBy { it.card.name })
        }
    }
    val open = places.find { it.first == place } ?: places.first()
    val narrowed = text.isNotBlank() || filter.count > 0
    val shown = remember(open, text, filter, tags) {
        open.third.filter { it.card.matchesText(text) && filter.matches(it, tags[it.card.id].orEmpty()) }
    }
    ValuePanel(totalEur(shown), "${cardCount(totalCount(shown))} · ${shown.distinctBy { it.card.id }.size} different")
    note?.let { SummaryLine(it) }
    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            text, { text = it }, singleLine = true, placeholder = { Text("Name or type, such as Elf") }, modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { filtering = true }) {
            BadgedBox(badge = { if (filter.count > 0) Badge { Text("${filter.count}") } }) { Icon(Icons.Filled.FilterList, contentDescription = "Filter") }
        }
    }
    if (place == null && places.size > 1 && !narrowed) LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TextButton(onClick = { onOpenPlace(ALL) }) { Text("See all cards in one list") } }
        items(places.drop(1), key = { it.first }) { (key, title, cards) -> CardsTile(title, cards) { onOpenPlace(key) } }
    } else LazyColumn(state = rememberLazyListState()) {
        items(shown, key = { "${it.card.id} ${it.foil}" }) {
            CardRow(
                it.card, it.card.setLine(), onClick = { onOpenCard(it.card.id) }, price = it.card.eurValue(it.foil), foil = it.foil,
                tags = tags[it.card.id].orEmpty(),
            ) { Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium) }
        }
    }
    if (filtering) ModalBottomSheet(onDismissRequest = { filtering = false }) {
        FilterContent(filter, totalCount(shown), tagStatus, onChange = { filter = it }, onDownloadTags = library::updateTags)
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
    LazyColumn {
        deckGroups(cards, DeckGrouping.TYPE).forEach { (title, group) ->
            item(key = title) { SummaryLine("$title (${group.sumOf { it.quantity }})") }
            items(group, key = { "${it.card.id} ${it.foil} ${it.commander}" }) {
                CardRow(it.card, it.card.setLine(), onClick = { onOpenCard(it.card.id) }, price = it.card.eurValue(it.foil), foil = it.foil) {
                    if (it.quantity > 1) Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
