package com.mtgscanner.app.ui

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
fun FriendScreen(uid: String, friends: FriendsManager, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val state by friends.state.collectAsStateWithLifecycle()
    val name = state.friends.find { it.uid == uid }?.name ?: "Friend"
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deckId by rememberSaveable { mutableStateOf<String?>(null) }
    val collection by produceState<Fetched<List<SharedCard>>>(Fetched.Waiting, uid) { value = fetch { friends.collectionOf(uid) } }
    val decks by produceState<Fetched<List<SharedDeck>>>(Fetched.Waiting, uid) { value = fetch { friends.decksOf(uid) } }
    val deck = (decks as? Fetched.Here)?.value?.find { it.id == deckId }
    BackHandler(deck != null) { deckId = null }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(deck?.name ?: name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { BackButton { if (deck != null) deckId = null else onBack() } },
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (deck != null) {
                FriendDeck(deck, friends, onOpenCard)
                return@Column
            }
            state.friends.find { it.uid == uid && it.accepted }?.let { friend ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("What $name can see of yours", style = MaterialTheme.typography.titleSmall)
                        SharingSwitch("My collection", Share.COLLECTION in friend.shares) { if (!state.working) friends.setSharing(uid, Share.COLLECTION, it) }
                        SharingSwitch("My decks", Share.DECKS in friend.shares) { if (!state.working) friends.setSharing(uid, Share.DECKS, it) }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            Tabs(listOf("Collection", "Decks"), tab, onPick = { tab = it })
            if (tab == 0) Shown(collection, "collection", name) { cards ->
                if (cards.isEmpty()) EmptyState("No cards yet", "$name's collection is empty.") else FriendCollection(cards, friends, onOpenCard)
            } else Shown(decks, "decks", name) { list ->
                if (list.isEmpty()) EmptyState("No decks yet", "$name hasn't made any decks.")
                else LazyColumn { items(list, key = { it.id }) { DeckLine(it) { deckId = it.id } } }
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
private fun DeckLine(deck: SharedDeck, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(deck.name, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(DeckFormat.of(deck.format)?.label, cardCount(deck.cards.sumOf { it.quantity })).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

@Composable
private fun FriendCollection(cards: List<SharedCard>, friends: FriendsManager, onOpenCard: (String) -> Unit) {
    val (known, note) = details(cards, friends)
    var filter by rememberSaveable { mutableStateOf("") }
    val all = remember(cards, known) {
        cards.mapNotNull { c -> known[c.id]?.let { CardWithQuantity(it, c.foil, c.quantity) } }.sortedBy { it.card.name }
    }
    val shown = remember(all, filter) { all.filter { it.card.matchesText(filter) } }
    ValuePanel(totalEur(shown), "${cardCount(if (filter.isBlank()) cards.sumOf { it.quantity } else totalCount(shown))} · ${shown.distinctBy { it.card.id }.size} different")
    note?.let { SummaryLine(it) }
    OutlinedTextField(
        filter, { filter = it }, singleLine = true, placeholder = { Text("Name or type, such as Elf") },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    LazyColumn(state = rememberLazyListState()) {
        items(shown, key = { "${it.card.id} ${it.foil}" }) {
            CardRow(it.card, it.card.setLine(), onClick = { onOpenCard(it.card.id) }, price = it.card.eurValue(it.foil), foil = it.foil) {
                Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium)
            }
        }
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
