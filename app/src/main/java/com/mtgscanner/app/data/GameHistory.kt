package com.mtgscanner.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mtgscanner.app.data.db.PlayedGame
import org.json.JSONObject

/** A whole game that's over, besides the results it gave each deck and player. */
@Entity(tableName = "past_games")
data class PastGame(
    /** No phone ends two games at once, and it's the same on every phone that was in it. */
    @PrimaryKey val endedAt: Long,
    /** The user's seat, or null if they only kept count. */
    val me: Int?,
    /** A [FinishedGame]. */
    val game: String,
) {
    companion object {
        fun of(over: FinishedGame, me: Int?): PastGame {
            // The numbers of decks and players differ between phones, so their names have to do.
            val game = over.game.withSeats(over.game.seats.map { it.copy(deckId = null, playerId = null, friendDeck = null) })
            return PastGame(over.ended, me, over.copy(game = game, seen = emptyMap(), skipped = false, stopped = false).toJson().toString())
        }
    }
}

/** A line in the history. Of games from before it was kept, and of those only a friend's phone saw end, there are just [results]. */
data class HistoryGame(val at: Long, val over: FinishedGame? = null, val me: Int? = null, val results: List<PlayedGame> = emptyList()) {
    /** How it went for the user, if that's known. */
    val result: GameResult? get() = when {
        over == null -> results.singleOrNull()?.result
        over.winner == null -> GameResult.DRAW.takeIf { me != null }
        me == null -> null
        else -> if (over.winner == me) GameResult.WIN else GameResult.LOSS
    }
}

/** Results come from friends' phones too, whose clocks can be a little off. */
const val SAME_GAME_MS = 60_000L

/** All games, newest first. */
fun gameHistory(past: List<PastGame>, results: List<PlayedGame>): List<HistoryGame> {
    // One that can't be read is no reason to hide the others.
    val whole = past.mapNotNull { p -> runCatching { FinishedGame.fromJson(JSONObject(p.game)) }.getOrNull()?.let { HistoryGame(p.endedAt, it, p.me) } }
    val times = whole.map { it.at }.sorted()
    fun known(at: Long): Boolean {
        val i = times.binarySearch(at - SAME_GAME_MS).let { if (it < 0) -it - 1 else it }
        return i < times.size && times[i] <= at + SAME_GAME_MS
    }
    val rest = results.filter { !known(it.playedAt) }.groupBy { it.playedAt }.map { (at, all) -> HistoryGame(at, results = all) }
    return (whole + rest).sortedByDescending { it.at }
}
