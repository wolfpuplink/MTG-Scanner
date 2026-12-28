package com.mtgscanner.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import com.mtgscanner.app.ui.AppTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.nameQueries
import com.mtgscanner.app.data.manaSymbols
import com.mtgscanner.app.data.deckThemes
import com.mtgscanner.app.data.deckGroups
import com.mtgscanner.app.data.DeckGrouping
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.ui.DeckCheckContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private fun card(
    name: String,
    type: String = "Instant",
    text: String = "",
    identity: String = "",
    gameChanger: Boolean = false,
    legality: String = "legal",
    manaValue: Double = 2.0,
) = Card(
    id = name, name = name, manaCost = null, typeLine = type, oracleText = text, flavorText = null, power = null,
    toughness = null, loyalty = null, setName = "Set", setCode = "SET", collectorNumber = "1", rarity = "Rare",
    artist = null, imageUrls = emptyList(), scryfallUrl = "", priceEur = "1.00", priceEurFoil = null, priceUsd = null,
    priceUsdFoil = null, manaValue = manaValue, colorIdentity = identity,
    legalities = "commander:$legality,vintage:$legality,modern:$legality", gameChanger = gameChanger,
)

private fun item(card: Card, quantity: Int = 1, commander: Boolean = false) = DeckCardItem(card, false, quantity, commander)

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeckTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val legend = card("Boss", "Legendary Creature — Human", identity = "WU")
    private val none = SpellbookReport(emptyList(), emptyList(), emptyList())
    private fun changers(vararg names: String) = names.map { item(card(it, gameChanger = true)) }
    private fun combo(two: Boolean = false, maybe: Boolean = false, turns: Boolean = false) =
        Combo("1-2", listOf("A", "B"), listOf("Win the game"), two, maybe, false, turns)

    // ---------- Commanders ----------

    @Test fun `who can be a commander`() {
        val f = DeckFormat.COMMANDER
        assertTrue(legend.canBeCommander(f))
        assertTrue(card("PW", "Legendary Planeswalker — Teferi", "Teferi can be your commander.").canBeCommander(f))
        assertFalse(card("PW", "Legendary Planeswalker — Jace").canBeCommander(f))
        assertTrue(card("PW", "Legendary Planeswalker — Jace").canBeCommander(DeckFormat.BRAWL))
        assertFalse(card("Bear", "Creature — Bear").canBeCommander(f))
        assertFalse(card("Flip", "Creature — Human // Legendary Planeswalker — X").canBeCommander(f))
        assertFalse(legend.canBeCommander(DeckFormat.MODERN))
    }

    @Test fun `which commanders can pair`() {
        fun legend(name: String, text: String, type: String = "Legendary Creature — Human") = card(name, type, text)
        val partner = legend("P1", "Flying\nPartner (You can have two commanders if both have partner.)")
        assertTrue(canPair(partner, legend("P2", "Partner")))
        assertFalse(canPair(partner, legend("X", "")))
        val will = legend("Will", "Partner with Rowan (When this enters…)")
        assertTrue(canPair(legend("Rowan", "Partner with Will (When…)"), will))
        assertFalse("“Partner with” isn't plain partner", canPair(partner, will))
        val friend = legend("F1", "Partner—Friends forever (You can…)")
        assertTrue(canPair(friend, legend("F2", "Partner—Friends forever (You can…)")))
        assertFalse(canPair(friend, legend("S", "Partner—Survivors (You can…)")))
        assertTrue(canPair(legend("H", "Choose a Background (You can…)"), card("BG", "Legendary Enchantment — Background")))
        assertTrue(canPair(legend("C", "Doctor's companion (You can…)"), legend("D", "", "Legendary Creature — Time Lord Doctor")))
    }

    @Test fun `the deck list knows each deck's colours`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).build()
        val repo = Repository(db, ScryfallClient())
        val a = card("A", "Legendary Creature — Elf", "Partner", identity = "GU")
        val b = card("B", "Legendary Creature — Orc", "Partner", identity = "W")
        val rock = card("Rock", "Artifact", identity = "")
        listOf(a, b, rock).forEach { repo.saveVersion(it) }
        suspend fun colours() = repo.decks.first().single().colours
        val deck = repo.createDeck("Deck")
        assertEquals("an empty deck has none to show", null, colours())
        repo.changeDeck(deck, "Rock", false, 1)
        assertEquals("colourless", "", colours())
        repo.changeDeck(deck, "A", false, 1)
        repo.changeDeck(deck, "B", false, 1)
        assertEquals("all its cards", "WUG", colours())
        repo.setDeckFormat(deck, DeckFormat.COMMANDER)
        repo.toggleCommander(deck, "A", false)
        assertEquals("only the commander", "UG", colours())
        repo.toggleCommander(deck, "B", false)
        assertEquals("both commanders", "WUG", colours())
        db.close()
    }

    @Test fun `starring cards pairs or replaces, and survives quantity changes`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, MtgDatabase::class.java).build()
        val repo = Repository(db, ScryfallClient())
        val a = card("A", "Legendary Creature — Elf", "Partner")
        val b = card("B", "Legendary Creature — Orc", "Partner")
        val deck = repo.createDeck("Deck")
        listOf(a, b, legend).forEach { repo.recordScan(it); repo.changeDeck(deck, it.id, false, 1) }
        suspend fun commanders() = repo.observeDeckCards(deck).first().filter { it.commander }.map { it.card.name }

        repo.setDeckFormat(deck, DeckFormat.COMMANDER)
        repo.toggleCommander(deck, "A", false)
        repo.toggleCommander(deck, "B", false)
        assertEquals(listOf("A", "B"), commanders())
        repo.changeDeck(deck, "A", false, 1)
        assertEquals(listOf("A", "B"), commanders())
        repo.toggleCommander(deck, "Boss", false)
        assertEquals(listOf("Boss"), commanders())
        repo.setDeckFormat(deck, DeckFormat.MODERN)
        assertEquals(emptyList<String>(), commanders())
        db.close()
    }

    // ---------- Legality ----------

    private fun legalDeck() = listOf(
        item(legend, commander = true),
        item(card("Island", "Basic Land — Island", identity = "U"), 98),
        item(card("Spell", identity = "U")),
    )

    @Test fun `commander legality`() {
        fun problems(vararg extra: DeckCardItem) = deckProblems(DeckFormat.COMMANDER, legalDeck() + extra)
        assertEquals(emptyList<String>(), problems())
        val found = problems(
            item(card("Bolt", identity = "R")), item(card("Twice"), 2), item(card("Lotus", legality = "banned")),
            item(card("Rats", text = "A deck can have any number of cards named Rats."), 20),
        ).joinToString("\n")
        assertTrue(found, "124 cards instead of 100" in found)
        assertTrue(found, "Bolt is outside" in found)
        assertTrue(found, "2 copies of Twice" in found)
        assertTrue(found, "Lotus is banned" in found)
        assertFalse(found, "Rats" in found)
    }

    @Test fun `sixty card legality`() {
        val deck = listOf(item(card("Four"), 4), item(card("Five"), 5), item(card("Plains", "Basic Land — Plains"), 51))
        assertEquals(listOf("5 copies of Five; the limit is 4."), deckProblems(DeckFormat.MODERN, deck))
        val restricted = listOf(item(card("Ancestral", legality = "restricted"), 2), item(card("Plains", "Basic Land"), 58))
        assertEquals(listOf("2 copies of Ancestral; the limit is 1."), deckProblems(DeckFormat.VINTAGE, restricted))
    }

    // ---------- Brackets ----------

    @Test fun `brackets follow the December 2026 limits`() {
        fun bracket(cards: List<DeckCardItem>, report: SpellbookReport = none) = estimateBracket(cards, report).bracket.number
        assertEquals(2, bracket(emptyList()))
        assertEquals(3, bracket(changers("Farewell", "Rhystic Study", "The One Ring")))
        assertEquals(4, bracket(changers("a", "b", "c", "d")))
        assertEquals(5, bracket(changers("a", "b", "c", "d", "e", "f", "g")))
        assertEquals("one fast-mana card is too many for Bracket 3", 4, bracket(changers("Chrome Mox")))
        assertEquals(4, bracket(changers("Chrome Mox", "Mox Opal", "Mana Vault")))
        assertEquals(5, bracket(changers("Chrome Mox", "Mox Opal", "Mana Vault", "Mox Amber")))
        assertEquals(4, bracket(emptyList(), none.copy(combos = listOf(combo(two = true)))))
        assertEquals(2, bracket(emptyList(), none.copy(combos = listOf(combo(maybe = true)))))
        assertEquals(2, bracket(emptyList(), none.copy(extraTurns = listOf("Time Warp"))))
        assertEquals(4, bracket(emptyList(), none.copy(extraTurns = listOf("Time Warp", "Temporal Manipulation"))))
        assertEquals(5, bracket(emptyList(), none.copy(massLandDenial = listOf("Armageddon"))))
    }

    @Test fun `stats leave lands out of the curve`() {
        val stats = deckStats(legalDeck() + item(card("Big", "Artifact Creature — Golem", manaValue = 9.0)))
        assertEquals(98, stats.lands)
        assertEquals(listOf(0, 0, 2, 0, 0, 0, 0, 1), stats.curve)
        assertEquals("Land" to 98, stats.types.first())
    }

    @Test fun `deck is grouped by type or mana value`() {
        val deck = listOf(
            item(card("Forest", "Basic Land — Forest", manaValue = 0.0), 30), item(card("Bolt", manaValue = 1.0)),
            item(card("Giant", "Creature — Giant", manaValue = 9.0)), item(legend, commander = true),
            item(card("Duress", "Sorcery", manaValue = 1.0), 2),
        )
        fun titles(by: DeckGrouping) = deckGroups(deck, by).map { (title, cards) -> title to cards.sumOf { it.quantity } }
        assertEquals(
            listOf("Commander" to 1, "Creatures" to 1, "Instants" to 1, "Sorceries" to 2, "Lands" to 30),
            titles(DeckGrouping.TYPE),
        )
        assertEquals(listOf("Commander" to 1, "1 mana" to 3, "7+ mana" to 1, "Lands" to 30), titles(DeckGrouping.MANA_VALUE))
    }

    @Test fun `mana symbols count copies and both halves of hybrids`() {
        val deck = listOf(item(card("A").copy(manaCost = "{2}{G}{G}"), 2), item(card("B").copy(manaCost = "{W/G}{U/P}{X}")))
        assertEquals(listOf('W' to 1, 'U' to 1, 'G' to 5), manaSymbols(deck))
    }

    @Test fun `themes come from the commander and its creatures`() {
        fun themes(text: String, vararg others: DeckCardItem) =
            deckThemes(others.toList() + item(card("Boss", "Legendary Creature — Elf Noble", text), commander = true)).map { it.title }
        val wolves = item(card("Wolf", "Creature — Wolf"), 3)
        assertEquals(listOf("Wolf cards", "+1/+1 counters"), themes("Put a +1/+1 counter on each of your Wolves.", wolves))
        assertEquals(listOf("Elf cards"), themes("", item(card("Elf", "Creature — Elf Druid"), 11), wolves))
        assertEquals("a few creatures aren't a theme", emptyList<String>(), themes("Trample", wolves))
        assertEquals("reminder text is ignored", emptyList<String>(), themes("Ward {1} (Sacrifice a creature or artifact.)"))
        assertEquals(listOf("Life gain", "Artifacts"), themes("Whenever you gain life, untap target artifact."))
    }

    @Test fun `long searches are split`() {
        val names = List(100) { "Card number $it" }
        val queries = nameQueries(names, "otag:ramp")
        assertTrue(queries.size > 1 && queries.all { it.length <= 900 && it.startsWith("otag:ramp (!") && it.endsWith("\")") })
        assertEquals(names, queries.flatMap { q -> Regex("!\"([^\"]+)\"").findAll(q).map { it.groupValues[1] } })
        assertEquals(emptyList<String>(), nameQueries(emptyList(), "otag:ramp"))
    }

    @Test fun `edhrec links`() {
        fun url(vararg names: String) = edhrecUrl(names.map { card(it) })
        assertEquals("https://edhrec.com/commanders/esika-god-of-the-tree", url("Esika, God of the Tree // The Prismatic Bridge"))
        assertEquals(
            "https://edhrec.com/commanders/kraum-ludevics-opus-tymna-the-weaver",
            url("Tymna the Weaver", "Kraum, Ludevic's Opus"),
        )
    }

    // ---------- Scores ----------

    @Test fun `what lands give`() {
        fun gives(type: String, text: String = "") = landColours(card("Land", type, text), setOf('W', 'U', 'G')).joinToString("")
        assertEquals("U", gives("Basic Land — Island", "({T}: Add {U}.)"))
        assertEquals("WU", gives("Land — Plains Island"))
        assertEquals("only the deck's colours", "G", gives("Land", "{T}: Add {B} or {G}."))
        assertEquals("WUG", gives("Land", "{T}: Add one mana of any color in your commander's color identity."))
        assertEquals("WUG", gives("Land — Desert", "This land enters tapped. As it enters, choose a color.\n{T}: Add one mana of the chosen color."))
        assertEquals("WU", gives("Land", "{T}, Pay 1 life, Sacrifice this land: Search your library for a Plains or Island card, put it onto the battlefield, then shuffle."))
        assertEquals("WUG", gives("Land", "{T}, Sacrifice this land: Search your library for a basic land card, put it onto the battlefield tapped."))
        assertEquals("", gives("Land", "{T}: Add {C}. {2}, {T}, Sacrifice this land: Destroy target nonbasic land. Its controller searches their library for a basic land card."))
    }

    @Test fun `colours a cost needs`() {
        fun needs(cost: String) = colourNeeds(card("X").copy(manaCost = cost)).mapKeys { it.key.joinToString("") }
        assertEquals(mapOf("G" to 2, "W" to 1), needs("{2}{G}{G}{W}"))
        assertEquals("either will do", mapOf("GW" to 2), needs("{G/W}{G/W}"))
        assertEquals("can be paid otherwise", emptyMap<String, Int>(), needs("{X}{2/W}{G/P}{C}"))
        assertEquals("the front", mapOf("U" to 1), needs("{U} // {4}{R}{R}"))
    }

    private val scoreTags = mapOf(
        "Ramp" to listOf(CardTag.RAMP, CardTag.TUTOR), "Draw" to listOf(CardTag.DRAW), "Answer" to listOf(CardTag.REMOVAL),
        "Wipe" to listOf(CardTag.BOARD_WIPE), "Tutor" to listOf(CardTag.TUTOR),
    )
    private fun spell(name: String, mana: Double, cost: String = "{G}") = card(name, "Sorcery", manaValue = mana).copy(manaCost = cost)

    /** A hundred cards that follow all the rules of thumb. */
    private fun solid(lands: Int = 37, forests: Int = lands) = listOf(
        item(card("Boss", "Legendary Creature", manaValue = 3.0).copy(manaCost = "{2}{G}"), commander = true),
        item(card("Forest", "Basic Land — Forest", manaValue = 0.0), forests), item(card("Wastes", "Basic Land", "{T}: Add {C}.", manaValue = 0.0), lands - forests),
        item(spell("Ramp", 2.0), 10), item(spell("Draw", 3.0), 10), item(spell("Answer", 2.0), 10), item(spell("Wipe", 5.0), 3),
        item(spell("Other", 3.0), 99 - 33 - lands),
    ).filter { it.quantity > 0 }

    private fun scores(cards: List<DeckCardItem>, report: SpellbookReport? = none, tags: Map<String, List<CardTag>>? = scoreTags) =
        deckScores(DeckFormat.COMMANDER, cards, tags, estimateBracket(cards, report), report).associateBy { it.kind }

    @Test fun `mana score`() {
        assertEquals("Karsten's example of 38 lands", 38, Math.round(landsNeeded(DeckFormat.COMMANDER, 3.0, 10)).toInt())
        fun mana(cards: List<DeckCardItem>) = scores(cards).getValue(ScoreKind.MANA)
        val good = mana(solid())
        assertEquals(good.toString(), 100 to null, good.total to good.tip)
        val few = mana(solid(28))
        assertTrue(few.toString(), few.total in 60..75 && Regex("Add about \\d+ lands\\.").matches(few.tip!!))
        val wrong = mana(solid(37, forests = 8))
        assertTrue(wrong.toString(), wrong.parts[1].points < 15 && "green" in wrong.tip!!)
        assertEquals("no lands at all", 0, mana(solid().map { if (it.card.mainType == "Land") item(spell("Big", 7.0), it.quantity) else it }).parts[1].points)
        assertEquals("colourless", 40, mana(solid().map { it.copy(card = it.card.copy(manaCost = "{3}")) }).parts[1].points)
    }

    @Test fun `balance and power scores`() {
        val good = scores(solid())
        assertEquals(100, good.getValue(ScoreKind.BALANCE).total)
        val power = good.getValue(ScoreKind.POWER)
        assertEquals("finding lands isn't tutoring", listOf(0, 0, 0), power.parts.take(3).map { it.points })
        val plain = scores(solid(), tags = mapOf("Draw" to listOf(CardTag.DRAW))).getValue(ScoreKind.BALANCE)
        assertEquals(30 to "Needs work", plain.total to plain.word)
        assertEquals("Add about 10 more removal or counterspells.", plain.tip)

        val strong = solid().filter { it.card.name != "Other" } + changers("A", "B", "C", "D", "E", "F") + item(spell("Tutor", 1.0), 8) + item(spell("Fast", 0.0), 15)
        val top = scores(strong, none.copy(combos = listOf(combo(two = true)))).getValue(ScoreKind.POWER)
        assertEquals(listOf(25, 25, 20), top.parts.take(3).map { it.points })
        assertEquals("Very strong", top.word)
        assertEquals("Not checked", scores(strong, null).getValue(ScoreKind.POWER).parts[1].detail)
    }

    @Test fun `when there's nothing to score`() {
        val part = solid().filter { it.card.name != "Forest" }
        assertEquals(emptyMap<ScoreKind, DeckScore>(), scores(part))
        assertEquals(27, cardsToScore(DeckFormat.COMMANDER, part))
        assertEquals("only mana without tags", setOf(ScoreKind.MANA), scores(solid(), tags = null).keys)
        assertEquals("only mana in other formats", listOf(ScoreKind.MANA), deckScores(DeckFormat.MODERN, solid(), scoreTags, null, null).map { it.kind })
    }

    @Test fun `check screen`() = checkScreen(LookStyle.CLASSIC, "4-deck-check")
    @Test fun `check screen among the stars`() = checkScreen(LookStyle.STARS, "4-deck-check-stars")

    private fun checkScreen(style: LookStyle, name: String) {
        val cards = legalDeck() + changers("Rhystic Study", "Chrome Mox") +
            (1..7).flatMap { mv -> List(8 - mv) { item(card("Spell $mv-$it", identity = "U", manaValue = mv.toDouble())) } }
        val report = none.copy(combos = listOf(combo(two = true)))
        compose.setContent {
            AppTheme(Look(style = style)) {
                Surface {
                    DeckCheckContent(
                        DeckCheck(
                            DeckFormat.COMMANDER, cards, deckProblems(DeckFormat.COMMANDER, cards), deckStats(cards),
                            estimateBracket(cards, report), report,
                            deckScores(DeckFormat.COMMANDER, solid(33, forests = 24), scoreTags, estimateBracket(cards, report), report),
                        ),
                        onRetry = {},
                    )
                }
            }
        }
        compose.onNodeWithText("High-Power").assertExists()
        compose.onNodeWithText("1 two-card combo").assertExists()
        compose.onNodeWithText("A + B").assertExists()
        fun shot(file: String) {
            compose.waitForIdle()
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            compose.runOnUiThread { view.draw(Canvas(bitmap)) }
            File("build/screens/$file.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("Mana: Add about 4 lands.").assertExists()
        shot("$name-closed")
        compose.onNodeWithContentDescription("Mana: 85 out of 100, Good").performClick()
        compose.onNodeWithText("Cards for 2 mana or less").assertExists()
        shot(name)
        compose.onNodeWithContentDescription("Mana: 85 out of 100, Good").performClick()
        compose.onNodeWithText("Cards for 2 mana or less").assertDoesNotExist()
        compose.onNodeWithText("How this works").performScrollTo().performClick()
        compose.onNode(hasText("not official ratings", substring = true)).assertExists()
    }
}
