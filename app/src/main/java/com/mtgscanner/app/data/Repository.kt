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

/** Somewhere a copy of a card can be kept. */
sealed interface Place {
    data object Collection : Place
    data class InDeck(val deckId: Long) : Place
    data class InPack(val packCardId: Long) : Place
}

data class Copy(val place: Place, val label: String, val foil: Boolean)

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
        changeCollection(card.id, card.foilOnly, 1)
        dao.insertPackCard(
            PackCard(packId = packId, cardId = card.id, foil = card.foilOnly, addedAt = System.currentTimeMillis())
        )
    }

    suspend fun removeFromPack(packCardId: Long) = db.withTransaction {
        dao.getPackCard(packCardId)?.let {
            dao.deletePackCard(packCardId)
            changeCollection(it.cardId, it.foil, -1)
        }
    }

    suspend fun setFoil(packCardId: Long, foil: Boolean) {
        dao.getPackCard(packCardId)?.let { replaceCopy(Place.InPack(packCardId), it.cardId, it.foil, it.cardId, foil) }
    }

    // Correcting copies

    suspend fun printings(cardName: String): List<Printing> = scryfall.printings(cardName)

    /** Stores a version picked from a list and returns it with Cardmarket's prices. */
    suspend fun saveVersion(card: Card): Card {
        saveCard(card)
        return dao.getCard(card.id) ?: card
    }

    suspend fun correctHistory(oldId: String, newId: String) = dao.correctHistory(oldId, newId)

    /** Turns one copy into another version or finish, wherever it's kept. Does nothing if the copy is gone. */
    suspend fun replaceCopy(place: Place, oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean) {
        if (oldId == newId && oldFoil == newFoil) return
        db.withTransaction {
            when (place) {
                Place.Collection -> replaceOwned(oldId, oldFoil, newId, newFoil)
                is Place.InPack -> if (dao.getPackCard(place.packCardId) != null) {
                    dao.setPackCard(place.packCardId, newId, newFoil)
                    replaceOwned(oldId, oldFoil, newId, newFoil)
                }
                is Place.InDeck -> dao.getDeckCards(place.deckId, oldId).find { it.foil == oldFoil }?.let { old ->
                    changeDeck(place.deckId, oldId, oldFoil, -1)
                    changeDeck(place.deckId, newId, newFoil, 1)
                    if (old.commander && old.quantity == 1) dao.setCommander(place.deckId, newId, newFoil)
                }
            }
        }
    }

    private suspend fun replaceOwned(oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean) {
        if (dao.observeOwned(oldId).first().none { it.foil == oldFoil }) return
        changeCollection(oldId, oldFoil, -1)
        changeCollection(newId, newFoil, 1)
    }

    /** Everywhere a copy of the card is kept. Copies in packs are also owned, so they're only listed once. */
    suspend fun copies(cardId: String): List<Copy> {
        val packs = dao.getPackPlaces(cardId)
        val loose = dao.observeOwned(cardId).first()
            .map { owned -> owned.copy(quantity = owned.quantity - packs.count { it.foil == owned.foil }) }
        return packs.map {
            val pack = (if (it.pack.topper) "Box topper " else "Pack ") + it.pack.number
            Copy(Place.InPack(it.packCardId), "$pack, ${it.boxName}", it.foil)
        } + loose.filter { it.quantity > 0 }.map { Copy(Place.Collection, "Collection", it.foil) } +
            dao.observeDecksForCard(cardId).first().map { Copy(Place.InDeck(it.deckId), it.name, it.foil) }
    }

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
    fun observeOwned(cardId: String) = dao.observeOwned(cardId)

    /** Returns how many are owned now, foil and normal together. */
    suspend fun changeCollection(cardId: String, foil: Boolean, delta: Int): Int = db.withTransaction {
        val owned = dao.observeOwned(cardId).first()
        val quantity = ((owned.find { it.foil == foil }?.quantity ?: 0) + delta).coerceAtLeast(0)
        if (quantity == 0) dao.deleteCollection(cardId, foil)
        else dao.upsertCollection(CollectionEntry(cardId, foil, quantity))
        quantity + owned.filter { it.foil != foil }.sumOf { it.quantity }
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

    /** Returns how many are in the deck now, foil and normal together. */
    suspend fun changeDeck(deckId: Long, cardId: String, foil: Boolean, delta: Int): Int = db.withTransaction {
        val copies = dao.getDeckCards(deckId, cardId)
        val current = copies.find { it.foil == foil } ?: DeckCard(deckId, cardId, foil, 0)
        val quantity = (current.quantity + delta).coerceAtLeast(0)
        if (quantity == 0) dao.deleteDeckCard(deckId, cardId, foil)
        else dao.upsertDeckCard(current.copy(quantity = quantity))
        quantity + copies.filter { it.foil != foil }.sumOf { it.quantity }
    }

    suspend fun setDeckFormat(id: Long, format: DeckFormat?) = db.withTransaction {
        dao.setDeckFormat(id, format?.key)
        if (format?.hasCommander != true) dao.clearCommanders(id)
    }

    /** Marks or unmarks a commander. A second one joins the first if they can pair, and replaces it if not. */
    suspend fun toggleCommander(deckId: Long, cardId: String, foil: Boolean) = db.withTransaction {
        val cards = dao.observeDeckCards(deckId).first()
        val chosen = cards.find { it.card.id == cardId && it.foil == foil } ?: return@withTransaction
        val current = cards.filter { it.commander }
        val next = when {
            chosen.commander -> current - chosen
            current.size == 1 && canPair(current[0].card, chosen.card) -> current + chosen
            else -> listOf(chosen)
        }
        dao.clearCommanders(deckId)
        next.forEach { dao.setCommander(deckId, it.card.id, it.foil) }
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
        val fresh = scryfall.byIds(dao.observeDeckCards(deckId).first().map { it.card.id }.distinct())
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
    appendLine("Count,Name,Edition,Collector Number,Foil")
    cards.forEach {
        val name = "\"" + it.card.name.replace("\"", "\"\"") + "\""
        appendLine("${it.quantity},$name,${it.card.setCode.lowercase()},${it.card.collectorNumber},${if (it.foil) "foil" else ""}")
    }
}

fun totalCount(cards: List<CardWithQuantity>) = cards.sumOf { it.quantity }
fun totalEur(cards: List<CardWithQuantity>) = cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
