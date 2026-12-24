package com.mtgscanner.app

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.LifeGame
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
        prefs.getString("game", null)?.let { runCatching { LifeGame.fromJson(it) }.getOrNull() }
    )
    val game = _game.asStateFlow()

    private fun set(game: LifeGame) {
        _game.value = game
        prefs.edit { putString("game", game.toJson()) }
    }

    fun change(edit: LifeGame.() -> LifeGame) { _game.value?.let { set(it.edit()) } }

    fun start(seats: List<Seat>, startingLife: Int) = set(LifeGame.newGame(seats, startingLife, System.currentTimeMillis()))

    fun reset() = change { reset(System.currentTimeMillis()) }

    /** Adds the result to the record of every deck that played, then starts over. No [winner] means a draw. */
    fun finish(winner: Int?) {
        val game = _game.value ?: return
        val outcomes = game.outcomes(winner)
        friends.sendResults(game.friendOutcomes(winner))
        reset()
        viewModelScope.launch { repo.addResults(outcomes) }
    }
}
