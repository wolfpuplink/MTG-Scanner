package com.mtgscanner.app.ui

import com.mtgscanner.app.data.TEST_DECK
import androidx.compose.foundation.lazy.grid.items
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckIdeas
import com.mtgscanner.app.data.RoleCount
import com.mtgscanner.app.data.Suggestion
import com.mtgscanner.app.data.edhrecUrl
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.launch
import com.mtgscanner.app.data.Card as MtgCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckIdeasScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cardsFlow = remember(deckId) { library.deckCards(deckId) }
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    // Kept while a card's page is open on top, so coming back doesn't start again.
    val ideas by library.ideas.collectAsStateWithLifecycle()
    val commanders = cards.orEmpty().filter { it.commander }.map { it.card }
    LaunchedEffect(deckId, commanders.map { it.id }) {
        if (commanders.isNotEmpty()) library.loadIdeas(deckId, commanders.map { it.id })
    }

    val deck by remember(deckId) { library.deck(deckId) }.collectAsStateWithLifecycle(initialValue = null)
    val test = TEST_DECK in deck?.tags.orEmpty()
    Scaffold(
        topBar = { TopAppBar(title = { Text("Suggestions") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                cards == null -> Loading()
                commanders.isEmpty() -> EmptyState(
                    "Choose a commander first",
                    "Suggestions depend on your commander's colours and abilities. Tap the star next to it in the deck's list.",
                )
                else -> DeckIdeasContent(
                    ideas,
                    inDeck = cards.orEmpty().map { it.card.name }.toSet(),
                    onAdd = { s ->
                        if (test) library.addToDeck(deckId, s.card, s.card.foilOnly, owned = false, commander = false)
                        else s.spare?.let { library.changeDeck(deckId, it.card.id, it.foil, 1) }
                    },
                    anyCard = test,
                    onOpen = { card -> scope.launch { library.saveCard(card); onOpenCard(card.id) } },
                    onRetry = { library.loadIdeas(deckId, commanders.map { it.id }, again = true) },
                    onEdhrec = edhrecUrl(commanders)?.let { url ->
                        { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                )
            }
        }
    }
}

@Composable
internal fun DeckIdeasContent(
    ideas: DeckIdeas,
    inDeck: Set<String>,
    onAdd: (Suggestion) -> Unit,
    /** Whether cards that aren't owned can be added too, as they can to a test deck. */
    anyCard: Boolean = false,
    onOpen: (MtgCard) -> Unit,
    onRetry: () -> Unit,
    onEdhrec: (() -> Unit)?,
) {
    var onlyOwned by rememberSaveable { mutableStateOf(false) }
    var shown by remember { mutableStateOf(emptyMap<String, Int>()) }
    WideList(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (ideas.roles.isNotEmpty()) line { Balance(ideas.roles) }
        line {
            Row(Modifier.padding(horizontal = 16.dp)) {
                FilterChip(selected = onlyOwned, onClick = { onlyOwned = !onlyOwned }, label = { Text("Only cards I own") })
            }
        }
        ideas.groups.forEach { group ->
            val matching = group.cards.filter { it.card.name !in inDeck && (!onlyOwned || it.owned) }
            if (matching.isEmpty()) return@forEach
            val limit = shown[group.title] ?: FIRST_SHOWN
            line(group.title) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp)) {
                    Text(group.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        group.why,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(matching.take(limit), key = { "${group.title} ${it.card.id}" }) { s ->
                CardRow(
                    s.card,
                    listOfNotNull(
                        "Game Changer".takeIf { s.card.gameChanger },
                        when {
                            s.spare != null -> "In your collection"
                            s.owned -> "Owned, in another deck"
                            else -> s.card.typeLine
                        },
                    ).joinToString(" · "),
                    onClick = { onOpen(s.card) },
                    price = s.card.eurValue,
                ) {
                    // Real decks take cards that are owned, so the rest can be looked at but not added.
                    if (s.spare != null || anyCard) TextButton(onClick = { onAdd(s) }) { Text("Add") }
                }
            }
            if (matching.size > limit) item(key = "${group.title} more") {
                TextButton(
                    onClick = { shown = shown + (group.title to limit + 15) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) { Text("Show more") }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ideas.loading) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(if (ideas.roles.isEmpty()) "Looking at your deck…" else "Finding cards…")
                }
                if (ideas.failed) {
                    Text("Couldn't load everything. Check your connection and try again.")
                    OutlinedButton(onClick = onRetry) { Text("Try again") }
                }
                onEdhrec?.let {
                    OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("See this commander on EDHREC") }
                }
                Text(
                    "Ordered by how often EDHREC sees each card played, as published by Scryfall.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val FIRST_SHOWN = 5

@Composable
private fun Balance(roles: List<RoleCount>) {
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Balance", style = MaterialTheme.typography.titleLarge)
            roles.forEach { r ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(r.role.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${r.count} of about ${r.role.guide}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FoilProgress(r.count / r.role.guide.toFloat())
                }
            }
            Text(
                "Rules of thumb for a 100-card deck; yours may want something else. A card can count in more than one row.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
