package com.mtgscanner.app

import com.mtgscanner.app.ui.ReviewsScreen
import androidx.compose.ui.test.hasContentDescription
import com.mtgscanner.app.ui.GameScreen
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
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
        }
        // As when the app is left.
        ann.syncNow()
        bo.syncNow()
        val decks = runBlocking { boRepo.decks }

        var shown by mutableStateOf("ann")
        var opened by mutableStateOf("")
        var review = "" to ""
        val library = LibraryViewModel(compose.activity.application)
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
                        "review" -> ReviewsScreen(review.first, review.second, ann.uid, ann.friends.reviews) { shown = "friend" }
                        "friend of bo" -> FriendScreen(opened, bo.friends, library, {}, {}, { _, _ -> })
                        "life" -> GameSetup(
                            last, emptyList(), emptyList(), null, { false }, { _, _ -> 0 }, null, {}, { seats, _ -> started = seats },
                            FriendsInSetup(
                                annState.friends.any { it.accepted }, annState.profile?.name, annState.hosting?.guests, annState.error, emptyList(), false, { _, _ -> },
                                { if (it) ann.friends.openTable() else ann.friends.closeTable() }, ann.friends::removeGuest, {},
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
        compose.onNodeWithText("My decks").performClick()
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
        compose.onNode(hasSetTextAction()).performTextInput("bolt")
        wait("0 cards")
        compose.onNodeWithText("Trades").assertDoesNotExist()
        compose.onNodeWithText("Decks").performClick()
        wait("hasn't made any decks")

        shown = "ann"
        wait("You share your collection and decks")
        compose.onNodeWithText("Bo").performClick()
        wait("doesn't share their collection")
        compose.onNodeWithText("Decks").performClick()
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

        shown = "life"
        wait("Let friends join")
        compose.onNodeWithText("Let friends join").performClick()
        compose.waitUntil(10_000) { ann.friends.state.value.hosting != null }
        shown = "bo"
        wait("Ann is setting up a game")
        press("Join with a deck")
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
        compose.onNodeWithText("Leave game").performClick()
        wait("Leave Ann's game?")
        compose.onNodeWithText("Leave").performClick()
        wait("Starting life")
    }
}
