package com.mtgscanner.app

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import com.mtgscanner.app.sync.packShare
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.GameOutcome
import com.mtgscanner.app.ui.AppNav
import androidx.compose.runtime.key
import androidx.compose.material3.Text
import com.mtgscanner.app.ui.ReviewsScreen
import androidx.compose.ui.test.hasContentDescription
import com.mtgscanner.app.ui.GameScreen
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import kotlinx.coroutines.flow.first
import androidx.room.Room
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.sync.Share
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.FriendScreen
import com.mtgscanner.app.ui.FriendsInSetup
import com.mtgscanner.app.ui.FriendsScreen
import com.mtgscanner.app.ui.GameSetup
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Friends, a friend's cards, and joining a game, through the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class FriendsScreenTest {

    @get:Rule val compose = screenRule()
    private val firebase = FakeFirebase()
    private val databases = ArrayList<MtgDatabase>()
    private val accounts = ArrayList<AccountManager>()

    @After fun close() { databases.forEach { it.close() }; firebase.close() }

    private fun phone(name: String): Pair<Repository, AccountManager> {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).allowMainThreadQueries().build().also { databases += it }
        val repo = Repository(db, ScryfallClient())
        val context = object : android.content.ContextWrapper(compose.activity) {
            override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences("$name-$file", mode)
        }
        val account = AccountManager(context, repo, File(compose.activity.cacheDir, name), firebase.project)
        runBlocking {
            listOf("Llanowar Elves" to "Creature — Elf Druid", "Lightning Bolt" to "Instant").forEachIndexed { i, (card, type) ->
                repo.saveVersion(parseCard(JSONObject("""{"id":"c$i","name":"$card","type_line":"$type","set":"mkm","set_name":"Karlov","collector_number":"$i","rarity":"rare","finishes":["nonfoil"],"prices":{"eur":"2.50"}}""")))
            }
        }
        account.signUp("$name@example.com", "long enough", name)
        compose.waitUntil(10_000) { account.friends.state.value.profile != null }
        accounts += account
        return repo to account
    }

    private fun shot(name: String, view: android.view.View = compose.activity.window.decorView) {
        compose.waitForIdle()
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Buttons can't be used until the last thing is done. */
    private fun press(text: String) {
        compose.waitUntilAtLeastOneExists(hasText(text) and isEnabled(), 10_000)
        compose.onNodeWithText(text).performClick()
    }

    /** Long enough for the app to look a second time, which it does after 15 seconds. */
    private fun wait(text: String) = try {
        compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000)
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("No “$text”. " + accounts.joinToString { "${it.friends.state.value}" }, e)
    }

    @Test fun `from choosing a name to a friend's seat`() {
        val (annRepo, ann) = phone("Ann")
        val (boRepo, bo) = phone("Bo")
        runBlocking {
            annRepo.changeCollection("c0", false, 3)
            annRepo.changeFolder(annRepo.createFolder("Trades"), "c0", false, 2)
            val deck = boRepo.createDeck("Burn")
            boRepo.changeDeck(deck, "c1", false, 4)
            val elves = boRepo.createDeck("Elf Ball")
            boRepo.setDeckFormat(elves, com.mtgscanner.app.data.DeckFormat.COMMANDER)
            boRepo.changeDeck(elves, "c0", false, 1)
            boRepo.toggleCommander(elves, "c0", false)
        }
        // As when the app is left.
        ann.syncNow()
        bo.syncNow()
        val decks = runBlocking { boRepo.decks }

        var shown by mutableStateOf("ann")
        var opened by mutableStateOf("")
        var review = "" to ""
        val library = LibraryViewModel(compose.activity.application)
        val boLibrary = LibraryViewModel(compose.activity.application, boRepo)
        val ring = parseCard(JSONObject("""{"id":"ring","name":"Sol Ring","type_line":"Artifact","set":"cmm","set_name":"Masters","collector_number":"9","rarity":"uncommon","prices":{"eur":"1.20"}}"""))
        runBlocking { boRepo.saveVersion(ring) }
        var started: List<Seat>? = null
        // Someone else was in seat 2 last time, and there were four.
        val last = LifeGame.newGame(listOf("Player 1", "Zed", "Player 3", "Yan").map { Seat(it) }, 40, 1)
        compose.setContent {
            AppTheme {
                Surface {
                    val boDecks by decks.collectAsState(emptyList())
                    val annState by ann.friends.state.collectAsState()
                    when (shown) {
                        "ann" -> FriendsScreen(ann, emptyList(), {}, { opened = it; shown = "friend" }, {})
                        "bo" -> FriendsScreen(bo, boDecks, {}, { opened = it; shown = "friend of bo" }, { shown = "bo plays" })
                        "bo plays" -> GameScreen(GameViewModel(compose.activity.application), library, bo, null, {}, {})
                        "friend" -> FriendScreen(opened, ann.friends, library, {}, {}, { o, d -> review = o to d; shown = "review" })
                        "review" -> ReviewsScreen(
                            review.first, review.second, ann.uid, ann.friends.reviews, library, {},
                            search = { _, _ -> com.mtgscanner.app.data.FoundCards(listOf(ring), 1) },
                        ) { shown = "friend" }
                        "review of bo" -> ReviewsScreen(review.first, review.second, bo.uid, bo.friends.reviews, boLibrary, {}) { shown = "bo" }
                        "friend of bo" -> FriendScreen(opened, bo.friends, library, {}, {}, { _, _ -> })
                        "life" -> GameSetup(
                            last, emptyList(), emptyList(), null, { false }, { _, _ -> 0 }, null, {}, { seats, _ -> started = seats },
                            FriendsInSetup(
                                annState.friends.filter { it.accepted }, annState.profile?.name, annState.hosting, annState.error, emptyList(), annState.working, { _, _ -> }, {},
                                ann.friends::invite, ann.friends::uninvite, {},
                            ),
                        )
                    }
                }
            }
        }

        wait("Friends see you as Ann")
        compose.onNodeWithText(ann.friends.state.value.profile!!.code.chunked(4).joinToString("-")).assertExists()
        compose.onNode(hasSetTextAction()).performTextInput(bo.friends.state.value.profile!!.code)
        press("Add")
        wait("Bo has been asked")

        shown = "bo"
        wait("Ann wants to be friends")
        press("Accept")
        wait("You share nothing yet")
        compose.onNodeWithText("Ann").performClick()
        wait("doesn't share their collection with you")
        compose.onNodeWithText("Sharing").performClick()
        compose.onNodeWithText("My decks and their record").performClick()
        compose.waitUntil(10_000) { bo.friends.state.value.friends.single().shares == setOf(Share.DECKS) }
        shown = "ann"
        wait("You share nothing yet")
        ann.friends.setSharing(ann.friends.state.value.friends.single().uid, Share.COLLECTION, true)
        ann.friends.setSharing(ann.friends.state.value.friends.single().uid, Share.DECKS, true)
        wait("You share your collection and decks")
        // The switches show at once, but the cards and decks take a moment to follow.
        compose.waitUntil(10_000) { runBlocking { bo.friends.decksOf(ann.uid!!) != null && bo.friends.collectionOf(ann.uid!!) != null } }
        shown = "bo"
        wait("You share your decks")
        compose.onNodeWithText("Ann").performClick()
        wait("Trades")
        wait("€7.50")
        compose.onNodeWithText("Trades").performClick()
        wait("Llanowar Elves")
        compose.onNodeWithText("×2").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        wait("See all cards")
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("bolt")
        wait("0 cards")
        compose.onNodeWithText("Trades").assertDoesNotExist()
        compose.onNodeWithText("Decks").performClick()
        wait("hasn't made any decks")
        compose.onNodeWithText("Rivalry").performClick()
        wait("Games you play with Ann")
        runBlocking { boRepo.keepGame(LifeGame.newGame(listOf(Seat("Ann"), Seat("Bo", friendId = bo.uid)), 40, 1).finish(1, 60_000).last!!, 1) }
        wait("You're 1 ahead")
        shot("friend-rivalry")
        // For the rest of this, they haven't played.
        runBlocking { boRepo.deleteGame(60_000) }
        wait("Games you play with Ann")

        shown = "ann"
        wait("You share your collection and decks")
        compose.onNodeWithText("Bo").performClick()
        wait("doesn't share their collection")
        compose.onNodeWithText("Decks").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        shot("friend-decks")
        wait("Burn")
        compose.onNodeWithText("Burn").performClick()
        wait("Lightning Bolt")
        compose.onNodeWithText("×4").assertExists()
        compose.onNodeWithText("Rate or comment").performClick()
        wait("No ratings yet")
        compose.waitUntilAtLeastOneExists(hasContentDescription("4 stars") and isEnabled(), 10_000)
        compose.onNodeWithContentDescription("4 stars").performClick()
        wait("4.0 out of 5 from 1 friend")
        compose.onNode(hasSetTextAction()).performTextInput("Hot stuff")
        compose.waitUntilAtLeastOneExists(hasContentDescription("Send comment") and isEnabled(), 10_000)
        compose.onNodeWithContentDescription("Send comment").performClick()
        wait("Hot stuff")
        fun tap(label: String) {
            compose.waitUntilAtLeastOneExists(hasContentDescription(label) and isEnabled(), 10_000)
            compose.onAllNodesWithContentDescription(label).onFirst().performClick()
        }
        tap("Friendly to salty: 5 of 5")
        wait("Very salty (1)")
        tap("Casual to cutthroat: 2 of 5")
        wait("Casual (1)")
        tap("Suggest a card")
        compose.onNode(hasSetTextAction()).performTextInput("sol")
        wait("Sol Ring")
        compose.onNodeWithText("Sol Ring").performClick()
        wait("Suggesting Sol Ring")
        shot("reviews-writing")
        tap("Send comment")
        wait("How about Sol Ring?")
        wait("4.0 out of 5 from 1 friend")

        shown = "review of bo"
        wait("How about Sol Ring?")
        press("Add to maybe pile")
        wait("In your maybe pile")
        assertEquals(listOf("Sol Ring"), runBlocking { boRepo.observeSideCards(boRepo.decks.first().first { it.name == "Burn" }.id).first().map { it.card.name } })
        tap("Like")
        compose.waitUntilAtLeastOneExists(hasContentDescription("Take back your like"), 10_000)
        compose.waitUntilAtLeastOneExists(hasText("Reply") and isEnabled(), 10_000)
        compose.onAllNodesWithText("Reply").onFirst().performClick()
        wait("Replying to Ann")
        compose.onNode(hasSetTextAction()).performTextInput("Good idea")
        tap("Send comment")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Replying to Ann").fetchSemanticsNodes().isEmpty() }
        wait("Good idea")
        compose.waitUntilAtLeastOneExists(hasContentDescription("Suggest a card") and isEnabled(), 10_000)
        shot("reviews-owner")
        shown = "review"
        wait("Good idea")
        wait("€1.20")
        shot("reviews-friend")

        shown = "life"
        press("Invite")
        wait("Invite friends")
        compose.waitUntilAtLeastOneExists(hasContentDescription("Invite Bo") and isEnabled(), 10_000)
        compose.onNodeWithContentDescription("Invite Bo").performClick()
        wait("Invited, no answer yet")
        wait("Waiting for Bo.")
        shown = "bo"
        wait("Ann invited you to a game")
        press("Join")
        wait("Which deck are you playing?")
        compose.onNodeWithText("Burn").performClick()
        // Straight to the life counter, without looking for it.
        wait("You're in Ann's game")
        wait("You're playing Burn.")
        shown = "life"
        ann.friends.updateGuests()
        wait("Burn")
        compose.onNodeWithText("Bo").assertExists()
        compose.onNodeWithText("Zed").assertDoesNotExist()
        // More can still be added, and taken out again without losing the friend.
        compose.onNodeWithText("3").performClick()
        compose.onNodeWithText("Zed").assertExists()
        compose.onNodeWithText("2").performClick()
        compose.onNodeWithText("Zed").assertDoesNotExist()
        compose.onNodeWithText("Bo").assertExists()
        compose.onNodeWithText("Start game").performClick()
        assertEquals("just the two of them", listOf("Ann", "Bo"), started!!.map { it.name })
        assertTrue(LifeGame.newGame(started!!, 40, 1).friendOutcomes(0).single().deckId!!.isNotEmpty())

        ann.friends.startGame(LifeGame.newGame(started!!, 40, 1))
        shown = "bo plays"
        compose.waitUntilAtLeastOneExists(hasContentDescription("Bo, 40 life"), 10_000)
        compose.onNodeWithContentDescription("Ann, lose life").performClick()
        compose.onNodeWithContentDescription("Ann, 39 life").assertExists()
        compose.waitUntil(10_000) { ann.friends.game.refresh(); ann.friends.game.state.value!!.game!!.players[0].life == 39 }
        ann.friends.game.change { changeLife(1, -7) }
        compose.waitUntilAtLeastOneExists(hasContentDescription("Bo, 33 life"), 15_000)

        // Bo loses. Both see it, and the next game waits for both. In tests, what comes from other phones is drawn on their
        // threads, where a dialog can't be opened or closed, so it arrives while another page is shown.
        fun meanwhile(what: () -> Boolean) { shown = "nothing"; compose.waitForIdle(); compose.waitUntil(15_000) { bo.game.refresh(); what() }; shown = "bo plays"; compose.waitForIdle() }
        fun counted() = compose.waitUntil(10_000) { ann.friends.game.refresh(); ann.friends.game.state.value!!.let { it.game == it.agreed } }
        counted()
        ann.friends.game.change { changeDamage(1, 0, 0, 21).changeLife(1, -12).finish(0, startedAt + 34 * 60_000) }
        meanwhile { bo.game.state.value?.game?.last != null }
        wait("You lost")
        wait("34 min")
        compose.onNodeWithText("Ann won.").assertExists()
        shot("game-over", org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView)
        compose.onNodeWithText("OK").performClick()
        wait("Waiting for Ann to press OK.")
        compose.waitUntil(10_000) { ann.friends.game.refresh(); bo.uid in ann.friends.game.state.value!!.game!!.last!!.seen }
        ann.friends.game.change { seenLast(ann.uid!!, 1) }
        meanwhile { bo.game.state.value?.game?.last?.seen?.size == 2 }
        compose.onNodeWithText("Next game").assertDoesNotExist()
        compose.onNodeWithContentDescription("Bo, 40 life").assertExists()
        compose.onNodeWithContentDescription("Game menu").performClick()
        compose.onNodeWithText("Leave game").performClick()
        wait("Leave Ann's game?")
        compose.onNodeWithText("Leave").performClick()
        wait("Starting life")
        // The host's phone hears of it.
        compose.waitUntil(10_000) { ann.friends.game.refresh(); ann.friends.game.state.value!!.game!!.stayed == listOf(0) }
    }

    @Test fun `a deck is hidden from friends on its page`() {
        val (_, ann) = phone("Ann")
        val app = compose.activity.application as MtgApp
        startMlKit(app)
        val deck = runBlocking { app.repository.createDeck("Draft").also { app.repository.setDeckTags(it, listOf("Mill")) } }
        fun tags() = runBlocking { app.repository.decks.first().single().tags }
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        models[ScannerViewModel::class.java], models[LibraryViewModel::class.java], models[BoxesViewModel::class.java],
                        models[GameViewModel::class.java], ann, app.valueAlert, app.look, {}, false, null, {}, { Text("Camera needed") },
                    )
                }
            }
        }
        compose.onNodeWithText("Decks").performClick()
        press("Draft")
        press("Overview")
        wait("Friends you share your decks with can see this one.")
        compose.onNodeWithText("Show to friends").performScrollTo().performClick()
        wait("No friend sees this deck.")
        assertEquals(listOf("Hidden from friends", "Mill"), tags())
        compose.onNodeWithText("Hidden from friends").assertDoesNotExist()
        shot("deck-hidden")
        compose.onNodeWithContentDescription("Back").performClick()
        wait("Hidden from friends · Mill")
        shot("decks-hidden")
        press("Draft")
        press("Overview")
        wait("No friend sees this deck.")
        compose.onNodeWithText("Show to friends").performScrollTo().performClick()
        wait("Friends you share your decks with can see this one.")
        assertEquals(listOf("Mill"), tags())
    }

    @Test fun `friends are at the bottom, with a search once there are many`() {
        val (repo, ann) = phone("Ann")
        val me = ann.uid!!
        runBlocking {
            val deck = repo.createDeck("Elves")
            repo.addResults(listOf(GameOutcome(GameResult.WIN, deck, opponents = "Bo (Burn), Cy")))
            val client = FirebaseClient(firebase.project)
            listOf("Bo", "Cy", "Dee", "Eli", "Fay", "Gus").forEachIndexed { i, name ->
                val friend = client.signUp("$name@example.com", "long enough")
                val pair = listOf(me, friend.uid).sorted()
                val asked = Write("friends/${pair.joinToString("_")}", mapOf("users" to pair, "from" to friend.uid, "accepted" to true))
                val cards = Write("shares/${friend.uid}/kinds/collection", mapOf("data" to packShare("""["c0","0","1250"]""")))
                val decks = Write("shares/${friend.uid}/kinds/decks", mapOf("data" to packShare("""[{"id":"d","name":"Burn","cards":[],"record":[7,3,1]}]""")))
                client.write(friend, listOf(Write("profiles/${friend.uid}", mapOf("name" to name)), asked) + if (i == 0) listOf(cards, decks, Write("shares/${friend.uid}/with/$me", mapOf("collection" to true, "decks" to true))) else emptyList())
            }
        }
        compose.setContent { AppTheme { Surface { FriendsScreen(ann, emptyList(), {}, {}, {}) } } }
        wait("Your friends (6)")
        wait("7–3–1")
        fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top
        assertTrue(top("Your friend code") < top("Your friends (6)") && top("Your friends (6)") < top("Bo"))
        listOf("1", "1–0", "1,250").forEach { assertTrue(it, compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty()) }
        compose.onNodeWithText("Search your friends").performTextInput("DE")
        compose.onNodeWithText("Dee").assertExists()
        compose.onNodeWithText("Bo").assertDoesNotExist()
        compose.onNodeWithText("DE").performTextInput("x")
        wait("No friend is called")
        compose.onNodeWithContentDescription("Clear search").performClick()
        wait("Bo")
    }

    @Test fun `an invitation shows up wherever a friend is in the app`() {
        val (_, ann) = phone("Ann")
        val (_, bo) = phone("Bo")
        val app = compose.activity.application as MtgApp
        startMlKit(app)
        ann.friends.add(bo.friends.state.value.profile!!.code)
        compose.waitUntil(10_000) { ann.friends.state.value.friends.isNotEmpty() }
        bo.friends.accept(ann.uid!!)
        compose.waitUntil(10_000) { bo.friends.state.value.friends.singleOrNull()?.accepted == true }
        ann.friends.refresh()
        compose.waitUntil(10_000) { ann.friends.state.value.friends.singleOrNull()?.accepted == true }

        val models = viewModels(compose.activity)
        var phone by mutableStateOf(bo)
        var open by mutableStateOf<String?>(null)
        compose.setContent {
            AppTheme {
                Surface {
                    key(phone) {
                        AppNav(
                            models[ScannerViewModel::class.java], models[LibraryViewModel::class.java], models[BoxesViewModel::class.java],
                            models[GameViewModel::class.java], phone, app.valueAlert, app.look, {}, false, open, { open = null }, { Text("Camera needed") },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Decks").performClick()
        ann.friends.invite(bo.uid!!)
        wait("Ann invited you to a game")
        press("Decline")
        compose.waitUntil(10_000) { ann.friends.updateGuests(); ann.friends.state.value.hosting!!.declined.isNotEmpty() }
        compose.onNodeWithText("Ann invited you to a game").assertDoesNotExist()

        // Asked again, from the list of friends this time.
        phone = ann
        compose.onNodeWithText("Friends").performClick()
        wait("Bo")
        compose.onNodeWithContentDescription("Options for Bo").performClick()
        compose.onNodeWithText("Invite to a game").performClick()
        wait("Waiting for Bo.")
        press("Invite")
        wait("Invited, no answer yet")

        phone = bo
        compose.onNodeWithText("Collection").performClick()
        wait("Ann invited you to a game")
        press("Join")
        wait("Which deck are you playing?")
        compose.onNodeWithText("Join without a deck").performClick()
        wait("You're in Ann's game")
        phone = ann
        compose.onNodeWithText("Game").performClick()
        wait("Bo joined.")

        // Notifications open what they're about.
        val deck = runBlocking { app.repository.createDeck("Elves").let { app.repository.syncStore.read(); app.repository.syncStore.idOf(com.mtgscanner.app.sync.Kind.DECK, it)!! } }
        open = "deck:$deck"
        wait("Ratings and comments")
        open = "deck:gone"
        wait("Add a friend")
        assertEquals(null, open)
    }

    @Test fun `notifications can be chosen in the settings`() {
        val (_, ann) = phone("Ann")
        val app = compose.activity.application as MtgApp
        val manager = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        manager.setNotificationsEnabled(false)
        var shown by mutableStateOf(0)
        compose.setContent { AppTheme { Surface { key(shown) { com.mtgscanner.app.ui.SettingsScreen(app.valueAlert, app.look, ann, onBack = {}) } } } }
        compose.onNodeWithText("Turn on notifications").assertExists()
        shot("news-off")
        manager.setNotificationsEnabled(true)
        shown++
        press("Game invitations")
        compose.waitForIdle()
        assertEquals(setOf(NewsKind.REQUESTS, NewsKind.REVIEWS), ann.news.on.value)
        shot("news-on")
    }
}
