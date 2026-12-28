package com.mtgscanner.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.DeckLine
import com.mtgscanner.app.data.ImportCard
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.collectionCsv
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.data.parseCollectionText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CollectionImportTest {
    private fun card(id: String, name: String) = parseCard(
        JSONObject().put("id", id).put("name", name).put("set", "tst").put("set_name", "Test").put("collector_number", id).put("rarity", "rare")
    )

    @Test fun `reads what other apps export`() {
        val id = "0123abcd-0123-4567-89ab-0123456789ab"
        val elf = DeckLine(2, "Elf, the \"Tall\"", "khc", "12a", foil = true, condition = "NEAR_MINT", language = "en")
        fun check(what: String, text: String, vararg lines: DeckLine) = assertEquals(what, lines.toList(), parseCollectionText(text))
        check("Moxfield", "\"Count\",\"Tradelist Count\",\"Name\",\"Edition\",\"Condition\",\"Language\",\"Foil\",\"Tags\",\"Last Modified\",\"Collector Number\"\r\n" +
            "\"2\",\"0\",\"Elf, the \"\"Tall\"\"\",\"khc\",\"Near Mint\",\"English\",\"foil\",\"\",\"2024\",\"12a\"\r\n", elf)
        check("ManaBox", "\uFEFFName,Set code,Set name,Collector number,Foil,Rarity,Quantity,ManaBox ID,Scryfall ID\nBear,TST,Test,1,normal,common,3,99,$id",
            DeckLine(3, "Bear", "TST", "1", scryfallId = id))
        check("Dragon Shield", "\"sep=,\"\nFolder Name,Quantity,Trade Quantity,Card Name,Set Code,Set Name,Card Number,Condition,Printing,Language\nBinder,1,0,Bear,TST,Test,1,NearMint,Foil,English",
            DeckLine(1, "Bear", "TST", "1", foil = true, condition = "NEAR_MINT", language = "en"))
        check("Deckbox, which has the set's name", "Count,Tradelist Count,Name,Edition,Card Number,Condition,Foil\n1,0,Bear,Limited Edition Alpha,1,Mint,", DeckLine(1, "Bear", null, "1", condition = "MINT"))
        check("semicolons and a line break in a cell", "name;qty;notes\nBear;0;\nElf;4;\"two\nlines\"", DeckLine(4, "Elf"))
        check("a plain list, sideboard and all", "2 Bear\n\nSideboard\n1 Elf (KHC) 12 *F*", DeckLine(2, "Bear"), DeckLine(1, "Elf", "KHC", "12", foil = true))
        check("this app's decklists", "Name\n", DeckLine(1, "Name"))
    }

    @Test fun `imported cards go in the box, on top of the rest`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MtgDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, ScryfallClient())
        val bear = card("bear", "Bear, Big")
        val elf = card("elf", "Elf")
        repo.saveVersion(bear)
        repo.changeCollection("bear", false, 2)
        val box = repo.createFolder("Trades")
        repo.importCollection(listOf(ImportCard(bear, 3, false, false), ImportCard(elf, 1, true, false)), box)
        repo.importCollection(listOf(ImportCard(elf, 2, false, false)), null)
        assertEquals(mapOf("bear" to 3, "elf" to 1), repo.observeFolderCards(box).first().associate { it.card.id to it.quantity })
        assertEquals("the unsorted ones stay where they were", mapOf("bear" to 2, "elf" to 2), repo.unsorted.first().associate { it.card.id to it.quantity })
        assertEquals(
            "the app reads its own file",
            listOf(DeckLine(5, "Bear, Big", "tst", "bear"), DeckLine(2, "Elf", "tst", "elf"), DeckLine(1, "Elf", "tst", "elf", foil = true)),
            parseCollectionText(collectionCsv(repo.collection.first())),
        )
        db.close()
    }
}
