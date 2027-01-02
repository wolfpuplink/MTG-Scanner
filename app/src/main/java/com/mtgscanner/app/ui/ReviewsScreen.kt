package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.DeckReviews
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.Reviews
import com.mtgscanner.app.sync.NotAllowedException
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Date
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.Comment
import com.mtgscanner.app.Mood
import com.mtgscanner.app.Rating
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.FoundCards
import com.mtgscanner.app.data.HIDDEN_DECK
import com.mtgscanner.app.data.cardQuery
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Stars, moods, comments, and room to add some. Everyone who may see the deck sees all of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewsScreen(
    owner: String, deck: String, me: String?, reviews: DeckReviews, library: LibraryViewModel, onOpenCard: (String) -> Unit,
    /** Null if Scryfall couldn't be reached. */
    search: suspend (text: String, query: String) -> FoundCards? = library::searchCards,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<Reviews?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var text by rememberSaveable { mutableStateOf("") }
    var answering by remember { mutableStateOf<Comment?>(null) }
    var suggesting by remember { mutableStateOf<Card?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val writing = remember { FocusRequester() }
    suspend fun load() { all = reviews.of(owner)?.of(deck) ?: throw NotAllowedException() }
    fun act(onDone: () -> Unit = {}, change: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                change()
                onDone()
                load()
            } catch (e: NotAllowedException) {
                error = "These decks aren't shared with you any more, or this part of the ratings hasn't been set up yet."
            } catch (e: IOException) {
                error = "Couldn't connect. Check your connection and try again."
            }
            busy = false
        }
    }
    LaunchedEffect(owner, deck) { act { } }

    val cardIds = all?.comments.orEmpty().mapNotNull { it.card }.distinct()
    val cardsFlow = remember(cardIds) { library.cardDetails(cardIds) }
    val cards by cardsFlow.collectAsStateWithLifecycle(emptyMap())
    // Only the owner has the deck to put suggestions beside.
    val localDeck by produceState<Long?>(null, deck, owner == me) { value = if (owner == me) library.localDeck(deck) else null }
    val sideFlow = remember(localDeck) { library.sideCards(localDeck ?: 0) }
    val side by sideFlow.collectAsStateWithLifecycle(emptyList())

    if (choosing) {
        ChooseCard(search, onBack = { choosing = false }) { suggesting = it; choosing = false }
        return
    }

    @Composable
    fun Said(c: Comment, answer: Boolean) = CommentRow(
        c, me, answer, c.card?.let(cards::get), busy, mayDelete = c.author == me || owner == me,
        kept = side.any { it.board == Board.MAYBE && it.card.name == cards[c.card]?.name },
        onKeep = localDeck?.let { id -> { card -> library.addBeside(id, card, Board.MAYBE) } },
        onOpenCard = onOpenCard,
        onLike = { act { reviews.like(owner, c, me !in c.likes) } },
        // Answers to an answer go under the same comment.
        onAnswer = { answering = c; runCatching { writing.requestFocus() } },
        onDelete = { if (answering?.id == c.id) answering = null; act { reviews.delete(owner, c) } },
    )

    Scaffold(topBar = { TopAppBar(title = { Text("Ratings and comments") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().readable()) {
            val shown = all
            if (shown == null && error == null) { Loading(); return@Column }
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (shown == null) return@Column
            val mine = shown.ratings.find { it.author == me }
            fun rate(stars: Int?, moods: Map<Mood, Int>) = act { reviews.rate(owner, deck, stars, moods) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Stars(shown, mine, me, busy, onRate = if (owner == me) null else ({ rate(it, mine?.moods.orEmpty()) })) }
                if (owner != me || Mood.entries.any { shown.average(it) != null }) item {
                    Section("What it's like to play against") {
                        if (owner != me) Text(
                            "Tap a dot for what you think. Tap it again to take it back.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Mood.entries.filter { owner != me || shown.average(it) != null }.forEach { mood ->
                            MoodScale(
                                mood, shown.average(mood), shown.ratings.count { mood in it.moods }, mine?.moods?.get(mood),
                                onPick = if (owner == me) null else ({ n -> rate(mine?.stars, mine?.moods.orEmpty().let { if (n == null) it - mood else it + (mood to n) }) }), enabled = !busy,
                            )
                        }
                    }
                }
                item { Text("Comments", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium) }
                if (shown.comments.isEmpty()) item {
                    Text("Nobody has said anything yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(shown.threads, key = { it.first.id }) { (first, answers) ->
                    Section {
                        Said(first, answer = false)
                        answers.forEach { Said(it, answer = true) }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp, top = 4.dp)) {
                answering?.let { to ->
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Replying to ${if (to.author == me) "yourself" else to.name}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        IconButton(onClick = { answering = null }) { Icon(Icons.Filled.Close, contentDescription = "Don't reply") }
                    }
                }
                suggesting?.let { card ->
                    InputChip(
                        selected = true, onClick = { suggesting = null }, label = { Text("Suggesting ${card.name}") }, modifier = Modifier.padding(horizontal = 12.dp),
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Don't suggest it", Modifier.size(18.dp)) },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { choosing = true }, enabled = !busy) { Icon(Icons.Filled.Style, contentDescription = "Suggest a card") }
                    OutlinedTextField(
                        text, { text = it.take(DeckReviews.MAX_COMMENT) }, maxLines = 4, modifier = Modifier.weight(1f).focusRequester(writing),
                        placeholder = { Text(if (suggesting != null) "Say why, if you like" else if (answering != null) "Write a reply" else "Write a comment") },
                    )
                    IconButton(
                        onClick = {
                            val card = suggesting
                            val to = answering?.let { it.replyTo?.takeIf { id -> shown.comments.any { c -> c.id == id } } ?: it.id }
                            // Versions of the app that don't know suggestions show just the text.
                            val said = text.ifBlank { "How about ${card?.name}?" }
                            act(onDone = { text = ""; suggesting = null; answering = null }) {
                                card?.let { library.keep(it) }
                                reviews.comment(owner, deck, said, to, card?.id)
                            }
                        },
                        enabled = (text.isNotBlank() || suggesting != null) && !busy,
                    ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment") }
                }
            }
        }
    }
}

@Composable
private fun Stars(shown: Reviews, mine: Rating?, me: String?, busy: Boolean, onRate: ((Int?) -> Unit)?) = Section {
    val count = shown.stars.size
    Text(
        shown.average?.let { "%.1f out of 5 from %s".format(it, if (count == 1) "1 friend" else "$count friends") } ?: "No ratings yet",
        style = MaterialTheme.typography.headlineSmall,
    )
    if (onRate != null) {
        val given = mine?.stars
        Text(if (given == null) "Tap a star to rate this deck" else "Your rating. Tap the same star to take it back.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            (1..DeckReviews.MAX_STARS).forEach { n ->
                IconButton(onClick = { onRate(n.takeIf { it != given }) }, enabled = !busy) {
                    Icon(
                        if (n <= (given ?: 0)) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (n == 1) "1 star" else "$n stars", tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    shown.ratings.filter { it.author != me && it.stars != null }.sortedBy { it.name }.forEach {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(it.name, Modifier.weight(1f))
            Text("★".repeat(it.stars!!) + "☆".repeat(DeckReviews.MAX_STARS - it.stars), color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A scale with a dot for each step. Shows the user's own choice, or what everyone thinks if they can't choose. */
@Composable
internal fun MoodScale(mood: Mood, average: Double?, count: Int, mine: Int?, onPick: ((Int?) -> Unit)?, enabled: Boolean = true) = Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
    val marked = if (onPick == null) average?.roundToInt() else mine
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(mood.low, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (average != null) Text("${mood.word(average)} ($count)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(mood.high, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    }
    Box(Modifier.fillMaxWidth().height(if (onPick == null) 26.dp else 44.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = if (onPick == null) 12.dp else 22.dp).height(3.dp).background(MaterialTheme.colorScheme.outlineVariant))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            (1..DeckReviews.MAX_STARS).forEach { n ->
                val on = n == marked
                val place = if (onPick == null) Modifier else Modifier.clip(CircleShape).selectable(on, enabled, Role.RadioButton) { onPick(n.takeIf { !on }) }
                    .semantics { contentDescription = "${mood.low} to ${mood.high.lowercase()}: $n of ${DeckReviews.MAX_STARS}" }
                Box(place.size(width = if (onPick == null) 24.dp else 44.dp, height = if (onPick == null) 24.dp else 44.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(if (on) 22.dp else 14.dp).clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                            .border(2.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    c: Comment, me: String?, answer: Boolean, card: Card?, busy: Boolean, mayDelete: Boolean, kept: Boolean,
    /** Null unless it's the user's own deck. */
    onKeep: ((Card) -> Unit)?,
    onOpenCard: (String) -> Unit, onLike: () -> Unit, onAnswer: () -> Unit, onDelete: () -> Unit,
) = Row(Modifier.fillMaxWidth().padding(start = if (answer) 20.dp else 0.dp, top = if (answer) 6.dp else 0.dp)) {
    val name = if (c.author == me) "You" else c.name
    Column(Modifier.weight(1f)) {
        Text("$name · ${dateFormat.format(Date(c.at))}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(c.text)
        if (card != null) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(MaterialTheme.shapes.small).clickable { onOpenCard(card.id) }, verticalAlignment = Alignment.CenterVertically) {
                CardThumb(card, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.name, style = MaterialTheme.typography.titleSmall)
                    card.eurValue(card.foilOnly)?.let { Text(formatEur(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary) }
                }
            }
            if (onKeep != null) {
                if (kept) Text("In your maybe pile", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else OutlinedButton(onClick = { onKeep(card) }, Modifier.padding(top = 4.dp)) { Text("Add to maybe pile") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val liked = me in c.likes
            Row(
                Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = !busy, role = Role.Button, onClick = onLike).heightIn(min = 44.dp).padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, contentDescription = if (liked) "Take back your like" else "Like", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                if (c.likes.isNotEmpty()) Text("${c.likes.size}", Modifier.padding(start = 6.dp), color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = onAnswer) { Text("Reply") }
            Spacer(Modifier.weight(1f))
            if (mayDelete) IconButton(onClick = onDelete, enabled = !busy) { Icon(Icons.Filled.Delete, contentDescription = "Delete this comment", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Finds a card to suggest. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseCard(search: suspend (String, String) -> FoundCards?, onBack: () -> Unit, onChoose: (Card) -> Unit) {
    BackHandler(onBack = onBack)
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Card>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val query = cardQuery(text, CardFilter(), null)
    LaunchedEffect(query) {
        failed = false
        found = null
        if (query == null) return@LaunchedEffect
        delay(TYPING_MS)
        found = search(text, query)?.cards
        failed = found == null
    }
    val focus = remember { FocusRequester() }
    Scaffold(topBar = { TopAppBar(title = { Text("Suggest a card") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("Card name or type") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).focusRequester(focus))
            LaunchedEffect(Unit) { focus.requestFocus() }
            val cards = found
            when {
                query == null -> EmptyState("Which card would you add?", "Type a name such as Sol Ring.")
                failed -> EmptyState("Couldn't search", "Check your connection, then type it again.")
                cards == null -> Loading()
                cards.isEmpty() -> EmptyState("No cards found", "Check the spelling.")
                else -> WideList(contentPadding = PaddingValues(bottom = 32.dp)) {
                    items(cards, key = { it.id }) { CardRow(it, it.typeLine.orEmpty(), onClick = { onChoose(it) }, price = it.eurValue(it.foilOnly)) }
                }
            }
        }
    }
}

@Composable
internal fun ReviewsLine(summary: String, moods: String? = null, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center,
) {
    Text(summary, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    moods?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

/** Whether friends see a deck. It's there for anyone with an account, so a deck can be hidden before the first friend is made. */
@Composable
internal fun DeckSharing(deckId: Long, library: LibraryViewModel, account: AccountManager) {
    if (account.uid == null) return
    val deck by remember(deckId) { library.deck(deckId) }.collectAsStateWithLifecycle(null)
    val hidden = HIDDEN_DECK in (deck ?: return).tags
    Section {
        SharingSwitch("Show to friends", !hidden) { library.setDeckHidden(deckId, !it) }
        Text(
            if (hidden) "No friend sees this deck. Its cards still show in your collection, for friends you share that with."
            else "Friends you share your decks with can see this one.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What friends said about one of the user's own decks, once anyone has. */
@Composable
internal fun OwnDeckReviews(deckId: Long, library: LibraryViewModel, account: AccountManager, onOpen: (owner: String, deck: String) -> Unit) {
    val me = account.uid ?: return
    val found by produceState<Pair<String, Reviews>?>(null, deckId, me) {
        val id = library.onlineId(deckId)
        value = try { id?.let { account.friends.reviews.of(me)?.of(it)?.takeIf { r -> r.summary != null }?.let { r -> id to r } } } catch (e: IOException) { null }
    }
    found?.let { (id, said) ->
        Section("What friends think") {
            Mood.entries.forEach { mood -> said.average(mood)?.let { MoodScale(mood, it, said.ratings.count { r -> mood in r.moods }, null, onPick = null) } }
            ReviewsLine(said.summary.orEmpty()) { onOpen(me, id) }
        }
    }
}
