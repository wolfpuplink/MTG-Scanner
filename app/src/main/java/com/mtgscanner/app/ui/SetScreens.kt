package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.SetSlot
import com.mtgscanner.app.data.costToFinish
import com.mtgscanner.app.data.db.SetProgress
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.setSlots
import com.mtgscanner.app.data.thumbUrl

/** The Sets part of the Collection tab. */
@Composable
internal fun SetList(library: LibraryViewModel, onOpenSet: (String) -> Unit) {
    val sets by library.sets.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        failed = !library.downloadSets()
    }
    val list = sets
    when {
        list == null -> Loading()
        list.isEmpty() -> EmptyState("No sets yet", "Add cards to your collection to see how much of each set you have.")
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (failed) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Some card lists couldn't be downloaded.",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { attempt++ }) { Text("Try again") }
                }
            }
            items(list, key = { it.code }) { SetTile(it, waiting = !failed, onClick = { onOpenSet(it.code) }) }
        }
    }
}

@Composable
private fun SetTile(set: SetProgress, waiting: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(set.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                set.totalCards?.let {
                    Text(
                        percent(set.ownedCards, it),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            set.totalCards?.let { FoilProgress(set.ownedCards / it.coerceAtLeast(1).toFloat()) }
            Text(
                (set.totalCards?.let { "${set.ownedCards} of $it cards" }
                    ?: (cardCount(set.ownedCards) + if (waiting) " · getting the card list…" else "")) +
                    " · ${formatEur(set.value)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Rounded down, so 100% means finished. */
internal fun percent(part: Int, whole: Int): String {
    if (part <= 0 || whole <= 0) return "0%"
    val value = (part * 100 / whole).coerceAtMost(100)
    return if (value == 0) "<1%" else "$value%"
}

private enum class Show(val label: String) { ALL("All"), MISSING("Missing"), OWNED("Owned") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetScreen(code: String, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val setFlow = remember(code) { library.set(code) }
    val cardsFlow = remember(code) { library.setCards(code) }
    val set by setFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    var everyVersion by rememberSaveable { mutableStateOf(false) }
    var show by rememberSaveable { mutableStateOf(Show.ALL) }
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        // The first time round, only a list that has never been downloaded is fetched.
        if (attempt == 0 && library.hasSet(code)) return@LaunchedEffect
        loading = true
        failed = !library.downloadSet(code)
        loading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        cards?.firstOrNull()?.card?.setName ?: code,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (loading) CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { attempt++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Update card list")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val list = cards
            if (failed) SummaryLine("Couldn't download the card list. Check your connection and tap refresh.")
            if (list == null || (set == null && !failed)) {
                Loading()
                return@Column
            }
            if (set == null) return@Column

            val slots = remember(list, everyVersion) { setSlots(list, everyVersion) }
            val toFinish = remember(list, everyVersion) { costToFinish(list, everyVersion) }
            val owned = slots.count { it.owned }
            LazyVerticalGrid(
                GridCells.Adaptive(96.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CompletionPanel(owned, slots.size, everyVersion, toFinish)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Show.entries.forEach {
                                FilterChip(selected = show == it, onClick = { show = it }, label = { Text(it.label) })
                            }
                        }
                        FilterChip(
                            selected = everyVersion,
                            onClick = { everyVersion = !everyVersion },
                            label = { Text("Count every version") },
                        )
                    }
                }
                items(
                    slots.filter { show == Show.ALL || it.owned == (show == Show.OWNED) },
                    key = { it.card.id },
                ) { Slot(it, onClick = { onOpenCard(it.card.id) }) }
            }
        }
    }
}

@Composable
private fun CompletionPanel(owned: Int, total: Int, everyVersion: Boolean, toFinish: Double) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(InkBrush)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(percent(owned, total), style = MaterialTheme.typography.displaySmall, color = OnInk)
        Text(
            "$owned of $total ${if (everyVersion) "versions" else "cards"}",
            style = MaterialTheme.typography.bodyMedium,
            color = OnInk.copy(alpha = 0.8f),
        )
        Text(
            if (owned >= total) "Complete!" else "About ${formatEur(toFinish)} to finish",
            style = MaterialTheme.typography.bodyMedium,
            color = OnInk.copy(alpha = 0.8f),
        )
        Box(Modifier.padding(top = 10.dp)) {
            FoilProgress(owned / total.coerceAtLeast(1).toFloat(), track = OnInk.copy(alpha = 0.16f))
        }
    }
}

/** A space in the binder: the card if it's owned, a faint picture of it if not. */
@Composable
private fun Slot(slot: SetSlot, onClick: () -> Unit) {
    val card = slot.card
    Column(
        Modifier.clickable(onClick = onClick).semantics(mergeDescendants = true) {
            contentDescription = if (slot.owned) "${slot.quantity} owned" else "Missing"
        },
    ) {
        AsyncImage(
            model = card.thumbUrl,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(63f / 88f)
                .alpha(if (slot.owned) 1f else 0.3f)
                .clip(RoundedCornerShape(7.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Text(card.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "#${card.collectorNumber} · " +
                if (slot.owned) "×${slot.quantity}" else card.eurValue?.let(::formatEur) ?: "no price",
            style = MaterialTheme.typography.labelSmall,
            color = if (slot.owned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
