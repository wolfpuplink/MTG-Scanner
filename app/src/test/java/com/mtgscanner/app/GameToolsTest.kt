package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.Extras
import com.mtgscanner.app.data.GameCards
import com.mtgscanner.app.data.GameLog
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.LogEntry
import com.mtgscanner.app.data.PlanarRoll
import com.mtgscanner.app.data.Ruling
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.clock
import com.mtgscanner.app.data.giveTurn
import com.mtgscanner.app.data.mergeGames
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.passTurn
import com.mtgscanner.app.data.pauseTurn
import com.mtgscanner.app.data.planarRoll
import com.mtgscanner.app.data.planeOrder
import com.mtgscanner.app.data.resumeTurn
import com.mtgscanner.app.data.setInitiative
import com.mtgscanner.app.data.setMonarch
import com.mtgscanner.app.data.setNight
import com.mtgscanner.app.data.setPlane
import com.mtgscanner.app.data.startTurns
import com.mtgscanner.app.data.stopTurns
import com.mtgscanner.app.data.turnOrder
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.GameBoard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w384dp-h832dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameToolsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun game(players: Int = 4) = LifeGame.newGame(List(players) { Seat("P${it + 1}") }, 40, 1)
    private fun card(name: String, type: String = "Artifact") = parseCard(
        JSONObject("""{"id":"$name","name":"$name","type_line":"$type","oracle_text":"{T}: Add {C}{C}.","mana_cost":"{1}","set":"cmm","set_name":"Masters","collector_number":"1","rarity":"rare"}"""),
    )

    private inner class Cards : GameCards {
        var offline = false
        override suspend fun find(name: String) = when {
            offline -> throw IOException()
            name == "sol" -> listOf(card("Sol Ring"), card("Solemn Simulacrum"))
            else -> emptyList()
        }
        override suspend fun rulings(card: Card) = listOf(Ruling("2020-01-01", "It's a mana ability of ${card.name}."))
        override suspend fun planes() = if (offline) throw IOException() else List(20) { card("Plane $it", "Plane — Test") }
    }

    @Test fun `turns go clockwise, past those who are out`() {
        assertEquals(listOf(listOf(1, 0), listOf(1, 2, 0), listOf(1, 3, 2, 0), listOf(1, 3, 4, 2, 0), listOf(1, 3, 5, 4, 2, 0)), (2..6).map { turnOrder(it) })
        fun LifeGame.at() = extras!!.turn!!.let { it.seat to it.number }
        var g = game().startTurns(3, 1_000)
        val seen = mutableListOf(g.at())
        repeat(4) { g = g.passTurn(2_000L + it * 1_000); seen += g.at() }
        assertEquals(listOf(3 to 1, 2 to 1, 0 to 1, 1 to 1, 3 to 2), seen)
        assertEquals("a second each, and running", listOf(1_000L, 1_000L, 1_000L, 1_500L), (0..3).map { g.extras!!.turn!!.total(it, 5_500) })
        assertEquals(500, g.extras!!.turn!!.current(5_500))

        // Whoever began is out, and the count still goes up.
        g = g.setLeft(3, true).setLeft(0, true).passTurn(6_000)
        assertEquals(2 to 2, g.at())
        assertEquals(1 to 2, g.passTurn(7_000).at())
        assertEquals(2 to 3, g.passTurn(7_000).passTurn(8_000).at())
        assertEquals("nobody else is left", 2 to 3, g.setLeft(1, true).passTurn(7_000).at())
        assertEquals("nobody at all", 2 to 2, g.setLeft(1, true).setLeft(2, true).passTurn(7_000).at())

        val paused = g.pauseTurn(6_500)
        assertEquals(paused.extras!!.turn!!.current(6_500), paused.extras!!.turn!!.current(99_000))
        assertEquals(1_500, paused.resumeTurn(10_000).extras!!.turn!!.current(11_000))
        assertEquals(1 to 2, g.giveTurn(1, 7_000).at())
        assertEquals(3, game().startTurns(2, 0, reversed = true).passTurn(1).at().first)
        assertEquals(g, LifeGame.fromJson(g.toJson()))
        assertNull("a new game starts without", g.reset(5).extras)
        assertEquals(listOf("0:00", "1:05", "1:00:01"), listOf(999L, 65_000L, 3_601_000L).map(::clock))
    }

    @Test fun `markers and turns are shared between phones`() {
        val before = game().startTurns(0, 1_000).setMonarch(1)
        val mine = before.setInitiative(2).passTurn(5_000)
        val theirs = before.setMonarch(3).setNight(true).setPlane(4).changeLife(0, -2)
        val both = mergeGames(before, mine, theirs)
        assertEquals(Extras(3, 2, true, mine.extras!!.turn, 4), both.extras)
        assertEquals(38, both.players[0].life)
        assertNull("stopped", mergeGames(before, before.stopTurns(), before).extras!!.turn)
        assertNull("stopped there", mergeGames(before, before, before.stopTurns().setMonarch(null)).extras!!.run { turn ?: monarch })
        // An older version of the app drops them all.
        val old = theirs.copy(extras = null)
        assertEquals(before.extras to 38, mergeGames(before, before, old).let { it.extras to it.players[0].life })
        assertEquals(theirs, LifeGame.fromJson(theirs.toJson()))
    }

    @Test fun `the log tells what happened, and takes it back`() {
        var g = game()
        var log = GameLog().seen(g, 0)
        fun go(at: Long, edit: LifeGame.() -> LifeGame) { g = g.edit(); log = log.seen(g, at) }
        fun lines() = log.entries.map { it.text(g.seats) }
        repeat(3) { go(1_000L + it) { changeLife(0, -1) } }
        go(2_000) { changeDamage(1, 0, 0, 5) }
        go(3_000) { changePoison(2, 1) }
        go(3_100) { changePoison(2, -1) }
        go(20_000) { changeLife(0, 1) }
        go(21_000) { changeCasts(3, 0, 1).setMonarch(1).setNight(true).startTurns(1, 0) }
        go(22_000) { setLeft(3, true) }
        assertEquals(
            listOf(
                "P4 is out of the game", "Turn 1: P2", "It becomes night", "P2 is the monarch", "P4: commander tax now +2",
                "P1: +1 life, now 38", "P2: +5 commander damage from P1, now 5", "P1: −3 life, now 37",
            ), lines(),
        )
        assertEquals(log, GameLog.fromJson(log.toJson()))
        assertEquals("ids stay apart", log.entries.size, log.entries.map { it.id }.toSet().size)

        fun undo(line: String) {
            val e = log.entries.single { it.text(g.seats) == line }
            log = log.undone(e)
            val size = log.entries.size
            go(30_000) { e.takeBack(this) }
            assertEquals("taking back isn't news", size, log.entries.size)
            assertTrue(log.entries.single { it.id == e.id }.undone)
        }
        undo("P2: +5 commander damage from P1, now 5")
        undo("P1: −3 life, now 37")
        undo("P4 is out of the game")
        undo("P4: commander tax now +2")
        assertEquals(listOf(41, 40, 40, 40), g.players.map { it.life })
        assertEquals(listOf(0, 0, false), listOf(g.players[1].damage.sum(), g.players[3].casts[0], g.players[3].left))
        assertTrue("another game starts another log", log.seen(g.reset(2), 40_000).entries.isEmpty())
    }

    @Test fun `planes come in the same order everywhere`() {
        val planes = List(20) { card("Plane $it") }
        assertEquals(planeOrder(planes, game()), planeOrder(planes.reversed(), game()))
        assertTrue(planeOrder(planes, game()) != planeOrder(planes, game().copy(startedAt = 2)))
        assertEquals(mapOf(PlanarRoll.CHAOS to 1, PlanarRoll.WALK to 1, PlanarRoll.BLANK to 4), (0..5).groupingBy(::planarRoll).eachCount())
    }

    @Test fun `the tools on the board`() {
        var g by mutableStateOf(game(6))
        var log = GameLog().seen(g, 0)
        var entries by mutableStateOf(emptyList<LogEntry>())
        val cards = Cards()
        fun change(edit: LifeGame.() -> LifeGame) { g = g.edit(); log = log.seen(g, System.currentTimeMillis()); entries = log.entries }
        compose.setContent {
            AppTheme {
                GameBoard(g, ::change, {}, {}, {}, log = entries, onUndo = { log = log.undone(it); change { it.takeBack(this) } }, cards = cards)
            }
        }
        fun open(tool: String) {
            compose.onNodeWithContentDescription("Game menu").performClick()
            compose.onNodeWithText(tool).performScrollTo().performClick()
        }
        fun close() = compose.onNodeWithContentDescription("Back to the game").performClick()

        open("Who goes first")
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Start turn timer").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Pick again").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Start turn timer").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Start turn timer").performClick()
        val first = compose.runOnIdle { g.extras!!.turn!!.seat }
        compose.onNodeWithContentDescription("P${first + 1}'s turn, pass it on").performClick()
        val order = turnOrder(6)
        val second = compose.runOnIdle { g.extras!!.turn!!.seat }
        assertEquals(order[(order.indexOf(first) + 1) % 6], second)

        open("Turn timer")
        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithText("Carry on").assertIsDisplayed()
        compose.onNodeWithText("Pass the turn").performClick()
        compose.onNodeWithText("Stop the timer").performScrollTo().performClick()
        compose.onNodeWithText("Start turn 1").assertIsDisplayed()
        close()

        open("Dice and coin")
        compose.onNodeWithContentDescription("One more").performClick()
        compose.onNodeWithText("D20").performClick()
        compose.onNodeWithText("2 × D20").assertIsDisplayed()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Total", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Coin").performClick()
        compose.onNodeWithText("2 × coin").assertIsDisplayed()
        close()

        compose.onNodeWithText("P3").performClick()
        compose.onNodeWithText("Monarch").performClick()
        repeat(3) { compose.onNodeWithContentDescription("Red mana, one more").performClick() }
        compose.onNodeWithContentDescription("Storm, one more").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("P3 is the monarch").assertIsDisplayed()
        compose.onNodeWithText("P1").performClick()
        compose.onNodeWithText("Initiative").performClick()
        compose.onNodeWithText("3").assertDoesNotExist()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("P1 has the initiative").assertIsDisplayed()
        compose.onNodeWithText("P3").performClick()
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithText("Clear counts").performClick()
        compose.onNodeWithText("3").assertDoesNotExist()
        compose.onNodeWithText("Done").performClick()

        compose.onNodeWithContentDescription("Game menu").performClick()
        compose.onNodeWithText("Night").performClick()
        compose.onNodeWithContentDescription("Close the menu", useUnmergedTree = true).performClick()
        compose.onNodeWithContentDescription("Night. Tap for day").performClick()
        compose.runOnIdle { assertEquals(listOf(2, 0, false), g.extras!!.let { listOf(it.monarch, it.initiative, it.night) }) }

        compose.onNodeWithContentDescription("P2, lose life").performClick()
        open("Game log")
        compose.onNodeWithContentDescription("Undo P2: −1 life, now 39").performClick()
        compose.runOnIdle { assertEquals(40, g.players[1].life) }
        close()

        open("Card lookup")
        compose.onNode(hasSetTextAction()).performTextInput("sol")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("Solemn Simulacrum").performClick()
        compose.onNodeWithText("It's a mana ability of Solemn Simulacrum.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Sol Ring").assertIsDisplayed()
        close()

        compose.runOnIdle { cards.offline = true }
        open("Planechase")
        compose.onNodeWithText("Couldn't reach Scryfall", substring = true).assertIsDisplayed()
        compose.runOnIdle { cards.offline = false }
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Turn over the first plane").performClick()
        val order2 = planeOrder(List(20) { card("Plane $it", "Plane — Test") }, g)
        compose.onNodeWithText(order2[0].name).assertIsDisplayed()
        compose.onNodeWithText("Next plane").performScrollTo().performClick()
        compose.onNodeWithText(order2[1].name).assertExists()
        compose.onNodeWithText("Roll the planar die").performScrollTo().performClick()
        compose.onNodeWithText("The planar die:", substring = true).assertExists()
        compose.onNodeWithText("Stop").performScrollTo().performClick()
        compose.runOnIdle { assertNull(g.extras!!.plane) }
    }
}
