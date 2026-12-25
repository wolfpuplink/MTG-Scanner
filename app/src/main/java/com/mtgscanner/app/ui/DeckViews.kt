package com.mtgscanner.app.ui

import androidx.compose.foundation.verticalScroll
import com.mtgscanner.app.data.GameRecord
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import com.mtgscanner.app.data.deckColours
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.DeckGrouping
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.eurValue

/** What stands above a deck's cards. */
@Composable
internal fun DeckHeader(
    cards: List<DeckCardItem>,
    format: DeckFormat?,
    columns: Boolean,
    grouping: DeckGrouping,
    onColumns: (Boolean) -> Unit,
    onGrouping: (DeckGrouping) -> Unit,
    onMissing: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        ValuePanel(
            cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity },
            cardCount(cards.sumOf { it.quantity }),
            colours = deckColours(cards),
        )
        val missing = cards.sumOf { it.wanted }
        if (missing > 0) TextButton(onClick = onMissing, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("${cardCount(missing)} missing · ${formatEur(cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.wanted })} · View")
        }
        if (format?.hasCommander == true && cards.none { it.commander }) {
            SummaryLine(
                if (columns) "Switch to the list and tap a star to choose your commander."
                else "Tap a star to choose your commander."
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeckGrouping.entries.forEach {
                FilterChip(selected = grouping == it, onClick = { onGrouping(it) }, label = { Text(it.label) })
            }
            Spacer(Modifier.weight(1f))
            FilledTonalIconToggleButton(checked = !columns, onCheckedChange = { onColumns(false) }) {
                Icon(Icons.AutoMirrored.Filled.ViewList, contentDescription = "List view")
            }
            FilledTonalIconToggleButton(checked = columns, onCheckedChange = { onColumns(true) }) {
                Icon(Icons.Filled.ViewWeek, contentDescription = "Column view")
            }
        }
    }
}

/** Everything about a deck but its cards. */
@Composable
internal fun DeckOverview(
    cards: List<DeckCardItem>,
    format: DeckFormat?,
    bracket: Int?,
    tags: List<String>,
    record: GameRecord,
    onFormat: (DeckFormat?) -> Unit,
    onCheck: () -> Unit,
    onIdeas: () -> Unit,
    onTags: () -> Unit,
    onRecord: () -> Unit,
    reviews: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).readable().padding(bottom = 24.dp)) {
        OverviewTitle("Format")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FormatPicker(format, onPick = onFormat)
            if (format == DeckFormat.COMMANDER && bracket != null) FoilTag("Bracket $bracket", large = true)
        }
        if (format != null && cards.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Check deck") }
            if (format == DeckFormat.COMMANDER) {
                OutlinedButton(onClick = onIdeas, modifier = Modifier.weight(1f)) { Text("Suggestions") }
            }
        }
        OverviewTitle("Tags")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tags.forEach { TagPill(it) }
            TextButton(onClick = onTags, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(if (tags.isEmpty()) "Add tags" else "Edit tags")
            }
        }
        OverviewTitle("Games")
        TextButton(onClick = onRecord, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(if (record.games == 0) "No games recorded yet" else "Record ${record.short} · ${record.winRate}% wins · View")
        }
        reviews()
    }
}

@Composable
internal fun OverviewTitle(text: String) =
    Text(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)

/** A heading that folds its cards away. */
@Composable
internal fun GroupTitle(
    title: String,
    cards: List<DeckCardItem>,
    collapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
) {
    Row(
        Modifier
            .clickable(onClickLabel = if (collapsed) "Show cards" else "Hide cards", role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = if (collapsed) "Collapsed" else "Expanded" }
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$title (${cards.sumOf { it.quantity }})",
            style = style,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

private val COLUMN_WIDTH = 150.dp
private val CARD_HEIGHT = COLUMN_WIDTH * 88f / 63f
/** How much of a covered card still shows: its name. */
private val VISIBLE_STRIP = 34.dp

/** Stacks of overlapping cards side by side. Each stack scrolls by itself. */
@Composable
internal fun DeckColumns(
    groups: List<Pair<String, List<DeckCardItem>>>,
    collapsed: Collection<String>,
    onToggle: (String) -> Unit,
    onOpenCard: (String) -> Unit,
) {
    LazyRow(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(groups, key = { it.first }) { (title, cards) ->
            val folded = title in collapsed
            Column((if (folded) Modifier.widthIn(max = COLUMN_WIDTH) else Modifier.width(COLUMN_WIDTH)).fillMaxHeight()) {
                GroupTitle(
                    title, cards, folded, { onToggle(title) },
                    Modifier.padding(vertical = 8.dp), MaterialTheme.typography.titleSmall,
                )
                if (!folded) LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(VISIBLE_STRIP - CARD_HEIGHT),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(cards, key = { "${it.card.id} ${it.foil}" }) { StackedCard(it, onClick = { onOpenCard(it.card.id) }) }
                }
            }
        }
    }
}

@Composable
private fun StackedCard(item: DeckCardItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(63f / 88f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { if (item.wanted > 0) stateDescription = "Missing" },
    ) {
        // Covered by the picture once that loads.
        Text(
            item.card.name,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
        )
        AsyncImage(
            item.card.imageUrls.firstOrNull(),
            contentDescription = null,
            // Cards that aren't owned yet are faded.
            alpha = if (item.wanted == item.quantity) 0.4f else 1f,
            modifier = Modifier.fillMaxSize().then(if (item.foil) Modifier.border(2.dp, FoilBrush, shape) else Modifier),
        )
        if (item.quantity > 1) {
            Text(
                "×${item.quantity}",
                style = MaterialTheme.typography.labelLarge,
                color = OnInk,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .background(Ink, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .semantics { contentDescription = "${item.quantity} copies" },
            )
        }
    }
}
