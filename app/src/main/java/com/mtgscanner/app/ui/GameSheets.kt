package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.filled.Group
import com.mtgscanner.app.data.db.PlayerSummary
import com.mtgscanner.app.data.seatColours
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.MAX_PLAYERS
import com.mtgscanner.app.data.MIN_PLAYERS
import com.mtgscanner.app.data.STARTING_LIFE
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.db.PlayedGame
import com.mtgscanner.app.data.db.DeckSummary
import kotlinx.coroutines.launch
import java.util.Date

/** Who plays, with which deck. Names and decks can change during a game; anything else starts a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GameSetup(
    game: LifeGame?,
    decks: List<DeckSummary>,
    players: List<PlayerSummary>,
    deckId: Long?,
    hasTwoCommanders: suspend (deckId: Long) -> Boolean,
    savePlayer: suspend (name: String, colour: Int) -> Long,
    /** Null when there's nowhere to go back to. */
    onBack: (() -> Unit)?,
    onKeep: (List<Seat>) -> Unit,
    onStart: (List<Seat>, startingLife: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val inProgress = game?.started == true
    var count by remember { mutableIntStateOf(game?.players?.size ?: 4) }
    var life by remember {
        val format = decks.find { it.id == deckId }?.let { DeckFormat.of(it.format) }
        mutableIntStateOf(
            when {
                format == null || inProgress -> game?.startingLife ?: 40
                format == DeckFormat.COMMANDER -> 40
                format.hasCommander -> 25
                else -> 20
            }
        )
    }
    // All six are kept, so trying fewer players doesn't lose any names.
    var seats by remember {
        mutableStateOf(List(MAX_PLAYERS) { i ->
            val seat = game?.seats?.getOrNull(i) ?: Seat("Player ${i + 1}")
            // Decks and players may have been changed or deleted since the last game.
            val deck = decks.find { it.id == seat.deckId }
            seat.copy(deckId = deck?.id, deckName = deck?.name).with(players.find { it.id == seat.playerId })
        })
    }
    fun edit(i: Int, change: (Seat) -> Seat) { seats = seats.mapIndexed { n, s -> if (n == i) change(s) else s } }
    fun pick(i: Int, deck: DeckSummary?) {
        edit(i) { it.copy(deckId = deck?.id, deckName = deck?.name, partners = false) }
        if (deck != null) scope.launch {
            val two = hasTwoCommanders(deck.id)
            if (seats[i].deckId == deck.id) edit(i) { it.copy(partners = two) }
        }
    }
    LaunchedEffect(Unit) {
        if (deckId != null && seats.take(count).none { it.deckId == deckId }) pick(0, decks.find { it.id == deckId })
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Life counter") }, navigationIcon = { if (onBack != null) BackButton(onBack) else MenuButton() }) },
        bottomBar = {
            val restarts = !inProgress || count != game!!.players.size || life != game.startingLife
            val used = seats.take(count)
            val playing = used.mapIndexed { i, s ->
                val typed = s.copy(name = s.name.trim().ifEmpty { "Player ${i + 1}" })
                // Typing a saved player's name is as good as picking them.
                val saved = players.find { p -> p.name.equals(typed.name, ignoreCase = true) && used.none { it.playerId == p.id } }
                if (s.playerId == null && used.count { it.name.trim().equals(typed.name, ignoreCase = true) } == 1) typed.with(saved) else typed
            }
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (inProgress && restarts) Text(
                    "This replaces the game in progress.", color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Button(
                    onClick = { if (restarts) onStart(playing, life) else onKeep(playing) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (!inProgress) "Start game" else if (restarts) "Start new game" else "Save and carry on") }
            }
        },
    ) { padding ->
        Column(
            // The keyboard covers the button at the bottom, so its room mustn't be left clear as well.
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Players", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (MIN_PLAYERS..MAX_PLAYERS).forEach { n -> FilterChip(count == n, onClick = { count = n }, label = { Text("$n") }) }
            }
            Text("Starting life", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                STARTING_LIFE.forEach { n -> FilterChip(life == n, onClick = { life = n }, label = { Text("$n") }) }
            }
            Text(
                "Results go on the record of the saved players and decks you choose.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val colours = seatColours(seats.take(count))
            repeat(count) { i ->
                val seat = seats[i]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(20.dp).background(SeatColors[colours[i]], CircleShape))
                    Column(Modifier.weight(1f).padding(bottom = 8.dp)) {
                        OutlinedTextField(
                            seat.name, { name -> edit(i) { it.copy(name = name.take(MAX_NAME)) } }, singleLine = true,
                            readOnly = seat.playerId != null, label = { Text(if (seat.playerId != null) "Saved player" else "Name") },
                            trailingIcon = {
                                PlayerPicker(
                                    seat, players, seated = seats.take(count).mapNotNull { it.playerId },
                                    onPick = { p -> edit(i) { if (p == null) it.with(null).copy(name = "") else it.with(p) } },
                                    onSave = {
                                        val name = seat.name.trim()
                                        scope.launch {
                                            val id = savePlayer(name, colours[i])
                                            edit(i) { it.copy(name = name, playerId = id, colour = colours[i]) }
                                        }
                                    },
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val taken = seats.take(count).filterIndexed { n, _ -> n != i }.mapNotNull { it.deckId }
                            DeckPicker(seat.deckName, decks.filter { it.id !in taken }, Modifier.weight(1f, fill = false)) { pick(i, it) }
                            FilterChip(
                                seat.partners, onClick = { edit(i) { it.copy(partners = !it.partners) } },
                                label = { Text("Two commanders") },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Seats a saved player, or with null makes the seat a guest's. */
private fun Seat.with(player: PlayerSummary?) =
    if (player == null) copy(playerId = null, colour = null) else copy(name = player.name, playerId = player.id, colour = player.colour)

private val UNNAMED = Regex("""(Player \d)?""")

@Composable
private fun PlayerPicker(
    seat: Seat, players: List<PlayerSummary>, seated: List<Long>, onPick: (PlayerSummary?) -> Unit, onSave: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Group, contentDescription = "Choose a saved player for ${seat.name}") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            players.filter { it.id !in seated }.forEach { p ->
                DropdownMenuItem(
                    leadingIcon = { Avatar(p.name, p.colour, 28.dp) }, text = { Text(p.name) },
                    onClick = { open = false; onPick(p) },
                )
            }
            val name = seat.name.trim()
            when {
                seat.playerId != null -> DropdownMenuItem(text = { Text("Someone else") }, onClick = { open = false; onPick(null) })
                name.matches(UNNAMED) -> DropdownMenuItem(
                    text = { Text("Type a name to save a new player") }, onClick = {}, enabled = false,
                )
                players.none { it.name.equals(name, ignoreCase = true) } ->
                    DropdownMenuItem(text = { Text("Save “$name” as a player") }, onClick = { open = false; onSave() })
            }
        }
    }
}

@Composable
private fun DeckPicker(name: String?, decks: List<DeckSummary>, modifier: Modifier, onPick: (DeckSummary?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FilterChip(name != null, onClick = { open = true }, label = { Text(name ?: "No deck", maxLines = 1, overflow = TextOverflow.Ellipsis) })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("No deck") }, onClick = { open = false; onPick(null) })
            decks.forEach { deck ->
                DropdownMenuItem(text = { Text(deck.name) }, onClick = { open = false; onPick(deck) })
            }
        }
    }
}

private const val DRAW = -1

@Composable
internal fun EndGameContent(game: LifeGame, onSave: (winner: Int?) -> Unit, onReset: () -> Unit) {
    var choice by remember { mutableStateOf(game.lastStanding) }
    val recorded = game.seats.flatMap { listOfNotNull(it.name.takeIf { _ -> it.playerId != null }, it.deckName) }
    Column(
        Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Text("Who won?", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (recorded.isEmpty()) "Nobody is a saved player or using one of your decks, so there's no record to add this to."
            else "Goes on the record of ${recorded.joinToString()}.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        if (recorded.isNotEmpty()) {
            (game.players.indices + DRAW).forEach { i ->
                Row(
                    Modifier.fillMaxWidth().selectable(choice == i, role = Role.RadioButton) { choice = i }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(choice == i, onClick = null)
                    if (i == DRAW) Text("It was a draw")
                    else Text(game.seats[i].name + game.seats[i].deckName?.let { " · $it" }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Button(
                onClick = { onSave(choice?.takeIf { it != DRAW }) }, enabled = choice != null, modifier = Modifier.fillMaxWidth(),
            ) { Text("Save result and reset") }
        }
        OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
            Text(if (recorded.isEmpty()) "Reset" else "Reset without saving")
        }
    }
}

internal fun List<PlayedGame>.record() = GameRecord(
    count { it.result == GameResult.WIN }, count { it.result == GameResult.LOSS }, count { it.result == GameResult.DRAW },
)

/** A deck's games, newest first. */
@Composable
internal fun RecordContent(results: List<PlayedGame>, onAdd: (GameResult) -> Unit, onDelete: (Long) -> Unit) {
    LazyColumn(Modifier.navigationBarsPadding()) {
        item { RecordSummary(results.record(), onAdd) }
        gameRows(results, showDeck = false, onDelete)
    }
}

@Composable
internal fun RecordSummary(record: GameRecord, onAdd: (GameResult) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (record.games == 0) "No games yet" else "${record.wins} won, ${record.losses} lost" +
                if (record.draws > 0) ", ${record.draws} drawn" else "",
            style = MaterialTheme.typography.headlineSmall,
        )
        if (record.games > 0) {
            Text("${record.winRate}% wins")
            FoilProgress(record.wins.toFloat() / record.games)
        }
        Text(
            "Games played with the life counter are added when you end them. Add others here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GameResult.entries.forEach {
                OutlinedButton(onClick = { onAdd(it) }, modifier = Modifier.weight(1f)) { Text("Add ${it.label.lowercase()}", maxLines = 1) }
            }
        }
    }
}

internal fun LazyListScope.gameRows(results: List<PlayedGame>, showDeck: Boolean, onDelete: (Long) -> Unit) =
    items(results, key = { it.id }) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${it.result.label} · ${dateFormat.format(Date(it.playedAt))}", style = MaterialTheme.typography.titleMedium)
                val detail = listOfNotNull(
                    it.deckName?.takeIf { showDeck }?.let { deck -> "With $deck" },
                    it.opponents.ifEmpty { null }?.let { others -> "Against $others" },
                )
                if (detail.isNotEmpty()) Text(
                    detail.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onDelete(it.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove this game") }
        }
    }
