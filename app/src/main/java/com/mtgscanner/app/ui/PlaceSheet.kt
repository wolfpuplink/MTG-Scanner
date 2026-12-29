package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.AddTarget
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.db.FolderSummary

/** With more boxes and decks than this, they can be searched, and those used lately come first. */
private const val MANY = 8
private val TILE = 52.dp
private val GAP = 8.dp

/** Asks where cards should go. A new box or deck is named in a dialog, which takes the sheet's place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaceSheet(
    title: String,
    /** Places other than boxes and decks, with what to call them. */
    others: List<Pair<String, AddTarget>>,
    folders: List<FolderSummary>,
    /** Null leaves decks out. */
    decks: List<DeckSummary>?,
    onPick: (AddTarget) -> Unit,
    onNewFolder: (String) -> Unit,
    onNewDeck: (String) -> Unit = {},
    selected: AddTarget? = null,
    recent: List<AddTarget> = emptyList(),
    onDismiss: () -> Unit,
) {
    var naming by remember { mutableStateOf<String?>(null) } // "box" or "deck"
    naming?.let { kind ->
        NameDialog(
            title = "New $kind",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { if (kind == "deck") onNewDeck(it) else onNewFolder(it) },
            onDismiss = { naming = null },
            fieldLabel = if (kind == "deck") "Deck name" else "Box name",
        )
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PlaceContent(title, others, folders, decks, onPick, onNew = { naming = it }, selected, recent)
    }
}

/** A box or deck that can be picked. [colours] is null for a box. */
private class Spot(val name: String, val target: AddTarget, val deck: Boolean, val colours: String? = null)

@Composable
internal fun PlaceContent(
    title: String, others: List<Pair<String, AddTarget>>, folders: List<FolderSummary>, decks: List<DeckSummary>?,
    onPick: (AddTarget) -> Unit, onNew: (kind: String) -> Unit, selected: AddTarget? = null, recent: List<AddTarget> = emptyList(),
) {
    val boxSpots = remember(folders) { folders.map { Spot(it.name, AddTarget.InFolder(it.id, it.name), false) }.sortedBy { it.name.lowercase() } }
    val deckSpots = remember(decks) { decks.orEmpty().map { Spot(it.name, AddTarget.InDeck(it.id, it.name), true, it.colours) }.sortedBy { it.name.lowercase() } }
    val all = boxSpots + deckSpots
    var text by rememberSaveable { mutableStateOf("") }
    // Opens at what's chosen now, or else at the kind that was used last.
    var tab by rememberSaveable { mutableIntStateOf(if ((selected as? AddTarget.InFolder ?: selected as? AddTarget.InDeck ?: recent.firstOrNull()) is AddTarget.InDeck || (folders.isEmpty() && !decks.isNullOrEmpty())) 1 else 0) }

    @Composable
    fun Tile(spot: Spot, modifier: Modifier = Modifier) =
        PlaceTile(spot.name, if (spot.deck) Icons.Filled.Style else Icons.Filled.Inventory2, spot.target == selected, modifier, spot.colours) { onPick(spot.target) }

    @Composable
    fun Tiles(spots: List<Spot>, new: String?, modifier: Modifier = Modifier) = LazyVerticalGrid(
        GridCells.Adaptive(150.dp), modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(GAP),
    ) {
        if (new != null) item(key = "new") { PlaceTile("New $new…", Icons.Filled.Add, false) { onNew(new) } }
        items(spots, key = { "${it.deck} ${it.target}" }) { Tile(it) }
    }
    // The same for both tabs, so that nothing moves about when changing between them.
    val rows = (maxOf(boxSpots.size, deckSpots.size) + 2) / 2
    val height = (TILE + GAP) * rows.coerceAtMost(5)

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 12.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (others.isNotEmpty()) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(GAP)) {
            others.forEach { (label, target) -> PlaceTile(label, null, target == selected, Modifier.weight(1f).fillMaxHeight()) { onPick(target) } }
        }
        val searching = text.isNotBlank()
        if (all.size > MANY) {
            val lately = recent.mapNotNull { r -> all.find { it.target == r } }.take(4)
            if (lately.isNotEmpty() && !searching) Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                Text("Used lately", style = MaterialTheme.typography.titleSmall)
                lately.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        pair.forEach { Tile(it, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(if (decks == null) "Search boxes" else "Search boxes and decks") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (text.isEmpty()) null else ({ IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") } }),
            )
        }
        when {
            searching -> all.filter { it.name.contains(text.trim(), ignoreCase = true) }.let {
                // As tall as it was, so the field stays put while typing.
                if (it.isEmpty()) Text("Nothing is called “${text.trim()}”.", Modifier.height(height), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Tiles(it, null, Modifier.height(height))
            }
            decks == null -> Tiles(boxSpots, "box", Modifier.height(height))
            else -> {
                Tabs(listOf("Boxes (${boxSpots.size})", "Decks (${deckSpots.size})"), tab) { tab = it }
                SwipePages(tab, 2, onPick = { tab = it }, Modifier.height(height)) { page -> if (page == 0) Tiles(boxSpots, "box") else Tiles(deckSpots, "deck") }
            }
        }
    }
}

@Composable
private fun PlaceTile(name: String, icon: ImageVector?, chosen: Boolean, modifier: Modifier = Modifier, colours: String? = null, onClick: () -> Unit) = Surface(
    onClick, modifier.fillMaxWidth().semantics { selected = chosen }, shape = RoundedCornerShape(12.dp),
    color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
) {
    Row(Modifier.height(TILE), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.padding(start = 12.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            name, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontWeight = if (chosen) FontWeight.Bold else null, textAlign = if (icon == null) TextAlign.Center else null,
        )
        if (colours != null) Box(Modifier.fillMaxHeight()) { ColourBands(colours) }
    }
}
