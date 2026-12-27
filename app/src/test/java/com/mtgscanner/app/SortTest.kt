package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import com.mtgscanner.app.data.BoxOrder
import com.mtgscanner.app.data.CardOrder
import com.mtgscanner.app.data.Sorting
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.sortedBy
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.CollectionScreen
import com.mtgscanner.app.ui.Pile
import com.mtgscanner.app.ui.PileScreen
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sorting the cards in a box, and the boxes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SortTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun card(name: String, price: String?, mana: Double, colours: String, rarity: String, set: String, number: String, type: String = "Creature") = parseCard(
        JSONObject().put("id", name).put("name", name).put("type_line", type).put("cmc", mana).put("set", set.lowercase().take(3)).put("set_name", set)
            .put("color_identity", JSONArray(colours.map { "$it" })).put("collector_number", number).put("rarity", rarity)
            .put("prices", JSONObject().put("eur", price)),
    )
    private val cards = listOf(
        CardWithQuantity(card("Ant", "2.50", 3.0, "G", "common", "Zendikar", "10"), false, 1),
        CardWithQuantity(card("Bat", "10.00", 1.0, "WB", "mythic", "Alpha", "7"), false, 4),
        CardWithQuantity(card("Cat", null, 2.0, "W", "rare", "Zendikar", "9"), false, 2),
        CardWithQuantity(card("Den", "0.10", 0.0, "", "uncommon", "Alpha", "100", "Land"), false, 1),
    )

    @Test fun `cards can be sorted either way`() {
        fun order(by: CardOrder, down: Boolean = by.descending) = cards.shuffled().sortedBy(Sorting(by, down)).joinToString("") { it.card.name.take(1) }
        assertEquals("ABCD" to "DCBA", order(CardOrder.NAME) to order(CardOrder.NAME, true))
        assertEquals("no price comes last", "BADC" to "DABC", order(CardOrder.PRICE) to order(CardOrder.PRICE, false))
        assertEquals("alike go by name", "BCAD", order(CardOrder.COPIES))
        assertEquals("lands have no mana value", "BCAD" to "ACBD", order(CardOrder.MANA) to order(CardOrder.MANA, true))
        assertEquals("CABD", order(CardOrder.COLOUR))
        assertEquals("BCDA", order(CardOrder.RARITY))
        assertEquals("then by number", "BDCA", order(CardOrder.SET))
    }

    @Test fun `a box and the boxes are sorted from their own menus`() {
        val app = compose.activity.application as MtgApp
        val library = LibraryViewModel(app)
        runBlocking {
            cards.forEach { app.repository.saveVersion(it.card); app.repository.changeCollection(it.card.id, false, it.quantity + 1) }
            app.repository.changeFolder(app.repository.createFolder("Cheap"), "Den", false, 1)
            app.repository.changeFolder(app.repository.createFolder("Dear"), "Bat", false, 1)
        }
        var boxes by mutableStateOf(false)
        compose.setContent {
            AppTheme {
                Surface { if (boxes) CollectionScreen(library, {}, {}, {}, {}, {}, {}) else PileScreen(Pile.ALL, library, {}, {}, {}) }
            }
        }
        fun top(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value
        fun left(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().left.value
        // The boxes are side by side.
        fun order(vararg names: String) = names.sortedWith(compareBy(::top, ::left))
        fun sort(by: String) {
            compose.onNodeWithContentDescription("Sort and filter").performClick()
            compose.onNodeWithText(by).performClick()
            compose.onNodeWithText("Done").performClick()
            compose.waitForIdle()
        }
        compose.waitUntilAtLeastOneExists(hasText("Ant"), 10_000)
        assertEquals(listOf("Ant", "Bat", "Cat", "Den"), order("Ant", "Bat", "Cat", "Den"))
        sort("Price")
        assertEquals(listOf("Bat", "Ant", "Den", "Cat"), order("Ant", "Bat", "Cat", "Den"))
        sort("Price")
        assertEquals(listOf("Den", "Ant", "Bat", "Cat"), order("Ant", "Bat", "Cat", "Den"))
        assertEquals("kept", Sorting(CardOrder.PRICE, false), LibraryViewModel(app).cardSorting.value)

        // Counting copies doesn't move a card from under the finger.
        sort("Copies")
        assertEquals(listOf("Bat", "Cat", "Ant", "Den"), order("Ant", "Bat", "Cat", "Den"))
        runBlocking { app.repository.changeCollection("Den", false, 9) }
        compose.waitUntilAtLeastOneExists(hasText("×11"), 10_000)
        assertEquals(listOf("Bat", "Cat", "Ant", "Den"), order("Ant", "Bat", "Cat", "Den"))

        boxes = true
        compose.waitUntilAtLeastOneExists(hasText("Dear"), 10_000)
        assertEquals(listOf("Unsorted", "In Decks", "Cheap", "Dear"), order("Dear", "Cheap", "In Decks", "Unsorted"))
        sort("Value")
        assertEquals(listOf("Unsorted", "In Decks", "Dear", "Cheap"), order("Dear", "Cheap", "In Decks", "Unsorted"))
        assertEquals(Sorting(BoxOrder.VALUE, true), LibraryViewModel(app).boxSorting.value)
    }
}
