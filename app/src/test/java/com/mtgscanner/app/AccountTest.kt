package com.mtgscanner.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.GameOutcome
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.db.Filing
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.sync.AccountException
import com.mtgscanner.app.sync.AccountSync
import com.mtgscanner.app.sync.ChoiceNeededException
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.FirebaseProject
import com.mtgscanner.app.sync.FirstSync
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.LoggedOutException
import com.mtgscanner.app.sync.Login
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Two phones and one account. Runs against a stand-in for Firebase, or with FIREBASE_EMULATOR=1 against Google's own
 * emulator with this project's firestore.rules (auth on port 9099, Firestore on 8085).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fake = if (System.getenv("FIREBASE_EMULATOR") == null) FakeFirebase() else null
    private val project = fake?.project ?: FirebaseProject(
        "scrywolf-test", "key", "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1",
        "http://127.0.0.1:9099/securetoken.googleapis.com/v1", "http://127.0.0.1:8085/v1",
    )
    private val email = "test${System.nanoTime()}@example.com"
    private val phones = ArrayList<Phone>()

    private inner class Phone {
        val db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        val folder = File(context.cacheDir, "saves${phones.size}")
        val firebase = FirebaseClient(project)
        val account = AccountSync(repo.syncStore, firebase, folder)
        lateinit var login: Login
        init { phones += this; runBlocking { listOf("a", "b", "c").forEach { repo.saveVersion(card(it)) } } }

        suspend fun sync(first: FirstSync? = null) = account.sync(login, first)
        suspend fun owned(id: String) = repo.ownedCount(id)
        suspend fun decks() = repo.decks.first().associate { it.name to it.cardCount }
        /** Everything saved, by content rather than by id. */
        suspend fun contents() = repo.syncStore.read().records.mapValues { it.value.value }
    }

    private fun card(id: String) = parseCard(
        JSONObject("""{"id":"$id","name":"Card $id","set":"mkm","set_name":"Karlov","collector_number":"1","rarity":"rare","finishes":["nonfoil","foil"]}""")
    )

    /** Two phones logged in to the same account, the first having started it. */
    private fun pair(fill: suspend (Phone) -> Unit = {}): Pair<Phone, Phone> = runBlocking {
        val a = Phone()
        fill(a)
        a.login = a.firebase.signUp(email, "password1")
        a.sync()
        val b = Phone()
        b.login = b.firebase.logIn(email, "password1")
        b.sync()
        a to b
    }

    @After fun close() {
        phones.forEach { it.db.close(); it.folder.deleteRecursively() }
        fake?.close()
    }

    @Test fun `everything carries over to a new phone, and stays the same on both`() = runBlocking {
        val (a, b) = pair { p ->
            val box = p.repo.createBox("Karlov/Box \"12\"", "mkm", 7, 2, 1)
            p.repo.addToPack(p.repo.observePacks(box).first().first().pack.id, card("a"))
            val folder = p.repo.createFolder("Binder")
            p.repo.changeFolder(folder, "a", true, 2)
            val deck = p.repo.createDeck("Elves é")
            p.repo.setDeckFormat(deck, DeckFormat.COMMANDER)
            p.repo.setDeckTags(deck, listOf("Lifegain", "Elves"))
            p.repo.changeDeck(deck, "b", false, 3)
            p.repo.toggleCommander(deck, "b", false)
            p.repo.addBeside(deck, card("c"), Board.SIDE)
            p.repo.setNote(deck, "Hold back\nthe Elves")
            p.repo.setDetail(null, CopyDetail("b", false, "PLAYED", "de", 2))
            p.repo.setLabel("b", "Signed", true)
            p.repo.recordScan(card("c"))
            p.repo.addToSession(card("c"), Filing(owned = true, deckId = deck))
            p.repo.addToSession(card("a"), Filing(owned = true, folderId = folder))
            val ann = p.repo.createPlayer("Ann", 3)
            p.repo.addResults(listOf(GameOutcome(GameResult.WIN, deck, ann, "Bo"), GameOutcome(GameResult.LOSS, playerId = ann)))
            p.repo.keepGame(LifeGame.newGame(listOf(Seat("Ann", 1, "Elves"), Seat("Bo \"é\"")), 40, 1).finish(1, 60_000).last!!, 0)
            p.repo.keepGame(LifeGame.newGame(listOf(Seat("Cy"), Seat("Dee")), 20, 1).finish(null, 90_000).last!!, null)
        }
        assertEquals(a.contents(), b.contents())
        assertFalse(b.account.hasChanges())
        assertEquals("every kind is covered", Kind.entries.toSet(), b.contents().keys.map { Kind.of(it) }.toSet())

        val deck = b.repo.decks.first().single()
        assertEquals(listOf("Elves é", "commander", listOf("Lifegain", "Elves"), 4, GameRecord(1, 0, 0)), listOf(deck.name, deck.format, deck.tags, deck.cardCount, deck.record))
        assertEquals(true, b.repo.observeDeckCards(deck.id).first().first { it.card.id == "b" }.commander)
        val box = b.repo.boxes.first().single()
        assertEquals(listOf("Karlov/Box \"12\"", 3, 1), listOf(box.box.name, box.packCount, box.cardCount))
        assertEquals(3, b.repo.folders.first().single().cardCount)
        assertEquals(listOf("Binder", "Elves é"), b.repo.observeSessionCards(b.repo.sessions.first().single().session.id).first().map { it.folderName ?: it.deckName })
        assertEquals("Ann" to GameRecord(1, 1, 0), b.repo.players.first().single().let { it.name to it.record })
        assertEquals(1, b.repo.history.first().size)
        assertEquals(
            listOf(Triple(90_000L, null, null), Triple(60_000L, 0, 1)),
            b.repo.gameHistory.first().filter { it.over != null }.map { Triple(it.at, it.me, it.over!!.winner) },
        )
        b.repo.deleteGame(90_000)
        b.sync(); a.sync()
        assertEquals("removed on both", listOf(60_000L), a.repo.gameHistory.first().mapNotNull { it.over?.ended })

        val saves = fake?.saves
        a.sync(); b.sync(); a.sync()
        assertEquals("nothing new, so nothing is sent", saves, fake?.saves)
    }

    @Test fun `changes made apart come together`() = runBlocking {
        val (a, b) = pair { p ->
            p.repo.changeCollection("a", false, 1)
            p.repo.changeCollection("c", false, 5)
            p.repo.createDeck("Old name")
            p.repo.createDeck("Going")
        }
        // Both scan the same card, one of them twice.
        a.repo.changeCollection("a", false, 2)
        b.repo.changeCollection("a", false, 1)
        a.repo.changeCollection("c", false, -5)
        b.repo.changeCollection("c", false, 1)
        val deckB = b.repo.decks.first().associate { it.name to it.id }
        val deckA = a.repo.decks.first().associate { it.name to it.id }
        b.repo.renameDeck(deckB.getValue("Old name"), "First name")
        a.repo.changeDeck(deckA.getValue("Old name"), "b", false, 2)
        b.repo.changeDeck(deckB.getValue("Old name"), "b", false, 1)
        a.repo.deleteDeck(deckA.getValue("Going"))
        b.repo.changeDeck(deckB.getValue("Going"), "b", true, 1)
        b.repo.syncStore.read() // Notes when b's changes were made, as the app does.
        Thread.sleep(5)
        a.repo.renameDeck(deckA.getValue("Old name"), "Last name")

        a.sync(); b.sync(); a.sync()
        assertEquals(a.contents(), b.contents())
        assertEquals(listOf(4, 1), listOf(a.owned("a"), a.owned("c")))
        assertEquals("the newest name, both phones' cards, and no deleted deck", mapOf("Last name" to 3), a.decks())
        assertEquals("cards from the deleted deck are still owned", 4, a.owned("b"))
    }

    @Test fun `a change made during a sync isn't lost`() = runBlocking {
        assumeTrue(fake != null)
        val (a, b) = pair { it.repo.changeCollection("a", false, 1) }
        a.repo.changeCollection("a", false, 1)
        fake!!.beforeSave = { runBlocking { a.repo.changeCollection("a", false, 1); a.repo.createDeck("Quick") } }
        a.sync()
        assertEquals(3, a.owned("a"))
        assertTrue(a.account.hasChanges())
        a.sync(); b.sync()
        assertEquals(3, b.owned("a"))
        assertEquals(setOf("Quick"), b.decks().keys)
    }

    @Test fun `two phones saving at once both count`() = runBlocking {
        assumeTrue(fake != null)
        val (a, b) = pair { it.repo.changeCollection("a", false, 1) }
        a.repo.changeCollection("a", false, 1)
        b.repo.changeCollection("a", false, 1)
        fake!!.beforeSave = { runBlocking { b.sync() } }
        a.sync(); b.sync()
        assertEquals(listOf(3, 3), listOf(a.owned("a"), b.owned("a")))
    }

    @Test fun `a save counts once when its answer is lost`() = runBlocking {
        assumeTrue(fake != null)
        val (a, b) = pair { it.repo.changeCollection("a", false, 1) }
        a.repo.changeCollection("a", false, 1)
        fake!!.loseNextAnswer = true
        try { a.sync(); error("should have failed") } catch (e: IOException) { }
        a.repo.changeCollection("a", false, 1)
        // The other phone gets in between.
        b.repo.changeCollection("a", false, 1)
        b.sync()
        assertEquals(3, b.owned("a"))
        a.sync(); b.sync()
        assertEquals(listOf(4, 4), listOf(a.owned("a"), b.owned("a")))
        assertEquals("nothing is kept once it has arrived", emptyList<String>(), a.folder.list().orEmpty().toList())
    }

    @Test fun `a phone that has cards already gets a choice`() = runBlocking {
        val (a, _) = pair { it.repo.changeCollection("a", false, 1); it.repo.createPlayer("Me", 1) }
        suspend fun other() = Phone().also {
            it.repo.changeCollection("a", false, 2)
            it.repo.createDeck("Mine")
            it.repo.createPlayer("me ", 4)
            it.login = it.firebase.logIn(email, "password1")
            try { it.sync(); error("should have asked") } catch (e: ChoiceNeededException) { }
            assertEquals(2, it.owned("a"))
        }
        val replaced = other()
        replaced.sync(FirstSync.USE_ACCOUNT)
        assertEquals(1 to emptyMap<String, Int>(), replaced.owned("a") to replaced.decks())
        val combined = other()
        combined.sync(FirstSync.COMBINE)
        a.sync()
        assertEquals(a.contents(), combined.contents())
        assertEquals(3 to mapOf("Mine" to 0), a.owned("a") to a.decks())
        assertEquals("the same player isn't there twice", 1, a.repo.players.first().size)
    }

    /** Two people who take turns on one phone. */
    @Test fun `each account keeps its own cards on a shared phone`() = runBlocking {
        val (a, elsewhere) = pair { p ->
            p.repo.changeCollection("a", false, 3)
            val deck = p.repo.createDeck("Elves")
            p.repo.addToDeck(deck, card("b"), false, owned = true, commander = false)
            p.repo.createPlayer("Me", 1)
        }
        val first = a.login
        val mine = a.contents()
        val second = a.firebase.signUp("second$email", "password1")
        suspend fun use(login: Login) { a.login = login; a.sync() }

        // Not sent yet when the other one logs in, so it waits on the phone.
        a.repo.changeCollection("c", false, 1)
        val latest = a.contents()
        use(second)
        assertEquals("a new account starts empty", emptyMap<String, String>(), a.contents())
        a.repo.changeCollection("b", false, 5)
        a.sync()
        val theirs = a.contents()

        elsewhere.sync()
        assertEquals("the first account is as it was", mine, elsewhere.contents())
        elsewhere.repo.changeCollection("a", false, 1)
        elsewhere.sync()

        use(first)
        assertEquals("both the waiting change and the other phone's", 4 to 1, a.owned("a") to a.owned("c"))
        assertEquals(latest.keys, a.contents().keys)
        assertEquals(mapOf("Elves" to 1), a.decks())
        elsewhere.sync()
        assertEquals(a.contents(), elsewhere.contents())

        use(second)
        assertEquals(theirs, a.contents())
        val fresh = Phone()
        fresh.login = fresh.firebase.logIn("second$email", "password1")
        fresh.sync()
        assertEquals(theirs, fresh.contents())
    }

    @Test fun `a save whose answer was lost counts once after someone else's turn`() = runBlocking {
        assumeTrue(fake != null)
        val (a, _) = pair { it.repo.changeCollection("a", false, 1) }
        val first = a.login
        val second = a.firebase.signUp("second$email", "password1")
        a.repo.changeCollection("a", false, 1)
        fake!!.loseNextAnswer = true
        try { a.sync(); error("should have failed") } catch (e: IOException) { }
        a.login = second
        a.sync()
        a.login = first
        a.sync()
        assertEquals(2, a.owned("a"))
    }

    @Test fun `emptying an account leaves others alone`() = runBlocking {
        val (a, b) = pair { it.repo.changeCollection("a", false, 3); it.repo.createDeck("Elves") }
        val first = a.login
        a.login = a.firebase.signUp("second$email", "password1")
        a.sync()
        a.repo.changeCollection("b", false, 2)
        a.repo.createDeck("Copy")
        a.account.clear(a.login)
        assertEquals(emptyMap<String, String>(), a.contents())
        val fresh = Phone()
        fresh.login = fresh.firebase.logIn("second$email", "password1")
        fresh.sync()
        assertEquals(emptyMap<String, String>(), fresh.contents())
        a.login = first
        a.sync()
        assertEquals(3 to mapOf("Elves" to 0), a.owned("a") to a.decks())
        b.sync()
        assertEquals(a.contents(), b.contents())
    }

    @Test fun `logging in, out and deleting`() = runBlocking {
        val (a, b) = pair { it.repo.changeCollection("a", false, 1) }
        suspend fun refused(block: suspend () -> Unit) = try { block(); "" } catch (e: AccountException) { e.message!! }
        assertTrue("already" in refused { a.firebase.signUp(email, "password2") })
        assertTrue("isn't right" in refused { a.firebase.logIn(email, "wrong password") })

        // Someone else's data stays shut.
        val other = FirebaseClient(project)
        val stranger = other.signUp("x$email", "password1")
        assertEquals(null, other.head(stranger))
        assertTrue("can't be opened" in refused { other.head(stranger.copy(uid = a.login.uid)) })

        // Logging in again carries on where it left off.
        a.repo.changeCollection("a", false, 1)
        a.login = a.firebase.logIn(email, "password1")
        a.sync()
        assertEquals(2, a.owned("a"))

        a.firebase.deleteData(a.login)
        a.firebase.deleteLogin(a.login)
        a.account.forget()
        assertEquals("the phone keeps its cards", 2, a.owned("a"))
        // As when the app has been closed since, so that it needs a new token.
        val later = AccountSync(b.repo.syncStore, FirebaseClient(project), b.folder)
        try { later.sync(b.login); error("should be logged out") } catch (e: LoggedOutException) { }
        assertEquals(1, b.owned("a"))
    }

    @Test fun `an account saved by a newer app is left alone`() = runBlocking {
        assumeTrue(fake != null)
        val (a, _) = pair { it.repo.changeCollection("a", false, 1) }
        fake!!.setFormat(Kind.FORMAT + 1)
        a.repo.changeCollection("a", false, 1)
        val saves = fake.saves
        try { a.sync(); error("should have stopped") } catch (e: AccountException) { assertTrue("Update" in e.message!!) }
        assertEquals(saves, fake.saves)
    }

    @Test fun `a big collection syncs`() = runBlocking {
        val (a, b) = pair { p ->
            val sql = p.db.openHelper.writableDatabase
            sql.beginTransaction()
            repeat(20_000) {
                val id = java.util.UUID.randomUUID().toString()
                sql.execSQL("INSERT INTO collection VALUES ('$id', 0, 1)")
                sql.execSQL("INSERT INTO history (cardId, scannedAt) VALUES ('$id', $it)")
            }
            sql.setTransactionSuccessful()
            sql.endTransaction()
        }
        assertEquals(40_000, b.contents().size)
        val start = System.currentTimeMillis()
        a.repo.changeCollection("a", false, 1)
        a.sync()
        println("BIG one change: ${System.currentTimeMillis() - start} ms")
    }
}
