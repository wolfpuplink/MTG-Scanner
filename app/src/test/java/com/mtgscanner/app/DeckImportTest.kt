package com.mtgscanner.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.db.Filing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DeckImportTest {

    private lateinit var db: MtgDatabase
    private lateinit var repo: Repository
    private val bear = card("bear", "Bear", "Creature")
    private val bearAlt = card("bear-alt", "Bear", "Creature")
    private val elf = card("elf", "Elf", "Creature")
    private val forest = card("forest", "Forest", "Basic Land — Forest")

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MtgDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = Repository(db, ScryfallClient())
        db.dao().upsertCards(listOf(bear, bearAlt, elf, forest))
    }

    @After fun close() = db.close()

    private fun card(id: String, name: String, type: String): Card = parseCard(
        JSONObject().put("id", id).put("name", name).put("set", "tst").put("set_name", "Test").put("type_line", type)
            .put("collector_number", id).put("rarity", "rare").put("prices", JSONObject().put("eur", "1.00"))
    )

    private suspend fun owned() = repo.collection.first().associate { "${it.card.id}${if (it.foil) "*" else ""}" to it.quantity }
    /** Quantity and how many of them are wanted. */
    private suspend fun deck(id: Long) =
        repo.observeDeckCards(id).first().associate { "${it.card.id}${if (it.foil) "*" else ""}" to (it.quantity to it.wanted) }

    @Test fun `reads the formats sites export`() {
        val arena = parseDeckText("About\nName My deck\n\nCommander\n1 Lathril, Blade of the Elves (KHC) 1\n\nDeck\n1 Fire // Ice (DMR) 215\n10 Forest\n\nSideboard\n2 Duress")
        assertEquals(
            listOf(
                DeckLine(1, "Lathril, Blade of the Elves", "KHC", "1", commander = true),
                DeckLine(1, "Fire // Ice", "DMR", "215"), DeckLine(10, "Forest"), DeckLine(2, "Duress", board = Board.SIDE),
            ), arena.lines,
        )
        val archidekt = parseDeckText("1x Sol Ring (c21) 263 *F* [Ramp] ^Have,#37d67a^\n1x Elf (tst) 2 [Commander{top}]\n1x Bear [Maybeboard{noDeck}{noPrice}]")
        assertEquals(listOf(DeckLine(1, "Sol Ring", "c21", "263", foil = true), DeckLine(1, "Elf", "tst", "2", commander = true), DeckLine(1, "Bear", board = Board.MAYBE)), archidekt.lines)
        val plain = parseDeckText("// Creatures (2)\n2 Bear\nSB: 1 Elf\n\n// Lands\nForest\n1 Borrowing 100,000 Arrows\n1 _____ Goblin")
        assertEquals(listOf(2 to "Bear", 1 to "Elf", 1 to "Forest", 1 to "Borrowing 100,000 Arrows", 1 to "_____ Goblin"), plain.lines.map { it.quantity to it.name })
        assertEquals(listOf("Elf"), plain.lines.filter { it.board == Board.SIDE }.map { it.name })
        assertEquals(3, parseDeckText("1 Bear\n\nTokens\n3 Elf Warrior").leftOut)
        assertEquals(emptyList<DeckLine>(), parseDeckText("Creatures (12)\nInstants: \n\n").lines)
        assertEquals(nameKey("Lim-Dûl's Vault"), nameKey("lim-dul’s vault"))
    }

    @Test fun `missing cards stay out of the collection`() = runBlocking {
        repo.changeCollection("bear", false, 1)
        repo.changeCollection("bear-alt", true, 1)
        val busy = repo.createDeck("Busy")
        repo.changeDeck(busy, "bear", false, 1)
        val list = listOf(ImportCard(bear, 3, false, false), ImportCard(elf, 1, false, true), ImportCard(forest, 10, false, false))

        val deck = repo.importDeck("New", DeckFormat.COMMANDER, list) { it.isBasic }
        assertEquals("a spare copy of any version is used, a busy one isn't",
            mapOf("bear-alt*" to (1 to 0), "bear" to (2 to 2), "elf" to (1 to 1), "forest" to (10 to 0)), deck(deck))
        assertEquals(mapOf("bear" to 1, "bear-alt*" to 1, "forest" to 10), owned())
        assertEquals(3, repo.decks.first().first { it.id == deck }.wanted)

        // Scanning another version into the deck fills the gap, commander included.
        repo.addToSession(bearAlt, Filing(owned = true, deckId = deck))
        assertEquals(1 to 1, deck(deck)["bear"])
        assertEquals(1 to 0, deck(deck)["bear-alt"])
        repo.gotCard(deck, "elf", false)
        assertEquals(listOf(1 to 0, 1, true), listOf(deck(deck)["elf"], owned()["elf"], repo.observeDeckCards(deck).first().first { it.card.id == "elf" }.commander))

        // A copy that turns up spare is used rather than counted twice.
        repo.changeDeck(busy, "bear", false, -1)
        assertEquals(true, "Bear" in repo.spareCounts.first())
        repo.gotCard(deck, "bear", false)
        assertEquals(1 to 0, deck(deck)["bear"])
        assertEquals(1, owned()["bear"])
    }

    @Test fun `undoing a scan lists the card as missing again`() = runBlocking {
        val deck = repo.importDeck("New", DeckFormat.COMMANDER, listOf(ImportCard(bear, 1, false, true))) { false }
        val scan = repo.addToSession(bearAlt, Filing(owned = true, deckId = deck))
        assertEquals(mapOf("bear-alt" to (1 to 0)), deck(deck))
        repo.replaceCopy(Place.InSession(scan), "bear-alt", false, "bear-alt", true)
        repo.moveSessionCards(listOf(scan), Filing(owned = true))
        assertEquals(mapOf("bear" to (1 to 1)), deck(deck))
        assertEquals(true, repo.observeDeckCards(deck).first().single().commander)

        repo.moveSessionCards(listOf(scan), Filing(owned = true, deckId = deck))
        repo.removeFromSession(scan)
        assertEquals(mapOf("bear" to (1 to 1)) to emptyMap<String, Int>(), deck(deck) to owned())

        // A copy that was only added on top leaves nothing behind, nor does one the user has taken out since.
        repo.removeFromSession(repo.addToSession(elf, Filing(owned = true, deckId = deck)))
        val again = repo.addToSession(bear, Filing(owned = true, deckId = deck))
        repo.changeDeck(deck, "bear", false, -1)
        repo.removeFromSession(again)
        assertEquals(emptyMap<String, Any>(), deck(deck))
    }

    @Test fun `wanted copies change version and leave without touching the collection`() = runBlocking {
        val deck = repo.importDeck("New", null, listOf(ImportCard(bear, 2, false, false))) { false }
        repo.replaceCopy(Place.InDeck(deck), "bear", false, "bear-alt", true)
        assertEquals(mapOf("bear" to (1 to 1), "bear-alt*" to (1 to 1)), deck(deck))
        repo.changeDeck(deck, "bear", false, -1)
        assertEquals(mapOf("bear-alt*" to (1 to 1)), deck(deck))
        assertEquals(emptyMap<String, Int>(), owned())
        assertEquals(1, repo.importDeck("All", null, listOf(ImportCard(elf, 4, true, false))) { true }.let { owned().size })
        assertEquals(4, owned()["elf*"])
        assertEquals("2 Bear\n1 Elf", wantedText(listOf("Bear" to 1, "Elf" to 1, "Bear" to 1)))
    }
}
