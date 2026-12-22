package com.mtgscanner.app.data

import androidx.room.withTransaction
import com.mtgscanner.app.data.db.BoosterBox
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.CollectionEntry
import com.mtgscanner.app.data.db.Deck
import com.mtgscanner.app.data.db.DeckCard
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.HistoryEntry
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.db.PackCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source
import java.io.File
import java.io.IOException

class Repository(private val db: MtgDatabase, val scryfall: ScryfallClient) {

    private val dao = db.dao()
    private val spellbook = SpellbookClient()

    // Cards & history
    fun observeCard(id: String) = dao.observeCard(id)

    /** Stores the card and returns it with Cardmarket's own prices where the price guide has them. */
    suspend fun recordScan(card: Card): Card {
        saveCard(card)
        dao.insertHistory(HistoryEntry(cardId = card.id, scannedAt = System.currentTimeMillis()))
        return dao.getCard(card.id) ?: card
    }

    private suspend fun saveCard(card: Card) = db.withTransaction {
        dao.upsertCard(card)
        dao.applyPrices(card.id)
    }

    // Cardmarket prices
    fun observePrice(productId: Int) = dao.observePrice(productId)

    /** Replaces the stored price guide with [file] and reprices every known card. All or nothing. */
    suspend fun importPriceGuide(file: File) {
        withContext(Dispatchers.IO) {
            // Cards saved by older versions of the app don't have a Cardmarket id yet.
            val missing = dao.cardsWithoutCardmarketId()
            val refreshed = if (missing.isEmpty()) emptyList() else runCatchingIo { scryfall.byIds(missing) }.orEmpty()

            db.withTransaction {
                dao.upsertCards(refreshed)
                dao.clearPrices()
                var count = 0
                file.source().buffer().use { source ->
                    readPriceGuide(source).chunked(1_000).forEach { batch ->
                        dao.insertPrices(batch)
                        count += batch.size
                    }
                }
                if (count == 0) throw IOException("Cardmarket's price guide was empty")
                dao.applyPrices()
            }
        }
    }

    private suspend fun <T> runCatchingIo(block: suspend () -> T): T? =
        try { block() } catch (e: IOException) { null }

    // Booster boxes
    val boxes = dao.observeBoxes()
    fun observePacks(boxId: Long) = dao.observePacks(boxId)
    fun observePack(packId: Long) = dao.observePack(packId)
    fun observeNextPackId(packId: Long) = dao.observeNextPackId(packId)
    fun observePackCards(packId: Long) = dao.observePackCards(packId)
    suspend fun packTarget(packId: Long) = dao.getPackTarget(packId)

    suspend fun createBox(name: String, setCode: String?, cardmarketId: Int?, packs: Int, toppers: Int): Long =
        dao.createBox(
            BoosterBox(
                name = name.trim(),
                setCode = setCode,
                cardmarketId = cardmarketId,
                createdAt = System.currentTimeMillis(),
            ),
            packs, toppers,
        )

    suspend fun addPack(boxId: Long) = dao.addPack(boxId)
    suspend fun renameBox(id: Long, name: String) = dao.renameBox(id, name.trim())
    suspend fun deleteBox(id: Long) = dao.deleteBox(id)

    /** Files a card in a pack. Pulled cards are yours, so it joins the collection too. */
    suspend fun addToPack(packId: Long, card: Card): Long = db.withTransaction {
        changeCollection(card.id, 1)
        dao.insertPackCard(
            PackCard(packId = packId, cardId = card.id, foil = card.foilOnly, addedAt = System.currentTimeMillis())
        )
    }

    suspend fun removeFromPack(packCardId: Long) = db.withTransaction {
        dao.getPackCard(packCardId)?.let {
            dao.deletePackCard(packCardId)
            changeCollection(it.cardId, -1)
        }
    }

    suspend fun setFoil(packCardId: Long, foil: Boolean) = dao.setPackCardFoil(packCardId, foil)

    /** Re-fetches a card from Scryfall (mainly to update prices). Returns false if it couldn't. */
    suspend fun refreshCard(id: String): Boolean {
        val fresh = scryfall.byId(id) ?: return false
        saveCard(fresh)
        return true
    }

    val history = dao.observeHistory()
    suspend fun deleteHistory(id: Long) = dao.deleteHistory(id)
    suspend fun clearHistory() = dao.clearHistory()

    // Collection
    val collection = dao.observeCollection()
    fun observeCollectionQuantity(cardId: String) = dao.observeCollectionQuantity(cardId)

    /** Returns the new quantity owned. */
    suspend fun changeCollection(cardId: String, delta: Int): Int {
        val quantity = ((dao.getCollectionQuantity(cardId) ?: 0) + delta).coerceAtLeast(0)
        setCollection(cardId, quantity)
        return quantity
    }

    suspend fun setCollection(cardId: String, quantity: Int) {
        if (quantity <= 0) dao.deleteCollection(cardId)
        else dao.upsertCollection(CollectionEntry(cardId, quantity))
    }

    // Decks
    val decks = dao.observeDecks()
    fun observeDeck(id: Long) = dao.observeDeck(id)
    fun observeDeckCards(deckId: Long) = dao.observeDeckCards(deckId)
    fun observeDecksForCard(cardId: String) = dao.observeDecksForCard(cardId)

    suspend fun createDeck(name: String): Long =
        dao.insertDeck(Deck(name = name.trim().ifEmpty { "New deck" }, createdAt = System.currentTimeMillis()))

    suspend fun renameDeck(id: Long, name: String) = dao.renameDeck(id, name.trim())
    suspend fun deleteDeck(id: Long) = dao.deleteDeck(id)

    /** Returns the new quantity. */
    suspend fun changeDeck(deckId: Long, cardId: String, delta: Int): Int = db.withTransaction {
        val current = dao.getDeckQuantity(deckId, cardId)
        val quantity = ((current ?: 0) + delta).coerceAtLeast(0)
        when {
            quantity == 0 -> dao.deleteDeckCard(deckId, cardId)
            current == null -> dao.upsertDeckCard(DeckCard(deckId, cardId, quantity))
            else -> dao.setDeckQuantity(deckId, cardId, quantity) // Keeps the commander mark.
        }
        quantity
    }

    suspend fun setDeckFormat(id: Long, format: DeckFormat?) = db.withTransaction {
        dao.setDeckFormat(id, format?.key)
        if (format?.hasCommander != true) dao.setCommanders(id, emptyList())
    }

    /** Marks or unmarks a commander. A second one joins the first if they can pair, and replaces it if not. */
    suspend fun toggleCommander(deckId: Long, cardId: String) = db.withTransaction {
        val cards = dao.observeDeckCards(deckId).first()
        val chosen = cards.find { it.card.id == cardId } ?: return@withTransaction
        val current = cards.filter { it.commander }.map { it.card }
        val next = when {
            chosen.commander -> current - chosen.card
            current.size == 1 && canPair(current[0], chosen.card) -> current + chosen.card
            else -> listOf(chosen.card)
        }
        dao.setCommanders(deckId, next.map { it.id })
    }

    suspend fun checkDeck(deckId: Long): DeckCheck {
        val format = DeckFormat.of(dao.observeDeck(deckId).first()?.format) ?: DeckFormat.COMMANDER
        val cards = refreshDeck(deckId)
        val isCommander = format == DeckFormat.COMMANDER
        val report = if (isCommander) runCatchingIo { spellbook.check(cards) } else null
        return DeckCheck(
            format = format,
            cards = cards,
            problems = deckProblems(format, cards),
            stats = deckStats(cards),
            bracket = if (isCommander) estimateBracket(cards, report) else null,
            spellbook = report,
        )
    }

    /** Fetches the deck's cards afresh, as bans and the Game Changers list change over time. */
    private suspend fun refreshDeck(deckId: Long): List<DeckCardItem> {
        val fresh = scryfall.byIds(dao.observeDeckCards(deckId).first().map { it.card.id })
        db.withTransaction {
            dao.upsertCards(fresh)
            dao.applyPrices()
        }
        return dao.observeDeckCards(deckId).first()
    }
}

// ---------- Export formats ----------

/** Decklist in the "4 Lightning Bolt (M10) 146" format that Moxfield, Archidekt and MTG Arena import. */
fun deckListText(cards: List<DeckCardItem>): String =
    cards.joinToString("\n") { "${it.quantity} ${it.card.name} (${it.card.setCode}) ${it.card.collectorNumber}" }

/** Collection as CSV with Moxfield-style column names. */
fun collectionCsv(cards: List<CardWithQuantity>): String = buildString {
    appendLine("Count,Name,Edition,Collector Number")
    cards.forEach {
        val name = "\"" + it.card.name.replace("\"", "\"\"") + "\""
        appendLine("${it.quantity},$name,${it.card.setCode.lowercase()},${it.card.collectorNumber}")
    }
}

fun totalCount(cards: List<CardWithQuantity>) = cards.sumOf { it.quantity }
fun totalEur(cards: List<CardWithQuantity>) = cards.sumOf { (it.card.eurValue ?: 0.0) * it.quantity }
