package com.mtgscanner.app

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.FirebaseProject
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Write
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

/** Playgroups, from several phones. Like [AccountTest], it can also run against Google's emulator and the real rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaygroupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fake = if (System.getenv("FIREBASE_EMULATOR") == null) FakeFirebase() else null
    private val project = fake?.project ?: FirebaseProject(
        "scrywolf-test", "key", "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1",
        "http://127.0.0.1:9099/securetoken.googleapis.com/v1", "http://127.0.0.1:8085/v1",
    )
    private val people = ArrayList<Person>()

    private inner class Person(val name: String) {
        val db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        private val phone = "group$name${people.size}"
        val account = AccountManager(
            object : ContextWrapper(context) {
                override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences("$phone-$file", mode)
            }, repo, File(context.cacheDir, phone), project,
        )
        val groups get() = account.friends.groups
        val state get() = groups.state.value
        val uid get() = account.uid!!

        init {
            people += this
            account.signUp("$name${System.nanoTime()}@example.com", "password1", name)
            until("$name logged in") { account.friends.state.value.profile?.name == name && state.groups != null }
        }

        fun act(what: Playgroups.() -> Unit) { groups.what(); until("done") { !state.working } }
        fun see(what: String, id: String? = null, done: () -> Boolean) = until(what) { groups.refresh(id); Thread.sleep(40); done() }
        fun content(id: String) = state.contents.getValue(id)
        fun names(id: String) = content(id).members.values.sorted()
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) { check(System.currentTimeMillis() < end) { "Not in time: $what. ${people.map { it.state }}" }; Thread.sleep(10) }
    }

    /** [creator]'s group, with everyone else in it. */
    private fun group(creator: Person, vararg others: Person): String {
        creator.act { create("Friday night") }
        val group = creator.state.groups!!.single()
        others.forEach { it.act { join(group.code) }; assertNull(it.state.error) }
        creator.see("everyone's in", group.id) { creator.state.contents[group.id]?.members?.size == others.size + 1 }
        return group.id
    }

    @After fun close() { people.forEach { it.db.close() }; fake?.close() }

    @Test fun `people join by code and see the same`() {
        val (ann, bo) = listOf(Person("Ann"), Person("Bo"))
        bo.act { join("nope") }
        assertTrue(bo.state.error!!.startsWith("No playgroup has that code"))
        val id = group(ann)
        val code = ann.state.groups!!.single().code
        assertTrue(code, code.matches(Regex("[A-Z2-9]{8}")))
        var joined = ""
        bo.act { join(code.lowercase().chunked(4).joinToString(" - ")) { joined = it } }
        assertEquals(id, joined)
        assertEquals(listOf("Ann", "Bo"), bo.names(id))
        bo.act { join(code) }
        assertEquals("twice is fine", null to 2, bo.state.error to bo.state.groups!!.single().users.size)

        ann.act { rename(id, "Saturday") }
        bo.see("the new name") { bo.state.groups!!.single().name == "Saturday" }
        bo.account.friends.setName("Bob")
        until("renamed") { bo.account.friends.state.value.profile?.name == "Bob" }
        // The first look at the group brings the new name there.
        until("Bob told the group") { bo.groups.forget(); bo.groups.refresh(id); Thread.sleep(100); bo.state.contents[id]?.members?.containsValue("Bob") == true }
        ann.see("Bob's new name", id) { ann.names(id) == listOf("Ann", "Bob") }
    }

    @Test fun `games are counted for everyone`() = runBlocking {
        val (ann, bo) = listOf(Person("Ann"), Person("Bo"))
        val id = group(ann, bo)
        val elves = ann.repo.createDeck("Elves")
        val game = LifeGame.newGame(
            listOf(Seat("ann ", deckId = elves, deckName = "Elves"), Seat("Bo", friendId = bo.uid, friendDeck = "d1", deckName = "Burn"), Seat("Cy", deckName = "Zombies")), 40, 1,
        )
        assertEquals("found by name", 0, ann.groups.mySeat(game))
        ann.groups.count(CountFor(id, 0), game, winner = 1)
        bo.see("the game", id) { bo.state.contents[id]?.games?.size == 1 }
        val seats = bo.content(id).games.single().seats
        assertEquals(listOf(ann.uid, bo.uid, "name:cy"), seats.map { it.person })
        assertEquals(listOf(GameResult.LOSS, GameResult.WIN, GameResult.LOSS), seats.map { it.result })
        assertEquals("d1", seats[1].deck)
        assertTrue("the deck's id in Ann's account", seats[0].deck!!.length == 12)
        assertEquals(id, ann.groups.likelyGroup(game))
        assertNull("someone outside the group plays", ann.groups.likelyGroup(game.withSeats(game.seats.dropLast(1) + Seat("Dee", friendId = "dee"))))

        // Under another name, once they've said so.
        val other = LifeGame.newGame(listOf(Seat("Me"), Seat("Cy")), 20, 2)
        assertNull(ann.groups.mySeat(other))
        ann.groups.count(CountFor(null, 0), other, winner = 0)
        assertNull("the last one was for none", ann.groups.likelyGroup(game))
        ann.groups.count(CountFor(id, 0), other, winner = null)
        assertEquals(0, ann.groups.mySeat(other))
        bo.see("the draw", id) { bo.state.contents[id]?.games?.size == 2 }
        val stats = groupStats(bo.content(id).games, bo.content(id).members)
        assertEquals(GameRecord(0, 1, 1), stats.players.first { it.name == "Ann" }.record)

        // Only whoever counted it, or the owner, can take a game out.
        val first = bo.content(id).games.first { it.seats.size == 3 }
        if (fake == null) { bo.act { removeGame(id, first.id) }; assertTrue(bo.state.error != null) }
        ann.act { refresh(id); removeGame(id, first.id) }
        bo.see("one less", id) { bo.content(id).games.size == 1 }
    }

    @Test fun `games wait for a connection and arrive once`() {
        assumeTrue(fake != null)
        val ann = Person("Ann")
        val id = group(ann)
        val game = LifeGame.newGame(listOf(Seat("Ann"), Seat("Cy")), 20, 1)
        assertEquals("the only group, until they say otherwise", id, ann.groups.likelyGroup(game))
        fake!!.offline = true
        // The app starts without a connection.
        ann.groups.forget()
        ann.groups.refresh()
        until("remembered") { ann.state.groups?.single()?.name == "Friday night" }
        ann.groups.count(CountFor(id, 0), game, 0)
        until("kept") { ann.state.waiting[id] == 1 && ann.state.error != null }
        fake.offline = false
        // It arrives, but the answer doesn't.
        fake.loseNextAnswer = true
        ann.groups.afterSync()
        ann.groups.afterSync()
        ann.see("sent", id) { ann.state.waiting.isEmpty() && ann.state.contents[id]?.games?.size == 1 }
        assertNull(ann.state.error)
    }

    @Test fun `leaving, removing and deleting`() {
        val (ann, bo, cy) = listOf(Person("Ann"), Person("Bo"), Person("Cy"))
        val id = group(ann, bo, cy)
        val code = ann.state.groups!!.single().code
        ann.act { remove(id, bo.uid) }
        assertNull(ann.state.error)
        assertEquals(listOf("Ann", "Cy"), ann.names(id))
        bo.see("out") { bo.state.groups!!.isEmpty() }
        assertTrue("nothing is kept on the phone", bo.state.contents.isEmpty())
        bo.act { join(code) }
        assertTrue("the old code is no good", bo.state.error != null && bo.state.groups!!.isEmpty())
        val new = ann.state.groups!!.single().code
        assertFalse(code == new)
        bo.act { join(new) }
        assertEquals(null to 1, bo.state.error to bo.state.groups!!.size)

        ann.act { leave(id) }
        assertEquals(null to 0, ann.state.error to ann.state.groups!!.size)
        cy.see("Cy has been there longest") { cy.state.groups!!.single().owner == cy.uid }
        cy.act { delete(id) }
        assertNull(cy.state.error)
        bo.see("gone") { bo.state.groups!!.isEmpty() }
        fake?.let { f -> assertEquals(emptyList<String>(), f.paths().filter { it.startsWith("groups") || it.startsWith("invites") }) }
        bo.act { join(new) }
        assertTrue(bo.state.error!!.startsWith("No playgroup"))
    }

    @Test fun `friends are asked in the app`() {
        val (ann, bo) = listOf(Person("Ann"), Person("Bo"))
        val id = group(ann)
        ann.account.friends.add(bo.account.friends.state.value.profile!!.code)
        until("asked") { bo.account.friends.refresh(); Thread.sleep(40); bo.account.friends.state.value.requests.isNotEmpty() }
        bo.account.friends.accept(ann.uid)
        until("friends") { bo.account.friends.state.value.friends.any { it.accepted } }
        ann.act { ask(state.value.groups!!.single(), bo.uid) }
        ann.act { ask(state.value.groups!!.single(), bo.uid) }
        assertNull(ann.state.error)
        assertEquals(setOf(id to bo.uid), ann.state.asked)
        // Collecting results leaves it where it is.
        bo.account.friends.afterSync()
        bo.see("the invitation") { bo.state.invites.isNotEmpty() }
        val invite = bo.state.invites.single()
        assertEquals("Friday night" to ann.uid, invite.name to invite.from)
        bo.act { decline(invite) }
        assertTrue(bo.state.invites.isEmpty() && bo.state.groups!!.isEmpty())
        ann.act { ask(state.value.groups!!.single(), bo.uid) }
        bo.see("another") { bo.state.invites.isNotEmpty() }
        bo.act { accept(state.value.invites.single()) }
        assertEquals(listOf("Ann", "Bo"), bo.names(id))
        assertTrue(bo.state.invites.isEmpty())
    }

    @Test fun `an account that goes leaves its groups`() {
        val (ann, bo) = listOf(Person("Ann"), Person("Bo"))
        val id = group(ann, bo)
        ann.account.deleteAccount("password1")
        until("deleted") { ann.account.state.value.message != null }
        bo.see("Bo owns it", id) { bo.state.groups!!.single().owner == bo.uid && bo.names(id) == listOf("Bo") }
    }

    @Test fun `the rules keep outsiders out`() = runBlocking {
        assumeTrue("only the real rules are worth trying this on", fake == null)
        val client = FirebaseClient(project)
        suspend fun person() = client.signUp("x${System.nanoTime()}@example.com", "password1")
        val (a, b, c) = List(3) { person() }
        val g = "groups/g${System.nanoTime()}"
        val id = g.substringAfter("/")
        val code = "C$id"
        suspend fun refused(what: String, who: Login, vararg writes: Write) {
            try { client.write(who, writes.toList()) } catch (e: NotAllowedException) { return }
            throw AssertionError("Allowed: $what")
        }
        suspend fun hidden(what: String, read: suspend () -> Unit) {
            try { read() } catch (e: NotAllowedException) { return }
            throw AssertionError("Readable: $what")
        }
        fun new(owner: Login, users: List<Login>) = Write(g, mapOf("name" to "G", "owner" to owner.uid, "users" to users.map { it.uid }, "code" to code, "changed" to "1"))
        fun part(vararg f: Pair<String, Any>) = Write(g, f.toMap(), exists = true, partly = true)
        fun join(who: Login, proof: String) = Write(g, mapOf("proof" to proof, "changed" to "2"), exists = true, partly = true, append = mapOf("users" to who.uid))
        fun member(who: Login) = Write("$g/members/${who.uid}", mapOf("name" to "n"))
        fun game(by: Login, n: String = "1", seats: String = "[]") = Write("$g/games/$n", mapOf("by" to by.uid, "at" to "1", "seats" to seats))
        val invite = Write("invites/$code", mapOf("group" to id, "name" to "G"))
        refused("a group in someone's name", a, new(b, listOf(b)))
        refused("putting others in a new group", a, new(a, listOf(a, b)))
        client.write(a, listOf(new(a, listOf(a)), member(a), invite))

        hidden("the group") { client.read(b, listOf(g)) }
        hidden("its members") { client.find(b, "$g/members") }
        hidden("its games") { client.find(b, "$g/games") }
        hidden("all groups") { client.find(b, "groups") }
        hidden("someone else's groups") { client.find(b, "groups", member = a.uid) }
        hidden("all codes") { client.find(b, "invites") }
        refused("joining with the wrong code", b, join(b, "x"), member(b))
        refused("letting someone else in", b, join(c, code))
        refused("just being a member", b, member(b))
        refused("counting from outside", b, game(b))
        refused("a code for someone else's group", b, Write("invites/other", mapOf("group" to id, "name" to "G")))
        refused("deleting its code", b, Write("invites/$code", null))
        refused("a code that isn't the group's", a, Write("invites/other", mapOf("group" to id, "name" to "G")))
        refused("taking over along with joining", b, Write(g, mapOf("proof" to code, "owner" to b.uid), partly = true, append = mapOf("users" to b.uid)))
        client.write(b, listOf(join(b, code), member(b)))

        refused("the owner adding people", a, Write(g, mapOf("changed" to "3"), partly = true, append = mapOf("users" to c.uid)))
        refused("a member adding people", b, Write(g, mapOf("changed" to "3", "proof" to code), partly = true, append = mapOf("users" to c.uid)))
        refused("a member renaming it", b, part("name" to "X"))
        refused("a member changing the code", b, part("code" to "X"))
        refused("a member taking over", b, part("owner" to b.uid))
        refused("a member removing others", b, Write(g, mapOf("changed" to "3"), partly = true, drop = mapOf("users" to a.uid)))
        refused("a member deleting it", b, Write(g, null))
        refused("someone else's name", b, member(a))
        client.write(b, listOf(game(b), part("changed" to "4")))
        client.write(a, listOf(game(a, "2")))
        refused("a game in someone's name", b, game(a, "3"))
        refused("changing a game", b, game(b, seats = "[1]"))
        refused("an endless game", b, game(b, "3", "x".repeat(4001)))
        refused("deleting someone's game", b, Write("$g/games/2", null))
        assertEquals(2, client.find(b, "$g/games").size)
        client.write(a, listOf(Write("$g/games/1", null)))

        refused("an owner leaving it to an outsider", a, Write(g, mapOf("changed" to "5", "owner" to c.uid), partly = true, drop = mapOf("users" to a.uid)))
        client.write(a, listOf(Write(g, mapOf("changed" to "5", "owner" to b.uid), partly = true, drop = mapOf("users" to a.uid)), Write("$g/members/${a.uid}", null)))
        hidden("the group after leaving") { client.read(a, listOf(g)) }
        refused("deleting it after leaving", a, Write(g, null))
        client.write(b, listOf(Write("$g/games/2", null), Write("$g/members/${b.uid}", null), Write("invites/$code", null), Write(g, null)))
    }

    // ---------- Stats ----------

    private fun game(at: Long, winner: Int?, vararg seats: Pair<String, String?>) = GroupGame("g$at", at, "a", seats.mapIndexed { i, (who, deck) ->
        GroupSeat(who, who.removePrefix("name:").uppercase(), deck?.let { "id-$it" }, deck, when (winner) { null -> GameResult.DRAW; i -> GameResult.WIN; else -> GameResult.LOSS })
    })

    @Test fun `who does best, with what, against whom`() {
        val games = listOf(
            game(1, 0, "a" to "Elves", "b" to "Burn", "name:cy" to null), game(2, 0, "a" to "Elves", "b" to "Burn"),
            game(3, 1, "a" to "Goblins", "b" to "Burn"), game(4, null, "a" to "Elves", "b" to "Burn"), game(5, 0, "name:dee" to "Mill", "a" to "Elves"),
        )
        val stats = groupStats(games, mapOf("a" to "Ann", "b" to "Bo"))
        assertEquals(5, stats.games)
        // One win out of one game isn't better than two out of five.
        assertEquals(listOf("Ann", "Bo", "DEE", "CY"), stats.players.map { it.name })
        val ann = stats.players.first()
        assertEquals(GameRecord(2, 2, 1), ann.record)
        assertEquals(listOf("Elves" to "2–1–1", "Goblins" to "0–1"), ann.decks.map { it.name to it.record.short })
        assertEquals(Rival("b", "Bo", 4, won = 2, lost = 1), ann.rivals.first())
        assertEquals(Rival("a", "Ann", 4, won = 1, lost = 2), stats.players[1].rivals.first())
        assertEquals(listOf("Elves", "Burn", "Mill", "Goblins"), stats.decks.map { it.name })

        // Cy has joined since, and the games from before are theirs.
        val later = groupStats(games, mapOf("a" to "Ann", "b" to "Bo", "c" to "Cy"))
        assertEquals("c", later.players.first { it.name == "Cy" }.person)
        // Unless there are two of them, or Cy sat there as well.
        assertTrue(groupStats(games, mapOf("c" to "Cy", "d" to "cy")).players.any { it.person == "name:cy" })
        assertEquals(2, groupStats(listOf(game(1, 0, "c" to null, "name:cy" to null)), mapOf("c" to "Cy")).players.size)
        assertEquals(GroupStats(0, emptyList(), emptyList()), groupStats(emptyList(), mapOf("a" to "Ann")))
    }

    @Test fun `periods and unreadable games`() {
        val day = LocalDate.of(2026, 3, 15)
        fun start(p: Period) = p.start(day, ZoneOffset.UTC)
        assertEquals(listOf(0L, LocalDate.of(2026, 1, 1).toEpochDay() * 86_400_000, LocalDate.of(2026, 3, 1).toEpochDay() * 86_400_000), Period.entries.map(::start))
        val seats = game(1, 0, "a" to "Elves", "b" to null).seats
        assertEquals(seats, seatsFromJson(seatsToJson(seats)))
        listOf("", "[]", "{}", """[{"person":"a"}]""").forEach { assertNull(it, seatsFromJson(it)) }
    }
}
