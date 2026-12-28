package com.mtgscanner.app.ui

import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material3.Card
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Style
import com.mtgscanner.app.data.stillToGet
import com.mtgscanner.app.data.canBeCommander
import com.mtgscanner.app.data.canJoin
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import com.mtgscanner.app.data.db.artUrl
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import com.mtgscanner.app.data.GameRecord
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
    /** Only being tried out, so what matters is how many are still to be got. */
    test: Boolean = false,
    /** Copies no deck uses, by name. */
    spare: Map<String, Int> = emptyMap(),
) {
    Column(Modifier.fillMaxWidth()) {
        ValuePanel(
            cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity },
            cardCount(cards.sumOf { it.quantity }),
            colours = deckColours(cards),
        )
        val toGet = if (test) stillToGet(cards, spare) else cards.filter { it.wanted > 0 }
        val missing = toGet.sumOf { it.wanted }
        val price = formatEur(toGet.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.wanted })
        if (test && missing == 0 && cards.isNotEmpty()) SummaryLine("Test deck · you have every card")
        else if (missing > 0) TextButton(onClick = onMissing, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(if (test) "Test deck · ${cardCount(missing)} to get · $price · View" else "${cardCount(missing)} missing · $price · View")
        }
        if (format?.hasCommander == true && cards.none { it.commander }) {
            SummaryLine(
                if (columns) "Switch to the list and tap a star to choose your commander."
                else "Tap a star to choose your commander."
            )
        } else if (format?.hasCommander == true) {
            val commanders = cards.filter { it.commander }.map { it.card }
            if (cards.any { canJoin(commanders, it.card) && it.card.canBeCommander(format) }) SummaryLine(
                if (columns) "Switch to the list and tap a star to add a second commander."
                else "Tap a star to add a second commander."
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
@OptIn(ExperimentalLayoutApi::class)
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
    onPlay: () -> Unit,
    onPlaytest: () -> Unit,
    onCompare: () -> Unit,
    onTokens: () -> Unit,
    onHistory: () -> Unit,
    note: String?,
    onNotes: () -> Unit,
    /** Turns a test deck into a real one. Null for real ones. */
    onBuild: (() -> Unit)?,
    reviews: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).readable().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DeckCover(cards, format, bracket, record)
        Button(onClick = onPlay, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text("Play this deck", Modifier.padding(start = 8.dp))
        }
        if (cards.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val tools = listOfNotNull(
                Tool(Icons.Filled.Style, "Playtest", "Try it on your own", onPlaytest),
                Tool(Icons.AutoMirrored.Filled.FactCheck, "Check deck", "Scores and legality", onCheck).takeIf { format != null },
                Tool(Icons.Filled.Lightbulb, "Suggestions", "Cards that would fit", onIdeas).takeIf { format == DeckFormat.COMMANDER },
                Tool(Icons.AutoMirrored.Filled.CompareArrows, "Compare", "With another deck", onCompare),
                Tool(Icons.Filled.Pets, "Tokens", "What to bring along", onTokens),
                Tool(Icons.Filled.History, "History", "What you've changed", onHistory),
            )
            tools.chunked(2).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                    row.forEach { ToolTile(it, Modifier.weight(1f).fillMaxHeight()) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (onBuild != null) Section("Test deck") {
            Quiet("Your collection stays as it is while you try things out. Build the deck for real once you have the cards.")
            OutlinedButton(onClick = onBuild, enabled = cards.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Build it for real") }
        }
        Section("Format") {
            FormatPicker(format, onPick = onFormat)
            if (format == null) Quiet("Choose one to check the deck and see its scores.")
        }
        LinedSection("Notes", if (note == null) "Add" else "Edit", "Change notes", onNotes) {
            if (note == null) Quiet("How it plays, combos to look for, hands worth keeping.") else Text(note, maxLines = 8, overflow = TextOverflow.Ellipsis)
        }
        LinedSection("Tags", if (tags.isEmpty()) "Add" else "Edit", "Change tags", onTags) {
            if (tags.isEmpty()) Quiet("Say what the deck does, such as Lifegain or Mill.")
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { tags.forEach { TagPill(it) } }
        }
        LinedSection("Games", if (record.games == 0) "Add" else "View", "Open the record", onRecord) {
            Quiet(if (record.games == 0) "No games recorded yet" else "Record ${record.short} · ${record.winRate}% wins")
        }
        reviews()
    }
}

private class Tool(val icon: ImageVector, val title: String, val detail: String, val onClick: () -> Unit)

@Composable
private fun ToolTile(tool: Tool, modifier: Modifier) = Card(onClick = tool.onClick, modifier = modifier) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(tool.icon, contentDescription = null, Modifier.padding(bottom = 6.dp), tint = MaterialTheme.colorScheme.primary)
        Text(tool.title, style = MaterialTheme.typography.titleMedium)
        Text(tool.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A box with something to do beside its heading. */
@Composable
private fun LinedSection(title: String, action: String, label: String, onAction: () -> Unit, content: @Composable () -> Unit) = Section {
    Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onAction, modifier = Modifier.semantics { contentDescription = label }) { Text(action) }
    }
    content()
}

/** What the deck is, on its commander's picture, or failing that its dearest card's. */
@Composable
private fun DeckCover(cards: List<DeckCardItem>, format: DeckFormat?, bracket: Int?, record: GameRecord) {
    val commanders = cards.filter { it.commander }
    val face = commanders.firstOrNull() ?: cards.maxByOrNull { it.card.eurValue(it.foil) ?: 0.0 }
    val art = artUrl(face?.card?.imageUrls?.firstOrNull())
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(InkBrush).then(if (art == null) Modifier.tileArt(0) else Modifier),
    ) {
        if (art != null) AsyncImage(art, contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.15f to Color.Transparent, 1f to Ink.copy(alpha = 0.92f))))
        TileFrame(Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().heightIn(min = 216.dp).padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                if (format == DeckFormat.COMMANDER && bracket != null) FoilTag("Bracket $bracket", Modifier.padding(end = 8.dp), large = true) else Spacer(Modifier)
                face?.card?.artist?.takeIf { art != null }?.let {
                    Text(
                        "Art: $it", style = MaterialTheme.typography.labelSmall, color = OnInk, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).background(Ink.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    commanders.joinToString(" & ") { it.card.name }.ifEmpty { format?.label ?: "No format yet" },
                    style = MaterialTheme.typography.titleLarge, color = OnInk, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        listOfNotNull(
                            cardCount(cards.sumOf { it.quantity }), formatEur(cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }),
                            if (record.games > 0) "${record.short} record" else null,
                        ).joinToString(" · "),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = OnInk.copy(alpha = 0.85f),
                    )
                    val colours = deckColours(cards)
                    if (colours.isNotEmpty()) ManaText(colours.map { "{$it}" }.joinToString(""), MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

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
                    contentPadding = PaddingValues(bottom = 96.dp),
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
