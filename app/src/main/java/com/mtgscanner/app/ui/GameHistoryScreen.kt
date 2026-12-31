package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.HistoryGame
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every game that was ended with the life counter, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameHistoryScreen(library: LibraryViewModel, onBack: () -> Unit) {
    val games by library.gameHistory.collectAsStateWithLifecycle(null)
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("Game history") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val all = games
            when {
                all == null -> Loading()
                all.isEmpty() -> EmptyState("No games yet", "Games you end and save on the Game tab will appear here.")
                else -> WideList {
                    item(span = { GridItemSpan(maxLineSpan) }) { Summary(all) }
                    items(all, key = { it.at }) { game -> GameLine(game) { opened = game.at } }
                }
            }
        }
    }
    PastGameSheet(games?.find { it.at == opened }, library) { opened = null }
}

/** A game from the history, if one is opened. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PastGameSheet(game: HistoryGame?, library: LibraryViewModel, onClose: () -> Unit) {
    var removing by remember { mutableStateOf<Long?>(null) }
    if (game != null) {
        ModalBottomSheet(onDismissRequest = onClose) { PastGameContent(game, onRemove = { removing = game.at }) }
    }
    removing?.let { at ->
        ConfirmDialog(
            title = "Remove this game?", body = "It also comes off the records of its players and decks.",
            confirmLabel = "Remove", onConfirm = { library.deleteGame(at); removing = null; onClose() }, onDismiss = { removing = null },
        )
    }
}

@Composable
private fun Summary(games: List<HistoryGame>) = Section(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
    val mine = games.mapNotNull { it.result }
    val record = GameRecord(mine.count { it == GameResult.WIN }, mine.count { it == GameResult.LOSS }, mine.count { it == GameResult.DRAW })
    val lengths = games.mapNotNull { it.over?.minutes }
    Row(Modifier.fillMaxWidth()) {
        listOfNotNull(
            "${games.size}" to if (games.size == 1) "game" else "games",
            if (record.games > 0) record.short to "your record" else null,
            if (lengths.isNotEmpty()) duration(lengths.average().toInt()) to "on average" else null,
        ).forEach { (value, label) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

private fun HistoryGame.title(): String = when {
    over == null -> when (result) { GameResult.WIN -> "You won"; GameResult.LOSS -> "You lost"; GameResult.DRAW -> "Draw"; null -> "Several of your decks" }
    over.winner == null -> "Draw"
    over.winner == me -> "You won"
    else -> "${over.game.seats[over.winner].name} won"
}

private fun HistoryGame.who(): String =
    if (over != null) over.game.seats.mapIndexed { i, s -> (if (i == me) "You" else s.name) + s.deckName?.let { " ($it)" }.orEmpty() }.joinToString()
    else results.joinToString("\n") { r ->
        (if (results.size > 1) "${r.result.label}: " else "") + listOfNotNull(r.deckName?.let { "with $it" }, "against ${r.opponents}").joinToString(" ").replaceFirstChar(Char::uppercase)
    }

@Composable
internal fun GameLine(game: HistoryGame, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val (letter, shade) = when (game.result) {
        GameResult.WIN -> "W" to Color(0xFF2E7D4F)
        GameResult.LOSS -> "L" to Color(0xFFB3403A)
        GameResult.DRAW -> "D" to Color(0xFF6B7280)
        null -> "–" to Color(0xFF6B7280)
    }
    Box(Modifier.size(36.dp).background(shade, CircleShape), contentAlignment = Alignment.Center) {
        Text(letter, color = Color.White, fontWeight = FontWeight.Bold)
    }
    Column(Modifier.weight(1f)) {
        Text(game.title(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(game.who(), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(dateFormat.format(Date(game.at)), game.over?.let { duration(it.minutes) }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = quiet,
        )
    }
}

@Composable
internal fun PastGameContent(game: HistoryGame, onRemove: () -> Unit) = Column(
    Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column {
        Text(game.over?.title(game.me) ?: game.title(), style = MaterialTheme.typography.headlineSmall)
        Text(SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK).format(Date(game.at)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Box(Modifier.weight(1f, fill = false)) {
        if (game.over != null) GameOverContent(game.over, game.me)
        else Text(game.who() + "\n\nOnly the result of this game was kept.", style = MaterialTheme.typography.bodyLarge)
    }
    TextButton(onClick = onRemove, Modifier.align(Alignment.End)) { Text("Remove") }
}
