package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.data.compareDecks
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.CompareScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A deck copied to try changes on, and the two compared. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class CompareTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repo get() = (compose.activity.application as MtgApp).repository

    private fun card(name: String, eur: String, mana: Double, type: String = "Creature — Elf", set: String = "tst") = parseCard(
        JSONObject().put("id", "$name-$set".lowercase().replace(' ', '-')).put("name", name).put("type_line", type).put("set", set).put("set_name", "Test")
            .put("collector_number", "1").put("rarity", "common").put("color_identity", JSONArray(listOf("G"))).put("cmc", mana)
            .put("prices", JSONObject().put("eur", eur)),
    )
    private val boss = card("Marwyn", "5.50", 3.0, "Legendary Creature — Elf")
    private val elf = card("Llanowar Elves", "1.00", 1.0)
    private val elfOld = card("Llanowar Elves", "3.00", 1.0, set = "old")
    private val ring = card("Sol Ring", "1.20", 1.0, "Artifact")
    private val hoof = card("Craterhoof", "30.00", 8.0)
    private val lord = card("Elvish Archdruid", "2.00", 3.0)
    private val forest = card("Forest", "0.10", 0.0, "Basic Land — Forest")

    /** A real deck, and a copy of it with changes. */
    private suspend fun decks(): Pair<Long, Long> {
        val real = repo.createDeck("Elves")
        repo.setDeckFormat(real, DeckFormat.COMMANDER)
        repo.setDeckTags(real, listOf("Typal"))
        repo.addToDeck(real, boss, false, owned = true, commander = true)
        listOf(elf, ring).forEach { repo.addToDeck(real, it, false, owned = true, commander = false) }
        repeat(10) { repo.addToDeck(real, forest, false, owned = true, commander = false) }
        val copy = repo.copyToTestDeck(real)!!
        repo.changeDeck(copy, ring.id, false, -1)
        repo.changeDeck(copy, forest.id, false, -2)
        repo.addToDeck(copy, hoof, false, owned = false, commander = false)
        repo.addToDeck(copy, lord, false, owned = false, commander = false)
        // Another version of the same card isn't a difference.
        repo.changeDeck(copy, elf.id, false, -1)
        repo.addToDeck(copy, elfOld, false, owned = false, commander = false)
        repo.addNew(lord, false, null)
        return real to copy
    }

    @Test fun `a copy starts the same and leaves the first alone`() = runBlocking {
        val (real, copy) = decks()
        assertEquals(mapOf("Marwyn" to 1, "Llanowar Elves" to 1, "Sol Ring" to 1, "Forest" to 10), repo.observeDeckCards(real).first().associate { it.card.name to it.quantity })
        assertEquals("all its cards are still its own", 0, repo.observeDeckCards(real).first().sumOf { it.wanted })
        assertEquals(14, repo.collection.first().sumOf { it.quantity })
        val deck = repo.observeDeck(copy).first()!!
        assertEquals(listOf("Elves (test)", DeckFormat.COMMANDER.key, listOf(TEST_DECK, "Typal")), listOf(deck.name, deck.format, deck.tags))
        assertEquals("Marwyn", repo.observeDeckCards(copy).first().single { it.commander }.card.name)

        val fresh = repo.copyToTestDeck(real)!!
        val same = compareDecks(repo.observeDeckCards(real).first(), repo.observeDeckCards(fresh).first())
        assertEquals(listOf(0, 0, 13), listOf(same.added, same.removed, same.same.sumOf { it.left }))
    }

    @Test fun `differences are found by name`() = runBlocking {
        val (real, copy) = decks()
        val result = compareDecks(repo.observeDeckCards(real).first(), repo.observeDeckCards(copy).first())
        assertEquals(listOf("Sol Ring"), result.onlyLeft.map { it.card.name })
        assertEquals(listOf("Craterhoof", "Elvish Archdruid"), result.onlyRight.map { it.card.name })
        assertEquals(listOf("Forest" to (10 to 8)), result.otherCount.map { it.card.name to (it.left to it.right) })
        assertEquals(listOf("Llanowar Elves", "Marwyn"), result.same.map { it.card.name })
        assertEquals(listOf(2, 3), listOf(result.added, result.removed))
        assertEquals("a spare one needn't be bought", listOf("Craterhoof" to 1), result.toGet(repo.spareCounts.first()).map { it.first.card.name to it.second })
        val back = compareDecks(repo.observeDeckCards(copy).first(), repo.observeDeckCards(real).first())
        assertEquals("extra copies count", listOf("Sol Ring" to 1, "Forest" to 2), back.toGet(emptyMap()).map { it.first.card.name to it.second })
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/compare-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun walk(style: LookStyle, name: String) {
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        val (real, _) = runBlocking { decks() }
        compose.setContent { AppTheme(Look(style = style)) { Surface { CompareScreen(real, library, {}, {}) } } }
        fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
        fun find(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        await("Choose two decks")
        compose.onNodeWithContentDescription("Second deck: not chosen").performClick()
        await("Elves (test) · test deck")
        compose.onNodeWithText("Elves (test) · test deck").performClick()
        await("+€32.60")
        compose.onNodeWithContentDescription("Mana value 7+: 0 in Elves, 1 in Elves (test)").assertExists()
        shot("$name-top")
        find("Turning Elves into Elves (test) swaps in 2 cards. You'd have to get 1, for €30.00.")
        find("Only in Elves (1)")
        find("Only in Elves (test) (2)")
        find("10 in Elves, 8 in Elves (test)")
        find("Show the 2 cards they share")
        compose.onNodeWithText("Show the 2 cards they share").performClick()
        find("In both (2)")
        shot("$name-cards")
        compose.onNodeWithContentDescription("Swap decks").performClick()
        // Back at the top, with names and cards changed together.
        await("−€32.60")
        compose.onNodeWithContentDescription("First deck: Elves (test)").assertExists()
        compose.onNodeWithContentDescription("Mana value 7+: 1 in Elves (test), 0 in Elves").assertExists()
        find("Hide what they share")
    }

    @Test fun `two decks are compared`() = walk(LookStyle.STARS, "stars")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-hdpi") fun `two decks are compared on a tablet`() = walk(LookStyle.CLASSIC, "wide")
}
