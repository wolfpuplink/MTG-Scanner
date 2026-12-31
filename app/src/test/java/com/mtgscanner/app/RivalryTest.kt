package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.GameResult.DRAW
import com.mtgscanner.app.data.GameResult.LOSS
import com.mtgscanner.app.data.GameResult.WIN
import com.mtgscanner.app.data.HistoryGame
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Rivalry
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.Winner
import com.mtgscanner.app.data.db.PlayedGame
import com.mtgscanner.app.data.gameHistory
import com.mtgscanner.app.data.rivalry
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.RivalryContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RivalryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // ---------- Results from before whole games were kept ----------

    private val players = mapOf(1L to "ann", 2L to "Dee")
    private fun result(at: Long, result: GameResult, opponents: String, player: Long? = null) =
        PlayedGame(deckId = 1, playerId = player, deckName = "Elves", playedAt = at, result = result, opponents = opponents)
    private fun old(friend: String, vararg results: PlayedGame) = rivalry("bo", friend, "Ann", gameHistory(emptyList(), results.toList()), players)

    @Test fun `each game counts once, with the user's own result`() {
        val r = old(
            "Bo",
            result(1, WIN, "Bo (Burn), Cy"),
            // Dee is a saved player on the same phone.
            result(2, WIN, "Ann, Bo", player = 2), result(2, LOSS, "Dee, Bo (Burn)", player = 1),
            result(3, DRAW, "Cy, Bo"),
            // Two decks, and nothing to say whose is the user's.
            result(4, WIN, "Bo, Player 3"), result(4, LOSS, "Bo, Player 1"),
            result(5, LOSS, "Bo (Krenko, Mob Boss)"),
        )
        assertEquals(5 to GameRecord(1, 2, 1), r.games to r.record)
        assertEquals("who won is only certain between two", listOf(Winner.THEM, null, Winner.NOBODY, null, Winner.ME), r.meetings.map { it.winner })
        assertEquals(listOf("Krenko, Mob Boss" to GameRecord(1, 0, 0), "Burn" to GameRecord(0, 1, 0)), r.theirDecks)
        assertEquals(listOf("Elves" to GameRecord(1, 2, 1)), r.myDecks)
    }

    @Test fun `only the friend's own name counts`() {
        assertEquals(0, old("Bo", result(1, WIN, "Bob, Jumbo (Bo)"), result(2, WIN, "Rob Bo"), result(3, WIN, "")).games)
        assertEquals(listOf("Elves" to GameRecord(0, 1, 0)), old("A.J. (x)", result(1, WIN, "A.J. (x) (Elves)")).theirDecks)
    }

    // ---------- Whole games ----------

    private val ann = Seat("Ann", deckName = "Elves")
    private val bo = Seat("Bo", deckName = "Scorpion God", friendId = "bo")
    private fun game(at: Long, winner: Int?, vararg seats: Seat, me: Int? = 0, change: LifeGame.() -> LifeGame = { this }) =
        HistoryGame(at, LifeGame.newGame(seats.toList(), 40, 1).change().finish(winner, at).last!!, me)

    private val history = listOf(
        game(9, 0, ann, bo) { changeDamage(1, 0, 0, 21).changeDamage(0, 1, 0, 6) },
        // Cy wins, after Ann went out first and Bo second.
        game(8, 2, ann.copy(deckName = "Krenko"), bo, Seat("Cy")) { changeLife(0, -40).changeLife(1, -40) },
        game(7, 0, ann, bo.copy(deckName = "Burn")),
        // On this phone, by name.
        game(6, 1, ann, Seat("bo ")),
        game(5, null, ann, bo),
        // Someone else called Bo, a game the user only counted, and one without Bo.
        game(4, 1, ann, Seat("Bo", friendId = "other")), game(3, 1, ann, bo, me = null), game(2, 1, ann, Seat("Cy")),
    )

    @Test fun `whole games tell who won, who came ahead and what was dealt`() {
        val r = rivalry("bo", "Bo", "Ann", history, emptyMap())
        assertEquals(listOf(Winner.ME, Winner.OTHER, Winner.ME, Winner.THEM, Winner.NOBODY), r.meetings.map { it.winner })
        assertEquals(listOf(true, false, true, false, null), r.meetings.map { it.ahead })
        assertEquals(listOf(2, 1, GameRecord(2, 2, 1), Winner.ME to 2), listOf(r.won, r.lost, r.record, r.streak))
        assertEquals(21 to 6, r.meetings.first().let { it.dealt to it.taken })
        assertEquals(listOf("Elves" to GameRecord(2, 1, 1), "Krenko" to GameRecord(0, 1, 0)), r.myDecks)
        assertEquals("a loss to Cy isn't a win for either", listOf("Scorpion God" to GameRecord(0, 2, 1), "Burn" to GameRecord(0, 1, 0)), r.theirDecks)
    }

    @Test fun `the page shows the score, and what it's from`() {
        var rivalry by mutableStateOf(Rivalry("Bo", emptyList()))
        val library = LibraryViewModel(compose.activity.application)
        compose.setContent { AppTheme { Surface { RivalryContent("Bo", rivalry, library) } } }
        compose.onNodeWithText("No games yet").assertExists()
        val day = 24 * 3600_000L
        val dated = history.map { it.copy(at = 1_767_000_000_000 - (9 - it.at) * day, over = it.over!!.copy(began = 0, ended = it.at * 9 * 60_000)) }
        compose.runOnIdle { rivalry = rivalry("bo", "Bo", "Ann", dated, emptyMap()) }
        compose.onNodeWithText("You're 1 ahead").assertExists()
        compose.onNodeWithContentDescription("You won 2 and Bo won 1 of 5 games").assertExists()
        compose.onNodeWithText("5 games · 1 won by someone else · 1 drawn").assertExists()
        compose.onNodeWithText("You won the last 2 between you").assertExists()
        shot("rivalry")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("You (Elves), Bo (Burn)"))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Draw"))
        shot("rivalry-games")
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
