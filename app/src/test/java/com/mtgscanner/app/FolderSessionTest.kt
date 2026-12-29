package com.mtgscanner.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.Place
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.costToFinish
import com.mtgscanner.app.data.db.CardSet
import com.mtgscanner.app.data.db.Filing
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.db.SetProgress
import com.mtgscanner.app.data.needsDownload
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.setSlots
import com.mtgscanner.app.ui.percent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** Folders, scan sessions and set completion. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FolderSessionTest {

    private lateinit var db: MtgDatabase
    private lateinit var repo: Repository
    private val bear = card("bear", "Bear", "1", "2.00")
    private val bearAlt = card("bear-alt", "Bear", "300", "9.00")
    private val elf = card("elf", "Elf", "2", "0.50")
    private val ox = card("ox", "Ox", "10", "3.00")

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MtgDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = Repository(db, ScryfallClient())
        db.dao().upsertCards(listOf(bear, bearAlt, elf, ox))
    }

    @After fun close() = db.close()

    private fun card(id: String, name: String, number: String, eur: String): Card = parseCard(
        JSONObject().put("id", id).put("name", name).put("set", "tst").put("set_name", "Test")
            .put("collector_number", number).put("rarity", "rare").put("prices", JSONObject().put("eur", eur))
    )

    private suspend fun owned(id: String) = repo.observeOwned(id).first().associate { it.foil to it.quantity }
    private suspend fun folder(id: Long) = repo.observeFolderCards(id).first().map { Triple(it.card.id, it.foil, it.quantity) }
    private suspend fun deck(id: Long) = repo.observeDeckCards(id).first().map { it.card.id to it.quantity }

    @Test fun `many cards move or go at once, but not those in decks`() = runBlocking {
        val a = repo.createFolder("Trades")
        val b = repo.createFolder("Binder")
        val deck = repo.createDeck("Deck")
        repo.changeCollection("bear", false, 5)
        repo.changeCollection("bear", true, 1)
        repo.changeCollection("elf", false, 2)
        repo.changeDeck(deck, "bear", false, 1)
        repo.changeFolder(a, "bear", false, 2)
        repo.changeFolder(b, "bear", false, 1)
        val decked = repo.observeDeckCards(deck).first().sumOf { it.quantity - it.wanted }
        val bears = owned("bear").getValue(false)

        // Of everything, asking for more than is free. What's in the box already isn't counted twice.
        repo.moveCards(repo.collection.first(), null, b)
        assertEquals(emptyList<Any>(), folder(a))
        assertEquals(setOf(Triple("bear", false, bears - decked), Triple("bear", true, 1), Triple("elf", false, 2)), folder(b).toSet())
        assertEquals(emptyList<Any>(), repo.unsorted.first())
        assertEquals("nothing is made or lost", mapOf(false to bears, true to 1), owned("bear"))

        // Some from one box to another, and some back among the unsorted.
        repo.moveCards(repo.observeFolderCards(b).first().filter { it.card.id == "bear" }, b, a)
        repo.moveCards(repo.observeFolderCards(b).first(), b, null)
        assertEquals(emptyList<Any>(), folder(b))
        assertEquals(setOf(Triple("bear", false, bears - decked), Triple("bear", true, 1)), folder(a).toSet())
        assertEquals(listOf("elf" to 2), repo.unsorted.first().map { it.card.id to it.quantity })

        // Unsorted ones go without touching a box, and those of a box without touching the unsorted.
        repo.changeCollection("bear", false, 1)
        repo.deleteCards(repo.unsorted.first().filter { it.card.id == "bear" }, null)
        assertEquals(setOf(Triple("bear", false, bears - decked), Triple("bear", true, 1)), folder(a).toSet())
        repo.deleteCards(repo.observeFolderCards(a).first(), a)
        assertEquals(emptyList<Any>(), folder(a))
        assertEquals(mapOf(false to decked), owned("bear"))
        assertEquals(mapOf(false to 2), owned("elf"))

        repo.deleteCards(repo.collection.first(), null)
        assertEquals("the deck keeps its own", listOf("bear" to decked), repo.collection.first().map { it.card.id to it.quantity })
        assertEquals(listOf("bear" to 1), deck(deck))
    }

    @Test fun `folders hold copies from the collection`() = runBlocking {
        val a = repo.createFolder("Trades")
        val b = repo.createFolder("Binder")
        repo.changeCollection("bear", false, 3)
        repo.changeFolder(a, "bear", false, 1)
        repo.changeFolder(b, "bear", false, 1)
        assertEquals("filing uses copies already owned", mapOf(false to 3), owned("bear"))
        assertEquals(listOf(1), repo.unsorted.first().map { it.quantity })

        repo.addToFolder(a, repo.unsorted.first())
        assertEquals(emptyList<Any>(), repo.unsorted.first())
        repo.changeFolder(a, "bear", false, 1)
        assertEquals("one more than owned is a new copy", mapOf(false to 4), owned("bear"))
        assertEquals(listOf("Binder" to 1, "Trades" to 3), repo.folders.first().map { it.name to it.cardCount })
        assertEquals(6.0, repo.folders.first().last().value, 0.001)

        repo.changeCollection("bear", false, -3)
        assertEquals("folders never hold more than is owned", 1, folder(a).sumOf { it.third } + folder(b).sumOf { it.third })
        repo.deleteFolder(a)
        repo.deleteFolder(b)
        assertEquals("cards outlive their folder", mapOf(false to 1), owned("bear"))
    }

    @Test fun `a copy is in a box or a deck, not both`() = runBlocking {
        val box = repo.createFolder("Box")
        val deck = repo.createDeck("Bears")
        suspend fun places() = listOf(repo.unsorted, repo.inDecks).map { f -> f.first().sumOf { it.quantity } } + folder(box).sumOf { it.third }
        repo.changeCollection("bear", false, 3)
        repo.changeFolder(box, "bear", false, 2)
        repo.changeDeck(deck, "bear", false, 1)
        assertEquals("the unsorted one goes first", listOf(0, 1, 2), places())
        repo.changeDeck(deck, "bear", false, 1)
        assertEquals("then one out of the box", listOf(0, 2, 1), places())
        repo.changeDeck(deck, "bear", false, -1)
        assertEquals("back to unsorted", listOf(1, 1, 1), places())
        repo.changeFolder(box, "bear", false, 2)
        assertEquals("one was free, one is new", listOf(0, 1, 3) to mapOf(false to 4), places() to owned("bear"))
        repo.replaceCopy(Place.InDeck(deck), "bear", false, "bear-alt", false)
        assertEquals("the box keeps its own", listOf(0, 1, 3), places())
        assertEquals(listOf(Triple("bear", false, 3)), folder(box))

        // As it could be before this version.
        db.dao().upsertFolderCard(com.mtgscanner.app.data.db.FolderCard(box, "bear-alt", false, 1))
        repo.tidyFolders()
        assertEquals(listOf(Triple("bear", false, 3)), folder(box))
        val scan = repo.addToSession(elf, Filing(owned = true, deckId = deck))
        repo.moveSessionCards(listOf(scan), Filing(owned = true, folderId = box))
        assertEquals("from a deck to a box", listOf(0, 1, 4), places())
        repo.moveSessionCards(listOf(scan), Filing(owned = true, deckId = deck))
        assertEquals("and back", listOf(0, 2, 3), places())
    }

    @Test fun `corrected cards stay in their folder`() = runBlocking {
        val a = repo.createFolder("Binder")
        repo.changeFolder(a, "bear", false, 1)
        assertEquals(listOf(Place.InFolder(a)), repo.copies("bear").map { it.place })
        repo.replaceCopy(Place.InFolder(a), "bear", false, "bear", true)
        repo.replaceCopy(Place.Collection, "bear", true, "bear-alt", true)
        assertEquals(listOf(Triple("bear-alt", true, 1)), folder(a))
        assertEquals(mapOf(true to 1) to emptyMap<Boolean, Int>(), owned("bear-alt") to owned("bear"))
    }

    @Test fun `a session moves in one go`() = runBlocking {
        val ids = listOf(bear, bear, elf).map { repo.addToSession(it, Filing()) }
        val summary = repo.sessions.first().single()
        assertEquals(listOf(3, 3), listOf(summary.cardCount, summary.unfiled))
        assertEquals(4.5, summary.value, 0.001)
        assertTrue(summary.isOpen())
        assertFalse(summary.isOpen(summary.lastScanAt + 4 * 3_600_000))
        assertEquals("unsorted scans aren't owned yet", emptyMap<Boolean, Int>(), owned("bear"))

        val folder = repo.createFolder("Binder")
        val deck = repo.createDeck("Elves")
        repo.moveSessionCards(ids, Filing(owned = true, folderId = folder))
        assertEquals(listOf(Triple("bear", false, 2), Triple("elf", false, 1)), folder(folder))
        assertEquals(mapOf(false to 2), owned("bear"))

        repo.moveSessionCards(ids, Filing(owned = true, deckId = deck))
        assertEquals(emptyList<Any>(), folder(folder))
        assertEquals(listOf("bear" to 2, "elf" to 1), deck(deck))
        assertEquals(mapOf(false to 2), owned("bear"))

        repo.moveSessionCards(ids.take(1), Filing(owned = true))
        assertEquals(listOf("bear" to 1, "elf" to 1), deck(deck))
        assertEquals(mapOf(false to 2) to mapOf(false to 1), owned("bear") to owned("elf"))

        repo.removeFromSession(ids[2])
        assertEquals(listOf("bear" to 1) to emptyMap<Boolean, Int>(), deck(deck) to owned("elf"))
        assertEquals(0, repo.sessions.first().single().unfiled)

        repo.finishSession(summary.session.id)
        repo.addToSession(ox, Filing())
        assertEquals(listOf(1, 2), repo.sessions.first().map { it.cardCount })
        repo.deleteDeck(deck)
        assertEquals("its cards are still in the collection", listOf(1, 0), repo.sessions.first().map { it.unfiled })
    }

    @Test fun `a session follows later changes`() = runBlocking {
        val id = repo.addToSession(bear, Filing(owned = true))
        repo.replaceCopy(Place.Collection, "bear", false, "bear", true)
        val mine = repo.createFolder("Mine")
        repo.changeFolder(mine, "bear", true, 1)
        val other = repo.createFolder("Other")
        repo.moveSessionCards(listOf(id), Filing(owned = true, folderId = other))
        assertEquals("one foil copy, in one folder", mapOf(true to 1), owned("bear"))
        assertEquals(emptyList<Any>() to listOf(Triple("bear", true, 1)), folder(mine) to folder(other))

        repo.replaceCopy(Place.InSession(id), "bear", true, "bear-alt", false)
        assertEquals(listOf(Triple("bear-alt", false, 1)), folder(other))
        assertEquals("bear-alt", repo.observeSessionCards(repo.sessions.first().single().session.id).first().single().card.id)
    }

    @Test fun `decks use the collection's copies and add what's missing`() = runBlocking {
        val a = repo.createDeck("A")
        val b = repo.createDeck("B")
        repo.changeCollection("bear", false, 1)
        repo.changeDeck(a, "bear", false, 1)
        assertEquals("already owned", mapOf(false to 1), owned("bear"))
        repo.changeDeck(b, "bear", false, 2)
        assertEquals("a card is in one deck at a time", mapOf(false to 3), owned("bear"))

        repo.changeCollection("bear", false, -2)
        repo.changeDeck(a, "bear", false, 1)
        assertEquals("only the new card is added", mapOf(false to 2), owned("bear"))
        repo.deleteDeck(b)
        repo.changeDeck(a, "bear", false, -1)
        assertEquals("taking cards out of a deck keeps them", mapOf(false to 2), owned("bear"))
    }

    @Test fun `correcting a card in a deck corrects the collection and the other way round`() = runBlocking {
        val deck = repo.createDeck("A")
        repo.changeDeck(deck, "bear", false, 1)
        assertEquals(listOf(Place.InDeck(deck)), repo.copies("bear").map { it.place })
        repo.replaceCopy(Place.InDeck(deck), "bear", false, "bear-alt", false)
        assertEquals(mapOf(false to 1) to emptyMap<Boolean, Int>(), owned("bear-alt") to owned("bear"))
        repo.replaceCopy(Place.Collection, "bear-alt", false, "bear-alt", true)
        assertEquals(listOf(true to 1), repo.observeDeckCards(deck).first().map { it.foil to it.quantity })
        assertEquals(mapOf(true to 1), owned("bear-alt"))

        val scan = repo.addToSession(elf, Filing(owned = true, deckId = deck))
        repo.replaceCopy(Place.InSession(scan), "elf", false, "elf", true)
        assertEquals(mapOf(true to 1), owned("elf"))
        repo.removeFromSession(scan)
        assertEquals(emptyMap<Boolean, Int>() to 1, owned("elf") to repo.observeDeckCards(deck).first().size)
    }

    @Test fun `a bracket is forgotten when the deck changes`() = runBlocking {
        val deck = repo.createDeck("A")
        suspend fun bracketAfter(change: suspend () -> Unit): Int? {
            db.dao().setBracket(deck, 3, 1)
            change()
            return repo.decks.first().single().bracket
        }
        assertEquals(null, bracketAfter { repo.changeDeck(deck, "bear", false, 1) })
        assertEquals(null, bracketAfter { repo.toggleCommander(deck, "bear", false) })
        assertEquals(null, bracketAfter { repo.replaceCopy(Place.InDeck(deck), "bear", false, "bear-alt", false) })
        assertEquals(null, bracketAfter { repo.setDeckFormat(deck, DeckFormat.COMMANDER) })
        assertEquals(3, bracketAfter { repo.renameDeck(deck, "B") })
    }

    @Test fun `set completion`() = runBlocking {
        repo.changeCollection("bear-alt", true, 2)
        db.dao().upsertSet(CardSet("TST", "2024-02-09", cards = 3, versions = 4, fetchedAt = 1))
        val set = repo.sets.first().single()
        assertEquals(listOf(1, 3), listOf(set.ownedCards, set.totalCards))

        val cards = repo.observeSetCards("TST").first()
        val byName = setSlots(cards, everyVersion = false)
        assertEquals(listOf("bear-alt" to 2, "elf" to 0, "ox" to 0), byName.map { it.card.id to it.quantity })
        assertEquals(3.5, costToFinish(cards, everyVersion = false), 0.001)
        assertEquals(listOf("bear", "elf", "ox", "bear-alt"), setSlots(cards, everyVersion = true).map { it.card.id })
        assertEquals(5.5, costToFinish(cards, everyVersion = true), 0.001)
        assertEquals(listOf("0%", "<1%", "99%", "100%"), listOf(percent(0, 9), percent(1, 300), percent(299, 300), percent(3, 3)))
    }

    @Test fun `new sets are checked again until they settle`() {
        val now = LocalDate.of(2026, 12, 23).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        fun due(released: String, daysAgo: Long?) = SetProgress(
            "TST", "Test", 1, 0.0, released, 3, daysAgo?.let { now - it * 86_400_000 },
        ).needsDownload(now)
        assertTrue(due("2026-12-01", null))
        assertFalse(due("2026-12-01", 1))
        assertTrue(due("2026-12-01", 5))
        assertFalse(due("2020-01-01", 400))
    }

    @Test fun `a scan's version changes wherever it has been put`() = runBlocking {
        val alt = com.mtgscanner.app.data.Printing(bearAlt, "2024-01-01", emptyList(), false)
        suspend fun scan(id: Long) = repo.sessions.first().flatMap { repo.observeSessionCards(it.session.id).first() }.single { it.sessionCardId == id }
        repo.recordScan(bear)
        val loose = repo.addToSession(bear, Filing())
        assertEquals("a scan that isn't put away can be chosen too", listOf(Place.InSession(loose)), repo.copies("bear").map { it.place })
        assertTrue(repo.setScanVersion(loose, alt))
        assertEquals("bear-alt", scan(loose).card.id)
        assertEquals(emptyMap<Boolean, Int>(), owned("bear-alt"))
        assertEquals("the history too", listOf("bear-alt"), repo.history.first().map { it.card.id })

        val a = repo.createFolder("A")
        val b = repo.createFolder("B")
        val boxed = repo.addToSession(bear, Filing(owned = true, folderId = a))
        // Moved by hand, which the session doesn't know about.
        repo.moveCards(repo.collection.first(), null, b)
        assertTrue(repo.setScanVersion(boxed, alt))
        assertEquals("bear-alt", scan(boxed).card.id)
        assertEquals(emptyList<Any>() to listOf(Triple("bear-alt", false, 1)), folder(a) to folder(b))
        assertEquals(emptyMap<Boolean, Int>(), owned("bear"))

        repo.removeFromSession(loose)
        assertEquals("gone", false, repo.setScanVersion(loose, alt))
    }
}
