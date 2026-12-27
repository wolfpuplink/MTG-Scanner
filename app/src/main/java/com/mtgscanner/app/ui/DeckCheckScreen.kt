package com.mtgscanner.app.ui

import com.mtgscanner.app.data.cardsToScore
import com.mtgscanner.app.data.DeckScore
import com.mtgscanner.app.data.DeckFormat
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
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
        ScoresSection(check)

        check.bracket?.let { BracketSection(it, check.spellbook, onRetry) }

        Section(if (check.problems.isEmpty()) "Legal in ${check.format.label}" else "Not legal in ${check.format.label} yet") {
            if (check.problems.isEmpty()) Text("Deck size, copies, colours and banned cards all check out.")
            else Bullets(check.problems)
        }

        check.spellbook?.let { report ->
            Section(if (report.combos.isEmpty()) "No known combos" else "Combos (${report.combos.size})") {
                if (report.combos.isEmpty()) Text("Commander Spellbook has no combo that this deck completes.")
                report.combos.take(MAX_COMBOS).forEach { ComboRow(it, onClick = { open(it.url) }) }
                if (report.combos.size > MAX_COMBOS) Muted("And ${report.combos.size - MAX_COMBOS} more.")
            }
        }

        StatsSection(check)

        edhrecUrl(check.cards.filter { it.commander }.map { it.card })?.let { url ->
            OutlinedButton(onClick = { open(url) }, modifier = Modifier.fillMaxWidth()) { Text("Commander on EDHREC") }
        }
        if (check.spellbook != null) Muted("Combo data from Commander Spellbook.")
    }
}

private const val MAX_COMBOS = 20

@Composable
private fun ScoresSection(check: DeckCheck) = Section("Scores") {
    val missing = cardsToScore(check.format, check.cards)
    if (missing > 0) {
        Text("Add ${cardCount(missing)} more to see the deck's scores.")
        return@Section
    }
    check.scores.forEach { ScoreRow(it) }
    val commander = check.format == DeckFormat.COMMANDER
    if (commander && !check.tagsKnown) Muted("Power and Balance need the card tags. Download them in Settings, then check the deck again.")
    Muted(
        "Tap a score to see what it's made of. Scores are rules of thumb worked out by this app" +
            (if (commander) ", not official ratings." else ". Power and Balance are for Commander decks."),
    )
}

@Composable
private fun ScoreRow(score: DeckScore) {
    var open by rememberSaveable(score.kind) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open }.padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(score.kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(score.word, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${score.total}", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        Bar(score.total / 100f, 10.dp)
        if (!open) score.tip?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        else {
            Muted(score.kind.about)
            score.parts.forEach { part ->
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row {
                        Text(part.label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text("${part.points} of ${part.max}")
                    }
                    Bar(part.points / part.max.toFloat(), 4.dp)
                    Muted(part.detail)
                    part.tip?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

/** The number is always beside it, so it says nothing to screen readers. */
@Composable
private fun Bar(share: Float, height: Dp) = Box(
    Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
) {
    Box(Modifier.fillMaxWidth(share).height(height).background(MaterialTheme.colorScheme.primary, CircleShape))
}

@Composable
private fun BracketSection(estimate: BracketEstimate, spellbook: SpellbookReport?, onRetry: () -> Unit) {
    val bracket = estimate.bracket
    Section("Bracket ${bracket.number}: ${bracket.label}") {
        if (spellbook == null) {
            Text(
                "Combos, extra turns and land denial weren't checked because Commander Spellbook couldn't be " +
                    "reached, so the real bracket may be higher.",
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onRetry) { Text("Try again") }
        }
        if (estimate.reasons.isEmpty()) Text("No Game Changers or other restricted cards found.")
        else Bullets(estimate.reasons)

        Text("Game Changers: ${estimate.gameChangers.size}", fontWeight = FontWeight.Medium)
        if (estimate.gameChangers.isNotEmpty()) {
            Text(estimate.gameChangers.joinToString("\n") { it + if (it in estimate.fastMana) " (fast mana)" else "" })
        }
        val maybe = spellbook?.combos.orEmpty().filter { it.maybeTwoCard }
        if (maybe.isNotEmpty() && bracket.number < 4) {
            Text("Judge for yourself", fontWeight = FontWeight.Medium)
            Text("These could count as two-card combos, which would make it Bracket 4:")
            Bullets(maybe.take(5).map { it.cards.joinToString(" + ") })
        }
        Muted(
            "This is the lowest bracket your cards fit under the official December 2026 limits" +
                (if (bracket.number == 2) ". A deck built for theme over power could be Bracket 1" else "") +
                ". How the deck plays matters too, so talk it over with your table."
        )
    }
}

@Composable
private fun ComboRow(combo: Combo, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Text(combo.cards.joinToString(" + "), fontWeight = FontWeight.Medium)
        Muted((if (combo.twoCard) "Two-card · " else "") + combo.results.joinToString())
    }
}

@Composable
private fun StatsSection(check: DeckCheck) {
    val stats = check.stats
    Section("Stats") {
        val value = check.cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
        Text(
            "${check.cards.sumOf { it.quantity }} cards · ${stats.lands} lands · " +
                "average mana value ${String.format(Locale.UK, "%.2f", stats.averageManaValue)} · ${formatEur(value)}"
        )
        Text(stats.types.joinToString(" · ") { (type, count) -> "$type $count" })
        val size = check.cards.sumOf { it.quantity }
        if (size >= 40) {
            Text("About ${String.format(Locale.UK, "%.1f", 7.0 * stats.lands / size)} lands in an opening hand of seven")
        }
        val symbols = manaSymbols(check.cards)
        if (symbols.isNotEmpty()) {
            Text("Colours in mana costs", style = MaterialTheme.typography.labelLarge)
            ManaText(symbols.joinToString("     ") { (colour, n) -> "{$colour} $n" }, MaterialTheme.typography.bodyLarge)
        }
        val dearest = check.cards.sortedByDescending { it.card.eurValue(it.foil) ?: 0.0 }.take(3)
        Text("Most valuable", style = MaterialTheme.typography.labelLarge)
        dearest.forEach { Text("${it.card.name} · ${it.card.eurValue(it.foil)?.let(::formatEur) ?: "no price"}") }
        Text("Mana curve, lands left out", style = MaterialTheme.typography.labelLarge)
        ManaCurve(stats)
    }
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
private fun Bullets(lines: List<String>) = lines.forEach { Text("•  $it") }

@Composable
private fun Muted(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
