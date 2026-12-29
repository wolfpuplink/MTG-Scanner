package com.mtgscanner.app

import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import com.mtgscanner.app.ui.Pile
import com.mtgscanner.app.ui.PileScreen
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AddToFolderScreen
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.CollectionScreen
import com.mtgscanner.app.ui.FolderScreen
import com.mtgscanner.app.ui.HistoryScreen
import com.mtgscanner.app.ui.SessionScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Taps through sorting a session and filling a folder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SessionFlowTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val repo get() = (compose.activity.application as MtgApp).repository
    private val library by lazy { viewModels(compose.activity)[LibraryViewModel::class.java] }
    private val scanner by lazy { viewModels(compose.activity)[ScannerViewModel::class.java] }

    private fun card(name: String, number: Int) = parseCard(
        JSONObject().put("id", name).put("name", name).put("set", "tst").put("set_name", "Test")
            .put("collector_number", "$number").put("rarity", "rare").put("prices", JSONObject().put("eur", "2.50"))
    )
    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    @Test fun `scan, sort and file`() {
        startMlKit(compose.activity)
        var where by mutableStateOf("history")
        var pile by mutableStateOf(Pile.ALL)
        val binder = runBlocking { repo.createFolder("Trade binder") }
        val deck = runBlocking { repo.createDeck("Elves") }
        runBlocking {
            listOf("Bear", "Elf", "Ox").forEachIndexed { i, n -> scanner.handleFound(card(n, i), null, sure = true) }
        }
        val session = runBlocking { repo.sessions.first().single().session.id }
        compose.setContent {
            AppTheme {
                Surface {
                    when (where) {
                        "history" -> HistoryScreen(library, {}, {}, onOpenSession = { assertEquals(session, it); where = "session" })
                        "session" -> SessionScreen(session, library, onBack = {}, onOpenCard = {})
                        "folder" -> FolderScreen(binder, library, {}, {}, onAddCards = { where = "add" }, onAddNew = {}, onImport = {})
                        "add" -> AddToFolderScreen(binder, library, onDone = { where = "folder" }, onAddNew = {})
                        "pile" -> PileScreen(pile, library, onBack = { where = "collection" }, {}, {})
                        else -> CollectionScreen(library, {}, {}, onOpenFolder = { where = "folder" }, onOpenPile = { pile = it; where = "pile" }, onImport = {}, onAddCards = {})
                    }
                }
            }
        }
        await("3 cards · 3 to put away · still open")
        compose.onNodeWithText("3 cards · 3 to put away · still open").performClick()
        await("Move all 3 to…")
        compose.onAllNodesWithText("Foil").onFirst().performClick()
        compose.onNodeWithText("Elf").performTouchInput { longClick() }
        await("1 chosen")
        shot("9-session")
        compose.onNodeWithText("Move 1 selected to…").performClick()
        await("New box…")
        compose.onNodeWithText("Decks (1)").performClick()
        await("New deck…")
        compose.onNodeWithText("Elves").performClick()
        await("2 not put away yet")
        assertEquals(listOf("Elf"), runBlocking { repo.observeDeckCards(deck).first().map { it.card.name } })
        assertTrue("part of a session leaves it open", runBlocking { repo.sessions.first().single().isOpen() })

        compose.onNodeWithText("Move all 3 to…").performClick()
        await("New box…")
        shot("10-move")
        compose.onNodeWithText("Collection, unsorted").performClick()
        await("All put away")
        assertEquals(
            listOf("Bear" to false, "Elf" to false, "Ox" to true),
            runBlocking { repo.collection.first().map { it.card.name to it.foil } },
        )
        assertEquals(emptyList<Any>(), runBlocking { repo.observeDeckCards(deck).first() })
        assertEquals(false, runBlocking { repo.sessions.first().single().isOpen() })

        where = "collection"
        await("Unsorted")
        shot("12-boxes")
        compose.onNodeWithText("Unsorted").performClick()
        await("Elf")
        compose.onNodeWithText("Elf").performTouchInput { longClick() }
        compose.waitUntilAtLeastOneExists(hasContentDescription("Select Bear"), 10_000)
        shot("13-unsorted")
        compose.onNodeWithText("Put 1 card in a box…").performClick()
        await("Trade binder")
        compose.onNodeWithText("Trade binder").performClick()
        compose.waitUntil(10_000) { runBlocking { repo.unsorted.first().size } == 2 }
        // Back into the pile, for the box's own way of adding.
        runBlocking { repo.changeFolder(binder, "Elf", false, -1); repo.changeDeck(deck, "Elf", false, 1) }
        where = "collection"
        await("In Decks")
        compose.onNodeWithText("In Decks").performClick()
        await("Elf")
        compose.onNodeWithText("Bear").assertDoesNotExist()
        runBlocking { repo.changeDeck(deck, "Elf", false, -1) }
        await("No cards in decks")
        where = "collection"
        await("Trade binder")
        compose.onNodeWithText("Trade binder").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Add cards"), 10_000)
        compose.onNodeWithContentDescription("Add cards").performClick()
        compose.onNodeWithText("Choose unsorted cards").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Select Bear"), 10_000)
        compose.onNodeWithText("Select all").performClick()
        await("Add 3 cards")
        shot("11-add-to-folder")
        compose.onNodeWithText("Add 3 cards").performClick()
        await("3 cards · 3 different")
        assertEquals(3, runBlocking { repo.collection.first().sumOf { it.quantity } })
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
