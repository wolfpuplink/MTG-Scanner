package com.mtgscanner.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.GameOutcome
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.BoxProduct
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.parseBoxCatalog
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.search
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DataTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MtgDatabase
    private lateinit var repo: Repository

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).build()
        repo = Repository(db, ScryfallClient())
    }

    @After fun close() = db.close()

    private fun card(id: String, cardmarketId: Int, foilOnly: Boolean = false) = Card(
        id = id, name = "Card $id", manaCost = null, typeLine = null, oracleText = null, flavorText = null,
        power = null, toughness = null, loyalty = null, setName = "Set", setCode = "SET", collectorNumber = "1",
        rarity = "Rare", artist = null, imageUrls = emptyList(), scryfallUrl = "", priceEur = "9.99",
        priceEurFoil = null, priceUsd = null, priceUsdFoil = null, cardmarketId = cardmarketId, foilOnly = foilOnly,
    )

    private fun guide(json: String) = File.createTempFile("guide", ".json").apply { writeText(json) }

    private val sampleGuide = """{"version":1,"createdAt":"2026-12-22T02:00:00+0100","priceGuides":[
        {"idProduct":1,"idCategory":1,"avg":2.1,"low":1.5,"trend":2.0,"avg1":2,"avg7":2,"avg30":1.9,
         "avg-foil":5,"low-foil":4,"trend-foil":6.25,"avg1-foil":5,"avg7-foil":5,"avg30-foil":5},
        {"idProduct":2,"idCategory":1,"avg":null,"low":0.02,"trend":0,"avg30":null,"trend-foil":null}]}"""

    // ---------- Booster boxes ----------

    private fun catalog(): List<BoxProduct> =
        parseBoxCatalog(context.assets.open("booster_boxes.json").bufferedReader().readText())

    @Test fun `catalog knows how many packs are in a box`() {
        val boxes = catalog().associateBy { it.name }
        assertEquals(36, boxes.getValue("Murders at Karlov Manor Play Booster Box").packs)
        assertEquals(12, boxes.getValue("Murders at Karlov Manor Collector Booster Box").packs)
        // The box topper is an extra, not a 37th booster.
        val dominaria = boxes.getValue("Dominaria United Draft Booster Box")
        assertEquals(36 to 1, dominaria.packs to dominaria.toppers)
        assertEquals("names must be unique, the list uses them as keys", catalog().size, boxes.size)
    }

    @Test fun `search matches words and set code`() {
        assertTrue(catalog().search("mkm").all { it.setCode == "MKM" })
        assertEquals("Murders at Karlov Manor Play Booster Box", catalog().search("karlov play").single().name)
    }

    @Test fun `box gets a folder per pack with toppers last`() = runBlocking {
        val boxId = repo.createBox("Box", "SET", null, packs = 3, toppers = 1)
        repo.addPack(boxId)
        val packs = repo.observePacks(boxId).first().map { it.pack }
        assertEquals(listOf(1 to false, 2 to false, 3 to false, 4 to false, 1 to true), packs.map { it.number to it.topper })
        assertEquals(packs[1].id, repo.observeNextPackId(packs[0].id).first())
        assertEquals(packs[4].id, repo.observeNextPackId(packs[3].id).first())
        assertNull(repo.observeNextPackId(packs[4].id).first())
    }

    @Test fun `scanned cards are filed, valued and removable`() = runBlocking {
        repo.importPriceGuide(guide(sampleGuide))
        val boxId = repo.createBox("Box", "SET", null, packs = 2, toppers = 0)
        val packId = repo.observePacks(boxId).first().first().pack.id
        val a = repo.recordScan(card("a", cardmarketId = 1))
        val first = repo.addToPack(packId, a)
        repo.addToPack(packId, a)

        var box = repo.boxes.first().single()
        assertEquals(listOf(2, 1, 2), listOf(box.packCount, box.openedCount, box.cardCount))
        assertEquals(4.0, box.value, 0.001)

        repo.setFoil(first, true)
        assertEquals("the collection copy turns foil too", listOf(false to 1, true to 1),
            repo.observeOwned("a").first().map { it.foil to it.quantity })
        assertEquals(8.25, repo.observePack(packId).first()!!.value, 0.001)

        repo.removeFromPack(first)
        box = repo.boxes.first().single()
        assertEquals(1, box.cardCount)
        assertEquals(1, repo.ownedCount("a"))

        repo.deleteBox(boxId)
        assertTrue(repo.boxes.first().isEmpty())
        assertEquals("collection survives", 1, repo.ownedCount("a"))
    }

    // ---------- Prices ----------

    @Test fun `price guide reprices cards already saved`() = runBlocking {
        repo.recordScan(card("a", cardmarketId = 1))
        repo.recordScan(card("b", cardmarketId = 2))
        repo.recordScan(card("c", cardmarketId = 3))
        repo.importPriceGuide(guide(sampleGuide))
        val a = repo.observeCard("a").first()!!
        assertEquals("2.00" to "6.25", a.priceEur to a.priceEurFoil)
        assertEquals("no trend, so the lowest offer", "0.02", repo.observeCard("b").first()!!.priceEur)
        assertEquals("not in the guide, keeps Scryfall's", "9.99", repo.observeCard("c").first()!!.priceEur)
    }

    @Test fun `broken price guide keeps the old prices`() = runBlocking {
        repo.importPriceGuide(guide(sampleGuide))
        for (bad in listOf("""{"priceGuides":[]}""", """{"priceGuides":[{"idProduct":1,"trend":99},""")) {
            try {
                repo.importPriceGuide(guide(bad))
                fail("accepted $bad")
            } catch (expected: java.io.IOException) {
            }
            assertEquals(2.0, repo.observePrice(1).first()!!.trend!!, 0.0)
        }
    }

    @Test fun `foil only cards use the foil price`() {
        val json = JSONObject("""{"id":"x","name":"X","cardmarket_id":7,"finishes":["foil"],
            "prices":{"eur":null,"eur_foil":"3.50"}}""")
        val card = parseCard(json)
        assertTrue(card.foilOnly)
        assertEquals(7, card.cardmarketId)
        assertEquals(3.5, card.eurValue!!, 0.0)
    }

    // ---------- App updates ----------

    @Test fun `release is read from GitHub's answer`() {
        val asset = """{"name":"MTG-Scanner.apk","browser_download_url":"https://github.com/a.apk"}"""
        assertEquals(
            Update(105, "2.1.105", "https://github.com/a.apk"),
            parseRelease("""{"tag_name":"v2.1.105","assets":[$asset]}"""),
        )
        assertNull("no APK attached yet", parseRelease("""{"tag_name":"v2.1.106","assets":[]}"""))
        assertNull(parseRelease("""{"tag_name":"nightly","assets":[$asset]}"""))
    }

    // ---------- Upgrading ----------

    @Test fun `version 1 data survives the upgrade`() = runBlocking {
        val file = context.getDatabasePath(MtgDatabase.NAME).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            listOf(
                """CREATE TABLE cards (id TEXT NOT NULL, name TEXT NOT NULL, manaCost TEXT, typeLine TEXT,
                   oracleText TEXT, flavorText TEXT, power TEXT, toughness TEXT, loyalty TEXT, setName TEXT NOT NULL,
                   setCode TEXT NOT NULL, collectorNumber TEXT NOT NULL, rarity TEXT NOT NULL, artist TEXT,
                   imageUrls TEXT NOT NULL, scryfallUrl TEXT NOT NULL, priceEur TEXT, priceEurFoil TEXT,
                   priceUsd TEXT, priceUsdFoil TEXT, PRIMARY KEY(id))""",
                "CREATE TABLE history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cardId TEXT NOT NULL, scannedAt INTEGER NOT NULL)",
                "CREATE INDEX index_history_cardId ON history (cardId)",
                "CREATE TABLE collection (cardId TEXT NOT NULL, quantity INTEGER NOT NULL, PRIMARY KEY(cardId))",
                "CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)",
                "CREATE TABLE deck_cards (deckId INTEGER NOT NULL, cardId TEXT NOT NULL, quantity INTEGER NOT NULL, PRIMARY KEY(deckId, cardId))",
                "CREATE INDEX index_deck_cards_cardId ON deck_cards (cardId)",
                """INSERT INTO cards (id, name, setName, setCode, collectorNumber, rarity, imageUrls, scryfallUrl)
                   VALUES ('old', 'Old card', 'Set', 'SET', '1', 'Rare', '', '')""",
                "INSERT INTO collection VALUES ('old', 3)",
                "PRAGMA user_version = 1",
            ).forEach(old::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        val item = upgraded.dao().observeCollection().first().single()
        assertEquals("Old card" to 3, item.card.name to item.quantity)
        assertEquals(false, item.foil)
        assertTrue(upgraded.dao().observeBoxes().first().isEmpty())
        upgraded.close()
    }

    /** This SQLite can't drop a column, so the table is rebuilt. */
    private fun dropCardColumn(db: SQLiteDatabase, column: String) {
        val create = db.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'cards'", null).use { it.moveToFirst(); it.getString(0) }
        assertTrue(create.contains("`$column` TEXT, "))
        db.execSQL("ALTER TABLE cards RENAME TO cards_new")
        db.execSQL(create.replace("`$column` TEXT, ", ""))
        // The comment keeps Android from reusing what it knew about the table.
        val columns = db.rawQuery("SELECT * FROM cards LIMIT 0 /* no $column */", null).use { it.columnNames.joinToString() }
        db.execSQL("INSERT INTO cards SELECT $columns FROM cards_new")
        db.execSQL("DROP TABLE cards_new")
        db.execSQL("CREATE INDEX index_cards_setCode ON cards (setCode)")
    }

    /** Takes out what versions 13 and 14 added. */
    private fun removeExtras(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE past_games")
        dropCardColumn(db, "tokens")
        listOf("side_cards", "deck_notes", "deck_changes", "copy_details", "card_labels").forEach { db.execSQL("DROP TABLE $it") }
    }

    /** Takes out what version 8 added to cards. */
    private fun removeCardTags(db: SQLiteDatabase) {
        dropCardColumn(db, "oracleId")
        db.execSQL("DROP TABLE card_tags")
        removeWanted(db)
    }

    /** Puts deck_cards back to how versions 4 to 8 had it. */
    private fun removeWanted(db: SQLiteDatabase) {
        removeResults(db)
        listOf(
            "DROP TABLE deck_cards",
            """CREATE TABLE deck_cards (deckId INTEGER NOT NULL, cardId TEXT NOT NULL, foil INTEGER NOT NULL,
               quantity INTEGER NOT NULL, commander INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(deckId, cardId, foil))""",
            "CREATE INDEX index_deck_cards_cardId ON deck_cards (cardId)",
        ).forEach(db::execSQL)
    }

    /** Takes out what versions 10 to 13 added. */
    private fun removeResults(db: SQLiteDatabase) = removeExtras(db).also { listOf(
        "DROP TABLE sync_records", "DROP TABLE sync_account",
        "DROP TABLE players", "DROP TABLE played_games", "DROP TABLE session_cards",
        """CREATE TABLE session_cards (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
           cardId TEXT NOT NULL, foil INTEGER NOT NULL, scannedAt INTEGER NOT NULL, owned INTEGER NOT NULL,
           folderId INTEGER, deckId INTEGER)""",
        "CREATE INDEX index_session_cards_sessionId ON session_cards (sessionId)",
        "CREATE INDEX index_session_cards_cardId ON session_cards (cardId)",
    ).forEach(db::execSQL) }

    @Test fun `version 13 results are in the game history`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        old.addResults(listOf(GameOutcome(GameResult.WIN, old.createDeck("Elves"), opponents = "Bo")), 5)
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            listOf("DROP TABLE past_games", "PRAGMA user_version = 13").forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        val repo = Repository(upgraded, ScryfallClient())
        val over = LifeGame.newGame(listOf(Seat("Ann", 1, "Elves", playerId = 7), Seat("Bo")), 40, 1).changeLife(1, -40).finish(0, 60_000L * 10 + 1).last!!
        repeat(2) { repo.keepGame(over, 0) }
        // Its result, which came from a phone with another clock, isn't another game.
        repo.addResults(listOf(GameOutcome(GameResult.WIN, repo.decks.first().single().id, opponents = "Bo")), over.ended - 30_000)
        val (new, first) = repo.gameHistory.first()
        assertEquals(listOf(over.ended, GameResult.WIN, 10, listOf(40, 0)), listOf(new.at, new.result, new.over!!.minutes, new.over!!.game.players.map { it.life }))
        assertEquals("other phones have other numbers", listOf(null to null, null to null), new.over!!.game.seats.map { it.deckId to it.playerId })
        assertEquals(listOf(5L, GameResult.WIN, "Elves", "Bo"), listOf(first.at, first.result, first.results.single().deckName, first.results.single().opponents))
        repo.deleteGame(new.at)
        assertEquals(listOf(first), repo.gameHistory.first())
        assertEquals(1, repo.decks.first().single().record.games)
        upgraded.close()
    }

    @Test fun `version 12 decks survive gaining sideboards, notes and history`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        old.recordScan(card("a", cardmarketId = 1))
        val deck = old.createDeck("Elves")
        old.changeDeck(deck, "a", false, 2)
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeExtras(db)
            db.execSQL("PRAGMA user_version = 12")
        }
        val upgraded = MtgDatabase.create(context)
        val repo = Repository(upgraded, ScryfallClient())
        assertEquals(2 to null, repo.observeDeckCards(deck).first().single().let { it.quantity to it.card.tokens })
        assertTrue(repo.observeChanges(deck).first().isEmpty())
        repo.setAside(deck, "a", false, Board.MAYBE)
        repo.setNote(deck, "Attack")
        assertEquals(listOf(1, 1, -1, "Attack"), listOf(
            repo.observeDeckCards(deck).first().single().quantity, repo.observeSideCards(deck).first().single().quantity,
            repo.observeChanges(deck).first().single().delta, repo.observeNote(deck).first(),
        ))
        upgraded.close()
    }

    @Test fun `version 11 can start saving to an account`() = runBlocking {
        val now = MtgDatabase.create(context)
        Repository(now, ScryfallClient()).createDeck("Elves")
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeExtras(db)
            listOf("DROP TABLE sync_records", "DROP TABLE sync_account", "PRAGMA user_version = 11").forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        val state = Repository(upgraded, ScryfallClient()).syncStore.read()
        assertEquals(listOf(1, true, null), listOf(state.records.size, state.changed, state.synced))
        upgraded.close()
    }

    @Test fun `version 10 results survive gaining players`() = runBlocking {
        val now = MtgDatabase.create(context)
        val deck = Repository(now, ScryfallClient()).createDeck("Elves")
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeExtras(db)
            listOf(
                "DROP TABLE sync_records", "DROP TABLE sync_account",
                "DROP TABLE players", "DROP TABLE played_games",
                """CREATE TABLE deck_results (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, deckId INTEGER NOT NULL,
                   playedAt INTEGER NOT NULL, result TEXT NOT NULL, opponents TEXT NOT NULL)""",
                "CREATE INDEX index_deck_results_deckId ON deck_results (deckId)",
                "INSERT INTO deck_results VALUES (7, $deck, 123, 'WIN', 'Ann')",
                "PRAGMA user_version = 10",
            ).forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        val game = upgraded.dao().observeResults(deck).first().single()
        assertEquals(listOf(7L, 123L, "WIN", "Ann", "Elves", null), listOf(game.id, game.playedAt, game.result.name, game.opponents, game.deckName, game.playerId))
        assertEquals(1, upgraded.dao().observeDecks().first().single().record.wins)
        upgraded.close()
    }

    @Test fun `version 9 decks and scans survive gaining records`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        old.recordScan(card("a", cardmarketId = 1))
        val deck = old.createDeck("Elves")
        old.changeDeck(deck, "a", false, 2)
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeResults(db)
            db.execSQL("INSERT INTO session_cards VALUES (4, 1, 'a', 0, 5, 1, NULL, $deck)")
            db.execSQL("PRAGMA user_version = 9")
        }
        val upgraded = MtgDatabase.create(context)
        assertEquals(deck to null, upgraded.dao().getSessionCard(4)!!.let { it.filing.deckId to it.filled })
        val summary = upgraded.dao().observeDecks().first().single()
        assertEquals(2 to 0, summary.cardCount to summary.record.games)
        upgraded.close()
    }

    @Test fun `version 8 decks own all their cards`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        old.recordScan(card("a", cardmarketId = 1))
        val deck = old.createDeck("Elves")
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeWanted(db)
            db.execSQL("INSERT INTO deck_cards VALUES ($deck, 'a', 1, 3, 1)")
            db.execSQL("PRAGMA user_version = 8")
        }
        val upgraded = MtgDatabase.create(context)
        val item = upgraded.dao().observeDeckCards(deck).first().single()
        assertEquals(listOf(true, 3, true, 0), listOf(item.foil, item.quantity, item.commander, item.wanted))
        upgraded.close()
    }

    @Test fun `version 7 decks and cards survive gaining tags`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        old.recordScan(card("a", cardmarketId = 1))
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeCardTags(db)
            listOf(
                "DROP TABLE decks",
                """CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                   createdAt INTEGER NOT NULL, format TEXT, bracket INTEGER, bracketAt INTEGER)""",
                "INSERT INTO decks VALUES (1, 'Elves', 5, 'commander', 3, 9)",
                "INSERT INTO collection VALUES ('a', 0, 2)",
                "PRAGMA user_version = 7",
            ).forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        val deck = upgraded.dao().observeDecks().first().single()
        assertEquals(listOf("Elves", "commander", 3, emptyList<String>()), listOf(deck.name, deck.format, deck.bracket, deck.tags))
        assertEquals(2, upgraded.dao().observeCollection().first().single().quantity)
        assertEquals(listOf("a"), upgraded.dao().cardsWithoutOracleId())
        upgraded.close()
    }

    @Test fun `version 5 decks join the collection without counting twice`() = runBlocking {
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        listOf("a", "b", "c").forEach { old.recordScan(card(it, cardmarketId = 1)) }
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(MtgDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeCardTags(db)
            listOf(
                "INSERT INTO collection VALUES ('a', 0, 1), ('b', 0, 5)",
                "INSERT INTO deck_cards VALUES (1, 'a', 0, 2, 0), (2, 'a', 0, 1, 0), (1, 'b', 0, 2, 0), (1, 'c', 1, 1, 1)",
                "INSERT INTO session_cards VALUES (1, 1, 'c', 1, 0, 0, NULL, 1), (2, 1, 'c', 0, 0, 0, NULL, NULL)",
                "DROP TABLE decks",
                "CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL, format TEXT)",
                "PRAGMA user_version = 5",
            ).forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        assertEquals(
            listOf(Triple("a", false, 3), Triple("b", false, 5), Triple("c", true, 1)),
            upgraded.dao().observeCollection().first().map { Triple(it.card.id, it.foil, it.quantity) }.sortedBy { it.first },
        )
        assertEquals(listOf(true, false), listOf(1L, 2L).map { upgraded.dao().getSessionCard(it)!!.filing.owned })
        upgraded.close()
    }

    @Test fun `version 3 keeps commanders and splits off foils already marked in packs`() = runBlocking {
        // Build today's database, then put the two changed tables back to how version 3 had them.
        val name = MtgDatabase.NAME
        val now = MtgDatabase.create(context)
        val old = Repository(now, ScryfallClient())
        listOf("a", "b").forEach { old.recordScan(card(it, cardmarketId = 1)) }
        val box = old.createBox("Box", null, null, 1, 0)
        val pack = old.observePacks(box).first().single().pack.id
        old.setFoil(old.addToPack(pack, old.observeCard("a").first()!!), true)
        now.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            removeCardTags(db)
            listOf(
                "DROP TABLE collection", "DROP TABLE deck_cards",
                "CREATE TABLE collection (cardId TEXT NOT NULL, quantity INTEGER NOT NULL, PRIMARY KEY(cardId))",
                """CREATE TABLE deck_cards (deckId INTEGER NOT NULL, cardId TEXT NOT NULL, quantity INTEGER NOT NULL,
                   commander INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(deckId, cardId))""",
                "CREATE INDEX index_deck_cards_cardId ON deck_cards (cardId)",
                "INSERT INTO collection VALUES ('a', 3), ('b', 2)",
                "INSERT INTO deck_cards VALUES (7, 'b', 1, 1)",
                "DROP INDEX index_cards_setCode",
                "DROP TABLE folders", "DROP TABLE folder_cards", "DROP TABLE card_sets",
                "DROP TABLE sessions", "DROP TABLE session_cards",
                "DROP TABLE decks",
                "CREATE TABLE decks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL, format TEXT)",
                "PRAGMA user_version = 3",
            ).forEach(db::execSQL)
        }
        val upgraded = MtgDatabase.create(context)
        assertEquals(
            listOf(Triple("a", false, 2), Triple("a", true, 1), Triple("b", false, 2)),
            upgraded.dao().observeCollection().first().map { Triple(it.card.id, it.foil, it.quantity) }
                .sortedBy { it.first + it.second },
        )
        val deckCard = upgraded.dao().observeDeckCards(7).first().single()
        assertEquals(Triple("b", 1, true), Triple(deckCard.card.id, deckCard.quantity, deckCard.commander))
        upgraded.close()
    }
}
