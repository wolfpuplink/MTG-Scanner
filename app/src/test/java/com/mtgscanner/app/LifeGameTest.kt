package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.ui.EndGameContent
import com.mtgscanner.app.ui.GameBoard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LifeGameTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun game(players: Int = 4, partners: Boolean = false) =
        LifeGame.newGame(List(players) { Seat("P${it + 1}", partners = partners && it == 1) }, 40, 1)

    @Test fun `commander damage costs life and is counted per commander`() {
        var g = game(partners = true).changeDamage(0, 1, 0, 15).changeDamage(0, 1, 1, 15).changeLife(0, 20)
        assertEquals(listOf(30, 15, 15), g.players[0].let { listOf(it.life, it.damageFrom(1, 0), it.damageFrom(1, 1)) })
        assertEquals("two commanders don't add up", null, g.players[0].outBecause)
        g = g.changeDamage(0, 1, 0, 6)
        assertEquals("Commander damage", g.players[0].outBecause)
        g = g.changeDamage(0, 1, 0, -30)
        assertEquals("only what was dealt comes back", 45, g.players[0].life)
        assertEquals(null, g.players[0].outBecause)
    }

    @Test fun `other counters, and being out`() {
        val g = game(6).changePoison(5, 10).changePoison(4, -1).changeExperience(3, 2).changeCasts(2, 0, 2)
            .changeLife(1, -40).setLeft(0, true)
        assertEquals(listOf("Out", "No life left", null, null, null, "Poisoned"), g.players.map { it.outBecause })
        assertEquals(listOf(0, 2, 4), listOf(g.players[4].poison, g.players[3].experience, commanderTax(g.players[2].casts[0])))
        assertEquals(null, g.lastStanding)
        assertEquals(2, g.setLeft(3, true).setLeft(4, true).lastStanding)
        assertTrue(g.started)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        val fresh = g.reset(9)
        assertFalse(fresh.started)
        assertEquals(List(6) { 40 } to g.seats, fresh.players.map { it.life } to fresh.seats)
    }

    @Test fun `results go on the record of each deck`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        val elves = repo.createDeck("Elves")
        val burn = repo.createDeck("Burn")
        val gone = repo.createDeck("Gone")
        val g = LifeGame.newGame(listOf(Seat("Me", elves, "Elves"), Seat("Ann", burn, "Burn"), Seat("Bo"), Seat("Cy", gone, "Gone")), 40, 1)
        repo.deleteDeck(gone)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        repo.addResults(g.outcomes(winner = 0))
        repo.addResults(g.outcomes(winner = 2))
        repo.addResults(g.outcomes(winner = null))
        suspend fun records() = repo.decks.first().associate { it.name to it.record }
        assertEquals(mapOf("Elves" to GameRecord(1, 1, 1), "Burn" to GameRecord(0, 2, 1)), records())
        assertEquals("1–1–1" to 33, records().getValue("Elves").let { it.short to it.winRate })
        assertEquals("Ann (Burn), Bo, Cy (Gone)", repo.observeResults(elves).first().first().opponents)
        repo.deleteResult(repo.observeResults(burn).first().first().id)
        assertEquals(GameRecord(0, 2, 0), records()["Burn"])
        repo.deleteDeck(elves)
        assertEquals(0, repo.observeResults(elves).first().size)
        db.close()
    }

    @Test fun `players have records of their own, which outlive decks`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        val elves = repo.createDeck("Elves")
        val ann = repo.createPlayer(" Ann ", 3)
        val bo = repo.createPlayer("Bo", 1)
        val g = LifeGame.newGame(listOf(Seat("Ann", elves, "Elves", playerId = ann, colour = 3), Seat("Bo", playerId = bo), Seat("Cy")), 40, 1)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        repo.addResults(g.outcomes(winner = 0))
        repo.addResults(g.outcomes(winner = 1))
        suspend fun records() = repo.players.first().associate { it.name to it.record }
        assertEquals(mapOf("Ann" to GameRecord(1, 1, 0), "Bo" to GameRecord(1, 1, 0)), records())

        repo.deletePlayer(bo)
        assertEquals("only Bo's own games go", 2, repo.observeResults(elves).first().size)
        assertEquals(0, repo.observePlayerGames(bo).first().size)
        repo.deleteDeck(elves)
        assertEquals(listOf("Elves", "Elves"), repo.observePlayerGames(ann).first().map { it.deckName })
        assertEquals(GameRecord(1, 1, 0), records()["Ann"])
        repo.deletePlayer(ann)
        db.query("SELECT COUNT(*) FROM played_games", null).use { it.moveToFirst(); assertEquals("nothing left behind", 0, it.getInt(0)) }
        db.close()
    }

    @Test fun `players keep their colour where they can`() {
        fun colours(vararg own: Int?) = seatColours(own.map { Seat("x", colour = it) })
        assertEquals(listOf(0, 1, 2), colours(null, null, null))
        assertEquals(listOf(1, 0, 2, 3), colours(null, 0, null, 0))
        assertEquals(listOf(5, 0, 1, 2, 3, 4), colours(5, 5, 5, 5, 5, 5))
    }

    @Test fun `every layout counts for the player touched`() {
        var g by mutableStateOf(game(2))
        compose.setContent { GameBoard(g, { g = g.it() }, {}, {}, {}) }
        for (players in 2..6) {
            compose.runOnIdle { g = game(players).copy(startedAt = players.toLong()) }
            for (seat in 0 until players) {
                compose.onNodeWithContentDescription("P${seat + 1}, lose life").performClick()
                compose.onNodeWithContentDescription("P${seat + 1}, gain life").performTouchInput { longClick() }
            }
            compose.runOnIdle { assertEquals("$players players", List(players) { 49 }, g.players.map { it.life }) }
        }
        val left = compose.onNodeWithContentDescription("P1, lose life").getBoundsInRoot()
        assertTrue("a side panel is turned, so its halves are wide", left.right - left.left > left.bottom - left.top)

        compose.runOnIdle { g = game(2) }
        compose.onNodeWithContentDescription("P2, 40 life", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun `ending needs a winner, and offers the last player in`() {
        val decks = game(2).withSeats(listOf(Seat("A", 1, "Elves"), Seat("B")))
        var g by mutableStateOf(decks)
        val saved = mutableListOf<Int?>()
        var resets = 0
        compose.setContent { androidx.compose.runtime.key(g) { EndGameContent(g, { saved += it }, { resets++ }) } }
        compose.onNodeWithText("Save result and reset").performClick()
        compose.onNodeWithText("It was a draw").performClick()
        compose.onNodeWithText("Save result and reset").performClick()
        compose.runOnIdle { g = decks.changeLife(0, -40) }
        compose.onNodeWithText("Save result and reset").performScrollTo().performClick()
        compose.onNodeWithText("Reset without saving").performClick()
        compose.runOnIdle { assertEquals(listOf(null, 1) to 1, saved to resets) }
    }
}
