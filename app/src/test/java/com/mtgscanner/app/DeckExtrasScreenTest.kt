package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.CardDetailScreen
import com.mtgscanner.app.ui.CopyDetailContent
import com.mtgscanner.app.ui.DeckDetailScreen
import com.mtgscanner.app.ui.DeckHistoryScreen
import com.mtgscanner.app.ui.DeckTokensScreen
import com.mtgscanner.app.ui.FilterContent
import com.mtgscanner.app.ui.LabelContent
import com.mtgscanner.app.ui.PlaytestScreen
import com.mtgscanner.app.ui.RulesScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The screens for what's beside a deck, its history and tokens, notes about copies, and the rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class DeckExtrasScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = compose.activity.application as MtgApp
    private val repo get() = app.repository
    private val library get() = viewModels(compose.activity)[LibraryViewModel::class.java]
    private var deck = 0L

    private fun card(name: String, type: String, vararg makes: String, stats: String? = null) = parseCard(
        JSONObject().put("id", name.lowercase().replace(' ', '-')).put("oracle_id", name).put("name", name).put("type_line", type).put("set", "mkm").put("set_name", "Karlov")
            .put("collector_number", "${name.length}").put("rarity", "rare").put("color_identity", JSONArray(listOf("R"))).put("cmc", 2).put("prices", JSONObject().put("eur", "1.50"))
            .put("legalities", JSONObject().put("modern", "legal"))
            .apply { if (stats != null) put("power", stats.substringBefore('/')).put("toughness", stats.substringAfter('/')) }
            .put("all_parts", JSONArray(makes.map { JSONObject().put("id", it).put("component", "token").put("type_line", "Token Creature — Goblin") })),
    )

    @Before fun fill() = runBlocking {
        startMlKit(app)
        listOf(
            card("Goblin", "Token Creature — Goblin", stats = "1/1"), card("Krenko", "Creature — Goblin", "goblin"), card("Dragon Fodder", "Sorcery", "goblin"),
            card("Mountain", "Basic Land — Mountain"), card("Lightning Bolt", "Instant"), card("Smash to Smithereens", "Instant"), card("Blood Moon", "Enchantment"), card("Goblin Guide", "Creature — Goblin"),
        ).forEach { repo.saveVersion(it) }
        deck = repo.createDeck("Goblins")
        repo.setDeckFormat(deck, DeckFormat.MODERN)
        listOf("krenko" to 4, "dragon-fodder" to 4, "mountain" to 20, "lightning-bolt" to 4).forEach { (id, n) -> repo.changeDeck(deck, id, false, n) }
        app.openOrCreateDatabase("mtg.db", 0, null).use { it.execSQL("UPDATE deck_changes SET at = at - 90000000") }
        repeat(3) { repo.addBeside(deck, repo.observeCard("smash-to-smithereens").first()!!, Board.SIDE) }
        repeat(2) { repo.addBeside(deck, repo.observeCard("blood-moon").first()!!, Board.SIDE) }
        repo.addBeside(deck, repo.observeCard("goblin-guide").first()!!, Board.MAYBE)
        repo.changeCollection("goblin-guide", false, 2)
        repo.changeDeck(deck, "mountain", false, -1)
        repo.setNote(deck, "Keep hands with two lands and Krenko.\nSave Bolt for blockers.")
        Unit
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { AppTheme { Surface { content() } } }
    private fun wait(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)
    private fun tap(text: String) { wait(text); compose.onAllNodesWithText(text).onFirst().performClick(); compose.waitForIdle() }
    private fun shot(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/extras-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun beside() = runBlocking { repo.observeSideCards(deck).first().associate { "${it.board} ${it.card.id}" to it.quantity } }

    @Test fun `a sideboard has its own tab`() {
        show { DeckDetailScreen(deck, library, {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        tap("Side (6)")
        wait("Sideboard (5 of 15)")
        wait("You have 2 spare")
        shot("side")
        compose.onNodeWithContentDescription("Options for Goblin Guide").performClick()
        tap("Put in the deck")
        compose.waitUntil(10_000) { beside().size == 2 }
        compose.onNodeWithContentDescription("Options for Blood Moon").performClick()
        tap("Move to maybe")
        compose.waitUntil(10_000) { beside() == mapOf("SIDE smash-to-smithereens" to 3, "SIDE blood-moon" to 1, "MAYBE blood-moon" to 1) }
        assertEquals("the spare copy is in it now", 0, runBlocking { repo.observeDeckCards(deck).first().single { it.card.id == "goblin-guide" }.wanted })
        tap("Overview")
        compose.onNodeWithText("Keep hands with two lands", substring = true).performScrollTo()
        shot("overview")
    }

    @Test fun `history lists changes and goes back`() {
        show { DeckHistoryScreen(deck, library, {}, {}) }
        wait("1 cut")
        wait("32 added")
        shot("history")
        tap("Go back")
        wait("Undoes these changes. Cards")
        compose.onAllNodesWithText("Go back").run { this[fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitUntil(10_000) { runBlocking { repo.observeDeckCards(deck).first().single { it.card.id == "mountain" }.quantity == 20 } }
    }

    @Test fun `tokens are listed, and made in a playtest`() {
        var testing by mutableStateOf(false)
        show { if (testing) PlaytestScreen(deck, library, {}) else DeckTokensScreen(deck, library, {}, {}) }
        wait("1/1 from Dragon Fodder, Krenko")
        shot("tokens")
        testing = true
        tap("Keep")
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Make a token")
        tap("1/1 from Dragon Fodder, Krenko")
        wait("In play (1)")
        shot("playtest")
    }

    @Test fun `copies have a condition, a language and labels`() {
        runBlocking {
            repo.setDetail(null, CopyDetail("krenko", false, "PLAYED", "de", 2))
            repo.setLabel("krenko", "Signed", true)
        }
        show { CardDetailScreen("krenko", library, {}, {}, {}, {}) }
        wait("2 × Played · German")
        compose.onNodeWithContentDescription("Change labels").performScrollTo()
        shot("card")
        compose.onNodeWithContentDescription("Add a condition or language").performClick()
        tap("Mint")
        tap("Japanese")
        tap("Save")
        wait("1 × Mint · Japanese")
    }

    @Test fun `a copy's condition and finish are chosen`() {
        var done: CopyDetail? = null
        val start = CopyDetail("krenko", false, "", "", 1)
        show { CopyDetailContent(null, start, listOf(false, true), room = { if (it) 1 else 3 }) { done = it } }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        listOf("Near Mint", "Italian").forEach { compose.onNodeWithText(it).performClick() }
        repeat(3) { compose.onNodeWithContentDescription("One more").performClick() }
        shot("condition")
        compose.onNodeWithText("Save").performClick()
        assertEquals("no more than there are", start.copy(condition = "NEAR_MINT", language = "it", quantity = 3), done)
        compose.onNodeWithText("Foil").performClick()
        compose.onNodeWithText("Save").performClick()
        assertEquals(1 to true, done!!.quantity to done!!.foil)
    }

    @Test fun `labels are chosen, typed and filtered by`() {
        var filtering by mutableStateOf(false)
        var labels by mutableStateOf(listOf("Signed"))
        var filter by mutableStateOf(CardFilter())
        runBlocking { repo.setLabel("krenko", "Signed", true); repo.setDetail(null, CopyDetail("krenko", false, "PLAYED", "de", 2)) }
        val extras = runBlocking { repo.extras.first().values }
        show {
            if (filtering) FilterContent(filter, 3, TagStatus(ready = true), { filter = it }, {}, extras = extras)
            else LabelContent(labels, emptyList()) { label, on -> labels = if (on) labels + label else labels - label }
        }
        compose.onNodeWithText("Favourite").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("From Gran")
        compose.onNodeWithText("Add").performClick()
        shot("labels")
        assertEquals(listOf("Signed", "Favourite", "From Gran"), labels)
        filtering = true
        listOf("Signed", "Played", "German").forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        shot("filter")
        assertEquals(Triple(setOf("Signed"), setOf("PLAYED"), setOf("de")), Triple(filter.labels, filter.conditions, filter.languages))
        assertEquals(3, filter.count)
    }

    @Test fun `rules are looked through and searched`() {
        val sample = System.getenv("RULES_FILE")?.let { File(it).readText() } ?: """
            1. Game Concepts
            100. General
            Glossary
            Credits
            1. Game Concepts

            100. General

            100.1. These rules apply to any game.

            7. Additional Rules

            702. Keyword Abilities

            702.19. Trample

            702.19a Trample is a static ability that modifies damage. Add {G} for luck.

            Glossary

            Trample
            A keyword ability. See rule 702.19, “Trample.”

            Credits
        """.trimIndent()
        val store = RulesStore(File(app.cacheDir, "rules-screen.txt").apply { delete() }) { sample }
        show { RulesScreen(store, {}) }
        wait("1. Game Concepts")
        shot("rules")
        tap("1. Game Concepts")
        wait("100. General")
        compose.onNode(hasSetTextAction()).performTextInput("trample")
        wait("Read rule 702.19")
        shot("rules-search")
        tap("Read rule 702.19")
        wait("702. Keyword Abilities")
        wait("702.19a")
        shot("rules-section")
        tap("Back to the search")
        wait("A keyword ability")
        assertTrue(compose.onAllNodesWithText("Trample").fetchSemanticsNodes().isNotEmpty())
    }
}
