package com.mtgscanner.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.ui.DeckColumns
import com.mtgscanner.app.ui.DeckTagsContent
import com.mtgscanner.app.ui.FilterContent
import com.mtgscanner.app.ui.GroupTitle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.json.JSONArray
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
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TagTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun card(
        id: String, type: String = "Instant", colours: String = "", manaValue: Double = 1.0, text: String = "",
        rarity: String = "common",
    ) = parseCard(
        JSONObject().put("id", id).put("oracle_id", "o-$id").put("name", id).put("type_line", type).put("cmc", manaValue)
            .put("oracle_text", text).put("rarity", rarity).put("color_identity", JSONArray(colours.map { "$it" }))
    )

    private fun tag(id: String, slug: String, cards: List<String>, children: List<String> = emptyList(), aliases: List<String> = emptyList()) =
        JSONObject().put("object", "tag").put("id", id).put("slug", slug).put("description", JSONObject.NULL)
            .put("child_ids", JSONArray(children)).put("aliases", JSONArray(aliases))
            .put("taggings", JSONArray(cards.map { JSONObject().put("oracle_id", it).put("weight", "median") })).toString()

    private val tagFile = listOf(
        tag("1", "mill", emptyList(), children = listOf("2")),
        tag("2", "mill-self", listOf("o-a"), children = listOf("1")), // A loop mustn't hang it.
        tag("3", "lifegain", listOf("o-a", "o-b")),
        tag("4", "renamed-sweeper", listOf("o-b"), aliases = listOf("sweeper")),
        tag("5", "something-else", listOf("o-c")),
    ).joinToString("\n")

    @Test fun `tags include their sub-tags and old names`() {
        assertEquals(
            mapOf("o-a" to "LIFEGAIN,MILL", "o-b" to "LIFEGAIN,BOARD_WIPE"),
            readCardTags(Buffer().writeUtf8(tagFile)),
        )
    }

    @Test fun `token makers are found by their text`() {
        fun tags(text: String) = cardTags(card("x", text = text), null)
        assertEquals(listOf(CardTag.TOKENS), tags("Create two 1/1 white Soldier creature tokens."))
        assertEquals(emptyList<CardTag>(), tags("Destroy target creature. Its controller creates a 3/3 green Elephant creature token."))
        assertEquals(emptyList<CardTag>(), tags("Investigate. (Create a Clue token.)"))
        assertEquals(listOf(CardTag.MILL, CardTag.DRAW), cardTags(card("x"), "DRAW,MILL,NO_LONGER_USED"))
    }

    @Test fun `imported tags reach the collection`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).build()
        val repo = Repository(db, ScryfallClient())
        val file = File.createTempFile("tags", ".gz")
        GZIPOutputStream(file.outputStream()).use { it.write(tagFile.toByteArray()) }
        listOf("a", "c").forEach { repo.recordScan(card(it)); repo.changeCollection(it, false, 1) }
        repeat(2) { repo.importTags(file) } // Importing again replaces the old list.
        assertEquals(mapOf("a" to "LIFEGAIN,MILL"), repo.storedTags.first())
        assertEquals("LIFEGAIN,MILL", repo.observeTags("a").first())

        val deck = repo.createDeck("Deck")
        repo.setDeckTags(deck, listOf("Mill", " My\ntag ", "mill", ""))
        assertEquals(listOf("Mill", "My tag"), repo.decks.first().single().tags)
        db.close()
    }

    @Test fun `filters combine`() {
        val cards = listOf(
            card("bolt", colours = "R"), card("helix", colours = "WR", manaValue = 2.0, rarity = "rare"),
            card("ring", "Artifact"), card("golem", "Artifact Creature — Golem", manaValue = 9.0),
            card("island", "Basic Land — Island", "U", 0.0), card("pact", colours = "U", manaValue = 0.0),
        )
        val tags = mapOf("helix" to listOf(CardTag.LIFEGAIN, CardTag.BURN), "bolt" to listOf(CardTag.BURN))
        fun find(filter: CardFilter) =
            cards.filter { filter.matches(CardWithQuantity(it, it.id == "ring", 1), tags[it.id].orEmpty()) }.map { it.id }
        assertEquals(cards.map { it.id }, find(CardFilter()))
        assertEquals(listOf("bolt", "helix"), find(CardFilter(colours = setOf('R'))))
        assertEquals(listOf("helix", "ring", "golem"), find(CardFilter(colours = setOf('W', COLOURLESS))))
        assertEquals(listOf("helix"), find(CardFilter(colours = setOf('R'), multicolour = true)))
        assertEquals("lands have no mana value", listOf("golem", "pact"), find(CardFilter(manaValues = setOf(0, 7))))
        assertEquals("both types count", listOf("golem"), find(CardFilter(types = setOf("Creature"))))
        assertEquals(listOf("ring", "golem"), find(CardFilter(types = setOf("Artifact"))))
        assertEquals(listOf("helix"), find(CardFilter(tags = setOf(CardTag.LIFEGAIN, CardTag.MILL))))
        assertEquals(listOf("helix"), find(CardFilter(tags = setOf(CardTag.BURN), rarities = setOf("Rare"))))
        assertEquals(listOf("ring"), find(CardFilter(foil = true)))
        assertEquals(listOf("golem"), cards.filter { it.matchesText(" golem") }.map { it.id })
        assertEquals(listOf("island"), cards.filter { it.matchesText("basic") }.map { it.id })
    }

    @Test fun `deck colours and suggested tags`() {
        fun item(card: Card, commander: Boolean = false) = DeckCardItem(card, false, 1, commander)
        val bolt = item(card("bolt", colours = "R"))
        assertEquals("WU", deckColours(listOf(bolt, item(card("boss", colours = "UW"), commander = true))))
        assertEquals("UR", deckColours(listOf(bolt, item(card("opt", colours = "U")))))
        val mill = List(9) { listOf(CardTag.MILL, CardTag.DRAW) }
        val life = List(12) { listOf(CardTag.LIFEGAIN) }
        assertEquals(listOf("Lifegain", "Mill"), suggestedDeckTags(mill + life + List(3) { listOf(CardTag.BURN) }))
    }

    @Test fun `filter sheet, deck tags and headings respond`() {
        var filter by mutableStateOf(CardFilter())
        var tags by mutableStateOf(listOf("Mill"))
        var folded by mutableStateOf(false)
        var step by mutableStateOf(0)
        var downloads = 0
        compose.setContent {
            when (step) {
                0 -> FilterContent(filter, 5, TagStatus(ready = false), { filter = it }, { downloads++ })
                1 -> DeckTagsContent(tags, listOf("Lifegain"), { tags = it })
                3 -> DeckColumns(listOf("Instants" to emptyList(), "Lands" to emptyList()), listOf("Instants"), {}, {})
                2 -> Column { GroupTitle("Creatures", emptyList(), folded, { folded = !folded }) }
            }
        }
        compose.onNodeWithText("Clear").assertIsNotEnabled()
        listOf("Blue", "7+", "Creature", "Lifegain", "Rare", "Foil", "Download now").forEach {
            compose.onNodeWithText(it).performScrollTo().performClick()
        }
        compose.runOnIdle {
            assertEquals(
                CardFilter(setOf('U'), false, setOf(7), setOf("Creature"), setOf("Rare"), true, setOf(CardTag.LIFEGAIN)), filter,
            )
            assertEquals(6 to 1, filter.count to downloads)
            step = 1
        }
        compose.onNodeWithText("Lifegain").performClick()
        compose.onNodeWithText("Mill").performClick()
        compose.onNodeWithText("Your own tag").performScrollTo().performTextInput("Pirates ")
        compose.onNodeWithText("Add").performClick()
        compose.runOnIdle { assertEquals(listOf("Lifegain", "Pirates"), tags); step = 2 }
        compose.onNodeWithText("Creatures (0)").performClick()
        compose.runOnIdle { assertTrue(folded); step = 3 }
        val nameWidth = compose.onNodeWithText("Instants (0)", useUnmergedTree = true).fetchSemanticsNode().size.width
        assertTrue("a folded column keeps its name", nameWidth > 50)
    }
}
