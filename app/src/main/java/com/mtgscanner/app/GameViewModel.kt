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
import com.mtgscanner.app.data.MIN_PLAYERS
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
            friends.game.state.collect { s ->
                if (s != null) friends.keepGame(s)
                if (s?.mine == true && s.game != null && s.game != _game.value) {
                    set(s.game)
                    if (!s.game.started && s.game.stayed.size < s.game.players.size) next(again = true, s.game.stayed) { withoutGone(System.currentTimeMillis()) }
                }
            }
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

    private val _choosing = MutableStateFlow<Long?>(null)
    /** The start of a game for which it's still to be chosen who plays. */
    val choosing = _choosing.asStateFlow()

    fun carryOn() {
        _choosing.value = null
        if (_game.value?.last?.stopped == true) change { carryOn() }
    }

    /** On to another game. Without enough people [staying] for one, others have to be chosen first. */
    private fun next(again: Boolean, staying: List<Int>, edit: LifeGame.() -> LifeGame) {
        change(edit)
        val new = _game.value ?: return
        if (!again || staying.size < MIN_PLAYERS) _choosing.value = new.startedAt
        // With nobody left to follow it, it's no longer shared.
        if (new.phones.isEmpty()) friends.startGame(new)
    }

    fun start(seats: List<Seat>, startingLife: Int) {
        set(LifeGame.newGame(seats, startingLife, System.currentTimeMillis()).placedLike(_game.value).let { new ->
            // Friends who haven't seen yet how the last one ended still can, without holding up this one.
            val last = _game.value?.takeIf { !it.started }?.last
            if (last == null || new.phones.isEmpty()) new else new.copy(last = last.copy(skipped = true, stopped = false))
        })
        friends.startGame(_game.value!!)
    }

    /** New names and decks, and perhaps friends who joined later, for the game that's going on. */
    fun changeSeats(seats: List<Seat>) {
        change { withSeats(seats) }
        _game.value?.let(friends::startGame)
    }

    /** Whether friends follow this game on their own phones. */
    fun withFriends(game: LifeGame) = friends.game.state.value?.mine == true && game.seats.any { it.friendId != null }

    /** Starts over with the seats in [staying], or first lets the user choose who plays if it isn't [again]. */
    fun reset(again: Boolean = true, staying: List<Int>? = null) {
        val left = staying ?: _game.value?.stayed ?: return
        next(again, left) { reset(System.currentTimeMillis(), left) }
    }

    /** Adds the result to the record of every deck that played, then starts over. No [winner] means a draw. */
    fun finish(winner: Int?, countFor: CountFor? = null, again: Boolean = true, staying: List<Int>? = null) {
        val game = _game.value ?: return
        if (countFor != null) friends.groups.count(countFor, game, winner)
        val now = System.currentTimeMillis()
        val outcomes = game.outcomes(winner)
        friends.sendResults(game.friendOutcomes(winner), now)
        val me = if (countFor?.group != null) countFor.mySeat else friends.groups.mySeat(game)
            ?: game.seats.indices.filter { game.seats[it].friendId == null }.let { here -> here.find { game.seats[it].name == "Me" } ?: here.singleOrNull() }
        // The app may have been left open long before the first turn.
        val first = _log.value.entries.minOfOrNull { it.at }?.takeIf { it - game.startedAt > LATE_MS }
        val over = game.finish(winner, now).last!!.let { if (first == null) it else it.copy(began = maxOf(it.began, first)) }
        // Everyone who plays from their own phone gets to see how it ended.
        val left = staying ?: game.stayed
        if (withFriends(game)) next(again, left) { finish(winner, now, left, stop = !again || left.size < MIN_PLAYERS) } else reset(again, left)
        viewModelScope.launch { repo.keepGame(over, me); repo.addResults(outcomes, now) }
    }

    private companion object {
        const val LATE_MS = 30 * 60_000L
    }
}
