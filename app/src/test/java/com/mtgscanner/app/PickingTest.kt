package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.CollectionScreen
import com.mtgscanner.app.ui.FolderScreen
import com.mtgscanner.app.ui.Pile
import com.mtgscanner.app.ui.PileScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Picking cards in the collection, to move or delete them together. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PickingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repo get() = (compose.activity.application as MtgApp).repository

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
    private fun tap(text: String) { await(text); compose.onNodeWithText(text).performClick() }
    private fun hold(text: String) { await(text); compose.onAllNodesWithText(text).onLast().performTouchInput { longClick() } }
    /** The question's own button is the last one. */
    private fun confirmDelete() = compose.onAllNodesWithText("Delete").onLast().performClick()
    private fun owned() = runBlocking { repo.collection.first() }.associate { it.card.name to it.quantity }
    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `cards are deleted and moved together`() {
        var box = 0L
        runBlocking {
            listOf("Ant" to 11, "Bat" to 2, "Cat" to 1, "Dog" to 1, "Eel" to 3).forEach { (name, copies) ->
                repo.saveVersion(parseCard(
                    JSONObject().put("id", name).put("name", name).put("type_line", "Creature").put("set", "mkm").put("set_name", "Karlov")
                        .put("collector_number", "7").put("rarity", "rare").put("prices", JSONObject().put("eur", "1.00")),
                ))
                repo.changeCollection(name, false, copies)
            }
            box = repo.createFolder("Trades")
            repo.createFolder("Binder")
            repo.changeFolder(box, "Dog", false, 1)
            repo.changeFolder(box, "Eel", false, 3)
            val deck = repo.createDeck("Deck")
            repo.changeDeck(deck, "Cat", false, 1)
            repo.changeCollection("Cat", false, 1)
        }
        val before = owned()
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        var page by mutableStateOf("unsorted")
        compose.setContent {
            AppTheme {
                when (page) {
                    "unsorted" -> PileScreen(Pile.UNSORTED, library, {}, {}, {})
                    "all" -> PileScreen(Pile.ALL, library, {}, {}, {})
                    "box" -> FolderScreen(box, library, {}, {}, {}, {}, {})
                    else -> CollectionScreen(library, {}, {}, {}, {}, {}, {})
                }
            }
        }
        hold("Ant")
        tap("Bat")
        await("Put 13 cards in a box…")
        shot("pick-unsorted")
        tap("Delete")
        await("Delete 13 cards?")
        shot("pick-delete")
        tap("Cancel")
        assert(owned() == before)
        tap("Delete")
        confirmDelete()
        compose.waitUntil(10_000) { owned() == before - "Ant" - "Bat" }
        await("Unsorted")

        // In a box: to another, back among the unsorted, and gone.
        page = "box"
        hold("Eel")
        shot("pick-box")
        tap("Move 3 cards to…")
        await("Collection, unsorted")
        shot("pick-move")
        compose.onNodeWithText("Trades").assertDoesNotExist()
        tap("Collection, unsorted")
        compose.waitUntil(10_000) { runBlocking { repo.unsorted.first() }.any { it.card.name == "Eel" && it.quantity == 3 } }
        hold("Dog")
        tap("Delete")
        await("Delete 1 card?")
        confirmDelete()
        compose.waitUntil(10_000) { "Dog" !in owned() }

        // Among all cards, those a deck uses are left.
        page = "all"
        hold("Cat")
        await("Put 1 card in a box…")
        await("1 card in decks will stay.")
        shot("pick-all")
        tap("Delete")
        confirmDelete()
        compose.waitUntil(10_000) { owned()["Cat"] == 1 }
        hold("Cat")
        await("These are all in decks. Take them out of the deck first.")

        // And from a search.
        page = "collection"
        await("Unsorted")
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("Name or type, such as Elf").performTextInput("Eel")
        await("Show all")
        hold("Eel")
        await("1 chosen")
        shot("pick-search")
        tap("Delete")
        confirmDelete()
        compose.waitUntil(10_000) { "Eel" !in owned() }
    }
}
