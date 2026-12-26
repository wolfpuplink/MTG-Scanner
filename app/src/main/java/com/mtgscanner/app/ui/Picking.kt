package com.mtgscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AddTarget
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.totalCount

internal fun CardWithQuantity.key() = "${card.id} $foil"

/** The cards picked in a list, to move or delete together. */
@Stable
internal class Picking {
    /** Null unless cards are being picked. */
    var keys by mutableStateOf<Set<String>?>(null)
    val on get() = keys != null
    /** What the page is called meanwhile. */
    val title get() = keys?.let { if (it.isEmpty()) "Choose cards" else "${it.size} chosen" }

    fun start(first: CardWithQuantity? = null) { keys = setOfNotNull(first?.key()) }
    fun stop() { keys = null }
    fun toggle(item: CardWithQuantity) { keys = keys?.let { if (item.key() in it) it - item.key() else it + item.key() } }
    fun has(item: CardWithQuantity) = keys?.contains(item.key())
}

@Composable
internal fun rememberPicking(): Picking {
    val picking = remember { Picking() }
    // Joins in only now, so that it goes before an open search.
    if (picking.on) BackHandler { picking.stop() }
    return picking
}

@Composable
internal fun PickAllButton(picking: Picking, shown: List<CardWithQuantity>) {
    val now = picking.keys ?: return
    val all = shown.map { it.key() }.toSet()
    val every = now.containsAll(all)
    TextButton(onClick = { picking.keys = if (every) now - all else now + all }) { Text(if (every) "Select none" else "Select all") }
}

/** Moves or deletes the picked ones out of [cards], which are those in the box [from], or anywhere. Copies in decks stay. */
@Composable
internal fun PickedBar(picking: Picking, cards: List<CardWithQuantity>, library: LibraryViewModel, from: Long? = null, unsorted: Boolean = false) {
    val inDecks by library.inDecks.collectAsStateWithLifecycle()
    val folders by library.folders.collectAsStateWithLifecycle()
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val chosen = cards.filter { picking.has(it) == true }
    // Cards in boxes or unsorted are in no deck.
    val used = if (from != null || unsorted) emptyMap() else (inDecks ?: return).associate { it.key() to it.quantity }
    if (chosen.isEmpty()) return
    val free = chosen.map { it.copy(quantity = it.quantity - (used[it.key()] ?: 0)) }.filter { it.quantity > 0 }
    val count = totalCount(free)
    val staying = totalCount(chosen) - count

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (staying > 0) Text(
            if (count == 0) "These are all in decks. Take them out of the deck first." else "${cardCount(staying)} in decks will stay.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (count > 0) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { deleting = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete") }
            Button(onClick = { moving = true }, modifier = Modifier.weight(1f)) {
                Text(if (from == null) "Put ${cardCount(count)} in a box…" else "Move ${cardCount(count)} to…")
            }
        }
    }
    if (moving) DestinationDialog(
        title = "Put ${cardCount(count)} in", collection = from != null, folders = folders.orEmpty().filter { it.id != from }, decks = null,
        onPick = { library.moveCards(free, from, (it as? AddTarget.InFolder)?.id); moving = false; picking.stop() },
        onNewFolder = { name -> library.createFolder(name) { library.moveCards(free, from, it) }; moving = false; picking.stop() },
        onDismiss = { moving = false },
    )
    if (deleting) ConfirmDialog(
        title = "Delete ${cardCount(count)}?",
        body = (if (count == 1) "It goes" else "They go") + " from your collection for good." + if (staying > 0) " ${cardCount(staying)} in decks will stay." else "",
        confirmLabel = "Delete",
        onConfirm = { library.deleteCards(free, from); deleting = false; picking.stop() },
        onDismiss = { deleting = false },
    )
}
