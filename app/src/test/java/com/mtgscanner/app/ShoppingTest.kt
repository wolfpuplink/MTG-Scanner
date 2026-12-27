package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.data.first
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.shoppingList
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.DecksScreen
import com.mtgscanner.app.ui.ShoppingScreen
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

/** One list of what every deck still needs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class ShoppingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repo get() = (compose.activity.application as MtgApp).repository

    private fun card(name: String, eur: String?, type: String = "Creature — Elf", set: String = "tst") = parseCard(
        JSONObject().put("id", "$name-$set".lowercase().replace(' ', '-')).put("name", name).put("type_line", type).put("set", set).put("set_name", "Test")
            .put("collector_number", "1").put("rarity", "common").put("color_identity", JSONArray(listOf("G"))).put("cmc", 1.0)
            .put("prices", JSONObject().apply { if (eur != null) put("eur", eur) }),
    )
    private val boss = card("Marwyn", "5.50", "Legendary Creature — Elf")
    private val elf = card("Llanowar Elves", "1.00")
    private val elfOld = card("Llanowar Elves", "3.00", set = "old")
    private val ring = card("Sol Ring", "1.20", "Artifact")
    private val odd = card("Odd One", null)
    private val forest = card("Forest", "0.10", "Basic Land — Forest")

    /** A real deck and a test deck. Returns their ids. */
    private suspend fun decks(): Pair<Long, Long> {
        val real = repo.createDeck("Elves")
        repo.addToDeck(real, boss, false, owned = false, commander = false)
        repo.toggleCommander(real, boss.id, false)
        repeat(2) { repo.addToDeck(real, elf, false, owned = false, commander = false) }
        repo.addToDeck(real, ring, false, owned = false, commander = false)
        val test = repo.createTestDeck("Idea")
        repo.addToDeck(test, elfOld, false, owned = false, commander = false)
        repo.addToDeck(test, ring, false, owned = false, commander = false)
        repo.addToDeck(test, odd, false, owned = false, commander = false)
        repeat(9) { repo.addToDeck(test, forest, false, owned = false, commander = false) }
        return real to test
    }
    private suspend fun list() = shoppingList(repo.deckNeeds.first(), repo.spareCounts.first())
    private suspend fun counts() = list().buy.associate { it.card.name to it.count }
    private suspend fun owned() = repo.collection.first().groupBy { it.card.name }.mapValues { (_, c) -> c.sumOf { it.quantity } }
    private suspend fun missing(id: Long) = repo.observeDeckCards(id).first().filter { it.wanted > 0 }.associate { it.card.name to it.wanted }

    @Test fun `needs add up and go down as cards are got`() = runBlocking {
        val (real, test) = decks()
        val all = mapOf("Marwyn" to 1, "Llanowar Elves" to 3, "Sol Ring" to 2, "Odd One" to 1, "Forest" to 9)
        assertEquals(all, counts())
        val elves = list().buy.single { it.card.name == "Llanowar Elves" }
        assertEquals("each version at its own price", 5.0, elves.price!!, 1e-9)
        assertEquals(listOf("Elves", "Idea"), elves.decks)
        assertEquals(null, list().buy.single { it.card.name == "Odd One" }.price)

        // One copy goes to the real deck first, and can be taken back.
        val one = repo.buy(elves.first(1))
        assertEquals(1, missing(real)["Llanowar Elves"])
        assertEquals(mapOf("Llanowar Elves" to 1), owned())
        assertEquals(2, counts()["Llanowar Elves"])
        repo.undoBuy(one)
        assertEquals(all, counts())
        assertEquals(emptyMap<String, Int>(), owned())

        // The rest go where they're needed. A test deck only has to know there's one.
        val everything = repo.buy(elves.needs)
        assertEquals(null, counts()["Llanowar Elves"])
        assertEquals(null, missing(real)["Llanowar Elves"])
        assertEquals("still a plan", 1, missing(test)["Llanowar Elves"])
        assertEquals(1, repo.unsorted.first().sumOf { it.quantity })
        assertEquals("nothing left to buy for a list that's out of date", 1, repo.buy(elves.needs).sumOf { it.count })
        repo.undoBuy(everything.filter { it.test })
        repo.undoBuy(everything)
        assertEquals(all, counts())

        val leader = repo.buy(list().buy.single { it.card.name == "Marwyn" }.needs)
        assertEquals("Marwyn", repo.observeDeckCards(real).first().single { it.commander }.card.name)
        repo.undoBuy(leader)
        assertEquals("Marwyn", repo.observeDeckCards(real).first().single { it.commander }.card.name)
    }

    @Test fun `spare copies aren't bought again`() = runBlocking {
        val (real, _) = decks()
        repo.addNew(elfOld, false, null)
        val list = list()
        assertEquals("the real deck gets the spare one", listOf("Elves" to 1), list.have.map { it.deckName to it.count })
        assertEquals(2, counts()["Llanowar Elves"])
        repo.useSpares(real, elf.id, false)
        assertEquals(emptyList<Any>(), list().have)
        assertEquals(1, missing(real)["Llanowar Elves"])
        assertEquals("no copy is made up", mapOf("Llanowar Elves" to 1), owned())
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/shop-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `the list is worked through`() {
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        val (real, _) = runBlocking { decks().also { repo.addNew(ring, false, null) } }
        var shopping by mutableStateOf(false)
        compose.setContent {
            AppTheme(Look(style = LookStyle.STARS)) {
                Surface { if (shopping) ShoppingScreen(library, {}, {}) else DecksScreen(library, {}, {}, { shopping = true }, {}) }
            }
        }
        fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
        fun tap(text: String) { await(text); compose.onNodeWithText(text).performClick(); compose.waitForIdle() }
        // Marwyn, three elves, one ring of two, and the odd one.
        await("6 cards · €11.70")
        shot("decks")
        tap("Shopping list")
        await("You already have these")
        await("1 card without a price")
        shot("list")
        tap("Basic lands (9)")
        await("15 cards to get")
        tap("Basic lands (9)")
        tap("Idea")
        await("3 cards to get")
        tap("Idea")
        tap("Use my copy")
        compose.waitUntilDoesNotExist(hasText("You already have these"), 10_000)
        compose.waitUntil(10_000) { runBlocking { missing(real)["Sol Ring"] == null } }

        // Dearest first: Marwyn, then the elves.
        await("6 cards to get")
        compose.onAllNodesWithText("Got it")[0].performClick()
        await("Marwyn added to Elves")
        shot("got")
        tap("Undo")
        await("6 cards to get")
        compose.onAllNodesWithText("Got it")[1].performClick()
        tap("Got all 3")
        await("3 × Llanowar Elves added to Elves, Unsorted")
        await("3 cards to get")
        assertEquals(mapOf("Sol Ring" to 1, "Llanowar Elves" to 3), runBlocking { owned() })
        assertEquals(mapOf("Marwyn" to 1), runBlocking { missing(real) })
        assertEquals(listOf(TEST_DECK), runBlocking { repo.decks.first().single { it.name == "Idea" }.tags })
    }
}
