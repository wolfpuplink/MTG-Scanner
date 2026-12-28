package com.mtgscanner.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.ImportCard
import com.mtgscanner.app.data.Place
import com.mtgscanner.app.data.Playtest
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.RuleBook
import com.mtgscanner.app.data.RuleHit
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.Zone
import com.mtgscanner.app.data.collectionCsv
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.DeckChange
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.deckEdits
import com.mtgscanner.app.data.deckListText
import com.mtgscanner.app.data.deckProblems
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.parseCollectionText
import com.mtgscanner.app.data.parseDeckText
import com.mtgscanner.app.sync.SyncStore
import com.mtgscanner.app.sync.Synced
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** What's beside a deck, its history and tokens, what's noted about copies, and the rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeckExtrasTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbs = ArrayList<MtgDatabase>()
    private fun phone() = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).allowMainThreadQueries().build().also { dbs += it }
    private val db = phone()
    private val repo = Repository(db, ScryfallClient())
    @After fun close() = dbs.forEach { it.close() }

    private val warrior = card("t-warrior", "Elf Warrior", "Token Creature — Elf Warrior")
    private fun card(id: String, name: String, type: String = "Creature — Elf", parts: String = "[]") = parseCard(
        JSONObject("""{"id":"$id","oracle_id":"o-$name","name":"$name","type_line":"$type","set":"tst","set_name":"Test","collector_number":"$id","rarity":"rare","finishes":["nonfoil","foil"],"legalities":{"modern":"legal"},"all_parts":$parts}"""),
    )

    private val boss = card("boss", "Boss", "Legendary Creature — Elf")
    private val elf = card("elf", "Elf")
    private val elfAlt = card("elf2", "Elf")
    private val bear = card("bear", "Bear")

    private suspend fun fill() = listOf(boss, elf, elfAlt, bear).forEach { repo.saveVersion(it) }
    private suspend fun deck(id: Long) = repo.observeDeckCards(id).first().associate { it.card.id to (it.quantity to it.wanted) }
    private suspend fun beside(id: Long) = repo.observeSideCards(id).first().associate { "${it.board} ${it.card.id}" to it.quantity }

    @Test fun `cards beside a deck don't count, and move in and out`() = runBlocking {
        fill()
        val id = repo.createDeck("Elves")
        repo.changeDeck(id, "elf", false, 2)
        repo.setAside(id, "elf", false, Board.MAYBE)
        repo.addBeside(id, bear, Board.SIDE)
        repo.addBeside(id, bear, Board.SIDE)
        assertEquals(mapOf("elf" to (1 to 0)), deck(id))
        assertEquals(mapOf("MAYBE elf" to 1, "SIDE bear" to 2), beside(id))
        assertEquals("the collection is as it was", mapOf("elf" to 2), repo.collection.first().associate { it.card.id to it.quantity })
        repo.bringIn(id, "elf", Board.MAYBE)
        repo.bringIn(id, "bear", Board.SIDE)
        assertEquals("a spare copy is used, and one that isn't owned is missing", mapOf("elf" to (2 to 0), "bear" to (1 to 1)), deck(id))
        repo.bringIn(id, "elf", Board.MAYBE)
        assertEquals("nothing comes from nothing", 2 to 0, deck(id)["elf"])
        val copy = repo.copyToTestDeck(id)!!
        assertEquals(mapOf("SIDE bear" to 1), beside(copy))
        repo.setNote(id, "  Swing \n")
        assertEquals("Swing", repo.observeNote(id).first())
        repo.deleteDeck(id)
        assertTrue(beside(id).isEmpty() && repo.observeNote(id).first() == null && repo.observeChanges(id).first().isEmpty())
    }

    @Test fun `a sideboard is exported, read back and imported`() = runBlocking {
        fill()
        val id = repo.importDeck("Elves", DeckFormat.MODERN, listOf(ImportCard(elf, 4, false, false)), beside = listOf(
            ImportCard(bear, 2, false, false, Board.SIDE), ImportCard(boss, 1, false, false, Board.MAYBE),
        )) { true }
        assertEquals(mapOf("SIDE bear" to 2, "MAYBE boss" to 1), beside(id))
        assertTrue("importing isn't a change", repo.observeChanges(id).first().isEmpty())
        val text = deckListText(repo.observeDeckCards(id).first(), repo.observeSideCards(id).first())
        assertEquals("4 Elf (TST) elf\n\nSideboard\n2 Bear (TST) bear\n\nMaybeboard\n1 Boss (TST) boss", text)
        assertEquals(listOf(null, Board.SIDE, Board.MAYBE), parseDeckText(text).lines.map { it.board })

        fun items(card: com.mtgscanner.app.data.Card, n: Int) = listOf(DeckCardItem(card, false, n, false))
        val main = items(card("f", "Forest", "Basic Land — Forest"), 56) + items(elf, 4)
        val modernBear = items(bear, 4)
        assertEquals(emptyList<String>(), deckProblems(DeckFormat.MODERN, main.map { it.copy(card = it.card.copy(legalities = "modern:legal")) }, modernBear))
        assertEquals(
            listOf("16 cards in the sideboard; the most is 15.", "5 copies of Elf; the limit is 4."),
            deckProblems(DeckFormat.MODERN, main, items(elfAlt, 1) + items(card("m", "Mountain", "Basic Land — Mountain"), 15)),
        )
    }

    @Test fun `a deck's history can be gone back through`() = runBlocking {
        fill()
        val id = repo.createDeck("Elves")
        repo.setDeckFormat(id, DeckFormat.COMMANDER)
        repo.changeDeck(id, "boss", false, 1)
        repo.toggleCommander(id, "boss", false)
        repo.changeDeck(id, "elf", false, 3)
        // As if that was yesterday.
        val day = 24 * 60 * 60 * 1000L
        db.openHelper.writableDatabase.execSQL("UPDATE deck_changes SET at = at - $day")
        repo.changeDeck(id, "bear", false, 1)
        repo.changeDeck(id, "elf", false, -1)
        repo.changeDeck(id, "boss", false, -1)
        repo.replaceCopy(Place.InDeck(id), "elf", false, "elf2", false)
        val edits = deckEdits(repo.observeChanges(id).first())
        assertEquals(listOf(listOf("Bear" to 1, "Boss" to -1, "Elf" to -1), listOf("Boss" to 1, "Elf" to 3)), edits.map { e -> e.changes.map { it.card.name to it.delta } })
        assertEquals("nothing is left of trying a card", 4, run {
            repo.changeDeck(id, "bear", true, 1); repo.changeDeck(id, "bear", true, -1)
            deckEdits(repo.observeChanges(id).first())[0].changes.size + 1
        })

        repo.goBack(id, edits[0].since)
        val cards = repo.observeDeckCards(id).first()
        assertEquals(mapOf("Boss" to 1, "Elf" to 3), cards.groupBy { it.card.name }.mapValues { (_, c) -> c.sumOf { it.quantity } })
        assertEquals("the copies are still owned, so none are missing", 0, cards.sumOf { it.wanted })
        assertTrue("it leads the deck again", cards.single { it.card.id == "boss" }.commander)
        assertEquals("what was undone is gone", 1, deckEdits(repo.observeChanges(id).first()).size)

        repo.goBack(id, edits[1].since)
        assertTrue(repo.observeDeckCards(id).first().isEmpty())
        assertEquals("going back is a change of its own by now", listOf("Boss" to -1, "Elf" to -3), deckEdits(repo.observeChanges(id).first())[0].changes.map { it.card.name to it.delta })
    }

    @Test fun `history doesn't grow for ever`() = runBlocking {
        fill()
        val id = repo.createDeck("Elves")
        repeat(505) { db.dao().upsertChange(DeckChange(deckId = id, cardId = "elf", foil = false, delta = 1, commander = false, at = it.toLong())) }
        repo.changeDeck(id, "elf", false, 1)
        val rows = repo.observeChanges(id).first()
        assertEquals(500 to 6L, rows.size to rows.last().at)
    }

    @Test fun `what's noted about copies follows them`() = runBlocking {
        fill()
        suspend fun noted(id: String) = repo.observeDetails(id).first().map { listOf(it.foil, it.condition, it.language, it.quantity) }
        repo.changeCollection("elf", false, 3)
        repo.setDetail(null, CopyDetail("elf", false, "PLAYED", "de", 2))
        repo.setDetail(null, CopyDetail("elf", false, "MINT", "", 5))
        assertEquals("never more than there are", listOf(listOf(false, "MINT", "", 1), listOf(false, "PLAYED", "de", 2)), noted("elf"))
        val mint = repo.observeDetails("elf").first().first()
        repo.setDetail(mint, null)
        repo.setLabel("elf", " Signed|twice ", true)
        repo.setLabel("elf", "Favourite", true)

        repo.changeCollection("elf", false, -1)
        assertEquals("the plain copy goes first", listOf(listOf(false, "PLAYED", "de", 2)), noted("elf"))
        repo.replaceCopy(Place.Collection, "elf", false, "elf", true)
        assertEquals(listOf(listOf(false, "PLAYED", "de", 1), listOf(true, "PLAYED", "de", 1)), noted("elf"))
        repo.replaceCopy(Place.Collection, "elf", false, "elf2", false)
        repo.replaceCopy(Place.Collection, "elf", true, "elf2", true)
        assertEquals(emptyList<Any>() to 2, noted("elf") to noted("elf2").size)
        val extras = repo.extras.first()
        assertEquals("labels go along once no copy is left", setOf("elf2") to setOf("Signed/twice", "Favourite"), extras.keys to extras.getValue("elf2").labels.toSet())

        val owned = repo.collection.first()
        fun fits(filter: CardFilter) = owned.count { filter.matches(it, emptyList(), extras[it.card.id]) }
        assertEquals(listOf(2, 0, 2, 0, 0), listOf(
            fits(CardFilter(labels = setOf("Favourite"))), fits(CardFilter(labels = setOf("Gift"))), fits(CardFilter(conditions = setOf("PLAYED"), languages = setOf("de"))),
            fits(CardFilter(conditions = setOf("MINT"))), fits(CardFilter(languages = setOf("fr"))),
        ))
        repo.changeCollection("elf2", false, 2)
        val lines = parseCollectionText(collectionCsv(repo.collection.first(), repo.extras.first()))
        assertEquals(listOf(Triple(2, "", ""), Triple(1, "PLAYED", "de"), Triple(1, "PLAYED", "de")), lines.map { Triple(it.quantity, it.condition, it.language) })

        repo.importCollection(listOf(ImportCard(bear, 2, false, false, condition = "GOOD"), ImportCard(bear, 1, false, false)), null)
        assertEquals(listOf(listOf(false, "GOOD", "", 2)), noted("bear"))
    }

    @Test fun `all of it reaches another phone`() = runBlocking {
        fill()
        val id = repo.createDeck("Elves")
        repo.changeDeck(id, "elf", false, 2)
        repo.addBeside(id, bear, Board.MAYBE)
        repo.setNote(id, "It's | \"odd\"\nand é")
        repo.setDetail(null, CopyDetail("elf", false, "", "ja", 1))
        repo.setLabel("elf", "Signed", true)
        val sent = SyncStore(db).read().records

        val other = phone()
        val there = Repository(other, ScryfallClient())
        // Rows on the other phone have other numbers.
        repeat(3) { there.createDeck("Old $it").let { d -> there.deleteDeck(d) } }
        SyncStore(other).apply(emptyMap(), sent, Synced("me", listOf(1)))
        assertEquals("beside the deck and in its history too", setOf("elf", "bear"), other.dao().cardsWithoutDetails().toSet())
        listOf(elf, bear).forEach { there.saveVersion(it) }
        val copy = there.decks.first().single().id
        assertTrue(copy != id)
        assertEquals("bear", there.observeSideCards(copy).first().single().card.id)
        assertEquals("It's | \"odd\"\nand é", there.observeNote(copy).first())
        assertEquals(2, there.observeChanges(copy).first().single().delta)
        assertEquals(listOf("Signed") to "ja", there.extras.first().getValue("elf").let { it.labels to it.details.single().language })
        assertEquals("nothing changes on the way", sent.mapValues { it.value.value }, SyncStore(other).read().records.mapValues { it.value.value })
        there.deleteDeck(copy)
        there.setLabel("elf", "Signed", false)
        assertEquals(setOf("own", "copy"), SyncStore(other).read().records.keys.map { it.substringBefore('|') }.toSet())
    }

    @Test fun `tokens are found, shown once and made in a playtest`() = runBlocking {
        val parts = """[{"id":"maker","component":"combo_piece","type_line":"Creature"},{"id":"t-warrior","component":"token","type_line":"Token Creature — Elf Warrior"},{"id":"e","component":"combo_piece","type_line":"Emblem — Elf"}]"""
        val maker = card("maker", "Maker", parts = parts)
        assertEquals("t-warrior,e", maker.tokens)
        assertEquals("", bear.tokens)
        val other = card("other", "Other", parts = """[{"id":"t-alt","component":"token","type_line":"Token Creature"}]""")
        val alt = card("t-alt", "Elf Warrior", "Token Creature — Elf Warrior")
        listOf(maker, other, warrior, alt, card("e", "Elf Emblem", "Emblem — Elf"), bear).forEach { repo.saveVersion(it) }
        val id = repo.createDeck("Elves")
        listOf("maker", "other", "bear").forEach { repo.changeDeck(id, it, false, 1) }
        assertEquals(listOf("Elf Emblem" to listOf("Maker"), "Elf Warrior" to listOf("Maker", "Other")), repo.deckTokens(id).map { it.card.name to it.makers })

        val game = Playtest.start(listOf(DeckCardItem(bear, false, 10, false)), multiplayer = false).keep(emptySet()).make(warrior).make(warrior)
        val tokens = game[Zone.FIELD]
        assertEquals(12, game.zones.values.flatten().map { it.id }.distinct().size)
        assertEquals(1, game.move(tokens[0].id, Zone.HAND)[Zone.FIELD].size)
        assertEquals("a token is gone once it leaves", 11, game.move(tokens[0].id, Zone.GRAVEYARD).zones.values.sumOf { it.size })
    }

    // ---------- Rules ----------

    private val sample = """
        Magic: The Gathering Comprehensive Rules

        These rules are effective as of November 6, 2026.

        Contents

        1. Game Concepts
        100. General
        7. Additional Rules
        702. Keyword Abilities
        Glossary
        Credits

        1. Game Concepts

        100. General

        100.1. These rules apply to any game with two or more players.

        100.1a A two-player game begins with only two players.

        7. Additional Rules

        702. Keyword Abilities

        702.2. Deathtouch

        702.2a Deathtouch is a static ability.

        702.19. Trample

        702.19b The attacker’s controller assigns damage. A creature with deathtouch needs only one.
        Example: A 6/6 with trample is blocked.
        Example: Another.

        Glossary

        Deathtouch
        A keyword ability that causes damage to be destructive. See rule 702.2, “Deathtouch.”

        Trample
        1. A keyword ability.
        2. See rule 702.19, “Trample.”

        Credits

        Somebody
    """.trimIndent().replace("\n", "\r\n")

    @Test fun `the rules are read and searched`() {
        val book = RuleBook.parse("\uFEFF$sample")!!
        assertEquals("November 6, 2026", book.effective)
        assertEquals(listOf("Game Concepts" to 1, "Additional Rules" to 1), book.chapters.map { it.title to it.sections.size })
        assertEquals(listOf("702.2", "702.2a", "702.19", "702.19b"), book.section("702.2a")!!.rules.map { it.number })
        assertEquals(listOf("A 6/6 with trample is blocked.", "Another."), book.section("702")!!.rules.last().examples)
        assertEquals(listOf("Deathtouch" to "702.2", "Trample" to "702.19"), book.glossary.map { it.name to it.rule })
        fun found(query: String) = book.search(query).map { if (it is RuleHit.InRules) it.rule.number else (it as RuleHit.Glossary).term.name }
        assertEquals(listOf("Deathtouch", "702.2", "702.2a", "702.19b"), found("deathtouch"))
        assertEquals("quotes can be plain", listOf("702.19b"), found("attacker's damage"))
        assertEquals(listOf("702.19", "702.19b"), found("702.19."))
        assertEquals(emptyList<String>(), found("xyzzy") + found("a"))
        assertNull(RuleBook.parse("<html>Not found</html>"))
        assertEquals("https://media.wizards.com/2026/downloads/MagicCompRules%2020261106.txt", rulesLink("""<a href="https://media.wizards.com/2026/downloads/MagicCompRules 20261106.docx">x</a><a href="https://media.wizards.com/2026/downloads/MagicCompRules 20261106.txt">y</a>"""))
        // The file as published, when there's a copy to try.
        System.getenv("RULES_FILE")?.let { path ->
            val real = RuleBook.parse(File(path).readText())!!
            println("RULES ${real.effective} ${real.chapters.map { it.number + ":" + it.sections.size }} rules ${real.chapters.sumOf { c -> c.sections.sumOf { it.rules.size } }} terms ${real.glossary.size}")
            listOf("trample", "commander damage", "702.2", "state-based actions", "stack").forEach { q ->
                val at = System.nanoTime()
                val hits = real.search(q)
                println("RULES $q ${(System.nanoTime() - at) / 1_000_000} ms " + hits.take(5).map { if (it is RuleHit.InRules) it.rule.number else (it as RuleHit.Glossary).term.name })
            }
        }
    }

    @Test fun `the rules are kept, renewed, and survive a bad connection`() = runBlocking {
        val file = File(context.cacheDir, "rules-test.txt").apply { delete() }
        var tries = 0
        var answer: () -> String = { throw IOException() }
        fun store() = RulesStore(file) { tries++; answer() }
        store().run { open(); assertTrue(state.value.failed && state.value.book == null) }
        answer = { sample }
        store().run { open(); assertEquals(2, state.value.book!!.chapters.size); open() }
        store().run { open(); assertTrue(state.value.book != null) }
        assertEquals("only what's needed is downloaded", 2, tries)
        answer = { "<html>Sorry</html>" }
        store().run { open(System.currentTimeMillis() + 20L * 24 * 60 * 60 * 1000); assertTrue(state.value.book != null && state.value.failed) }
        assertEquals(3 to sample, tries to file.readText())
    }
}
