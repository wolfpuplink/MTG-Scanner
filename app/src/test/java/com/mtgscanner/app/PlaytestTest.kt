package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.Playtest
import com.mtgscanner.app.data.Zone
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.drawChances
import com.mtgscanner.app.data.handOdds
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.PlaytestScreen
import com.mtgscanner.app.ui.PlaytestViewModel
import com.mtgscanner.app.ui.withTopKept
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/** Playing a deck alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PlaytestTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun card(name: String, type: String, mana: Double) = parseCard(
        JSONObject().put("id", name.lowercase().replace(' ', '-')).put("name", name).put("type_line", type).put("set", "tst").put("set_name", "Test")
            .put("collector_number", "1").put("rarity", "common").put("color_identity", JSONArray(listOf("G"))).put("cmc", mana).put("oracle_text", "Reach"),
    )
    private val boss = card("Marwyn", "Legendary Creature — Elf", 3.0)
    private val elf = card("Llanowar Elves", "Creature — Elf", 1.0)
    private val growth = card("Giant Growth", "Instant", 1.0)
    private val forest = card("Forest", "Basic Land — Forest", 0.0)
    private val deck = listOf(DeckCardItem(boss, false, 1, true), DeckCardItem(elf, false, 40, false), DeckCardItem(growth, false, 20, false), DeckCardItem(forest, false, 39, false))
    private fun Playtest.size() = zones.values.sumOf { it.size }

    @Test fun `hands and turns follow the rules`() {
        val start = Playtest.start(deck, multiplayer = true, random = Random(1))
        assertEquals(listOf(1, 7, 92), listOf(Zone.COMMAND, Zone.HAND, Zone.LIBRARY).map { start[it].size })
        assertEquals("different shuffles", false, start[Zone.LIBRARY] == Playtest.start(deck, true, random = Random(2))[Zone.LIBRARY])
        assertEquals("every copy once", 100, start.zones.values.flatten().distinctBy { it.id }.size)

        val free = start.mulligan(Random(3))
        assertEquals(0, free.toBottom)
        val second = free.mulligan(Random(4))
        assertEquals(listOf(1, 7), listOf(second.toBottom, second[Zone.HAND].size))
        val away = second[Zone.HAND][2]
        val kept = second.keep(setOf(away.id))
        assertEquals("six kept and one drawn", 7, kept[Zone.HAND].size)
        assertEquals(away, kept[Zone.LIBRARY].last())
        assertEquals(second[Zone.LIBRARY].first(), kept[Zone.HAND].last())
        assertEquals(100, kept.size())

        val duel = Playtest.start(deck, multiplayer = false, random = Random(1))
        assertEquals(1, duel.mulligan(Random(1)).toBottom)
        assertEquals("no draw when going first", 7, duel.keep(emptySet())[Zone.HAND].size)
        assertEquals(8, duel.copy(goingFirst = false).keep(emptySet())[Zone.HAND].size)
        assertEquals(8, duel.keep(emptySet()).nextTurn()[Zone.HAND].size)
        // Drawing from an empty library does nothing.
        assertEquals(100, (1..120).fold(duel) { g, _ -> g.draw() }.size())
    }

    @Test fun `cards go where they should`() {
        var game = Playtest.start(deck, multiplayer = true, random = Random(1))
        val leader = game[Zone.COMMAND].single()
        game = game.play(leader.id).tap(leader.id)
        assertEquals(listOf(true, 2), game[Zone.FIELD].single().let { listOf(it.tapped, it.tax) })
        assertEquals(false, game.nextTurn()[Zone.FIELD].single().tapped)
        game = game.move(leader.id, Zone.COMMAND)
        assertEquals("untaps when it leaves", listOf(false, 2), game[Zone.COMMAND].single().let { listOf(it.tapped, it.tax) })
        assertEquals(4, game.play(leader.id)[Zone.FIELD].single().tax)

        val spell = game.zones.values.flatten().first { it.card.name == "Giant Growth" }
        assertEquals(spell, game.play(spell.id)[Zone.GRAVEYARD].single())
        val top = game.move(spell.id, Zone.LIBRARY, onTop = true)
        assertEquals(spell, top[Zone.LIBRARY].first())
        assertEquals("a tutor to the top stays there", spell, top.withTopKept(spell.id, Random(9))[Zone.LIBRARY].first())
        val under = game.move(spell.id, Zone.LIBRARY)
        assertEquals(spell, under.withTopKept(spell.id, Random(9))[Zone.LIBRARY].last())
        assertNotEquals(under[Zone.LIBRARY], under.withTopKept(spell.id, Random(9))[Zone.LIBRARY])
        assertEquals(100, under.size())
    }

    @Test fun `odds match hands really drawn`() {
        assertEquals(1.0, drawChances(60, 24, 7).sum(), 1e-9)
        val odds = handOdds(deck, multiplayer = true)!!
        val random = Random(7)
        val hands = List(20_000) { Playtest.start(deck, true, random = random) }
        fun share(fits: (Playtest) -> Boolean) = hands.count(fits) / hands.size.toDouble()
        fun Playtest.lands() = this[Zone.HAND].count { it.isLand }
        assertEquals(share { it.lands() < 2 }, odds.fewLands, 0.015)
        assertEquals(share { it.lands() in 2..4 }, odds.goodLands, 0.015)
        assertEquals(share { it.lands() > 4 }, odds.manyLands, 0.015)
        assertEquals(share { g -> g[Zone.HAND].any { !it.isLand } }, odds.earlyPlay, 0.015)
        assertEquals(share { it.draw(3).lands() >= 3 }, odds.thirdLand, 0.015)
        assertEquals(hands.sumOf { it.lands() } / hands.size.toDouble(), odds.lands, 0.05)
        assertEquals(null, handOdds(deck.take(1), true))
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/play-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-hdpi") fun `there is room on a tablet held sideways`() {
        val repo = (compose.activity.application as MtgApp).repository
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        val vm = PlaytestViewModel().apply { random = Random(5) }
        val id = runBlocking {
            repo.createTestDeck("Elves").also { d ->
                deck.drop(1).forEach { repo.addToDeck(d, it.card, false, owned = false, commander = false); repo.changeDeck(d, it.card.id, false, it.quantity - 1) }
            }
        }
        compose.setContent { AppTheme { Surface { PlaytestScreen(id, library, {}, vm) } } }
        compose.waitUntilAtLeastOneExists(hasText("I go first, so no draw on turn 1"), 10_000)
        shot("wide-hand")
        compose.runOnIdle {
            vm.change { keep(emptySet()) }
            repeat(6) { vm.change { nextTurn() } }
            repeat(9) { n -> vm.change { this[Zone.HAND].first().let { c -> play(c.id).let { if (n % 3 == 0) it.tap(c.id) else it } } } }
        }
        compose.waitUntilAtLeastOneExists(hasText("Turn 7"), 10_000)
        compose.onNodeWithText("Next turn").assertExists()
        shot("wide-table")
    }

    @Test fun `a few turns are played`() {
        val repo = (compose.activity.application as MtgApp).repository
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        val vm = PlaytestViewModel().apply { random = Random(5) }
        val id = runBlocking {
            repo.createTestDeck("Elves").also { d ->
                repo.setDeckFormat(d, DeckFormat.COMMANDER)
                repo.addToDeck(d, boss, false, owned = false, commander = true)
                deck.drop(1).forEach { repo.addToDeck(d, it.card, false, owned = false, commander = false); repo.changeDeck(d, it.card.id, false, it.quantity - 1) }
            }
        }
        compose.setContent { AppTheme(Look(style = LookStyle.STARS)) { Surface { PlaytestScreen(id, library, {}, vm) } } }
        fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
        fun tap(text: String) { await(text); compose.onNodeWithText(text).performClick(); compose.waitForIdle() }
        fun game() = vm.game!!

        await("Opening hand odds")
        shot("hand")
        tap("Mulligan")
        tap("Mulligan")
        compose.onNodeWithText("Keep").assertIsNotEnabled()
        val first = game()[Zone.HAND].first()
        compose.onAllNodesWithContentDescription(first.card.name).onFirst().performClick()
        shot("bottom")
        tap("Keep")
        await("Turn 1")
        assertEquals(first, game()[Zone.LIBRARY].last())

        fun playOne(name: String, button: String) {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription(name))
            compose.onAllNodesWithContentDescription(name).onFirst().performClick()
            await(button)
            compose.onNodeWithText(button).performScrollTo().performClick()
            compose.waitForIdle()
        }
        while (game()[Zone.HAND].none { it.isLand } || game()[Zone.HAND].none { it.card.name == elf.name }) tap("Draw")
        playOne(forest.name, "Play land")
        assertEquals(forest.name, game()[Zone.FIELD].single().card.name)
        // The one in play comes first on the page.
        compose.onAllNodesWithContentDescription(forest.name).onFirst().performClick()
        compose.waitForIdle()
        assertTrue(game()[Zone.FIELD].single().tapped)
        tap("Command zone 1")
        tap(boss.name)
        await("Play")
        compose.onNodeWithText("Play").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(forest.name, boss.name), game()[Zone.FIELD].map { it.card.name })
        shot("table")
        assertEquals(1, game()[Zone.FIELD].count { it.tapped })
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.waitForIdle()
        assertEquals(1, game()[Zone.FIELD].size)
        val held = game()[Zone.HAND].size
        tap("Next turn")
        await("Turn 2")
        assertEquals(held + 1, game()[Zone.HAND].size)
        assertEquals(false, game()[Zone.FIELD].single().tapped)
        compose.onAllNodesWithContentDescription(forest.name).onFirst().performTouchInput { longClick() }
        await("To graveyard")
        compose.onNodeWithText("To graveyard").performScrollTo().performClick()
        await("Graveyard 1")
        assertEquals(100, game().size())
        assertEquals("nothing is saved to the deck or the collection", 0, runBlocking { repo.collection.first() }.size)
    }
}
