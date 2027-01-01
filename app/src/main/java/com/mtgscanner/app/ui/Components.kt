package com.mtgscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.key
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import com.mtgscanner.app.data.CardOrder
import com.mtgscanner.app.data.Sorting
import com.mtgscanner.app.data.sortedBy
import com.mtgscanner.app.data.db.CardWithQuantity
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.mtgscanner.app.data.CardTag
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.thumbUrl
import java.util.Locale

fun formatEur(value: Double): String = String.format(Locale.UK, "€%.2f", value)

fun shareText(context: Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, subject))
}

/** One card in a list: thumbnail, name, set line, price, optional trailing controls. While cards are being picked, [picked] says whether this one is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardRow(
    card: Card,
    subtitle: String,
    onClick: () -> Unit,
    price: Double? = null,
    foil: Boolean = false,
    tags: List<CardTag> = emptyList(),
    picked: Boolean? = null,
    onHold: (() -> Unit)? = null,
    holdLabel: String = "Select",
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (LocalFantasy.current == null) Modifier else Modifier.padding(horizontal = 10.dp, vertical = 3.dp).clip(MaterialTheme.shapes.medium).slab())
            .then(if (picked == true) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onHold, onLongClickLabel = if (onHold == null) null else holdLabel)
            .padding(start = if (LocalFantasy.current == null) 16.dp else 8.dp, end = if (LocalFantasy.current == null) 12.dp else 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardThumb(card, 52.dp, foil)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                card.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                price?.let {
                    Text(
                        formatEur(it),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                if (foil) FoilTag()
                if (tags.isNotEmpty()) Text(
                    tags.take(3).joinToString(" · ") { it.label },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (picked == null) trailing()
        else Checkbox(picked, onCheckedChange = { onClick() }, modifier = Modifier.semantics { contentDescription = "Select ${card.name}" })
    }
}

/** How many there are. Only becomes buttons while they're being changed. */
@Composable
internal fun Amount(quantity: Int, editing: Boolean, onChange: (delta: Int) -> Unit) =
    if (editing) QuantityStepper(quantity, onChange)
    else Text(
        "×$quantity", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false,
        color = if (quantity == 1) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )

/** A box around things that belong together. */
@Composable
internal fun Section(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = MaterialCard(modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (title != null) Text(title, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** Card picture for lists. Foils get a shimmering edge. */
@Composable
fun CardThumb(card: Card, width: Dp, foil: Boolean = false) {
    val shape = RoundedCornerShape(width / 13)
    AsyncImage(
        model = card.thumbUrl,
        contentDescription = null,
        modifier = Modifier
            .width(width)
            .aspectRatio(63f / 88f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (foil) Modifier.border(2.dp, FoilBrush, shape) else Modifier),
    )
}

@Composable
fun FoilTag(text: String = "Foil", modifier: Modifier = Modifier, large: Boolean = false) {
    Text(
        text,
        style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall,
        color = if (large) OnAccent else Ink,
        modifier = modifier
            // Small ones stand for foil cards, which look the same everywhere.
            .background(if (large) AccentBrush else FoilBrush, RoundedCornerShape(if (large) 8.dp else 5.dp))
            .padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 1.dp),
    )
}

/** The headline of a screen: what it's all worth. [progress] draws a shimmering bar, [colours] mana pips. */
@Composable
fun ValuePanel(value: Double, caption: String, note: String? = null, progress: Float? = null, colours: String = "") {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 6.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(InkBrush)
            .panelFrame()
            .padding(horizontal = if (LocalFantasy.current == null) 16.dp else 26.dp, vertical = if (LocalFantasy.current == null) 10.dp else 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                formatEur(value), style = MaterialTheme.typography.titleLarge, color = if (LocalFantasy.current == null) OnInk else MaterialTheme.colorScheme.primary,
            )
            Text(
                caption,
                style = MaterialTheme.typography.bodyMedium,
                color = OnInk.copy(alpha = 0.8f),
                modifier = Modifier.weight(1f),
            )
            if (colours.isNotEmpty()) {
                ManaText(colours.map { "{$it}" }.joinToString(""), MaterialTheme.typography.titleLarge)
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = OnInk.copy(alpha = 0.8f)) }
        progress?.let {
            Spacer(Modifier.height(8.dp))
            FoilProgress(it, track = OnInk.copy(alpha = 0.16f))
        }
    }
}

/** A small plain label. */
@Composable
fun TagPill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        maxLines = 1,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun FoilProgress(progress: Float, track: Color = MaterialTheme.colorScheme.surfaceVariant) {
    val colours = LocalFantasy.current?.scheme?.run { listOf(secondary, primary) } ?: FoilColors
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(track)) {
        // The colours span the whole track, so more of them appear as it fills.
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.horizontalGradient(colours), size = size.copy(width = size.width * progress.coerceIn(0f, 1f)))
        })
    }
}

fun Card.setLine(): String = "$setCode #$collectorNumber"

@Composable
fun QuantityStepper(quantity: Int, onChange: (delta: Int) -> Unit, minimum: Int = 0) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(-1) }, enabled = quantity > minimum, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = "One fewer")
        }
        Text(
            quantity.toString(),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(32.dp),
        )
        IconButton(onClick = { onChange(1) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "One more")
        }
    }
}

@Composable
fun EmptyState(title: String, body: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Two sleeved cards, fanned.
            Box(Modifier.padding(bottom = 16.dp).size(96.dp, 84.dp), contentAlignment = Alignment.Center) {
                val card = Modifier.size(50.dp, 70.dp)
                Box(card.graphicsLayer { rotationZ = -12f; translationX = -14.dp.toPx() }
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)))
                Box(card.graphicsLayer { rotationZ = 8f; translationX = 12.dp.toPx() }
                    .background(AccentBrush, RoundedCornerShape(6.dp)))
            }
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun SummaryLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** The less used things to do on a page, always in the top corner and in the same order: in and out, edit, delete. Those that are null are left out. */
@Composable
internal fun MoreMenu(options: List<Pair<String, () -> Unit>?>, label: String = "More options") {
    // A list rather than a vararg, for which Compose starts over when the number of options changes, closing an open menu.
    val shown = options.filterNotNull()
    if (shown.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            shown.forEach { (name, act) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; act() }) }
        }
    }
}

/** Searching a list, and the page with how it's sorted and filtered. The same wherever there's a list of cards. */
internal class ListTools(text: String = "", searching: Boolean = false) {
    var text by mutableStateOf(text)
    var searching by mutableStateOf(searching)
    /** Whether the search has only just been opened, and should be typed in. */
    var fresh = false
    var choosing by mutableStateOf(false)

    fun search() { searching = true; fresh = true }
    fun stop() { searching = false; text = "" }
}

@Composable
internal fun rememberListTools() = rememberSaveable(
    saver = listSaver({ listOf(it.text, it.searching) }, { ListTools(it[0] as String, it[1] as Boolean) }),
) { ListTools() }

/** For the top corner. [filters] is how many are on. */
@Composable
internal fun ListActions(tools: ListTools, filters: Int) {
    if (!tools.searching) IconButton(onClick = tools::search) { Icon(Icons.Filled.Search, contentDescription = "Search") }
    IconButton(onClick = { tools.choosing = true }) {
        BadgedBox(badge = { if (filters > 0) Badge { Text("$filters") } }) { Icon(Icons.Filled.Tune, contentDescription = "Sort and filter") }
    }
}

@Composable
internal fun SearchField(tools: ListTools) {
    if (!tools.searching) return
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tools.fresh) { tools.fresh = false; focus.requestFocus() } }
    BackHandler { tools.stop() }
    OutlinedTextField(
        tools.text, { tools.text = it }, singleLine = true, placeholder = { Text("Name or type, such as Elf") },
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp).focusRequester(focus),
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = { IconButton(onClick = tools::stop) { Icon(Icons.Filled.Close, contentDescription = "Close search") } },
    )
}

/** Above a list of boxes. */
@Composable
internal fun BoxesHeading(onSeeAll: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text("Boxes", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    if (onSeeAll != null) TextButton(onClick = onSeeAll) { Text("See all cards") }
}

/** Chooses what to sort by. Tapping the present choice turns it round. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> SortChips(
    options: List<T>, sorting: Sorting<T>, label: (T) -> String, startsDescending: (T) -> Boolean, onSort: (Sorting<T>) -> Unit,
) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { option ->
        val chosen = option == sorting.by
        FilterChip(
            chosen, onClick = { onSort(Sorting(option, if (chosen) !sorting.descending else startsDescending(option))) }, label = { Text(label(option)) },
            trailingIcon = if (!chosen) null else ({
                Icon(
                    if (sorting.descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                    contentDescription = if (sorting.descending) "Highest first" else "Lowest first", modifier = Modifier.size(18.dp),
                )
            }),
        )
    }
}

@Composable
internal fun CardSortChips(sorting: Sorting<CardOrder>, onSort: (Sorting<CardOrder>) -> Unit) =
    SortChips(CardOrder.entries, sorting, CardOrder::label, CardOrder::descending, onSort)

/** Back at the top once the sorting changes. */
@Composable
internal fun listState(sorting: Sorting<*>) = key(sorting) { rememberLazyGridState() }

/** Cards keep their place while their copies are being counted, so that the next tap doesn't land on another card. */
@Composable
internal fun rememberSorted(cards: List<CardWithQuantity>, sorting: Sorting<CardOrder>): List<CardWithQuantity> {
    fun key(item: CardWithQuantity) = item.card.id to item.foil
    val places = remember(sorting, cards.associate { key(it) to it.card }) {
        cards.sortedBy(sorting).withIndex().associate { (i, item) -> key(item) to i }
    }
    return remember(places, cards) { cards.sortedBy { places[key(it)] } }
}
