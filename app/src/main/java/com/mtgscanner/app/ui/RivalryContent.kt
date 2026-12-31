package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.Rivalry
import com.mtgscanner.app.data.Winner

private const val FEW_DECKS = 5

/** How the user does against a friend, and the games it's from. */
@Composable
internal fun RivalryContent(name: String, rivalry: Rivalry?, library: LibraryViewModel) {
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    when {
        rivalry == null -> Loading()
        rivalry.games == 0 -> EmptyState(
            "No games yet", "Games you play with $name and save at the end will count here. If $name doesn't join on their own phone, give their seat the name $name.",
        )
        else -> LazyColumn(Modifier.readable(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val card = Modifier.padding(horizontal = 16.dp)
            item(key = "score") { Score(name, rivalry, card) }
            stats(rivalry).let { rows ->
                if (rows.isNotEmpty()) item(key = "stats") {
                    Section("Head to head", card) {
                        Row(Modifier.fillMaxWidth()) {
                            Text("", Modifier.weight(2f))
                            listOf("You", name).forEach { Heading(it, Modifier.weight(1f)) }
                        }
                        rows.forEach { (label, mine, theirs) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(label, Modifier.weight(2f))
                                listOf(mine to theirs, theirs to mine).forEach { (value, other) ->
                                    Text("$value", Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = if (value > other) FontWeight.Bold else null)
                                }
                            }
                        }
                    }
                }
            }
            if (rivalry.myDecks.isNotEmpty()) item(key = "my decks") { Decks("Your decks against $name", rivalry.myDecks, card) }
            if (rivalry.theirDecks.isNotEmpty()) item(key = "their decks") { Decks("$name's decks against you", rivalry.theirDecks, card) }
            item(key = "games") { Text("Games together", card.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium) }
            items(rivalry.meetings, key = { it.game.at }) { meeting -> GameLine(meeting.game) { opened = meeting.game.at } }
        }
    }
    PastGameSheet(rivalry?.meetings?.find { it.game.at == opened }?.game, library) { opened = null }
}

private fun stats(rivalry: Rivalry): List<Triple<String, Int, Int>> = listOf(
    Triple("Finished higher", rivalry.meetings.count { it.ahead == true }, rivalry.meetings.count { it.ahead == false }),
    Triple("Commander damage", rivalry.meetings.sumOf { it.dealt }, rivalry.meetings.sumOf { it.taken }),
).filter { it.second + it.third > 0 }

@Composable
private fun Heading(text: String, modifier: Modifier) = Text(
    text, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Score(name: String, rivalry: Rivalry, modifier: Modifier) = Section(modifier = modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val (won, lost) = rivalry.won to rivalry.lost
    Text(
        when {
            won + lost == 0 -> "Neither of you has won yet"
            won > lost -> "You're ${won - lost} ahead"
            lost > won -> "$name is ${lost - won} ahead"
            else -> "You're level"
        },
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
    )
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "You won $won and $name won $lost of ${gameCount(rivalry.games)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf("You" to won, name to lost).forEach { (who, wins) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$wins", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                Text(who, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Column(Modifier.padding(vertical = 8.dp)) { Versus(won, lost, rivalry.games) }
    Text(
        listOfNotNull(
            gameCount(rivalry.games),
            rivalry.count(Winner.OTHER).takeIf { it > 0 }?.let { "$it won by someone else" },
            rivalry.count(Winner.NOBODY).takeIf { it > 0 }?.let { "$it drawn" },
            rivalry.count(null).takeIf { it > 0 }?.let { "$it without a known winner" },
        ).joinToString(" · "),
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = quiet, textAlign = TextAlign.Center,
    )
    rivalry.streak?.takeIf { it.second > 1 }?.let { (who, games) ->
        Text(
            "${if (who == Winner.ME) "You" else name} won the last $games between you", Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Decks(title: String, decks: List<Pair<String, GameRecord>>, modifier: Modifier) = Section(title, modifier) {
    decks.take(FEW_DECKS).forEach { (deck, record) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            WinRing(record, 44)
            Column(Modifier.weight(1f)) {
                Text(deck, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(gameCount(record.games), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(record.short, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
