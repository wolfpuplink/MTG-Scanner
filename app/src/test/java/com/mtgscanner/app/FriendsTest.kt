package com.mtgscanner.app

import com.mtgscanner.app.data.GameOutcome
import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.FriendOutcome
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.FirebaseProject
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Share
import com.mtgscanner.app.sync.SharedCard
import com.mtgscanner.app.sync.SharedCollection
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.ui.friendsFirst
import com.mtgscanner.app.ui.seatGuests
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.annotation.Config
import java.io.File

/** Several people with a phone each. Like [AccountTest], it can also run against Google's emulator and the real rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FriendsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fake = if (System.getenv("FIREBASE_EMULATOR") == null) FakeFirebase() else null
    private val project = fake?.project ?: FirebaseProject(
        "scrywolf-test", "key", "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1",
        "http://127.0.0.1:9099/securetoken.googleapis.com/v1", "http://127.0.0.1:8085/v1",
    )
    private val people = ArrayList<Person>()

    private inner class Person(val name: String, val email: String = "$name${System.nanoTime()}@example.com", new: Boolean = true) {
        val db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        private val phone = "$name${people.size}"
        val account = AccountManager(
            object : ContextWrapper(context) {
                override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences("$phone-$file", mode)
            }, repo, File(context.cacheDir, phone), project, phoneToken = { "token of $phone" },
        )
        val friends get() = account.friends
        val state get() = friends.state.value

        init {
            people += this
            runBlocking { listOf("a", "b").forEach { repo.saveVersion(card(it)) } }
            if (new) account.signUp(email, "password1") else account.logIn(email, "password1")
            until("$name logged in") { account.state.value.savedAt != null && state.profile != null }
            settle()
        }

        /** Does something, and waits for it to be over. */
        fun act(what: FriendsManager.() -> Unit) {
            friends.what()
            until("done") { !state.working }
        }
        /** The friends' side of a sync comes after it. Whatever is asked next waits its turn, so this does too. */
        private fun settle() { Thread.sleep(20); act { setName(this@Person.state.profile?.name ?: return@act) } }
        fun profile() = act { setName(name) }
        fun share(with: Person, share: Share, on: Boolean = true) = act { setSharing(uidOf(with), share, on) }
        fun sync() { val at = account.state.value.savedAt; Thread.sleep(5); account.syncNow(); until("synced") { account.state.value.savedAt != at && !account.state.value.working }; settle() }
        fun refresh(what: String, done: () -> Boolean) = until(what) { friends.refresh(); friends.updateGuests(); Thread.sleep(50); done() }
        suspend fun record(deck: String) = repo.decks.first().first { it.name == deck }.record
    }

    private fun card(id: String) = parseCard(
        JSONObject("""{"id":"$id","name":"Card $id","set":"mkm","set_name":"Karlov","collector_number":"1","rarity":"rare","finishes":["nonfoil","foil"]}""")
    )

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) { check(System.currentTimeMillis() < end) { "Not in time: $what. ${people.map { it.state }}" }; Thread.sleep(10) }
    }

    private fun befriend(a: Person, b: Person) {
        a.act { add(b.state.profile!!.code) }
        b.refresh("asked") { b.state.requests.any { it.name == a.name } }
        b.act { accept(b.state.requests.first { it.name == a.name }.uid) }
        a.refresh("friends") { a.state.friends.any { it.name == b.name && it.accepted } }
    }
    private fun Person.uidOf(other: Person) = state.friends.first { it.name == other.name }.uid

    @After fun close() { people.forEach { it.db.close() }; fake?.close() }

    @Test fun `friends are asked by code and have to accept`() {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        ann.act { add("nope") }
        assertTrue(ann.state.error!!.startsWith("Nobody has that code"))
        ann.act { add(ann.state.profile!!.code) }
        assertTrue(ann.state.error!!.startsWith("That's your own"))

        // However it's typed.
        ann.act { add(bo.state.profile!!.code.lowercase().chunked(4).joinToString(" - ")) }
        assertEquals("Bo has been asked.", ann.state.message)
        assertFalse(ann.state.friends.single().accepted)
        bo.refresh("asked") { bo.state.requests.isNotEmpty() }
        assertEquals("Ann", bo.state.requests.single().name)
        // Adding someone who already asked is the same as accepting.
        bo.act { add(ann.state.profile!!.code) }
        assertEquals("You and Ann are now friends.", bo.state.message)
        ann.act { add(bo.state.profile!!.code) }
        assertEquals("You and Bo are already friends.", ann.state.error)

        ann.act { setName("Annie") }
        bo.refresh("renamed") { bo.state.friends.single().name == "Annie" }
        bo.act { remove(bo.state.friends.single().uid) }
        ann.refresh("gone") { ann.state.friends.isEmpty() }
    }

    @Test fun `everyone has a code of their own, on any phone`() {
        val ann = Person("Ann")
        val bo = Person("Bo")
        val code = ann.state.profile!!.code
        assertTrue(code, code.matches(Regex("[A-Z2-9]{8}")))
        assertFalse(code == bo.state.profile!!.code)
        assertEquals("nobody gave a name", "Player ${code.takeLast(4)}", ann.state.profile!!.name)
        assertEquals(ann.state.profile, Person("Ann", ann.email, new = false).state.profile)
        ann.act { setName("Ann") }
        assertEquals("a new name doesn't change it", code to "Ann", ann.state.profile!!.let { it.code to it.name })
    }

    @Test fun `friends see what is shared and nobody else does`() = runBlocking {
        val ann = Person("Ann")
        ann.repo.changeCollection("a", false, 3)
        val elves = ann.repo.createDeck("Elves")
        ann.repo.setDeckFormat(elves, DeckFormat.COMMANDER)
        ann.repo.changeDeck(elves, "b", true, 1)
        ann.repo.toggleCommander(elves, "b", true)
        ann.profile()
        val bo = Person("Bo").apply { profile() }
        val uid = ann.repo.syncStore.read().synced!!.uid
        assertNull("not a friend yet", bo.friends.collectionOf(uid))
        ann.act { add(bo.state.profile!!.code) }
        bo.refresh("asked") { bo.state.requests.isNotEmpty() }
        assertNull("not accepted yet", bo.friends.collectionOf(uid))
        bo.act { accept(uid) }
        assertNull("nothing is shared until Ann says so", bo.friends.collectionOf(uid))
        ann.refresh("friends") { ann.state.friends.single().accepted }
        Share.entries.forEach { ann.share(bo, it) }

        assertEquals(setOf(SharedCard("a", false, 3), SharedCard("b", true, 1)), bo.friends.collectionOf(uid)!!.cards.toSet())
        val deck = bo.friends.decksOf(uid)!!.single()
        assertEquals(listOf("Elves", "commander", listOf(SharedCard("b", true, 1, commander = true))), listOf(deck.name, deck.format, deck.cards))
        assertEquals("Card a", bo.friends.cardDetails(listOf("a")).first().getValue("a").name)
        assertNull("Bo shares nothing", ann.friends.collectionOf(ann.run { refresh("bo") { state.friends.any { it.accepted } }; uidOf(bo) }))

        ann.repo.changeCollection("a", false, 1)
        ann.sync()
        assertEquals(4, bo.friends.collectionOf(uid)!!.cards.first { it.id == "a" }.quantity)
        // Each friend sees only what's meant for them.
        val cy = Person("Cy").apply { profile() }
        befriend(cy, ann)
        assertNull(cy.friends.collectionOf(uid))
        ann.refresh("cy") { ann.state.friends.size == 2 }
        ann.share(cy, Share.COLLECTION)
        assertEquals(setOf(Share.COLLECTION) to Share.entries.toSet(), ann.state.friends.let { f -> f.first { it.name == "Cy" }.shares to f.first { it.name == "Bo" }.shares })
        ann.share(bo, Share.COLLECTION, false)
        assertNull("stopped sharing with Bo", bo.friends.collectionOf(uid))
        assertEquals(4, cy.friends.collectionOf(uid)!!.cards.first { it.id == "a" }.quantity)
        assertNull(cy.friends.decksOf(uid))
        assertEquals(1, bo.friends.decksOf(uid)!!.size)
        ann.act { remove(ann.uidOf(bo)) }
        assertNull("no longer friends", bo.friends.decksOf(uid))
        befriend(ann, bo)
        assertNull("friends again, but it's up to Ann again", bo.friends.decksOf(uid))
        assertEquals(emptySet<Share>(), ann.state.friends.first { it.name == "Bo" }.shares)
    }

    @Test fun `a hidden deck isn't sent to friends`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        ann.refresh("friends") { ann.state.friends.single().accepted }
        val uid = bo.uidOf(ann)
        val (elves, draft) = ann.repo.createDeck("Elves") to ann.repo.createTestDeck("Draft")
        ann.repo.setDeckTags(elves, listOf("Typal"))
        ann.repo.setDeckHidden(draft, true)
        ann.sync()
        ann.share(bo, Share.DECKS)
        fun seen() = runBlocking { bo.friends.decksOf(uid)!!.map { it.name }.toSet() }
        suspend fun tags(id: Long) = ann.repo.decks.first().first { it.id == id }.tags
        assertEquals(setOf("Elves"), seen())

        ann.repo.setDeckHidden(draft, false)
        ann.repo.setDeckHidden(elves, true)
        ann.sync()
        assertEquals(setOf("Draft"), seen())
        assertEquals(listOf("Hidden from friends", "Typal") to listOf("Test deck"), tags(elves) to tags(draft))
        ann.repo.setDeckHidden(draft, true)
        ann.repo.setTestDeck(draft, false)
        assertEquals("building it doesn't show it", listOf("Hidden from friends"), tags(draft))
        // The choice comes along to another phone.
        ann.sync()
        assertEquals(emptySet<String>(), seen())
        val other = Person("Ann", ann.email, new = false)
        assertEquals(2, other.repo.decks.first().count { "Hidden from friends" in it.tags })
    }

    @Test fun `friends see the boxes too`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        ann.repo.changeCollection("a", false, 5)
        ann.repo.changeFolder(ann.repo.createFolder("Trades"), "a", false, 2)
        ann.repo.createFolder("Empty")
        ann.repo.changeDeck(ann.repo.createDeck("Elves"), "a", false, 1)
        ann.sync()
        ann.share(bo, Share.COLLECTION)
        val shared = bo.friends.collectionOf(bo.uidOf(ann))!!
        assertEquals(listOf(SharedCard("a", false, 5)), shared.cards)
        assertEquals(listOf(SharedCard("a", false, 1)) to listOf(SharedCard("a", false, 2)), shared.inDecks to shared.unsorted)
        assertEquals(mapOf("Trades" to 2, "Empty" to 0), shared.boxes!!.associate { b -> b.name to b.cards.sumOf { it.quantity } })
        // What the last version sent.
        val old = SharedCollection.read("""["a","0","5"]""")
        assertEquals(listOf(SharedCard("a", false, 5)) to null, old.cards to old.boxes)
        assertEquals(emptyList<SharedCard>(), SharedCollection.read("[]").cards)
    }

    @Test fun `only invited friends see a game, and they can decline`() = runBlocking {
        val (ann, bo, cy) = listOf("Ann", "Bo", "Cy").map { Person(it).apply { profile() } }
        befriend(ann, bo)
        befriend(ann, cy)
        val (bos, cys) = ann.uidOf(bo) to ann.uidOf(cy)
        ann.act { invite(bos) }
        bo.refresh("the invitation") { bo.state.tables.isNotEmpty() }
        assertTrue(bo.state.tables.single().run { invited && !joined })
        cy.act { setName("Cy") }
        assertEquals("Cy wasn't asked", emptyList<OpenTable>(), cy.state.tables)

        bo.act { decline(bo.state.tables.single()) }
        ann.refresh("the answer") { ann.state.hosting!!.declined == setOf(bos) }
        assertTrue(ann.state.hosting!!.guests.isEmpty())
        bo.act { setName("Bo") }
        assertTrue("answered", bo.state.tables.isEmpty())
        ann.act { invite(bos) }
        ann.act { invite(cys) }
        bo.refresh("asked again") { bo.state.tables.isNotEmpty() }
        bo.act { join(bo.state.tables.single(), null) }
        cy.refresh("asked too") { cy.state.tables.isNotEmpty() }
        ann.refresh("Bo") { ann.state.hosting!!.guests.map { it.uid } == listOf(bos) }
        assertTrue(ann.state.hosting!!.declined.isEmpty())

        ann.act { uninvite(bos) }
        until("taken out") { runBlocking { bo.friends.game.sync() }; bo.friends.game.state.value == null }
        bo.refresh("no longer asked") { bo.state.tables.isEmpty() }
        assertEquals(setOf(cys), ann.state.hosting!!.invited)
        ann.act { uninvite(cys) }
        until("closed") { ann.state.hosting == null }
        cy.refresh("closed") { cy.state.tables.isEmpty() }

        // As a version from before invitations opens it: every friend may join, but not decline.
        val login = FirebaseClient(project).logIn(ann.email, "password1")
        FirebaseClient(project).write(login, listOf(Write("tables/${login.uid}", mapOf("id" to "old", "openedAt" to "${System.currentTimeMillis()}"))))
        cy.refresh("the old way") { cy.state.tables.singleOrNull()?.invited == false }
    }

    @Test fun `friends are shown with what they share and the games played together`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        val burn = bo.repo.createDeck("Burn")
        bo.repo.changeDeck(burn, "a", false, 4)
        bo.repo.createDeck("New")
        listOf(GameResult.WIN, GameResult.WIN, GameResult.LOSS).forEach { bo.repo.addResults(listOf(GameOutcome(it, burn, opponents = "Ann, Cy"))) }
        befriend(ann, bo)
        val (anns, bos) = bo.uidOf(ann) to ann.uidOf(bo)
        assertEquals("Bo shares nothing", FriendTotals(null, null, null), ann.friends.totalsOf(bos))
        ann.friends.forget()
        Share.entries.forEach { bo.share(ann, it) }
        bo.sync()
        assertEquals(FriendTotals(2, 4, GameRecord(2, 1, 0)), ann.friends.totalsOf(bos))
        assertEquals(listOf(GameRecord(2, 1, 0), null), ann.friends.decksOf(bos)!!.sortedBy { it.name }.map { it.record })
        // The three results may carry the same time, when they'd be one game.
        val games = bo.friends.rivalries.first { anns in it }.getValue(anns)
        assertTrue("$games", games.games in 1..3)
    }

    @Test fun `friends bring their own colour`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        ann.act { invite(ann.uidOf(bo)) }
        bo.refresh("the table") { bo.state.tables.isNotEmpty() }
        bo.friends.myColour = 9
        bo.act { join(bo.state.tables.single(), null) }
        ann.refresh("Bo's colour") { ann.state.hosting?.guests?.singleOrNull()?.colour == 9 }
        val joined = bo.friends.game.state.value!!
        bo.friends.chooseColour(joined.host, joined.table, 6)
        ann.refresh("the new one") { ann.state.hosting?.guests?.singleOrNull()?.colour == 6 }
        assertEquals(6, bo.friends.myColour)

        val guest = ann.state.hosting!!.guests.single()
        ann.friends.startGame(LifeGame.newGame(listOf(Seat("Ann", colour = 0), Seat("Bo", friendId = guest.uid, colour = guest.colour)), 40, 1))
        bo.refresh("the game") { bo.friends.game.refresh(); bo.friends.game.state.value?.game != null }
        bo.friends.game.change { setColour(1, 11) }
        ann.friends.game.change { changeLife(1, -2) }
        ann.refresh("the colour in the game") { ann.friends.game.refresh(); ann.friends.game.state.value?.game?.seats?.get(1)?.colour == 11 }
        assertEquals("nothing else is lost", 38, ann.friends.game.state.value!!.game!!.players[1].life)
    }

    private val manager = context.getSystemService(android.app.NotificationManager::class.java)
    private fun told() = manager.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() to it.notification.extras.getCharSequence("android.text").toString() }.toSet()
    private fun Person.look() = runBlocking { account.news.check() }

    @Test fun `news from friends is told once`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        ann.look()
        assertEquals(emptySet<Any>(), told())
        bo.act { add(ann.state.profile!!.code) }
        ann.look()
        assertEquals(setOf("Bo wants to be friends" to "Tap to answer."), told())
        manager.cancelAll()
        ann.look()
        assertEquals("only once", emptySet<Any>(), told())
        // Taken back and asked again.
        bo.act { remove(ann.account.uid!!) }
        ann.look()
        bo.act { add(ann.state.profile!!.code) }
        ann.look()
        assertEquals(1, told().size)
        ann.refresh("asked") { ann.state.requests.isNotEmpty() }
        ann.act { accept(bo.account.uid!!) }
        ann.look()
        assertEquals("answered in the app", emptySet<Any>(), told())
        bo.refresh("friends") { bo.state.friends.any { it.accepted } }

        val elves = ann.repo.createDeck("Elves")
        ann.sync()
        ann.share(bo, Share.DECKS)
        val uid = ann.account.uid!!
        val deck = ann.repo.syncStore.idOf(Kind.DECK, elves)!!
        bo.friends.reviews.rate(uid, deck, 4, mapOf(Mood.SALT to 5))
        bo.friends.reviews.comment(uid, deck, "Nice elves")
        ann.friends.reviews.comment(uid, deck, "Thanks")
        ann.look()
        assertEquals(setOf("Bo rated Elves" to "★★★★☆ · Very salty", "Bo commented on Elves" to "Nice elves"), told())
        val open = shadowOf(manager.activeNotifications.first().notification.contentIntent).savedIntent
        assertEquals("deck:$deck", open.getStringExtra(News.EXTRA_OPEN))
        // A deck that isn't there, with a strange name for it.
        bo.friends.reviews.comment(uid, "../x", "Hm")
        ann.account.news.deckOpened(deck)
        ann.look()
        assertEquals(setOf("Bo commented on one of your decks" to "Hm"), told())

        // What comes in while they're off isn't told later.
        ann.account.news.set(NewsKind.REVIEWS, false)
        assertEquals(emptySet<Any>(), told())
        bo.friends.reviews.comment(uid, deck, "Quiet")
        ann.look()
        ann.account.news.set(NewsKind.REVIEWS, true)
        ann.look()
        assertEquals(emptySet<Any>(), told())
        bo.friends.reviews.comment(uid, deck, "Loud")
        ann.look()
        assertEquals(setOf("Bo commented on Elves" to "Loud"), told())
        ann.account.logOut()
        until("logged out") { ann.account.uid == null && !ann.account.state.value.working }
        assertEquals(emptySet<Any>(), told())
        assertFalse(ann.account.news.wanted())

        // Invitations, unless the app is open and shows them itself.
        ann.account.logIn(ann.email, "password1")
        until("back") { ann.account.state.value.savedAt != null && ann.state.profile != null }
        bo.act { invite(uid) }
        ann.account.news.appShown = true
        ann.look()
        assertEquals(emptySet<Any>(), told())
        ann.account.news.appShown = false
        ann.look()
        assertEquals(setOf("Bo invited you to a game" to "Tap to join."), told())
        bo.friends.closeTable()
        until("closed") { bo.state.hosting == null }; bo.profile()
        ann.look()
        assertEquals("the game is gone", emptySet<Any>(), told())
    }

    @Test fun `the server knows the phone until logging out`() {
        fun phones() = fake?.paths().orEmpty().filter { it.startsWith("devices/") }
        val ann = Person("Ann")
        until("registered") { fake == null || phones().size == 1 }
        ann.account.logOut()
        until("logged out") { ann.account.uid == null && !ann.account.state.value.working }
        assertEquals(emptyList<String>(), phones())
        // Deleting the account leaves nothing either.
        val bo = Person("Bo")
        until("registered") { fake == null || phones().size == 1 }
        bo.account.deleteAccount("password1")
        until("deleted") { bo.account.uid == null && !bo.account.state.value.working }
        assertEquals(emptyList<String>(), phones())
        // Once the server has woken the phone, it looks for itself less often.
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        NewsJob.start(context, true)
        val often = jobs.getPendingJob(NewsJob.REGULAR)!!.intervalMillis
        NewsJob.start(context, true, pushed = true)
        assertEquals(listOf(NewsJob.REGULAR), jobs.allPendingJobs.map { it.id })
        assertTrue(jobs.getPendingJob(NewsJob.REGULAR)!!.intervalMillis > often)
    }

    @Test fun `the phone keeps looking after the app is left`() {
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        NewsJob.start(context, true)
        NewsJob.start(context, true)
        assertEquals(setOf(NewsJob.REGULAR, NewsJob.SOON), jobs.allPendingJobs.map { it.id }.toSet())
        assertTrue(jobs.getPendingJob(NewsJob.REGULAR)!!.let { it.isPeriodic && it.isPersisted })
        // Nobody is logged in, so it stops by itself.
        val service = Robolectric.buildService(NewsJob::class.java).create().get()
        val run = Shadow.newInstanceOf(android.app.job.JobParameters::class.java)
        org.robolectric.util.ReflectionHelpers.setField(run, "jobId", NewsJob.REGULAR)
        org.robolectric.util.ReflectionHelpers.setField(run, "extras", android.os.PersistableBundle())
        assertTrue(service.onStartJob(run))
        until("stopped") { jobs.allPendingJobs.isEmpty() }
    }

    @Test fun `friends rate decks and comment on them`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        val cy = Person("Cy").apply { profile() }
        befriend(ann, bo)
        befriend(cy, ann)
        ann.refresh("both") { ann.state.friends.count { it.accepted } == 2 }
        val uid = bo.uidOf(ann)
        assertNull("not shared", bo.friends.reviews.of(uid))
        ann.share(bo, Share.DECKS)
        ann.share(cy, Share.DECKS)

        bo.friends.reviews.rate(uid, "d1", 3)
        bo.friends.reviews.rate(uid, "d1", 5)
        cy.friends.reviews.rate(uid, "d1", 4)
        bo.friends.reviews.comment(uid, "d1", " Nice elves ")
        ann.friends.reviews.comment(uid, "d1", "Thanks")
        cy.friends.reviews.comment(uid, "d2", "Slow")
        val seen = cy.friends.reviews.of(uid)!!
        assertEquals("★ 4.5 (2) · 2 comments", seen.of("d1").summary)
        assertEquals("1 comment" to null, seen.of("d2").summary to seen.of("d3").summary)
        assertEquals(setOf("Bo" to "Nice elves", "Ann" to "Thanks"), seen.of("d1").comments.map { it.name to it.text }.toSet())

        // Moods, with or without stars.
        bo.friends.reviews.rate(uid, "d1", 5, mapOf(Mood.SALT to 5, Mood.POWER to 3))
        cy.friends.reviews.rate(uid, "d1", 4, mapOf(Mood.SALT to 4))
        cy.friends.reviews.rate(uid, "d2", null, mapOf(Mood.COMPLEX to 1))
        ann.friends.reviews.of(uid)!!.let { r ->
            assertEquals(listOf(4.5, 3.0, null), Mood.entries.map { r.of("d1").average(it) })
            assertEquals("Very salty" to "Very simple", r.of("d1").moods to r.of("d2").moods)
            assertEquals("1 rating · 1 comment", r.of("d2").summary)
        }
        cy.friends.reviews.rate(uid, "d2", null)

        // Likes, answers and a suggestion.
        val nice = seen.of("d1").comments.single { it.name == "Bo" }
        cy.friends.reviews.like(uid, nice, true)
        ann.friends.reviews.like(uid, nice, true)
        ann.friends.reviews.like(uid, nice, false)
        cy.friends.reviews.comment(uid, "d1", "Agreed", replyTo = nice.id, card = "c1")
        cy.friends.reviews.of(uid)!!.of("d1").let { r ->
            val (first, answers) = r.threads.single { it.first.id == nice.id }
            assertEquals(setOf(cy.account.uid), first.likes)
            assertEquals(listOf("Agreed" to "c1"), answers.map { it.text to it.card })
            assertEquals(2, r.threads.size)
            // Gone along with its likes, as it's the owner who deletes it. The answer stays.
            ann.friends.reviews.delete(uid, first)
        }
        ann.friends.reviews.of(uid)!!.of("d1").let { r ->
            assertEquals(setOf("Agreed", "Thanks"), r.threads.map { it.first.text }.toSet())
            ann.friends.reviews.delete(uid, r.comments.single { it.text == "Agreed" })
        }
        bo.friends.reviews.comment(uid, "d1", "Nice elves")
        bo.friends.reviews.like(uid, ann.friends.reviews.of(uid)!!.comments.single { it.text == "Thanks" }, true)

        cy.friends.reviews.rate(uid, "d1", null)
        // The owner may delete anything, and others their own.
        ann.friends.reviews.delete(uid, seen.of("d2").comments.single())
        assertEquals("★ 5.0 (1) · 2 comments", ann.friends.reviews.of(uid)!!.of("d1").summary)
        assertNull(ann.friends.reviews.of(uid)!!.of("d2").summary)

        ann.share(bo, Share.DECKS, false)
        assertNull("no longer shared", bo.friends.reviews.of(uid))
        bo.act { remove(uid) }
        assertEquals("gone along with the friendship", listOf("Thanks"), ann.friends.reviews.of(uid)!!.let { r -> r.ratings.map { it.name } + r.comments.map { it.text } + r.comments.flatMap { it.likes } })
    }

    @Test fun `friends from before carry on seeing what they did`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        ann.repo.changeCollection("a", false, 3)
        befriend(ann, bo)
        val login = FirebaseClient(project).logIn(ann.email, "password1")
        // As the last version left it.
        val code = ann.state.profile!!.code
        FirebaseClient(project).write(login, listOf(Write("profiles/${login.uid}", mapOf("name" to "Ann", "code" to code, "shares" to "collection"))))
        ann.refresh("moved over") { ann.state.friends.single().shares == setOf(Share.COLLECTION) }
        ann.sync()
        assertEquals(3, bo.friends.collectionOf(login.uid)!!.cards.single().quantity)
        assertNull(bo.friends.decksOf(login.uid))
        ann.share(bo, Share.COLLECTION, false)
        ann.refresh("only once") { true }
        ann.sync()
        assertNull(bo.friends.collectionOf(login.uid))
    }

    @Test fun `everyone in a game sees it and can count`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        fun Person.shared() = friends.game.state.value
        fun Person.agree() = runBlocking { friends.game.sync() }
        fun Person.life() = shared()?.game?.players?.map { it.life }
        fun seats(vararg guests: Guest) = seatGuests(List(6) { Seat("Player ${it + 1}") }, 2, guests.toList(), emptyList()).first.take(2)

        ann.act { invite(ann.uidOf(bo)) }
        bo.refresh("table") { bo.state.tables.isNotEmpty() }
        bo.act { join(bo.state.tables.single(), null) }
        bo.agree()
        assertEquals("waiting" to null, (if (bo.shared() != null) "waiting" else "") to bo.life())
        ann.refresh("guest") { ann.state.hosting!!.guests.isNotEmpty() }
        val game = LifeGame.newGame(seats(ann.state.hosting!!.guests.single()), 40, 1)
        ann.friends.startGame(game)
        until("bo sees it") { bo.agree(); bo.life() == listOf(40, 40) }
        until("table gone") { bo.agree(); bo.friends.refreshTables(); Thread.sleep(50); bo.state.tables.isEmpty() }

        // Both at once, without either having heard of the other.
        ann.friends.game.change { changeLife(0, -3) }
        bo.friends.game.change { changeLife(0, -2).changeLife(1, 5) }
        bo.friends.game.change { changePoison(1, 1) }
        repeat(2) { ann.agree(); bo.agree() }
        ann.agree()
        assertEquals(listOf(35, 45) to listOf(35, 45), ann.life() to bo.life())
        assertEquals(1, ann.shared()!!.game!!.players[1].poison)

        if (fake != null) {
            // It arrives, but the phone never hears of it.
            fake.loseNextAnswer = true
            until("lost") { bo.friends.game.change { changeLife(1, -1) }; bo.agree(); !fake.loseNextAnswer }
            val bos = bo.life()
            repeat(3) { bo.agree(); ann.agree() }
            assertEquals("counted once", bos to bos, ann.life() to bo.life())
            fake.offline = true
            bo.friends.game.change { changeLife(0, -10) }
            bo.agree()
            assertTrue(bo.shared()!!.offline)
            ann.friends.game.change { changeLife(0, 1) }
            fake.offline = false
            repeat(2) { bo.agree(); ann.agree() }
            bo.agree()
            assertEquals(listOf(26, bos!![1]) to false, bo.life() to bo.shared()!!.offline)
            assertEquals(bo.life(), ann.life())
        }

        // It ends, and is in Bo's history as well, until it's taken out.
        ann.friends.game.change { finish(0, 60_000L * 21) }
        until("the end") { bo.agree(); bo.shared()?.game?.last != null }
        bo.friends.keepGame(bo.shared()!!)
        val kept = bo.repo.gameHistory.first().single()
        assertEquals(listOf(GameResult.LOSS, 1, 60_000L * 21, bo.shared()!!.game!!.last!!.game.players), listOf(kept.result, kept.me, kept.at, kept.over!!.game.players))
        bo.repo.deleteGame(kept.at)
        bo.friends.keepGame(bo.shared()!!)
        ann.friends.keepGame(ann.shared()!!)
        assertEquals(0 to 0, bo.repo.gameHistory.first().size to ann.repo.gameHistory.first().size)

        ann.friends.game.change { reset(2) }
        until("a new game") { bo.agree(); bo.life() == listOf(40, 40) }
        // Not on this phone's own terms: the host starts one without friends.
        ann.friends.startGame(LifeGame.newGame(List(2) { Seat("Player ${it + 1}") }, 20, 3))
        until("over") { bo.agree(); bo.shared() == null }
        assertNull(ann.shared())
    }

    @Test fun `a friend's seat is gone if the game is called off, or they leave`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        repeat(2) { time ->
            ann.act { invite(ann.uidOf(bo)) }
            bo.refresh("table") { bo.state.tables.isNotEmpty() }
            bo.act { join(bo.state.tables.single(), null) }
            if (time == 0) {
                ann.friends.closeTable()
                until("called off") { runBlocking { bo.friends.game.sync() }; bo.friends.game.state.value == null }
            } else {
                bo.act { leave(bo.friends.game.state.value!!.host) }
                assertNull(bo.friends.game.state.value)
                ann.refresh("nobody") { ann.state.hosting!!.guests.isEmpty() }
            }
            bo.refresh("closed") { time == 1 || bo.state.tables.isEmpty() }
        }
    }

    @Test fun `a friend joins a game with their own deck and gets the result`() = runBlocking {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        val burn = bo.repo.createDeck("Burn")
        bo.repo.changeDeck(burn, "a", false, 1)
        bo.repo.createPlayer("Bo", 2)

        ann.act { invite(ann.uidOf(bo)) }
        bo.refresh("table") { bo.state.tables.isNotEmpty() }
        assertFalse(bo.state.tables.single().joined)
        bo.act { join(bo.state.tables.single(), burn) }
        assertEquals("Burn", bo.state.tables.single().myDeck)
        ann.refresh("guest") { ann.state.hosting!!.guests.isNotEmpty() }
        val guest = ann.state.hosting!!.guests.single()
        assertEquals("Bo" to "Burn", guest.name to guest.deckName)
        val (seats, _) = seatGuests(List(6) { Seat("Player ${it + 1}") }, 4, listOf(guest), emptyList())
        ann.friends.closeTable()
        bo.refresh("closed") { bo.state.tables.isEmpty() }

        val game = LifeGame.fromJson(LifeGame.newGame(seats.take(2), 40, 1).toJson())
        ann.friends.sendResults(game.friendOutcomes(1))
        until("result") { bo.sync(); runBlocking { bo.record("Burn").games > 0 } }
        assertEquals(GameRecord(1, 0, 0), bo.record("Burn"))
        val played = bo.repo.observeResults(burn).first().single()
        assertEquals("Player 1", played.opponents)
        assertEquals("the saved player with the same name", bo.repo.players.first().single().id, played.playerId)

        // Another phone of Bo's has it once, and a result that arrives twice counts once.
        bo.sync()
        val bo2 = Person("Bo", bo.email, new = false)
        assertEquals(GameRecord(1, 0, 0), bo2.record("Burn"))
        val id = bo.repo.syncStore.read().records.keys.first { it.startsWith("game|") }.substringAfter("|")
        listOf(bo, bo2).forEach { it.repo.addFriendResult(id, guest.deckId, "Bo", GameResult.WIN, "x", 1) }
        assertEquals(GameRecord(1, 0, 0) to GameRecord(1, 0, 0), bo.record("Burn") to bo2.record("Burn"))
    }

    @Test fun `results wait for a connection and are not sent to former friends`() = runBlocking {
        assumeTrue(fake != null)
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        val burn = bo.repo.createDeck("Burn")
        val deck = bo.repo.syncStore.idOf(Kind.DECK, burn)
        bo.sync()
        fake!!.offline = true
        ann.friends.sendResults(listOf(FriendOutcome(ann.uidOf(bo), deck, GameResult.LOSS, "Ann")))
        until("failed") { ann.state.error != null }
        fake.offline = false
        ann.sync()
        until("result") { bo.sync(); runBlocking { bo.record("Burn").losses == 1 } }

        val uid = ann.uidOf(bo)
        bo.act { remove(bo.uidOf(ann)) }
        ann.friends.sendResults(listOf(FriendOutcome(uid, deck, GameResult.LOSS, "Ann")))
        ann.sync(); bo.sync()
        assertEquals(1, bo.record("Burn").losses)
        assertNull(ann.state.error)
    }

    @Test fun `deleting an account leaves nothing behind`() {
        val ann = Person("Ann").apply { profile() }
        val bo = Person("Bo").apply { profile() }
        befriend(ann, bo)
        val code = ann.state.profile!!.code
        ann.share(bo, Share.COLLECTION)
        bo.share(ann, Share.COLLECTION)
        ann.share(bo, Share.DECKS)
        bo.share(ann, Share.DECKS)
        runBlocking {
            bo.friends.reviews.rate(bo.uidOf(ann), "d", 2)
            ann.friends.reviews.comment(ann.uidOf(bo), "d", "Bye")
        }
        ann.act { invite(ann.uidOf(bo)) }
        ann.account.deleteAccount("password1")
        until("deleted") { ann.account.state.value.email == null }
        bo.refresh("gone") { bo.state.friends.isEmpty() }
        bo.act { add(code) }
        assertTrue(bo.state.error!!.startsWith("Nobody"))
        if (fake != null) assertTrue(fake.paths().toString(), fake.paths().none { ann.name in it || "tables" in it || "games" in it || "reviews" in it || "/with/" in it })
    }

    @Test fun `the rules hold against someone who doesn't use the app`() = runBlocking {
        assumeTrue("only the real rules are worth trying this on", fake == null)
        val client = FirebaseClient(project)
        suspend fun person() = client.signUp("x${System.nanoTime()}@example.com", "password1")
        val (a, b, c) = List(3) { person() }
        fun pair(x: Login, y: Login) = "friends/" + listOf(x.uid, y.uid).sorted().joinToString("_")
        fun ask(from: String, accepted: Boolean, x: Login = a, y: Login = b) =
            Write(pair(x, y), mapOf("users" to listOf(x.uid, y.uid).sorted(), "from" to from, "accepted" to accepted))
        suspend fun refused(what: String, who: Login, vararg writes: Write) {
            try { client.write(who, writes.toList()) } catch (e: NotAllowedException) { return }
            throw AssertionError("Allowed: $what")
        }
        suspend fun hidden(what: String, who: Login, path: String) {
            try { client.read(who, listOf(path)) } catch (e: NotAllowedException) { return }
            throw AssertionError("Readable: $what")
        }
        listOf(a, b, c).forEachIndexed { i, who ->
            client.write(who, listOf(
                Write("profiles/${who.uid}", mapOf("name" to "n$i")), Write("codes/${who.uid}", mapOf("uid" to who.uid)),
                Write("shares/${who.uid}/kinds/decks", mapOf("data" to byteArrayOf(1))), Write("tables/${who.uid}", mapOf("id" to "t")),
            ))
        }
        val seat = { who: Login -> Write("tables/${a.uid}/seats/${who.uid}", mapOf("table" to "t")) }
        val result = Write("inbox/${a.uid}/results/r1", mapOf("result" to "WIN"))
        refused("a friendship nobody asked for", a, ask(a.uid, accepted = true))
        refused("asking in someone's name", a, ask(b.uid, accepted = false))
        refused("a friendship between others", c, ask(c.uid, accepted = false))
        refused("someone else's code", b, Write("codes/${a.uid}", mapOf("uid" to b.uid)))
        refused("someone else's profile", b, Write("profiles/${a.uid}", mapOf("name" to "x")))
        hidden("a stranger's profile", b, "profiles/${a.uid}")
        try { client.find(b, "codes"); throw AssertionError("The codes can be listed") } catch (e: NotAllowedException) { }

        client.write(a, listOf(ask(a.uid, accepted = false)))
        refused("accepting one's own request", a, Write(pair(a, b), mapOf("accepted" to true), partly = true))
        hidden("shares before accepting", a, "shares/${b.uid}/kinds/decks")
        hidden("a table before accepting", b, "tables/${a.uid}")
        refused("a seat before accepting", b, seat(b))
        refused("a result before accepting", b, result)
        hidden("others' friendship", c, pair(a, b))
        refused("ending others' friendship", c, Write(pair(a, b), null))
        refused("changing who's in it", b, Write(pair(a, b), mapOf("accepted" to true, "users" to listOf(b.uid, c.uid)), partly = true))
        client.write(b, listOf(Write(pair(a, b), mapOf("accepted" to true), partly = true)))

        hidden("what a friend doesn't share", b, "shares/${a.uid}/kinds/decks")
        refused("helping oneself to it", b, Write("shares/${a.uid}/with/${b.uid}", mapOf("decks" to true)))
        client.write(a, listOf(Write("shares/${a.uid}/with/${b.uid}", mapOf("decks" to true, "collection" to false))))
        assertEquals(1, client.read(b, listOf("shares/${a.uid}/kinds/decks")).filterNotNull().size)
        hidden("the other kind", b, "shares/${a.uid}/kinds/collection")
        client.write(a, listOf(Write("shares/${a.uid}/with/${c.uid}", mapOf("decks" to true))))
        hidden("shares of someone who isn't a friend", c, "shares/${a.uid}/kinds/decks")
        hidden("what's shared with others", b, "shares/${a.uid}/with/${c.uid}")

        client.write(b, listOf(Write("profiles/${b.uid}", mapOf("name" to "Bo"))))
        fun rating(by: Login, stars: String = "4", name: String = "Bo", id: String = "d_${by.uid}") =
            Write("reviews/${a.uid}/ratings/$id", mapOf("users" to listOf(by.uid), "name" to name, "deck" to "d", "stars" to stars))
        fun comment(by: Login, text: String = "Hi", id: String = "c1", name: String = "Bo") =
            Write("reviews/${a.uid}/comments/$id", mapOf("users" to listOf(by.uid), "name" to name, "deck" to "d", "text" to text, "at" to "1"))
        client.write(b, listOf(rating(b), comment(b)))
        fun more(write: Write, vararg extra: Pair<String, Any>, without: String = "") = Write(write.path, write.fields!! - without + extra)
        client.write(b, listOf(more(rating(b), "salt" to "5", "power" to "1", without = "stars"), more(comment(b, id = "c4"), "reply" to "c1", "card" to "x")))
        refused("too much salt", b, more(rating(b), "salt" to "6"))
        refused("a rating of nothing", b, more(rating(b), without = "stars"))
        refused("a rating with something else in it", b, more(rating(b), "other" to "1"))
        refused("an endless card", b, more(comment(b, id = "c5"), "card" to "x".repeat(41)))
        fun like(by: Login, name: String = "Bo", id: String = "c1_${by.uid}") =
            Write("reviews/${a.uid}/likes/$id", mapOf("users" to listOf(by.uid), "name" to name, "deck" to "d", "comment" to "c1"))
        client.write(a, listOf(like(a, "n0")))
        client.write(b, listOf(like(b)))
        refused("liking twice", b, like(b, id = "c1_x"))
        refused("a like for someone else", b, like(a, "n0"))
        fun device(of: Login, token: String = "t") = Write("devices/${of.uid}/phones/p", mapOf("token" to token))
        client.write(a, listOf(device(a)))
        assertEquals("t", client.find(a, "devices/${a.uid}/phones").single().text("token"))
        refused("a phone for someone else", b, device(a))
        refused("an endless token", a, device(a, "x".repeat(1001)))
        assertTrue(runCatching { client.find(b, "devices/${a.uid}/phones") }.exceptionOrNull() is NotAllowedException)
        client.write(a, listOf(Write("devices/${a.uid}/phones/p", null)))
        refused("a stranger's like", c, like(c, "n2"))
        refused("taking back someone else's like", b, Write("reviews/${a.uid}/likes/c1_${a.uid}", null))
        client.write(a, listOf(Write("reviews/${a.uid}/likes/c1_${b.uid}", null), Write("reviews/${a.uid}/comments/c4", null)))
        client.write(b, listOf(rating(b)))
        refused("a sixth star", b, rating(b, "6"))
        refused("a second rating", b, rating(b, id = "x"))
        refused("a rating under another name", b, rating(b, name = "Ann"))
        refused("a rating for someone else", b, rating(c))
        refused("rating one's own deck", a, rating(a, name = "n0"))
        refused("an endless comment", b, comment(b, "x".repeat(501), "c2"))
        refused("a comment under another name", b, comment(b, id = "c2", name = "n0"))
        refused("rewriting a comment", b, comment(b, "Changed"))
        refused("a stranger's comment", c, comment(c, id = "c2", name = "n2"))
        client.write(a, listOf(comment(a, "Mine", "c3", "n0")))
        refused("deleting the owner's comment", b, Write("reviews/${a.uid}/comments/c3", null))
        try { client.find(c, "reviews/${a.uid}/comments"); throw AssertionError("Strangers can read comments") } catch (e: NotAllowedException) { }
        assertEquals(2, client.find(b, "reviews/${a.uid}/comments").size)
        assertNull(client.read(c, listOf("games/${a.uid}")).single())
        refused("a game in someone's name", b, Write("games/${a.uid}", mapOf("players" to listOf(b.uid), "state" to "x")))
        client.write(a, listOf(Write("games/${a.uid}", mapOf("players" to listOf(a.uid, b.uid), "state" to "x", "table" to "t"))))
        assertEquals("x", client.read(b, listOf("games/${a.uid}")).single()!!.text("state"))
        client.write(b, listOf(Write("games/${a.uid}", mapOf("state" to "y", "sent" to "1"), partly = true)))
        refused("letting others in", b, Write("games/${a.uid}", mapOf("players" to listOf(b.uid, c.uid)), partly = true))
        refused("ending a friend's game", b, Write("games/${a.uid}", null))
        hidden("others' game", c, "games/${a.uid}")
        refused("counting in others' game", c, Write("games/${a.uid}", mapOf("state" to "z"), partly = true))
        client.write(b, listOf(seat(b)))
        client.write(b, listOf(result))
        refused("changing a result", b, result)
        hidden("the inbox", b, "inbox/${a.uid}/results/r1")
        hidden("all of the account", b, "users/${a.uid}")
        refused("a friend's shares", b, Write("shares/${a.uid}/kinds/decks", null))
        refused("a friend's table", b, Write("tables/${a.uid}", null))
        listOf("shares/${a.uid}/kinds/decks", "tables/${a.uid}", "tables/${a.uid}/seats/${b.uid}", "profiles/${a.uid}").forEach { hidden(it, c, it) }
        refused("a stranger's seat", c, seat(c))
        refused("a stranger's result", c, Write("inbox/${a.uid}/results/r2", mapOf("result" to "WIN")))
        refused("a seat for someone else", b, seat(c))
        // As many friends as are looked up in one go.
        val many = List(10) { person() }
        many.forEach { m ->
            client.write(m, listOf(Write("tables/${m.uid}", mapOf("id" to "t")), Write("profiles/${m.uid}", mapOf("name" to "m")), ask(m.uid, false, m, a)))
            client.write(a, listOf(Write(pair(m, a), mapOf("accepted" to true), partly = true)))
        }
        assertEquals(10, client.read(a, many.map { "tables/${it.uid}" } + many.map { "tables/${it.uid}/seats/${a.uid}" }).filterNotNull().size)
        assertEquals(10, client.read(a, many.map { "profiles/${it.uid}" }).filterNotNull().size)
    }

    @Test fun `friends take the free seats`() {
        val empty = List(6) { Seat("Player ${it + 1}") }
        fun guest(id: String, deck: String? = null) = Guest(id, id, deck, deck, false)
        val named = empty.mapIndexed { i, s -> if (i == 1) s.copy(name = "Cy") else if (i == 2) s.copy(deckId = 5) else s }
        val (seats, count) = seatGuests(named, 4, listOf(guest("A", "x"), guest("B")), emptyList())
        assertEquals(listOf("Player 1", "Cy", "Player 3", "A", "B", "Player 6") to 5, seats.map { it.name } to count)
        // One changes deck, the other leaves.
        val (later, _) = seatGuests(seats, count, listOf(guest("A", "y")), listOf(guest("A", "x"), guest("B")))
        assertEquals(listOf("Player 1", "Cy", "Player 3", "A", "Player 5", "Player 6"), later.map { it.name })
        assertEquals("y", later[3].friendDeck)
        // Somebody from the last game keeps their seat, and there may be too many.
        val full = seatGuests(empty.mapIndexed { i, s -> if (i == 0) s else s.copy(name = "f$i", friendId = "f$i") }, 6, listOf(guest("Z")), emptyList())
        assertEquals(null, full.first.find { it.friendId == "Z" })
        assertEquals("f1", full.first[1].name)
        // Whoever isn't a friend comes last, and is the first to go from a smaller game.
        val mixed = listOf(Seat("Me"), Seat("Zed"), Seat("Player 3"), Seat("Bo", friendId = "B"))
        assertEquals(listOf("Me", "Bo", "Zed", "Player 4"), friendsFirst(mixed).map { it.name })
    }
}
