package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.DeckDetailScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Choosing one commander, a second to join it, and another to replace them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class CommanderPickTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun card(name: String, text: String) = parseCard(
        JSONObject().put("id", name).put("name", name).put("type_line", "Legendary Creature — Human").put("oracle_text", text)
            .put("set", "mkm").put("set_name", "Karlov").put("collector_number", "7").put("rarity", "rare").put("prices", JSONObject()),
    )

    @Test fun `a second commander can be starred without editing`() {
        val repo = (compose.activity.application as MtgApp).repository
        val deck = runBlocking {
            val id = repo.createDeck("Pair")
            listOf(card("Ann", "Partner (You can have two.)"), card("Bob", "Partner (You can have two.)"), card("Cat", "Flying")).forEach {
                repo.saveVersion(it)
                repo.changeDeck(id, it.id, false, 1)
            }
            repo.setDeckFormat(id, DeckFormat.COMMANDER)
            id
        }
        fun commanders() = runBlocking { repo.observeDeckCards(deck).first() }.filter { it.commander }.map { it.card.name }.sorted()
        fun star(name: String) {
            compose.waitUntilAtLeastOneExists(hasContentDescription("Make $name your commander"), 10_000)
            compose.onNodeWithContentDescription("Make $name your commander").performClick()
        }
        val library = viewModels(compose.activity)[LibraryViewModel::class.java]
        compose.setContent { AppTheme { DeckDetailScreen(deck, library, {}, {}, {}, {}, {}, {}, {}, {}, {}) } }

        star("Ann")
        compose.waitUntilAtLeastOneExists(hasText("Tap a star to add a second commander."), 10_000)
        compose.onAllNodesWithContentDescription("Make Cat your commander").assertCountEquals(0)
        star("Bob")
        compose.waitUntil(10_000) { commanders() == listOf("Ann", "Bob") }

        // One that can't join them asks before it takes their place.
        compose.onNodeWithContentDescription("Edit cards").performClick()
        star("Cat")
        compose.onNodeWithText("Change your commander?").assertExists()
        assertEquals(listOf("Ann", "Bob"), commanders())
        compose.onNodeWithText("Replace").performClick()
        compose.waitUntil(10_000) { commanders() == listOf("Cat") }
    }
}
