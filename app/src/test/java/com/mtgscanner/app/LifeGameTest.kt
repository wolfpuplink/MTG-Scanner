package com.mtgscanner.app

import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeLeft
import com.mtgscanner.app.data.ordinal
import com.mtgscanner.app.data.mergeGames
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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

    @Test fun `close to losing, and unable to lose`() {
        fun danger(change: LifeGame.() -> LifeGame) = game().change().players[0].danger
        assertEquals(listOf(null, "Only 5 life left"), listOf(danger { changeLife(0, -34) }, danger { changeLife(0, -35) }))
        assertEquals(listOf(null, "Poison 7/10"), listOf(danger { changePoison(0, 6) }, danger { changePoison(0, 7) }))
        assertEquals(listOf(null, "Commander 16/21"), listOf(danger { changeDamage(0, 1, 0, 15) }, danger { changeDamage(0, 1, 0, 16) }))
        assertEquals("too late", null, danger { changeLife(0, -40) })

        val g = game(2).changeLife(0, -45).changePoison(0, 10).setCantLose(0, true)
        assertEquals(listOf(null, null, "No life left"), g.players[0].let { listOf(it.outBecause, it.danger, it.lethal) })
        assertEquals(null, g.lastStanding)
        assertEquals("the card left play", 1, g.setCantLose(0, false).lastStanding)
        assertEquals("conceding always works", "Out", g.setLeft(0, true).players[0].outBecause)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        assertEquals("from before there was such a thing", g.setCantLose(0, false), LifeGame.fromJson(g.toJson().replace("\"cantLose\":true", "\"x\":1")).settled())
        assertFalse(g.reset(9).players[0].cantLose)
        // Set on one phone while life is counted on another.
        val before = g.setCantLose(0, false)
        val merged = mergeGames(before, g, before.changeLife(0, -1))
        assertEquals(true to -6, merged.players[0].let { it.cantLose to it.life })
    }

    @Test fun `who came where`() {
        fun LifeGame.places() = players.indices.map(::placeOf)
        var g = game(4).changeLife(2, -40)
        assertEquals(listOf(null, null, 4, null), g.places())
        g = g.setLeft(0, true).changeLife(2, -5)
        assertEquals("more of the same changes nothing", listOf(3, null, 4, null), g.places())
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        assertEquals("back in, so the other was first out", listOf(4, null, null, null), g.changeLife(2, 6).places())
        assertEquals("nobody won", listOf(3, 2, 4, 2), g.changePoison(1, 10).changePoison(3, 10).places().let { listOf(it[0], 2, it[2], it[3]) })

        // Two go out at once, each on another phone.
        val before = game(4)
        assertEquals(listOf(3, 3, null, null), mergeGames(before, before.changeLife(0, -40), before.changeLife(1, -40)).places())
        // An older version of the app doesn't pass the order on.
        val old = LifeGame.fromJson(g.toJson().replace("outAt", "x"))
        assertEquals(g.places(), mergeGames(g, g, old).places())
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "22nd"), listOf(1, 2, 3, 4, 11, 22).map(::ordinal))
    }

    @Test fun `can't lose is in the corner and in the tracker`() {
        var g by mutableStateOf(game(2))
        compose.setContent { GameBoard(g, { g = g.it() }, {}, {}, {}) }
        compose.runOnIdle { g = g.changeLife(1, -37) }
        compose.onNodeWithText("Only 3 life left").assertIsDisplayed()
        compose.runOnIdle { g = g.changeLife(1, -3) }
        compose.onNodeWithText("No life left").assertIsDisplayed()
        compose.onNodeWithContentDescription("P2, out, came 2nd").assertIsDisplayed()
        compose.onNodeWithContentDescription("P2, 0 life").assertDoesNotExist()
        compose.onNodeWithContentDescription("P2 can't lose").performClick()
        compose.onNodeWithText("Can't lose · No life left").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, g.players[1].outBecause) }
        compose.onNodeWithContentDescription("P2, 0 life").assertIsDisplayed()
        compose.onNodeWithContentDescription("P1, tracker").performClick()
        compose.onNodeWithText("Can't lose the game").performClick()
        compose.runOnIdle { assertEquals(listOf(true, true), g.players.map { it.cantLose }) }
    }

    @Test fun `tracking around the edge of a panel`() {
        var g by mutableStateOf(game(4))
        compose.setContent { GameBoard(g, { g = g.it() }, {}, {}, {}) }
        fun tap(what: String) = compose.onNodeWithContentDescription(what).performClick()
        fun hold(what: String) = compose.onNodeWithContentDescription(what).performTouchInput { longClick() }
        tap("P2, poison"); tap("P2, poison, 1"); hold("P2, poison, 2")
        tap("P2, commander tax"); tap("P2, commander tax, +2")
        tap("P2, commander damage from P4, 0"); tap("P2, commander damage from P4, 1"); tap("P2, commander damage from P1, 0")
        hold("P2, commander damage from P4, 2")
        compose.runOnIdle {
            val p = g.players[1]
            assertEquals(listOf(1, 2, 1, 1, 0, 38), listOf(p.poison, p.casts[0], p.damageFrom(3, 0), p.damageFrom(0, 0), p.damageFrom(2, 0), p.life))
            assertEquals("nobody else", game(4).players[0], g.players[0])
        }
        // With two commanders, the tracker asks which.
        compose.runOnIdle { g = game(3, partners = true) }
        tap("P2, commander tax")
        compose.onNodeWithText("Commander tax 2").assertIsDisplayed()
    }

    @Test fun `the menu pulls out from the right`() {
        val done = mutableListOf<String>()
        compose.setContent { GameBoard(game(6), {}, { done += "back" }, { done += "players" }, { done += "end" }) }
        val handle = compose.onNodeWithContentDescription("Game menu")
        compose.onNodeWithText("End or reset game").assertDoesNotExist()
        handle.performTouchInput { swipeLeft(startX = right - 1, endX = right - 300) }
        compose.onNodeWithText("End or reset game").performClick()
        compose.onNodeWithText("End or reset game").assertDoesNotExist()
        handle.performClick()
        compose.onNodeWithText("Players and decks").performClick()
        handle.performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Back to the app").assertDoesNotExist()
        handle.performClick()
        compose.onNodeWithText("Game").performTouchInput { swipeRight() }
        compose.onNodeWithText("Back to the app").assertDoesNotExist()
        handle.performClick()
        compose.onNodeWithText("Back to the app").performClick()
        compose.runOnIdle { assertEquals(listOf("end", "players", "back"), done) }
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
        compose.setContent { androidx.compose.runtime.key(g) { EndGameContent(g, { w, _, _ -> saved += w }, { resets++ }) } }
        compose.onNodeWithText("Save and reset").performClick()
        compose.onNodeWithText("It was a draw").performClick()
        compose.onNodeWithText("Save and reset").performClick()
        compose.runOnIdle { g = decks.changeLife(0, -40) }
        compose.onNodeWithText("Save and reset").performScrollTo().performClick()
        compose.onNodeWithText("Reset without saving").performClick()
        compose.runOnIdle { assertEquals(listOf(null, 1) to 1, saved to resets) }
    }

    private val friendly = LifeGame.newGame(listOf(Seat("Ann", deckName = "Elves"), Seat("Bo", friendId = "bo"), Seat("Cy", friendId = "cy")), 40, 0)

    @Test fun `the next game waits until everyone has seen how the last one ended`() {
        val first = friendly.changeDamage(1, 0, 0, 21).finish(0, 60_000L * 30)
        assertEquals(List(3) { 40 }, first.players.map { it.life })
        assertEquals(listOf(null, 1, 2), first.waitingFor("ann"))
        assertEquals(first, LifeGame.fromJson(first.toJson()))
        assertEquals(listOf(30, 21, 19), first.last!!.let { listOf(it.minutes, it.damageBy(0), it.game.players[1].life) })

        // Two press OK at once, and an older version of the app drops it all.
        val both = com.mtgscanner.app.data.mergeGames(first, first.seenLast("ann", 1), first.seenLast("bo", 2))
        assertEquals(listOf<Int?>(2), both.waitingFor("ann"))
        assertEquals(both.last, com.mtgscanner.app.data.mergeGames(both, both, both.copy(last = null).changeLife(0, -1)).last)
        assertEquals(emptyList<Int?>(), both.dontWait().waitingFor("ann"))

        // The wait doesn't count for the next one, and wins add up.
        val ready = both.seenLast("cy", 60_000L * 40)
        val second = ready.finish(0, 60_000L * 50).last!!
        assertEquals(10 to listOf(2, 0, 0), second.minutes to second.wins)
        assertEquals(listOf(2, 1, 0), ready.finish(0, 60_000L * 50).finish(1, 60_000L * 90).last!!.wins)
        assertEquals("whatever their seats", listOf(0, 0, 2), ready.withSeats(ready.seats.reversed()).finish(2, 60_000L * 50).last!!.wins)
    }

    @Test fun `the host sees who won and can start without the others`() {
        val now = 60_000L * 95
        var g by androidx.compose.runtime.mutableStateOf(
            friendly.finish(0, 1).changeDamage(1, 0, 0, 21).changeLife(2, -40).changePoison(1, 3).changeCasts(0, 0, 2).finish(0, now),
        )
        compose.setContent {
            com.mtgscanner.app.ui.AppTheme { com.mtgscanner.app.ui.GameOver(g, "ann", "ann", null, { g = g.seenLast("ann", 1) }, {}, onSkip = { g = g.dontWait() }) }
        }
        listOf("You won!", "Winner · Elves", "3rd · Commander damage", "2nd · No life left", "1 h 34 min", "You, 21", "You, 2", "Bo, 3", "You 2, Cy 0, Bo 0").forEach { compose.onNodeWithText(it).assertExists(it) }
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Waiting for Bo and Cy to press OK.").assertExists()
        compose.onNodeWithText("Start without waiting").performClick()
        compose.onNodeWithText("Next game").assertDoesNotExist()
        // Those who come later still see it.
        g = friendly.finish(null, now)
        compose.onNodeWithText("It's a draw").assertExists()
    }

    @Test fun `places are swapped, kept for the next game and shared`() {
        val g = game(4).swapPlaces(0, 3)
        assertEquals(listOf(3, 1, 2, 0), g.table)
        assertEquals("clockwise from the top right", listOf(1, 0, 2, 3), g.turnOrder())
        assertEquals(0, g.startTurns(1, 0).passTurn(1).extras!!.turn!!.seat)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        assertEquals(g.table, g.reset(5).table)
        assertEquals(g.table, g.finish(0, 5).table)
        assertEquals("the same people", listOf("P4", "P2", "P3", "P1"), LifeGame.newGame(g.seats.reversed(), 40, 9).placedLike(g).let { n -> n.table.map { n.seats[it].name } })
        assertEquals("others", null, game(3).placedLike(g).places)
        assertEquals("not with someone missing", listOf(0, 1, 2), game(3).copy(places = g.places).table)

        val moved = g.swapPlaces(1, 2)
        assertEquals(moved.table to 39, mergeGames(g, moved, g.changeLife(0, -1)).let { it.table to it.players[0].life })
        assertEquals("back to how it was", listOf(0, 1, 2, 3), mergeGames(g, g.swapPlaces(0, 3), g).table)
        assertEquals("an older version of the app drops them", g.table, mergeGames(g, g, g.copy(places = null)).table)
    }

    @Test fun `everyone picks their place`() {
        var g by mutableStateOf(game(4))
        var placed by mutableStateOf(0)
        compose.setContent { com.mtgscanner.app.ui.AppTheme { GameBoard(g, { g = g.it() }, {}, {}, {}, askPlaces = placed == 0, onPlaced = { placed++ }) } }
        fun shot(name: String) {
            compose.waitForIdle()
            val view = compose.activity.window.decorView
            val b = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            compose.runOnUiThread { view.draw(android.graphics.Canvas(b)) }
            java.io.File("build/screens/places-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("ask")
        compose.onNodeWithText("P1").performClick()
        compose.onNodeWithText("Tap where P1 sits.").assertExists()
        shot("moving")
        compose.onNodeWithText("P4").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals(listOf(listOf(3, 1, 2, 0), 1, false), listOf(g.table, placed, g.started)) }
        val one = compose.onNodeWithContentDescription("P1, 40 life", useUnmergedTree = true).getBoundsInRoot()
        val four = compose.onNodeWithContentDescription("P4, 40 life", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(one.left > four.right && one.top > four.bottom)
        shot("after")
        // And later on.
        compose.runOnIdle { g = game(6) }
        compose.onNodeWithText("Where's everyone sitting?").assertDoesNotExist()
        compose.onNodeWithContentDescription("Game menu").performClick()
        compose.onNodeWithText("Change places").performClick()
        shot("six")
    }

    @Test fun `of two players the first is at the bottom`() {
        compose.setContent { GameBoard(game(2), {}, {}, {}, {}) }
        fun top(name: String) = compose.onNodeWithContentDescription("$name, 40 life", useUnmergedTree = true).getBoundsInRoot().top
        assertTrue(top("P1") > top("P2"))
    }

    @Test fun `whoever left isn't in the next game`() {
        val g = game(5).swapPlaces(0, 4).setGone(1)
        assertEquals("nothing has been counted", false, g.started)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        val next = g.reset(5)
        assertEquals(listOf("P1", "P3", "P4", "P5"), next.seats.map { it.name })
        assertEquals(listOf(0, 1, 2, 3), next.table.sorted())
        // Around the table it's the same order as before, without them.
        fun LifeGame.around() = turnOrder().map { seats[it].name }.let { n -> val at = n.indexOf("P1"); n.drop(at) + n.take(at) }
        assertEquals(g.around() - "P2", next.around())
        assertEquals(listOf("P1", "Player 1"), game(2).setGone(1).reset(5).seats.map { it.name })

        // They still get their result, but their phone is done.
        val over = friendly.setGone(2).finish(0, 60_000, stop = true)
        assertEquals(listOf("Ann", "Bo") to listOf("bo"), over.seats.map { it.name } to over.phones)
        assertEquals(3, over.last!!.game.players.size)
        assertEquals("chosen by the host", listOf("cy", "bo"), friendly.finish(0, 60_000, staying = listOf(0, 2)).phones)
        assertEquals(true to false, over.last!!.stopped to over.carryOn().last!!.stopped)
        assertEquals(false, mergeGames(over, over.carryOn(), over.seenLast("bo", 3)).last!!.stopped)
        assertEquals(true, mergeGames(friendly, friendly.changeLife(0, -1), friendly.setGone(1)).players[1].gone)
    }

    @Test fun `the end of a game can lead back to the players`() {
        val g = game(3).withSeats(listOf(Seat("A", 1, "Elves"), Seat("B"), Seat("C"))).setGone(2)
        val chosen = mutableListOf<Any?>()
        compose.setContent { com.mtgscanner.app.ui.AppTheme { androidx.compose.material3.Surface { EndGameContent(g, { w, _, n -> chosen += w; chosen += n }, { chosen += it }) } } }
        fun next(again: Boolean, vararg seats: Int) = com.mtgscanner.app.ui.NextGame(again, seats.toList())
        compose.onNodeWithText("A · Elves").performClick()
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val b = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(b)) }
        java.io.File("build/screens/end-game.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNodeWithText("Save and reset").performScrollTo().performClick()
        compose.onNodeWithText("Save and return to players").performScrollTo().performClick()
        compose.onNodeWithText("C (left)").performScrollTo().performClick()
        compose.onNodeWithText("Reset without saving").performScrollTo().performClick()
        compose.onNodeWithText("C (left)").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<Any?>(0, next(true, 0, 1), 0, next(false, 0, 1), next(true, 0, 1, 2)), chosen) }
    }
}
