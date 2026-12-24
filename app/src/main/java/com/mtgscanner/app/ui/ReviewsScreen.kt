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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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

/** Stars, comments, and room to add some. Everyone who may see the deck sees all of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewsScreen(owner: String, deck: String, me: String?, reviews: DeckReviews, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<Reviews?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var text by rememberSaveable { mutableStateOf("") }
    suspend fun load() { all = reviews.of(owner)?.of(deck) ?: throw NotAllowedException() }
    fun act(change: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                change()
                load()
            } catch (e: NotAllowedException) {
                error = "These decks aren't shared with you any more, or ratings haven't been set up yet."
            } catch (e: IOException) {
                error = "Couldn't connect. Check your connection and try again."
            }
            busy = false
        }
    }
    LaunchedEffect(owner, deck) { act { } }

    Scaffold(topBar = { TopAppBar(title = { Text("Ratings and comments") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val shown = all
            if (shown == null && error == null) { Loading(); return@Column }
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (shown == null) return@Column
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            shown.average?.let { "%.1f out of 5 from %s".format(it, if (shown.ratings.size == 1) "1 friend" else "${shown.ratings.size} friends") } ?: "No ratings yet",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        if (owner != me) {
                            val mine = shown.ratings.find { it.author == me }?.stars
                            Text(if (mine == null) "Tap a star to rate this deck" else "Your rating. Tap the same star to take it back.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                (1..DeckReviews.MAX_STARS).forEach { n ->
                                    IconButton(onClick = { act { reviews.rate(owner, deck, n.takeIf { it != mine }) } }, enabled = !busy) {
                                        Icon(
                                            if (n <= (mine ?: 0)) Icons.Filled.Star else Icons.Filled.StarBorder,
                                            contentDescription = if (n == 1) "1 star" else "$n stars", tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items(shown.ratings.filter { it.author != me }.sortedBy { it.name }, key = { "r" + it.author }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(it.name, Modifier.weight(1f))
                        Text("★".repeat(it.stars) + "☆".repeat(DeckReviews.MAX_STARS - it.stars), color = MaterialTheme.colorScheme.primary)
                    }
                }
                item { Text("Comments", Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium) }
                if (shown.comments.isEmpty()) item {
                    Text("Nobody has said anything yet.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(shown.comments, key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${if (c.author == me) "You" else c.name} · ${dateFormat.format(Date(c.at))}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(c.text)
                        }
                        if (c.author == me || owner == me) IconButton(onClick = { act { reviews.delete(owner, c) } }, enabled = !busy) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete this comment")
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it.take(DeckReviews.MAX_COMMENT) }, placeholder = { Text("Write a comment") }, maxLines = 4, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { act { reviews.comment(owner, deck, text); text = "" } }, enabled = text.isNotBlank() && !busy) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment")
                }
            }
        }
    }
}

@Composable
internal fun ReviewsLine(summary: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
) { Text(summary, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }

/** What friends said about one of the user's own decks, once anyone has. */
@Composable
internal fun OwnDeckReviews(deckId: Long, library: LibraryViewModel, account: AccountManager, onOpen: (owner: String, deck: String) -> Unit) {
    val me = account.uid ?: return
    val found by produceState<Pair<String, String>?>(null, deckId, me) {
        val id = library.onlineId(deckId)
        value = try { id?.let { account.friends.reviews.of(me)?.of(it)?.summary?.let { s -> id to s } } } catch (e: IOException) { null }
    }
    found?.let { (id, summary) ->
        OverviewTitle("What friends think")
        ReviewsLine(summary) { onOpen(me, id) }
    }
}
