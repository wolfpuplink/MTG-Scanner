package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.CardTag
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.DeckLimits
import com.mtgscanner.app.data.FoundCards
import com.mtgscanner.app.data.TEST_DECK
import com.mtgscanner.app.data.cardQuery
import com.mtgscanner.app.data.nearestFirst
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.stillToGet
import com.mtgscanner.app.data.db.Filing
import com.mtgscanner.app.ui.AddCardsScreen
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.DeckDetailScreen
import com.mtgscanner.app.ui.NewDeckContent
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

/** Looking cards up to add them, and decks that are only being tried out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class AddCardsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repo get() = (compose.activity.application as MtgApp).repository

    private fun card(name: String, type: String = "Creature — Elf Druid", colours: String = "G", eur: String = "1.00") = parseCard(
        JSONObject().put("id", name.lowercase().replace(' ', '-')).put("name", name).put("type_line", type).put("set", "mkm").put("set_name", "Karlov")
            .put("collector_number", "7").put("rarity", "rare").put("color_identity", JSONArray(colours.map { "$it" })).put("cmc", 2.0)
            .put("prices", JSONObject().put("eur", eur)),
    )
    private val boss = card("Marwyn, the Nurturer", "Legendary Creature — Elf Druid", eur = "5.50")
    private val elf = card("Llanowar Elves")
    private val ring = card("Sol Ring", "Artifact", "", "1.20")
    private val lord = card("Elvish Archdruid", eur = "1.80")
    private val everything = listOf(ring, boss, elf, lord)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
    private fun tap(text: String) { await(text); compose.onNodeWithText(text).performClick() }
    private fun press(label: String) {
        compose.waitUntilAtLeastOneExists(hasContentDescription(label), 10_000)
        compose.onNodeWithContentDescription(label).performClick()
    }
    private fun gone(text: String) = compose.waitUntilDoesNotExist(hasText(text), 10_000)
    private fun until(what: suspend () -> Boolean) = compose.waitUntil(10_000) { runBlocking { what() } }
    private suspend fun owned() = repo.collection.first().groupBy { it.card.name }.mapValues { (_, copies) -> copies.sumOf { it.quantity } }
    private suspend fun deck(id: Long) = repo.observeDeckCards(id).first().associate { it.card.name to (it.quantity to it.wanted) }
    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/add-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `searches are put in Scryfall's words`() {
        assertEquals(null, cardQuery("  \" // ", CardFilter(), null))
        assertEquals("game:paper (name:\"sol\" or t:\"sol\") (name:\"ring\" or t:\"ring\")", cardQuery("sol \"ring", CardFilter(), null))
        assertEquals("game:paper f:commander id<=ug", cardQuery("", CardFilter(), DeckLimits(DeckFormat.COMMANDER, "UG")))
        assertEquals("game:paper f:commander id=c", cardQuery("", CardFilter(), DeckLimits(DeckFormat.COMMANDER, "")))
        assertEquals("game:paper f:commander is:commander", cardQuery("", CardFilter(), DeckLimits(DeckFormat.COMMANDER, null, true)))
        assertEquals(
            "game:paper (id>=w or id=c) (mv=2 or mv>=7) -t:land (t:artifact) (r:rare) (otag:lifegain or otag:lifegain-matters)",
            cardQuery("", CardFilter(setOf('W', 'C'), manaValues = setOf(7, 2), types = setOf("Artifact"), rarities = setOf("Rare"), tags = setOf(CardTag.LIFEGAIN)), null),
        )
        val names = listOf("Solemn Offering", "Sol Ring", "Sol Ringer")
        assertEquals(listOf("Sol Ring", "Sol Ringer", "Solemn Offering"), names.map { card(it) }.nearestFirst("sol ring").map { it.name })
    }

    @Test fun `a test deck leaves the collection alone until it's built`() = runBlocking {
        listOf(elf, ring, lord).forEach { repo.saveVersion(it) }
        val box = repo.createFolder("Trades")
        repo.changeCollection(elf.id, false, 2)
        repo.changeFolder(box, elf.id, false, 2)
        val before = owned()
        val id = repo.createTestDeck("Try")
        repo.setDeckFormat(id, DeckFormat.COMMANDER)
        repo.addToDeck(id, boss, false, owned = false, commander = true)
        repo.addToDeck(id, elf, false, owned = false, commander = false)
        // From elsewhere in the app too.
        repo.changeDeck(id, elf.id, false, 2)
        repo.changeDeck(id, ring.id, false, 1)
        repo.changeDeck(id, elf.id, false, -1)
        assertEquals(before, owned())
        assertEquals(2, repo.observeFolderCards(box).first().single().quantity)
        assertEquals(mapOf(boss.name to (1 to 1), elf.name to (2 to 2), ring.name to (1 to 1)), deck(id))
        assertEquals(boss.name, repo.observeDeckCards(id).first().single { it.commander }.card.name)
        val get = stillToGet(repo.observeDeckCards(id).first(), repo.spareCounts.first())
        assertEquals("only what there's no copy of", setOf(boss.name to 1, ring.name to 1), get.map { it.card.name to it.wanted }.toSet())

        repo.setTestDeck(id, false)
        assertEquals("the spare ones moved in and the rest is missing", mapOf(boss.name to (1 to 1), elf.name to (2 to 0), ring.name to (1 to 1)), deck(id))
        assertEquals("nothing is made up", before, owned())
        assertEquals(emptyList<Any>(), repo.observeFolderCards(box).first())
        assertEquals(emptyList<String>(), repo.observeDeck(id).first()!!.tags)

        repo.setTestDeck(id, true)
        assertEquals(2, repo.unsorted.first().single().quantity)
        assertEquals(2 to 2, deck(id)[elf.name])
        assertEquals("still led by the same card", boss.name, repo.observeDeckCards(id).first().single { it.commander }.card.name)
    }

    @Test fun `scanning into a test deck only lists the card`() = runBlocking {
        val id = repo.createTestDeck("Try")
        repo.addToDeck(id, elf, false, owned = false, commander = false)
        val to = Filing(owned = true, deckId = id)
        val got = repo.addToSession(elf, to)
        assertEquals("it was listed already, and now there is one", mapOf(elf.name to (1 to 1)), deck(id))
        val another = repo.addToSession(elf, to)
        assertEquals(mapOf(elf.name to (2 to 2)), deck(id))
        assertEquals("both are free", 2, repo.unsorted.first().single().quantity)
        repo.removeFromSession(another)
        repo.removeFromSession(got)
        assertEquals("the plan is as it was", mapOf(elf.name to (1 to 1)), deck(id))
        assertEquals(emptyMap<String, Int>(), owned())

        // Built after a scan, the copy is really in there.
        val later = repo.addToSession(elf, to)
        repo.setTestDeck(id, false)
        assertEquals(mapOf(elf.name to (1 to 0)), deck(id))
        repo.removeFromSession(later)
        assertEquals("missing again", mapOf(elf.name to (1 to 1)), deck(id))
    }

    @Test fun `new copies can be taken back`() = runBlocking {
        val box = repo.createFolder("Trades")
        repo.addNew(elf, false, null)
        repo.addNew(elf, true, box)
        assertEquals("a new one, not the one there was", 2, owned()[elf.name])
        assertEquals(1, repo.unsorted.first().single().quantity)
        repo.takeBackNew(elf.id, true, box)
        assertEquals(1, owned()[elf.name])
        assertEquals(emptyList<Any>(), repo.observeFolderCards(box).first())
        assertEquals(1, repo.unsorted.first().single().quantity)
    }

    @Test fun `a test deck is built from a search`() {
        compose.activity.application.let { (it as MtgApp).look.update(Look(style = LookStyle.STARS)) }
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        runBlocking { repo.addNew(elf, false, null) }
        val queries = mutableListOf<String>()
        var id by mutableStateOf<Long?>(null)
        var page by mutableStateOf("new")
        var offline = false
        compose.setContent {
            AppTheme(Look(style = LookStyle.STARS)) {
                Surface {
                    when (page) {
                        "new" -> NewDeckContent { name, format, test -> library.createDeck(name, format, test) { id = it; page = "deck" } }
                        "deck" -> DeckDetailScreen(id!!, library, {}, {}, {}, {}, {}, {}, {}, {}, onAddCards = { page = "add" })
                        else -> AddCardsScreen(id, null, library, onBack = { page = "deck" }, search = { text, query ->
                            queries += query
                            if (offline) null
                            else everything.filter { it.name.contains(text, true) && ("is:commander" !in query || "Legendary" in it.typeLine!!) }.let { FoundCards(it, if (text.isEmpty()) 900 else it.size) }
                        })
                    }
                }
            }
        }
        compose.onNodeWithText("Deck name").performTextInput("Elf test")
        tap("Test deck")
        shot("new")
        tap("Create")
        await("This deck is empty")
        press("Add cards")

        // The commander comes first, and is made the commander.
        press("Add ${boss.name}")
        until { repo.observeDeckCards(id!!).first().any { it.commander && it.card.name == boss.name } }
        press("Add ${ring.name}")
        press("Add ${elf.name}")
        until { deck(id!!).size == 3 }
        shot("search")
        assertEquals("then cards in its colours", "game:paper f:commander id<=g", queries.last())
        compose.onNode(hasSetTextAction()).performTextInput("archdruid")
        gone(elf.name)
        press("Add ${lord.name}")
        until { deck(id!!)[lord.name] == 1 to 1 }
        press("One more")
        until { deck(id!!)[lord.name] == 2 to 2 }
        press("One fewer")
        until { deck(id!!)[lord.name] == 1 to 1 }
        assertEquals(mapOf(elf.name to 1), runBlocking { owned() })
        offline = true
        compose.onNode(hasSetTextAction()).performTextReplacement("sol")
        await("Couldn't search. Check your connection and try again.")
        offline = false
        tap("Try again")
        // A closer look first.
        tap(ring.name)
        await("Choose version")
        shot("card")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        until { deck(id!!)[ring.name] == 2 to 2 }

        press("Back")
        await("Test deck · 4 cards to get · €9.70 · View")
        shot("deck")
        tap("Overview")
        await("Build it for real")
        shot("overview")
        tap("Build it for real")
        await("You have 1 of the 5 cards. What you have moves here from its box, and the other 4 will be listed as missing.")
        tap("Build it")
        until { deck(id!!)[elf.name] == 1 to 0 && deck(id!!)[boss.name] == 1 to 1 }
        assertEquals(mapOf(elf.name to 1), runBlocking { owned() })
    }

    @Test fun `cards are looked up for the collection and for a real deck`() {
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        val id = runBlocking { repo.createDeck("Real") }
        var deckId by mutableStateOf<Long?>(null)
        var page by mutableStateOf(0)
        compose.setContent {
            AppTheme {
                Surface {
                    androidx.compose.runtime.key(page) {
                        AddCardsScreen(deckId, null, library, {}, search = { text, _ -> everything.filter { it.name.contains(text, true) }.let { FoundCards(it, it.size) } })
                    }
                }
            }
        }
        await("Find any card")
        compose.onNode(hasSetTextAction()).performTextInput("sol")
        press("Add ${ring.name}")
        until { owned()[ring.name] == 1 }
        press("One more")
        until { owned()[ring.name] == 2 }
        shot("collection")
        press("One fewer")
        until { owned()[ring.name] == 1 }

        deckId = id
        page = 1
        await("Uses your spare copies. Any you don't have are added to your collection.")
        compose.onNode(hasSetTextAction()).performTextInput("elves")
        press("Add ${elf.name}")
        until { deck(id)[elf.name] == 1 to 0 && owned()[elf.name] == 1 }
        tap("I don't have these yet")
        press("One more")
        until { deck(id)[elf.name] == 2 to 1 }
        assertEquals(1, runBlocking { owned() }[elf.name])
    }
}
