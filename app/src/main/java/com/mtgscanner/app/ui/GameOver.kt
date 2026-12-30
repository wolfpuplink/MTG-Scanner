package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.mtgscanner.app.data.FinishedGame
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.ordinal
import com.mtgscanner.app.data.seatColours

/**
 * Pops up on everyone's phone when a game with friends has ended, until they've seen it. The next game is held back
 * until all of them have. [me] is the account of whoever holds this phone. [hostName] is null on the host's.
 */
@Composable
internal fun GameOver(
    game: LifeGame, me: String, host: String, hostName: String?, onOk: () -> Unit, onBack: () -> Unit,
    /** Only the host can. */
    onSkip: (() -> Unit)? = null,
    onLeave: (() -> Unit)? = null,
) {
    val last = game.last ?: return
    // Seeing it is up to everyone themselves, also when the host doesn't wait for it.
    val mine = last.game.seats.let { all -> if (hostName == null) all.indices.singleOrNull { all[it].friendId == null } else all.indices.find { all[it].friendId == me } }
    val saw = me in last.seen || hostName != null && mine == null
    // On the host's phone that's another page.
    val choosing = last.stopped && hostName != null
    val waiting = game.waitingFor(host)
    // Nor is there anything to wait for without a seat in the next game.
    val playing = if (hostName == null) !last.stopped else game.seats.any { it.friendId == me }
    if (saw && (!playing || waiting.isEmpty() && !choosing)) return
    val still = DialogProperties(dismissOnClickOutside = false)
    if (!saw) AlertDialog(
        onDismissRequest = onBack, properties = still,
        title = { Text(last.title(mine)) },
        text = { GameOverContent(last, mine) },
        confirmButton = { Button(onClick = onOk) { Text("OK") } },
    ) else AlertDialog(
        onDismissRequest = onBack, properties = still,
        title = { Text("Next game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (choosing) "$hostName is choosing who plays next." else "Waiting for ${names(waiting.map { i -> if (i == null) hostName.orEmpty() else game.seats[i].name })} to press OK.")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { if (onSkip != null) TextButton(onClick = onSkip) { Text("Start without waiting") } },
        dismissButton = { if (onLeave != null) TextButton(onClick = onLeave) { Text("Leave game") } },
    )
}

internal fun duration(minutes: Int) = if (minutes < 60) "${minutes.coerceAtLeast(1)} min" else "${minutes / 60} h ${minutes % 60} min"

private fun names(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString() + " and " + all.last()

internal fun FinishedGame.title(mine: Int?) = when {
    winner == null -> "It's a draw"
    winner == mine -> "You won!"
    mine != null -> "You lost"
    else -> "${game.seats[winner].name} won"
}

@Composable
internal fun GameOverContent(last: FinishedGame, mine: Int?) = Column(
    Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val game = last.game
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (last.winner != null && mine != null && last.winner != mine) Text(
        "${game.seats[last.winner].name} won" + game.seats[last.winner].deckName?.let { " with $it" }.orEmpty() + ".",
        style = MaterialTheme.typography.bodyLarge,
    )
    val colours = seatColours(game.seats)
    // The winner first, then whoever held out longest.
    val order = game.seats.indices.sortedWith(compareBy({ it != last.winner }, { game.placeOf(it) ?: 0 }))
    order.forEach { i ->
        val p = game.players[i]
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(14.dp).background(SeatColors[colours[i]], CircleShape))
            Column(Modifier.weight(1f)) {
                Text(if (i == mine) "You" else p.seat.name, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val how = when {
                    i == last.winner -> "Winner"
                    last.winner == null -> null
                    else -> listOfNotNull(game.placeOf(i)?.takeIf { game.players.size > 2 }?.let(::ordinal), p.outBecause?.takeIf { it != "Out" }).joinToString(" · ").ifEmpty { null }
                }
                listOfNotNull(how, p.seat.deckName).joinToString(" · ").ifEmpty { null }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("${p.life} life", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
    HorizontalDivider()
    Stat("Game length", duration(last.minutes))
    fun name(seat: Int) = if (seat == mine) "You" else game.seats[seat].name
    game.seats.indices.maxBy(last::damageBy).let { top -> last.damageBy(top).takeIf { it > 0 }?.let { Stat("Most commander damage", "${name(top)}, $it") } }
    game.players.indices.maxBy { game.players[it].casts.sum() }.let { top ->
        game.players[top].casts.sum().takeIf { it > 0 }?.let { Stat("Most commander casts", "${name(top)}, $it") }
    }
    game.players.indices.maxBy { game.players[it].poison }.let { top -> game.players[top].poison.takeIf { it > 0 }?.let { Stat("Most poison", "${name(top)}, $it") } }
    if (last.wins.sum() > 1) Stat("Wins so far", order.sortedByDescending { last.wins[it] }.joinToString { "${name(it)} ${last.wins[it]}" })
}

@Composable
private fun Stat(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
}
