package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppNav
import com.mtgscanner.app.ui.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Every part of the app is where it's expected, one step from its tab. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class LayoutTest {
    @get:Rule val compose = screenRule()
    private val app get() = compose.activity.application as MtgApp

    @Before fun open() {
        startMlKit(app)
        runBlocking {
            val repo = app.repository
            val cards = listOf("Marwyn, the Nurturer" to "Legendary Creature — Elf Druid", "Llanowar Elves" to "Creature — Elf Druid", "Sol Ring" to "Artifact").mapIndexed { i, (name, type) ->
                repo.recordScan(parseCard(JSONObject("""{"id":"c$i","name":"$name","type_line":"$type","color_identity":["G"],"set":"mkm","set_name":"Karlov","collector_number":"$i","rarity":"rare","finishes":["nonfoil"],"prices":{"eur":"2.50"}}""")))
            }
            cards.forEach { repo.changeCollection(it.id, false, 2) }
            repo.createFolder("Binder")
            val elves = repo.createDeck("Elf Ball")
            repo.setDeckFormat(elves, DeckFormat.COMMANDER)
            cards.forEach { repo.changeDeck(elves, it.id, false, 1) }
            repo.createDeck("Burn")
        }
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        models[ScannerViewModel::class.java], models[LibraryViewModel::class.java], models[BoxesViewModel::class.java], models[GameViewModel::class.java],
                        app.account, app.valueAlert, app.look, onCheckUpdates = {}, hasCamera = false, cameraPermissionScreen = { Text("Camera needed") },
                    )
                }
            }
        }
    }

    private fun wait(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
    private fun tap(text: String) { wait(text); compose.onAllNodesWithText(text).onLast().performClick(); compose.waitForIdle() }
    private fun back() { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
    private fun shot(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/layout-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `cards, sets and boosters are in the collection`() {
        tap("Collection")
        wait("Binder")
        shot("collection")
        compose.onNodeWithContentDescription("Add to your collection", useUnmergedTree = true).performClick()
        wait("Look up cards")
        tap("Import a list")
        wait("Import cards")
        back()
        tap("Boosters")
        wait("No booster boxes yet")
        shot("boosters")
        compose.onNodeWithContentDescription("Open a box", useUnmergedTree = true).performClick()
        wait("Which box?")
        back()
        // Still there, rather than on the first part.
        wait("No booster boxes yet")
        tap("Cards")
        tap("Binder")
        compose.onNodeWithContentDescription("Add cards", useUnmergedTree = true).performClick()
        tap("Look up new cards")
        wait("Add to Binder")
        back()
        back()
        tap("Unsorted")
        compose.onNodeWithContentDescription("Add cards", useUnmergedTree = true).performClick()
        wait("Add to collection")
    }

    @Test fun `the decks have the shopping list, and a deck its tools`() {
        tap("Decks")
        wait("Elf Ball")
        shot("decks")
        tap("Compare")
        wait("Compare decks")
        back()
        tap("Shopping list")
        wait("Nothing to buy")
        compose.onNodeWithContentDescription("New deck", useUnmergedTree = true).assertDoesNotExist()
        tap("My decks")
        compose.onNodeWithContentDescription("New deck", useUnmergedTree = true).performClick()
        tap("Import a decklist")
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 10_000)
        back()
        tap("Elf Ball")
        tap("Overview")
        wait("Suggestions")
        shot("overview")
        listOf("Playtest" to "Playtest", "Compare" to "Compare decks", "Check deck" to "Deck check", "Suggestions" to "Suggestions", "Tokens" to "No tokens needed", "History" to "Deck history").forEach { (tool, page) ->
            compose.onNodeWithText(tool).performScrollTo().performClick()
            wait(page)
            compose.waitForIdle()
            back()
            wait("Format")
        }
        compose.onNodeWithContentDescription("Change notes").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 10_000)
        compose.onNode(hasSetTextAction()).performTextInput("Go wide, then Marwyn")
        back()
        wait("Go wide, then Marwyn")
        tap("Cards")
        compose.onNodeWithText("Sol Ring").performTouchInput { longClick() }
        tap("Move to the maybe pile")
        tap("Maybe (1)")
        wait("Sol Ring")
        shot("maybe")
        compose.onNodeWithContentDescription("Add cards", useUnmergedTree = true).performClick()
        wait("Added cards go beside the deck, and don't count as part of it.")
        back()
        tap("Overview")
        compose.onNodeWithText("History").performScrollTo().performClick()
        wait("2 added")
    }

    @Test fun `the menu has what belongs to no tab`() {
        tap("Decks")
        compose.onNodeWithContentDescription("Menu").performClick()
        listOf("Account", "Scan history", "Game history", "Players", "Rules", "Settings", "Check for updates").forEach { compose.onNodeWithText(it).assertExists() }
        shot("menu")
    }

    /** As quick as a finger can tap, before the page has gone. */
    private fun twice(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        val click = node.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
        compose.runOnUiThread { click(); click() }
        compose.waitForIdle()
    }

    @Test fun `every page in the menu opens and goes back to where it was opened`() {
        tap("Decks")
        listOf("Account", "Scan history", "Game history", "Players", "Rules", "Settings").forEach { page ->
            compose.onNodeWithContentDescription("Menu").performClick()
            tap(page)
            compose.onNodeWithContentDescription("Back").assertExists("$page has no way back")
            back()
            wait("Elf Ball")
        }
        tap("Game")
        shot("game")
        listOf("Saved players" to "Players", "Game history" to "Game history").forEach { (button, page) ->
            compose.onNodeWithContentDescription(button).performClick()
            wait(page)
            back()
            wait("Start game")
        }
        listOf("Collection" to "Binder", "Game" to "Game settings", "Decks" to "Elf Ball", "Scan" to "Camera needed").forEach { (tab, shows) -> tap(tab); wait(shows) }
    }

    @Test fun `tapping twice goes no further than tapping once`() {
        tap("Decks")
        wait("Elf Ball")
        twice(compose.onNodeWithText("Compare"))
        wait("Compare decks")
        back()
        wait("Elf Ball")
        tap("Elf Ball")
        tap("Sol Ring")
        wait("Your copies")
        compose.onNodeWithText("Open on Scryfall").performScrollTo()
        shot("card")
        twice(compose.onNodeWithContentDescription("Back"))
        // Still in the deck, as only the card was left.
        wait("Overview")
        twice(compose.onNodeWithContentDescription("Back"))
        wait("My decks")
        // From the first page there's nowhere to go back to.
        tap("Scan")
        compose.onNodeWithContentDescription("Menu").assertDoesNotExist()
        tap("Decks")
        compose.onNodeWithContentDescription("Menu").performClick()
        tap("Rules")
        twice(compose.onNodeWithContentDescription("Back"))
        wait("My decks")
    }

    @Test fun `another version chosen from a session is kept`() {
        val repo = app.repository
        fun ring(set: String, number: String, eur: String) =
            parseCard(JSONObject("""{"id":"$set-$number","name":"Mox Ruby","set":"$set","set_name":"Set $set","collector_number":"$number","rarity":"rare","finishes":["nonfoil"],"prices":{"eur":"$eur"}}"""))
        val wrong = ring("aaa", "7", "1.00")
        val right = ring("bbb", "8", "9.00")
        viewModels(compose.activity)[LibraryViewModel::class.java].findVersions = { listOf(wrong, right).map { com.mtgscanner.app.data.Printing(it, "2024-01-01", emptyList(), false) } }
        // One like it is owned already. That one mustn't change.
        runBlocking {
            repo.recordScan(wrong)
            repo.changeCollection(wrong.id, false, 1)
            repo.addToSession(wrong, com.mtgscanner.app.data.db.Filing())
        }
        tap("Collection")
        wait("Binder")
        compose.onNodeWithContentDescription("Menu").performClick()
        tap("Scan history")
        tap("1 card · 1 to put away · still open")
        tap("Mox Ruby")
        tap("AAA #7 · Change version")
        tap("Set bbb")
        wait("BBB #8 · Change version")
        back()
        wait("BBB #8 · Not put away")
        shot("session-version")
        val (inSession, owned) = runBlocking {
            repo.observeSessionCards(repo.sessions.first().single().session.id).first().map { it.card.id } to repo.collection.first().filter { it.card.name == "Mox Ruby" }.map { it.card.id }
        }
        org.junit.Assert.assertEquals(listOf(right.id) to listOf(wrong.id), inSession to owned)
        // And once more, as the page that opened belongs to the same scan.
        tap("Mox Ruby")
        tap("BBB #8 · Change version")
        tap("Set aaa")
        wait("AAA #7 · Change version")
        back()
        wait("AAA #7 · Not put away")
    }
}
