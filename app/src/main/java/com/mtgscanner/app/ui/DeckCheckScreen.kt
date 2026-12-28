package com.mtgscanner.app.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.Icons
import com.mtgscanner.app.data.cardsToScore
import com.mtgscanner.app.data.DeckFormat
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.BracketEstimate
import com.mtgscanner.app.data.Combo
import com.mtgscanner.app.data.DeckCheck
import com.mtgscanner.app.data.DeckStats
import com.mtgscanner.app.data.SpellbookReport
import com.mtgscanner.app.data.edhrecUrl
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.manaSymbols
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckCheckScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit) {
    var result by remember { mutableStateOf<Result<DeckCheck>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(deckId, attempt) {
        result = null
        result = library.checkDeck(deckId)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Deck check") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val current = result
            val check = current?.getOrNull()
            when {
                current == null -> Loading()
                check != null -> DeckCheckContent(check, onRetry = { attempt++ })
                else -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Couldn't check the deck. Check your connection and try again.")
                    Button(onClick = { attempt++ }) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
fun DeckCheckContent(check: DeckCheck, onRetry: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readable().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Legality(check)
        ScoresSection(check)
        check.bracket?.let { BracketSection(it, check.spellbook, onRetry) }
        check.spellbook?.combos?.takeIf { it.isNotEmpty() }?.let { combos ->
            Section("Combos") { Shortened(combos, first = 5) { ComboRow(it, onClick = { open(it.url) }) } }
        }
        StatsSection(check)

        edhrecUrl(check.cards.filter { it.commander }.map { it.card })?.let { url ->
            OutlinedButton(onClick = { open(url) }, modifier = Modifier.fillMaxWidth()) { Text("Commander on EDHREC") }
        }
        FinePrint(check)
    }
}

/** Whether the deck may be played. One line when it may. */
@Composable
private fun Legality(check: DeckCheck) = Card(Modifier.fillMaxWidth()) {
    val legal = check.problems.isEmpty()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (legal) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, contentDescription = null,
                tint = if (legal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(if (legal) "Legal in ${check.format.label}" else "Not legal in ${check.format.label} yet", style = MaterialTheme.typography.titleMedium)
        }
        Shortened(check.problems, first = 4) { Text(it, Modifier.padding(start = 36.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

/** The [first] few, and the rest at the tap of a button. */
@Composable
private fun <T> Shortened(items: List<T>, first: Int, row: @Composable (T) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    (if (all) items else items.take(first)).forEach { row(it) }
    if (!all && items.size > first) TextButton(onClick = { all = true }) { Text("Show all ${items.size}") }
}

@Composable
private fun ScoresSection(check: DeckCheck) = Section("Scores") {
    val missing = cardsToScore(check.format, check.cards)
    if (missing > 0) {
        Text("Add ${cardCount(missing)} more to see the scores.")
        return@Section
    }
    ScoreRings(check.scores)
    if (check.format == DeckFormat.COMMANDER && !check.tagsKnown) {
        Muted("For Power and Balance, download the card tags under Sort and filter in your collection.")
    }
}

@Composable
private fun BracketSection(estimate: BracketEstimate, spellbook: SpellbookReport?, onRetry: () -> Unit) {
    val bracket = estimate.bracket
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).background(MaterialTheme.colorScheme.primary, CircleShape).clearAndSetSemantics { contentDescription = "Bracket ${bracket.number}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${bracket.number}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                }
                Column(Modifier.weight(1f)) {
                    Text("Commander bracket", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(bracket.label, style = MaterialTheme.typography.titleLarge)
                }
            }
            if (spellbook == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Couldn't check combos, so it may be higher.", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry) { Text("Try again") }
            }
            if (estimate.reasons.isNotEmpty()) Listed("Why", estimate.reasons)
            if (estimate.gameChangers.isNotEmpty()) Listed("Game Changers (${estimate.gameChangers.size})", estimate.gameChangers)
            val maybe = spellbook?.combos.orEmpty().filter { it.maybeTwoCard }
            if (maybe.isNotEmpty() && bracket.number < 4) Listed("Bracket 4 if your table counts these", maybe.take(5).map { it.cards.joinToString(" + ") })
        }
    }
}

/** Short things side by side, as many to a line as fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Listed(title: String, items: List<String>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach {
            Text(
                it, Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ComboRow(combo: Combo, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(combo.cards.joinToString(" + "), fontWeight = FontWeight.Medium)
        Text(
            combo.results.joinToString(), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatsSection(check: DeckCheck) {
    val stats = check.stats
    val value = check.cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
    Section("Stats") {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Figure("${check.cards.sumOf { it.quantity }}", "Cards", Modifier.weight(1f))
            Figure("${stats.lands}", "Lands", Modifier.weight(1f))
            Figure(String.format(Locale.UK, "%.1f", stats.averageManaValue), "Avg. mana", Modifier.weight(1f))
            Figure(String.format(Locale.UK, "€%,.0f", value), "Value", Modifier.weight(1f))
        }
    }
    Section("Mana curve") {
        ManaCurve(stats)
        val symbols = manaSymbols(check.cards)
        if (symbols.isNotEmpty()) ManaText(symbols.joinToString("     ") { (colour, n) -> "{$colour} $n" }, MaterialTheme.typography.bodyLarge)
    }
    Section("Card types") {
        val most = stats.types.maxOfOrNull { it.second } ?: 1
        stats.types.forEach { (type, count) ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(type, Modifier.width(112.dp), maxLines = 1)
                Box(Modifier.weight(1f)) { Bar(count / most.toFloat(), MaterialTheme.colorScheme.primary) }
                Text("$count", Modifier.width(28.dp), textAlign = TextAlign.End)
            }
        }
    }
    val dearest = check.cards.filter { it.card.eurValue(it.foil) != null }.sortedByDescending { it.card.eurValue(it.foil) }.take(3)
    if (dearest.isNotEmpty()) Section("Most valuable") {
        dearest.forEach { Fact(it.card.name, formatEur(it.card.eurValue(it.foil)!!)) }
    }
}

/** A number with what it is underneath. */
@Composable
private fun Figure(value: String, label: String, modifier: Modifier) = Column(modifier.semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/** Where it all comes from, for those who want to know. */
@Composable
private fun FinePrint(check: DeckCheck) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(if (open) "Hide" else "How this works") }
    if (!open) return
    Muted("Scores are this app's own rules of thumb, not official ratings." + if (check.format == DeckFormat.COMMANDER) "" else " Power and Balance are for Commander decks.")
    check.bracket?.let {
        Muted(
            "The bracket is the lowest your cards fit under the official December 2026 limits." +
                (if (it.bracket.number == 2) " A deck built for theme over power could be Bracket 1." else "") +
                " How the deck plays matters too, so talk it over with your table.",
        )
    }
    Muted("The mana curve leaves out lands. The numbers below it are how often each colour appears in mana costs.")
    if (check.spellbook != null) Muted("Combos come from Commander Spellbook. Tap one to read how it works.")
}

/** One bar per mana value, each with its own number, so it needs no axis or legend. */
@Composable
private fun ManaCurve(stats: DeckStats) {
    val top = stats.curve.max().coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        stats.curve.forEachIndexed { index, count ->
            val label = if (index == 7) "7+" else "$index"
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = "Mana value $label: $count" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("$count", style = MaterialTheme.typography.labelMedium)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((96 * count / top).dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun Muted(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
