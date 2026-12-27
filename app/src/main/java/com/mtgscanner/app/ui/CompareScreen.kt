package com.mtgscanner.app.ui

import com.mtgscanner.app.data.deckScores
import com.mtgscanner.app.data.CardTag
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.CardDifference
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.data.compareDecks
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.deckStats
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.flow.combine
import java.util.Locale
import kotlin.math.abs

private data class Both(val leftId: Long, val rightId: Long, val left: List<DeckCardItem>, val right: List<DeckCardItem>)

/** Two decks side by side: what differs, what that costs, and how they're built. */
@Composable
fun CompareScreen(first: Long?, library: LibraryViewModel, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val decks by library.decks.collectAsStateWithLifecycle()
    val spare by library.spareCounts.collectAsStateWithLifecycle()
    var leftId by rememberSaveable { mutableStateOf(first ?: 0L) }
    var rightId by rememberSaveable { mutableStateOf(0L) }
    val loaded by remember(leftId, rightId) {
        combine(library.deckCards(leftId), library.deckCards(rightId)) { a, b -> Both(leftId, rightId, a, b) }
    }.collectAsStateWithLifecycle(null)
    val tags by library.cardTags.collectAsStateWithLifecycle()
    val tagStatus by library.tagStatus.collectAsStateWithLifecycle()
    val leftOf = leftColour()
    val rightOf = rightColour()
    var showSame by rememberSaveable { mutableStateOf(false) }

    Scaffold(topBar = { TopAppBar(title = { Text("Compare decks") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding)) {
            val all = decks
            if (all == null) { Loading(); return@Column }
            if (all.size < 2) { EmptyState("You need two decks", "Make another deck, or open one and copy it to a test deck. Then you can compare them here."); return@Column }
            val left = all.find { it.id == leftId }
            val right = all.find { it.id == rightId }
            Row(Modifier.fillMaxWidth().readable().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DeckChoice("First deck", left, all - setOfNotNull(right), leftColour(), Modifier.weight(1f)) { leftId = it }
                IconButton(onClick = { val was = leftId; leftId = rightId; rightId = was }, enabled = left != null && right != null) {
                    Icon(Icons.Filled.SwapHoriz, contentDescription = "Swap decks")
                }
                DeckChoice("Second deck", right, all - setOfNotNull(left), rightColour(), Modifier.weight(1f)) { rightId = it }
            }
            // Just after a change these are still the last decks' cards, which mustn't be shown under the new names.
            val both = loaded?.takeIf { it.leftId == leftId && it.rightId == rightId }
            when {
                left == null || right == null -> EmptyState("Choose two decks", "You'll see which cards differ, the change in cost, and both mana curves.")
                both == null -> Loading()
                else -> {
                    val (_, _, a, b) = both
                    val result = remember(a, b) { compareDecks(a, b) }
                    WideList(contentPadding = PaddingValues(bottom = 32.dp)) {
                        line("numbers") { Box(Modifier.readable().padding(horizontal = 16.dp, vertical = 6.dp)) { Numbers(left, right, a, b, if (tagStatus.ready) tags else null) } }
                        line("curves") { Box(Modifier.readable().padding(horizontal = 16.dp, vertical = 6.dp)) { Curves(left.name, right.name, a, b) } }
                        // Only then are the first deck's cards there to build on.
                        if (TEST_DECK !in left.tags && TEST_DECK in right.tags) {
                            val get = result.toGet(spare)
                            line("change") {
                                val count = get.sumOf { it.second }
                                Text(
                                    if (result.added == 0) "Turning ${left.name} into ${right.name} needs no new cards."
                                    else if (count == 0) "Turning ${left.name} into ${right.name} swaps in ${cardCount(result.added)}, and you have them all."
                                    else "Turning ${left.name} into ${right.name} swaps in ${cardCount(result.added)}. You'd have to get $count, for ${formatEur(get.sumOf { (c, n) -> (c.price ?: 0.0) * n })}.",
                                    Modifier.readable().padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                        fun group(title: String, cards: List<CardDifference>, colour: Color?, count: (CardDifference) -> Int, detail: (CardDifference) -> String) {
                            if (cards.isEmpty()) return
                            line(title) {
                                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                    if (colour != null) Swatch(colour)
                                    Text("$title (${cards.sumOf(count)})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val total = cards.sumOf { (it.price ?: 0.0) * count(it) }
                                    if (colour != null) Text(formatEur(total), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(cards, key = { it.card.name }) { CardRow(it.card, detail(it), onClick = { onOpenCard(it.card.id) }, price = it.price, foil = it.foil) }
                        }
                        fun copies(count: Int, c: CardDifference) = listOfNotNull(if (count > 1) "$count copies" else null, c.card.typeLine).joinToString(" · ")
                        val same = result.onlyLeft.isEmpty() && result.onlyRight.isEmpty() && result.otherCount.isEmpty()
                        if (same) line("none") { Text("Both decks have the same cards.", Modifier.padding(16.dp)) }
                        group("Only in ${left.name}", result.onlyLeft, leftOf, { it.left }) { copies(it.left, it) }
                        group("Only in ${right.name}", result.onlyRight, rightOf, { it.right }) { copies(it.right, it) }
                        group("Different number of copies", result.otherCount, null, { 1 }) { "${it.left} in ${left.name}, ${it.right} in ${right.name}" }
                        if (result.same.isNotEmpty()) line("same") {
                            TextButton(onClick = { showSame = !showSame }, Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                Text(if (showSame) "Hide what they share" else "Show the ${cardCount(result.same.sumOf { it.left })} they share")
                            }
                        }
                        if (showSame) group("In both", result.same, null, { it.left }) { copies(it.left, it) }
                    }
                }
            }
        }
    }
}

@Composable private fun leftColour() = MaterialTheme.colorScheme.primary
@Composable private fun rightColour() = MaterialTheme.colorScheme.tertiary

@Composable
private fun Swatch(colour: Color) = Box(Modifier.size(12.dp).background(colour, RoundedCornerShape(3.dp)))

@Composable
private fun DeckChoice(label: String, chosen: DeckSummary?, decks: List<DeckSummary>, colour: Color, modifier: Modifier, onChoose: (Long) -> Unit) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { open = true }, Modifier.fillMaxWidth().semantics { contentDescription = "$label: ${chosen?.name ?: "not chosen"}" },
        contentPadding = PaddingValues(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Swatch(colour)
        Text(chosen?.name ?: label, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
    }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        decks.forEach { d ->
            DropdownMenuItem(text = { Text(if (TEST_DECK in d.tags) "${d.name} · test deck" else d.name) }, onClick = { open = false; onChoose(d.id) })
        }
    }
}

@Composable
private fun Numbers(left: DeckSummary, right: DeckSummary, a: List<DeckCardItem>, b: List<DeckCardItem>, tags: Map<String, List<CardTag>>?) = Section {
    fun value(cards: List<DeckCardItem>) = cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
    val statsA = deckStats(a)
    val statsB = deckStats(b)
    val names = MaterialTheme.typography.labelLarge
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).clearAndSetSemantics { }) {
        Text("", Modifier.weight(1.2f))
        Text(left.name, Modifier.weight(1f), style = names, color = leftColour(), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(right.name, Modifier.weight(1f).padding(start = 8.dp), style = names, color = rightColour(), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Change", Modifier.weight(1f), style = names, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
    }
    @Composable fun number(label: String, x: Double, y: Double, show: (Double) -> String) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics(mergeDescendants = true) { }) {
        val style = MaterialTheme.typography.bodyMedium
        // Rounded the way it's shown, so that what looks the same counts as the same.
        val change = if (show(x) == show(y)) "–" else (if (y > x) "+" else "−") + show(abs(y - x))
        Text(label, Modifier.weight(1.2f), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(show(x), Modifier.weight(1f), style = style, textAlign = TextAlign.End, maxLines = 1)
        Text(show(y), Modifier.weight(1f), style = style, textAlign = TextAlign.End, maxLines = 1)
        Text(change, Modifier.weight(1f), style = style, textAlign = TextAlign.End, maxLines = 1)
    }
    val whole = { n: Double -> n.toInt().toString() }
    number("Value", value(a), value(b), ::formatEur)
    number("Cards", a.sumOf { it.quantity }.toDouble(), b.sumOf { it.quantity }.toDouble(), whole)
    number("Average mana", statsA.averageManaValue, statsB.averageManaValue) { String.format(Locale.getDefault(), "%.2f", it) }
    if (listOf(left, right).all { it.format == DeckFormat.COMMANDER.key && it.bracket != null }) number("Bracket", left.bracket!!.toDouble(), right.bracket!!.toDouble(), whole)
    fun scores(deck: DeckSummary, cards: List<DeckCardItem>) =
        deckScores(DeckFormat.of(deck.format) ?: DeckFormat.COMMANDER, cards, tags, null, null).associate { it.kind to it.total }
    val scoresA = remember(left, a, tags) { scores(left, a) }
    val scoresB = remember(right, b, tags) { scores(right, b) }
    scoresA.forEach { (kind, score) -> scoresB[kind]?.let { number("${kind.label} score", score.toDouble(), it.toDouble(), whole) } }
    val typesA = statsA.types.toMap()
    val typesB = statsB.types.toMap()
    (typesA.keys + typesB.keys).sortedByDescending { (typesA[it] ?: 0) + (typesB[it] ?: 0) }.forEach { type ->
        number(when (type) { "Sorcery" -> "Sorceries"; "Other" -> type; else -> type + "s" }, (typesA[type] ?: 0).toDouble(), (typesB[type] ?: 0).toDouble(), whole)
    }
}

@Composable
private fun Curves(leftName: String, rightName: String, a: List<DeckCardItem>, b: List<DeckCardItem>) = Section("Mana curves, lands left out") {
    val left = deckStats(a).curve
    val right = deckStats(b).curve
    val top = (left + right).max().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        left.indices.forEach { i ->
            val label = if (i == 7) "7+" else "$i"
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = "Mana value $label: ${left[i]} in $leftName, ${right[i]} in $rightName" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                    listOf(left[i] to leftColour(), right[i] to rightColour()).forEach { (count, colour) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$count", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            Box(Modifier.fillMaxWidth().height((96 * count / top).dp).background(colour, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
                        }
                    }
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
