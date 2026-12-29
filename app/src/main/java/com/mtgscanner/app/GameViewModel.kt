package com.mtgscanner.app

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.GameCards
import com.mtgscanner.app.data.GameLog
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.LogEntry
import com.mtgscanner.app.data.Seat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The life counter. The game is stored after every change, so closing the app doesn't lose it. */
class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as MtgApp).repository
    private val friends = (app as MtgApp).account.friends
    private val prefs = app.getSharedPreferences("game", Context.MODE_PRIVATE)

    private val _game = MutableStateFlow(
        // A game that can't be read is no reason to keep the app from opening.
        prefs.getString("game", null)?.let { runCatching { LifeGame.fromJson(it).settled() }.getOrNull() }
    )
    /** The user's own game. A friend's game that they joined is in [SharedGame]. */
    val game = _game.asStateFlow()

    val cards: GameCards get() = repo.scryfall

    private val _log = MutableStateFlow(
        prefs.getString("log", null)?.let { runCatching { GameLog.fromJson(it) }.getOrNull() } ?: GameLog()
    )
    /** Of the game on the screen, the user's own or a friend's. */
    val log = _log.asStateFlow()

    fun seen(game: LifeGame) = setLog(_log.value.seen(game, System.currentTimeMillis()))

    /** Call before the game itself changes. */
    fun undone(entry: LogEntry) = setLog(_log.value.undone(entry))

    private fun setLog(log: GameLog) {
        if (log == _log.value) return
        _log.value = log
        prefs.edit { putString("log", log.toJson()) }
    }

    init {
        // What friends count on their phones.
        viewModelScope.launch {
            friends.game.state.collect { s -> if (s?.mine == true && s.game != null && s.game != _game.value) set(s.game) }
        }
    }

    private fun set(game: LifeGame) {
        _game.value = game
        prefs.edit { putString("game", game.toJson()) }
        seen(game)
    }

    fun change(edit: LifeGame.() -> LifeGame) {
        val shared = friends.game
        if (shared.state.value?.mine == true) {
            shared.change(edit)
            shared.state.value?.game?.let(::set)
        } else _game.value?.let { set(it.edit()) }
    }

    fun start(seats: List<Seat>, startingLife: Int) {
        set(LifeGame.newGame(seats, startingLife, System.currentTimeMillis()).placedLike(_game.value))
        friends.startGame(_game.value!!)
    }

    /** New names and decks, and perhaps friends who joined later, for the game that's going on. */
    fun changeSeats(seats: List<Seat>) {
        change { withSeats(seats) }
        _game.value?.let(friends::startGame)
    }

    /** Whether friends follow this game on their own phones. */
    fun withFriends(game: LifeGame) = friends.game.state.value?.mine == true && game.seats.any { it.friendId != null }

    fun reset() = change { reset(System.currentTimeMillis()) }

    /** Adds the result to the record of every deck that played, then starts over. No [winner] means a draw. */
    fun finish(winner: Int?, countFor: CountFor? = null) {
        val game = _game.value ?: return
        if (countFor != null) friends.groups.count(countFor, game, winner)
        val outcomes = game.outcomes(winner)
        friends.sendResults(game.friendOutcomes(winner))
        // Everyone who plays from their own phone gets to see how it ended.
        if (withFriends(game)) change { finish(winner, System.currentTimeMillis()) } else reset()
        viewModelScope.launch { repo.addResults(outcomes) }
    }
}
