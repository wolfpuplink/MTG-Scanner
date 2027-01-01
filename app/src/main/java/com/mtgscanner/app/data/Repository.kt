package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.SideCardItem
import com.mtgscanner.app.data.db.SideCard
import com.mtgscanner.app.data.db.DeckNote
import com.mtgscanner.app.data.db.DeckChange
import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.db.CardLabel
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.SyncStore
import androidx.room.InvalidationTracker
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import com.mtgscanner.app.data.db.PlayerProfile
import com.mtgscanner.app.data.db.FilledSlot
import com.mtgscanner.app.data.db.PlayedGame
import kotlinx.coroutines.flow.combine
import com.mtgscanner.app.data.db.CardTags
import okio.GzipSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import androidx.room.withTransaction
import com.mtgscanner.app.data.db.BoosterBox
import com.mtgscanner.app.data.db.CardSet
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.CollectionEntry
import com.mtgscanner.app.data.db.Deck
import com.mtgscanner.app.data.db.DeckCard
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.db.Filing
import com.mtgscanner.app.data.db.Folder
import com.mtgscanner.app.data.db.FolderCard
import com.mtgscanner.app.data.db.HistoryEntry
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.db.PackCard
import com.mtgscanner.app.data.db.ScanSession
import com.mtgscanner.app.data.db.SessionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    data class InFolder(val folderId: Long) : Place
    /** A scanned card, along with wherever it was put. */
    data class InSession(val sessionCardId: Long) : Place
}

data class Copy(val place: Place, val label: String, val foil: Boolean)

class Repository(private val db: MtgDatabase, val scryfall: ScryfallClient) {

    private val dao = db.dao()
    private val spellbook = SpellbookClient()

    // Cards & history
    fun observeCard(id: String) = dao.observeCard(id)

    /** Stores the card and returns it with Cardmarket's own prices where the price guide has them. */
    suspend fun recordScan(card: Card): Card = db.withTransaction {
        saveCard(card)
        dao.insertHistory(HistoryEntry(cardId = card.id, scannedAt = System.currentTimeMillis()))
        dao.getCard(card.id) ?: card
    }

    private suspend fun saveCard(card: Card) = db.withTransaction {
        dao.upsertCard(card)
        dao.applyPrices(card.id)
    }

    // Account
    val syncStore = SyncStore(db)
    /** Emits whenever something that's saved to the account may have changed. */
    fun syncChanges(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer(Kind.entries.map { it.table }.toTypedArray()) {
            override fun onInvalidated(tables: Set<String>) { trySend(Unit) }
        }
        db.invalidationTracker.addObserver(observer)
        awaitClose { db.invalidationTracker.removeObserver(observer) }
    }.buffer(Channel.CONFLATED).flowOn(Dispatchers.IO)

    private val unknownCards: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Gets the details of cards that came with the account, which only holds their ids. [onLeft] hears how many are left. */
    suspend fun downloadMissingCards(onLeft: (Int) -> Unit) {
        // Asking once is enough for a card that Scryfall doesn't have.
        val missing = dao.cardsWithoutDetails() - unknownCards
        missing.chunked(75).forEachIndexed { i, batch ->
            onLeft(missing.size - i * 75)
            downloadCards(batch)
        }
    }

    private suspend fun downloadCards(ids: List<String>) {
        val cards = scryfall.byIds(ids)
        unknownCards += ids - cards.map { it.id }.toSet()
        db.withTransaction {
            dao.upsertCards(cards)
            cards.forEach { dao.applyPrices(it.id) }
        }
    }

    /** Details of any cards, such as a friend's. Emits what's known so far, until it has everything it can get. */
    fun cardDetails(ids: Collection<String>): Flow<Map<String, Card>> = flow {
        suspend fun known(some: Collection<String>) = some.chunked(500).flatMap { dao.getCards(it) }.associateBy { it.id }
        val found = HashMap(known(ids.toSet()))
        emit(found.toMap())
        (ids.toSet() - found.keys - unknownCards).chunked(75).forEach {
            downloadCards(it)
            found += known(it)
            emit(found.toMap())
        }
    }.flowOn(Dispatchers.IO)

    // Cardmarket prices
    fun observePrice(productId: Int) = dao.observePrice(productId)

    /** Replaces the stored price guide with [file] and reprices every known card. */
    suspend fun importPriceGuide(file: File) {
        withContext(Dispatchers.IO) {
            // Cards saved by older versions of the app don't have a Cardmarket id yet.
            val missing = dao.cardsWithoutCardmarketId()
            val refreshed = if (missing.isEmpty()) emptyList() else runCatchingIo { scryfall.byIds(missing) }.orEmpty()

            refreshed.chunked(BATCH).forEach { dao.upsertCards(it) }
            // Read to the end first, as a download that was cut short mustn't change anything.
            file.source().buffer().use { source -> readPriceGuide(source).forEach { _ -> } }
            file.source().buffer().use { importPrices(readPriceGuide(it)) }
        }
    }

    /**
     * There are over 100,000 prices. Each batch is saved by itself, because nothing else can be saved meanwhile, and a scan
     * would wait for all of them. If it stops halfway, some prices are just older than others.
     */
    internal suspend fun importPrices(prices: Sequence<CardmarketPrice>) {
        val gone = dao.priceIds().toHashSet()
        var count = 0
        prices.chunked(BATCH).forEach { batch ->
            dao.insertPrices(batch)
            batch.forEach { gone -= it.productId }
            count += batch.size
        }
        if (count == 0) throw IOException("Cardmarket's price guide was empty")
        gone.chunked(BATCH_IDS).forEach { dao.deletePrices(it) }
        dao.cardIds().chunked(BATCH_IDS).forEach { dao.applyPrices(it) }
    }

    // Card tags
    val storedTags = dao.observeTags().map { list -> list.associate { it.cardId to it.tags } }
    fun observeTags(cardId: String) = dao.observeTags(cardId)
    /** What any known cards do, such as a friend's. */
    suspend fun tagsOf(cards: Collection<Card>): Map<String, List<CardTag>> = withContext(Dispatchers.Default) {
        val stored = cards.map { it.id }.chunked(500).flatMap { dao.getTags(it) }.associate { it.cardId to it.tags }
        cards.associate { it.id to cardTags(it, stored[it.id]) }
    }

    /** Replaces the stored tags with Scryfall's gzipped [file]. */
    suspend fun importTags(file: File) = withContext(Dispatchers.IO) {
        val tags = GzipSource(file.source()).buffer().use(::readCardTags)
        if (tags.isEmpty()) throw IOException("Scryfall's tag file was empty")
        // Cards saved by older versions of the app can't be matched to their tags yet.
        val refreshed = scryfall.byIds(dao.cardsWithoutOracleId())
        // In batches, so that scans needn't wait for all of it.
        refreshed.chunked(BATCH_IDS).forEach { batch ->
            db.withTransaction {
                dao.upsertCards(batch)
                dao.applyPrices(batch.map { it.id })
            }
        }
        val gone = dao.tagIds() - tags.keys
        tags.entries.chunked(BATCH).forEach { batch -> dao.insertTags(batch.map { CardTags(it.key, it.value) }) }
        gone.chunked(BATCH_IDS).forEach { dao.deleteTags(it) }
    }

    private companion object {
        const val BATCH = 1_000
        /** Older versions of Android allow 999 values in a query. */
        const val BATCH_IDS = 500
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

    suspend fun search(text: String, query: String) = scryfall.search(text, query)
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
            val known = details(oldId, oldFoil)
            replaceOne(place, oldId, oldFoil, newId, newFoil)
            // What was noted about the copy goes with it.
            val left = details(oldId, oldFoil)
            known.forEach { d ->
                val gone = d.quantity - (left.find { it.condition == d.condition && it.language == d.language }?.quantity ?: 0)
                repeat(gone) { adjustDetail(newId, newFoil, d.condition, d.language, 1) }
            }
            trimDetails(newId, newFoil)
            if (oldId != newId && ownedCopies(oldId) == 0) dao.observeLabels().first().filter { it.cardId == oldId }.forEach {
                dao.insertLabel(it.copy(cardId = newId))
                dao.deleteLabel(oldId, it.label)
            }
        }
    }

    /** Turns a scanned card into [version], wherever it has been put. Returns whether it's still there to be changed. */
    suspend fun setScanVersion(sessionCardId: Long, version: Printing): Boolean = db.withTransaction {
        val scanned = dao.getSessionCard(sessionCardId) ?: return@withTransaction false
        saveCard(version.card)
        replaceCopy(Place.InSession(sessionCardId), scanned.cardId, scanned.foil, version.card.id, version.finish(scanned.foil))
        if (scanned.cardId != version.card.id) dao.correctHistory(scanned.cardId, version.card.id)
        true
    }

    private suspend fun replaceOne(place: Place, oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean) {
        db.withTransaction {
            if (place is Place.InSession) {
                val scanned = dao.getSessionCard(place.sessionCardId) ?: return@withTransaction
                val filing = scanned.filing
                // It may have been moved by hand since, in which case it's found through the collection.
                when {
                    filing.deckId != null && dao.getDeckCards(filing.deckId, oldId).any { it.foil == oldFoil } ->
                        replaceAt(Place.InDeck(filing.deckId), oldId, oldFoil, newId, newFoil)
                    filing.folderId != null && dao.getFolderCards(oldId, oldFoil).any { it.folderId == filing.folderId } ->
                        replaceAt(Place.InFolder(filing.folderId), oldId, oldFoil, newId, newFoil)
                    filing.owned -> replaceAt(Place.Collection, oldId, oldFoil, newId, newFoil)
                }
                dao.updateSessionCard(scanned.copy(cardId = newId, foil = newFoil))
            } else {
                replaceAt(place, oldId, oldFoil, newId, newFoil)
                // Keep the scan session in step, so moving it later moves the right card.
                if (place !is Place.InPack) {
                    dao.findSessionCard(
                        oldId, oldFoil, (place as? Place.InFolder)?.folderId, (place as? Place.InDeck)?.deckId,
                    )?.let { dao.updateSessionCard(it.copy(cardId = newId, foil = newFoil)) }
                }
            }
        }
    }

    private suspend fun replaceAt(place: Place, oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean) {
        when (place) {
            is Place.InSession -> Unit
            Place.Collection -> replaceOwned(oldId, oldFoil, newId, newFoil)
            is Place.InFolder -> if (dao.getFolderCards(oldId, oldFoil).any { it.folderId == place.folderId }) {
                adjustFolder(place.folderId, oldId, oldFoil, -1)
                adjustOwned(oldId, oldFoil, -1)
                adjustOwned(newId, newFoil, 1)
                adjustFolder(place.folderId, newId, newFoil, 1)
            }
            is Place.InPack -> if (dao.getPackCard(place.packCardId) != null) {
                dao.setPackCard(place.packCardId, newId, newFoil)
                replaceOwned(oldId, oldFoil, newId, newFoil)
            }
            is Place.InDeck -> if (replaceInDeck(place.deckId, oldId, oldFoil, newId, newFoil)) {
                replaceOwned(oldId, oldFoil, newId, newFoil)
            }
        }
        // If the copy was one that a deck uses, the deck's list has to change with it.
        val inDecks = dao.getDecksHolding(oldId, oldFoil)
        if (place !is Place.InDeck && inDecks.sumOf { it.quantity - it.wanted } > ownedCopies(oldId, oldFoil)) {
            replaceInDeck(inDecks.first { it.quantity > it.wanted }.deckId, oldId, oldFoil, newId, newFoil)
        }
        leaveFolders(oldId, oldFoil)
        leaveFolders(newId, newFoil)
    }

    /** Returns whether it was an owned copy that changed. */
    private suspend fun replaceInDeck(
        deckId: Long, oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean,
    ): Boolean {
        val old = dao.getDeckCards(deckId, oldId).find { it.foil == oldFoil } ?: return false
        val wanted = if (old.quantity == old.wanted) 1 else 0
        adjustDeck(deckId, oldId, oldFoil, -1, ownedFirst = true)
        adjustDeck(deckId, newId, newFoil, 1, wanted)
        if (old.commander && old.quantity == 1) dao.setCommander(deckId, newId, newFoil)
        return wanted == 0
    }

    private suspend fun replaceOwned(oldId: String, oldFoil: Boolean, newId: String, newFoil: Boolean) {
        if (dao.observeOwned(oldId).first().none { it.foil == oldFoil }) return
        val folders = adjustOwned(oldId, oldFoil, -1)
        adjustOwned(newId, newFoil, 1)
        folders.forEach { adjustFolder(it, newId, newFoil, 1) }
    }

    /** Everywhere a copy of the card is kept, scans included. Copies in packs, folders and decks are also owned, so they're only listed once. */
    suspend fun copies(cardId: String): List<Copy> {
        val packs = dao.getPackPlaces(cardId)
        val folders = dao.observeFoldersForCard(cardId).first()
        val decks = dao.observeDecksForCard(cardId).first()
        val loose = dao.observeOwned(cardId).first().map { owned ->
            val elsewhere = packs.count { it.foil == owned.foil } +
                folders.filter { it.foil == owned.foil }.sumOf { it.quantity } +
                decks.filter { it.foil == owned.foil }.sumOf { it.quantity - it.wanted }
            owned.copy(quantity = owned.quantity - elsewhere)
        }
        return packs.map {
            val pack = (if (it.pack.topper) "Box topper " else "Pack ") + it.pack.number
            Copy(Place.InPack(it.packCardId), "$pack, ${it.boxName}", it.foil)
        } + folders.map { Copy(Place.InFolder(it.folderId), it.name, it.foil) } + loose.filter { it.quantity > 0 }.map { Copy(Place.Collection, "Collection", it.foil) } +
            decks.map { Copy(Place.InDeck(it.deckId), it.name, it.foil) } +
            dao.getUnfiled(cardId).map { Copy(Place.InSession(it.id), "Scanned, not put away", it.foil) }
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
        adjustOwned(cardId, foil, delta)
        ownedCopies(cardId)
    }

    private suspend fun ownedCopies(cardId: String) = dao.observeOwned(cardId).first().sumOf { it.quantity }
    private suspend fun ownedCopies(cardId: String, foil: Boolean) =
        dao.observeOwned(cardId).first().find { it.foil == foil }?.quantity ?: 0

    /** Returns the folder of each copy that had to leave one because the card is no longer owned. */
    private suspend fun adjustOwned(cardId: String, foil: Boolean, delta: Int): List<Long> {
        val quantity = (ownedCopies(cardId, foil) + delta).coerceAtLeast(0)
        if (quantity == 0) dao.deleteCollection(cardId, foil)
        else dao.upsertCollection(CollectionEntry(cardId, foil, quantity))
        if (delta < 0) trimDetails(cardId, foil)
        return leaveFolders(cardId, foil)
    }

    // Condition, language and labels
    fun observeDetails(cardId: String) = dao.observeDetails(cardId)
    private suspend fun details(cardId: String, foil: Boolean) = dao.observeDetails(cardId).first().filter { it.foil == foil }

    /** What's noted about each card, by its id. */
    val extras = combine(dao.observeLabels(), dao.observeDetails()) { labels, details ->
        val named = labels.groupBy { it.cardId }
        val copies = details.groupBy { it.cardId }
        (named.keys + copies.keys).associateWith { CardExtras(named[it].orEmpty().map { l -> l.label }, copies[it].orEmpty()) }
    }

    private suspend fun adjustDetail(cardId: String, foil: Boolean, condition: String, language: String, delta: Int) {
        if (condition.isEmpty() && language.isEmpty()) return
        val current = details(cardId, foil).find { it.condition == condition && it.language == language }?.quantity ?: 0
        val quantity = current + delta
        if (quantity <= 0) dao.deleteDetail(cardId, foil, condition, language)
        else dao.upsertDetail(CopyDetail(cardId, foil, condition, language, quantity))
    }

    /** Copies nothing is noted about are the first to go. */
    private suspend fun trimDetails(cardId: String, foil: Boolean) {
        var over = details(cardId, foil).sumOf { it.quantity } - ownedCopies(cardId, foil)
        details(cardId, foil).asReversed().forEach {
            val gone = minOf(over, it.quantity)
            if (gone > 0) adjustDetail(cardId, foil, it.condition, it.language, -gone)
            over -= gone
        }
    }

    /** Puts [new] in place of [old]. Either can be null. Never describes more copies than there are. */
    suspend fun setDetail(old: CopyDetail?, new: CopyDetail?) = db.withTransaction {
        if (old != null) dao.deleteDetail(old.cardId, old.foil, old.condition, old.language)
        if (new != null) {
            val free = ownedCopies(new.cardId, new.foil) - details(new.cardId, new.foil).sumOf { it.quantity }
            val count = minOf(new.quantity, free)
            if (count > 0) adjustDetail(new.cardId, new.foil, new.condition, new.language, count)
        }
    }

    val labels = dao.observeLabels()
    suspend fun setLabel(cardId: String, label: String, on: Boolean) {
        // The line between the parts of a record's key can't be in one of them.
        val clean = label.replace('|', '/').replace('\n', ' ').trim()
        if (clean.isEmpty()) return
        if (on) dao.insertLabel(CardLabel(cardId, clean, System.currentTimeMillis())) else dao.deleteLabel(cardId, clean)
    }

    private suspend fun copiesInDecks(cardId: String, foil: Boolean) = dao.getDecksHolding(cardId, foil).sumOf { it.quantity - it.wanted }

    /** A copy is in one place. Those that a deck uses, or that are gone, leave their folder. Leaves [except] alone. */
    private suspend fun leaveFolders(cardId: String, foil: Boolean, except: Long? = null): List<Long> =
        trimFolders(cardId, foil, (ownedCopies(cardId, foil) - copiesInDecks(cardId, foil)).coerceAtLeast(0), except)

    /** For cards that were filed before decks took their copies along, here or on another device. */
    suspend fun tidyFolders() = db.withTransaction {
        dao.getFiledAndInDecks().forEach { leaveFolders(it.cardId, it.foil) }
        dao.observeDetails().first().map { it.cardId to it.foil }.distinct().forEach { (id, foil) -> trimDetails(id, foil) }
    }

    /** Takes copies out of folders until they hold no more than [room], leaving [except] alone. */
    private suspend fun trimFolders(cardId: String, foil: Boolean, room: Int, except: Long? = null): List<Long> {
        val held = dao.getFolderCards(cardId, foil)
        val copies = held.filter { it.folderId != except }.flatMap { f -> List(f.quantity) { f.folderId } }
        val removed = copies.take((held.sumOf { it.quantity } - room).coerceAtLeast(0))
        removed.forEach { adjustFolder(it, cardId, foil, -1) }
        return removed
    }

    /** Copies of any finish. */
    suspend fun copiesOwned(cardId: String) = ownedCopies(cardId)
    suspend fun copiesInDeck(deckId: Long, cardId: String) = dao.getDeckCards(deckId, cardId).sumOf { it.quantity }
    suspend fun copiesInFolder(folderId: Long, cardId: String) =
        dao.observeFoldersForCard(cardId).first().filter { it.folderId == folderId }.sumOf { it.quantity }

    // Folders
    val folders = dao.observeFolders()
    /** Copies in the collection that are in no folder and no deck. */
    val unsorted = dao.observeUnsorted().map { list -> list.filter { it.quantity > 0 } }
    val inDecks = dao.observeInDecks().map { list -> list.filter { it.quantity > 0 } }
    fun observeFolder(id: Long) = dao.observeFolder(id)
    fun observeFolderCards(id: Long) = dao.observeFolderCards(id)
    fun observeFoldersForCard(cardId: String) = dao.observeFoldersForCard(cardId)

    suspend fun createFolder(name: String): Long =
        dao.insertFolder(Folder(name = name.trim().ifEmpty { "New folder" }, createdAt = System.currentTimeMillis()))

    suspend fun renameFolder(id: Long, name: String) = dao.renameFolder(id, name.trim())
    /** The cards stay in the collection. */
    suspend fun deleteFolder(id: Long) = dao.deleteFolder(id)

    private suspend fun adjustFolder(folderId: Long, cardId: String, foil: Boolean, delta: Int) {
        val current = dao.getFolderCards(cardId, foil).find { it.folderId == folderId }?.quantity ?: 0
        val quantity = (current + delta).coerceAtLeast(0)
        if (quantity == 0) dao.deleteFolderCard(folderId, cardId, foil)
        else dao.upsertFolderCard(FolderCard(folderId, cardId, foil, quantity))
    }

    /** Uses unsorted copies, then adds new ones to the collection. Removed copies stay in it. */
    suspend fun changeFolder(folderId: Long, cardId: String, foil: Boolean, delta: Int) = db.withTransaction {
        adjustFolder(folderId, cardId, foil, delta)
        val missing = dao.getFolderCards(cardId, foil).sumOf { it.quantity } + copiesInDecks(cardId, foil) - ownedCopies(cardId, foil)
        if (missing > 0 && delta > 0) adjustOwned(cardId, foil, missing)
    }

    /** Puts copies in the box [to], or among the unsorted. They come out of the box [from], or else from wherever they are, decks aside. */
    suspend fun moveCards(cards: List<CardWithQuantity>, from: Long?, to: Long?) = db.withTransaction {
        cards.forEach {
            val id = it.card.id
            if (from != null) adjustFolder(from, id, it.foil, -it.quantity)
            if (to == null) return@forEach
            val there = dao.getFolderCards(id, it.foil).find { f -> f.folderId == to }?.quantity ?: 0
            val free = ownedCopies(id, it.foil) - copiesInDecks(id, it.foil)
            adjustFolder(to, id, it.foil, minOf(it.quantity, free - there).coerceAtLeast(0))
            leaveFolders(id, it.foil, except = to)
        }
    }

    /** Takes copies out of the collection, and first out of the box [from]. Copies that decks use stay. */
    suspend fun deleteCards(cards: List<CardWithQuantity>, from: Long?) = db.withTransaction {
        cards.forEach {
            if (from != null) adjustFolder(from, it.card.id, it.foil, -it.quantity)
            val free = ownedCopies(it.card.id, it.foil) - copiesInDecks(it.card.id, it.foil)
            adjustOwned(it.card.id, it.foil, -minOf(it.quantity, free).coerceAtLeast(0))
        }
    }

    /** Files unsorted copies. */
    suspend fun addToFolder(folderId: Long, cards: List<CardWithQuantity>) = db.withTransaction {
        cards.forEach { changeFolder(folderId, it.card.id, it.foil, it.quantity) }
    }

    // Sets
    val sets = dao.observeSets()
    fun observeSet(code: String) = dao.observeSet(code)
    fun observeSetCards(code: String) = dao.observeSetCards(code)

    /** Downloads a set's card list. Returns false if Scryfall has none. */
    suspend fun downloadSet(code: String): Boolean {
        val list = scryfall.setCards(code)
        if (list.isEmpty()) return false
        db.withTransaction {
            dao.upsertCards(list.map { it.card })
            dao.applyPrices()
            dao.upsertSet(
                CardSet(
                    code = code,
                    released = list.minOf { it.released },
                    cards = list.distinctBy { it.card.name }.size,
                    versions = list.size,
                    fetchedAt = System.currentTimeMillis(),
                )
            )
        }
        return true
    }

    // Scan sessions
    val sessions = dao.observeSessions()
    fun observeSessionCards(id: Long) = dao.observeSessionCards(id)

    /** Adds a scan to the open session, starting one if need be, and puts the card where [filing] says. */
    suspend fun addToSession(card: Card, filing: Filing): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val open = sessions.first().firstOrNull()?.takeIf { it.isOpen(now) }?.session?.id
        val session = open ?: dao.insertSession(ScanSession(startedAt = now))
        val filled = refile(card.id, card.foilOnly, Filing(), filing)
        dao.insertSessionCard(
            SessionCard(
                sessionId = session, cardId = card.id, foil = card.foilOnly, scannedAt = now, filing = filing, filled = filled,
            )
        )
    }

    /** Takes a scan back, from the session and from wherever it was put. */
    suspend fun removeFromSession(sessionCardId: Long) = db.withTransaction {
        dao.getSessionCard(sessionCardId)?.let {
            refile(it.cardId, it.foil, it.filing, Filing(), it.filled)
            dao.deleteSessionCard(sessionCardId)
        }
    }

    suspend fun moveSessionCards(ids: Collection<Long>, to: Filing) = db.withTransaction {
        ids.mapNotNull { dao.getSessionCard(it) }.forEach {
            val filled = refile(it.cardId, it.foil, it.filing, to, it.filled)
            dao.updateSessionCard(it.copy(filing = to, filled = filled))
        }
    }

    suspend fun finishSession(id: Long) = dao.finishSession(id)
    /** Forgets the session. Cards already put somewhere stay there. */
    suspend fun deleteSession(id: Long) = dao.deleteSession(id)

    /**
     * Moves one copy, touching only the places that change. [filled] is the missing card it stood in for where it was.
     * Returns the one it stands in for now.
     */
    private suspend fun refile(cardId: String, foil: Boolean, from: Filing, to: Filing, filled: FilledSlot? = null): FilledSlot? {
        if (from.folderId != to.folderId) from.folderId?.let { adjustFolder(it, cardId, foil, -1) }
        if (from.deckId != to.deckId) from.deckId?.let { takeFromDeck(it, cardId, foil, filled) }
        if (from.owned != to.owned) adjustOwned(cardId, foil, if (to.owned) 1 else -1)
        if (from.folderId != to.folderId) to.folderId?.let {
            adjustFolder(it, cardId, foil, 1)
            // The copy may have been put in another folder by hand since.
            leaveFolders(cardId, foil, except = it)
        }
        if (from.deckId == to.deckId) return filled
        return to.deckId?.let { putInDeck(it, cardId, foil) }.also { leaveFolders(cardId, foil) }
    }

    // Decks
    val decks = dao.observeDecks()
    fun observeDeck(id: Long) = dao.observeDeck(id)
    fun observeDeckCards(deckId: Long) = dao.observeDeckCards(deckId)
    fun observeDecksForCard(cardId: String) = dao.observeDecksForCard(cardId)

    suspend fun createDeck(name: String): Long =
        dao.insertDeck(Deck(name = name.trim().ifEmpty { "New deck" }, createdAt = System.currentTimeMillis()))

    suspend fun renameDeck(id: Long, name: String) = dao.renameDeck(id, name.trim())
    suspend fun setDeckTags(id: Long, tags: List<String>) =
        dao.setDeckTags(id, tags.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() })
    suspend fun deleteDeck(id: Long) = dao.deleteDeck(id)

    /** Whether friends the user shares decks with see this one. */
    suspend fun setDeckHidden(id: Long, hidden: Boolean) = db.withTransaction {
        val tags = dao.observeDeck(id).first()?.tags?.minus(HIDDEN_DECK) ?: return@withTransaction
        // After the other mark, which comes first.
        setDeckTags(id, if (hidden) (tags.filter { it == TEST_DECK } + HIDDEN_DECK + tags) else tags)
    }

    /**
     * Uses copies that aren't in a deck yet, then adds new ones to the collection. Removed copies stay in it.
     * Returns how many are in the deck now, foil and normal together.
     */
    suspend fun changeDeck(deckId: Long, cardId: String, foil: Boolean, delta: Int): Int = db.withTransaction {
        // A test deck only lists what it would need.
        if (delta > 0 && isTest(deckId)) return@withTransaction adjustDeck(deckId, cardId, foil, delta, wanted = delta)
        val inDeck = adjustDeck(deckId, cardId, foil, delta)
        val missing = copiesInDecks(cardId, foil) - ownedCopies(cardId, foil)
        // Never more than were just added, in case some were taken out of the collection on purpose.
        val bought = minOf(missing, delta)
        if (bought > 0) adjustOwned(cardId, foil, bought)
        leaveFolders(cardId, foil)
        inDeck
    }

    private suspend fun isTest(deckId: Long) = TEST_DECK in dao.observeDeck(deckId).first()?.tags.orEmpty()

    /** Puts a card that was looked up in a deck. Unless it's [owned], it's listed as missing. */
    suspend fun addToDeck(deckId: Long, card: Card, foil: Boolean, owned: Boolean, commander: Boolean) {
        saveCard(card)
        db.withTransaction {
            if (owned) changeDeck(deckId, card.id, foil, 1) else adjustDeck(deckId, card.id, foil, 1, wanted = 1)
            if (commander && dao.getDeckCards(deckId, card.id).none { it.commander }) toggleCommander(deckId, card.id, foil)
        }
    }

    /** Adds a new copy of a card that was looked up to the collection, in the box [folderId] if there is one. */
    suspend fun addNew(card: Card, foil: Boolean, folderId: Long?) {
        saveCard(card)
        db.withTransaction {
            adjustOwned(card.id, foil, 1)
            if (folderId != null) adjustFolder(folderId, card.id, foil, 1)
        }
    }

    suspend fun takeBackNew(cardId: String, foil: Boolean, folderId: Long?) = db.withTransaction {
        if (folderId != null) adjustFolder(folderId, cardId, foil, -1)
        adjustOwned(cardId, foil, -1)
    }

    suspend fun createTestDeck(name: String): Long = db.withTransaction { createDeck(name).also { dao.setDeckTags(it, listOf(TEST_DECK)) } }

    /** Copies a deck to a test deck, to try changes on. The deck it's from stays as it is. */
    suspend fun copyToTestDeck(deckId: Long): Long? = db.withTransaction {
        val deck = dao.observeDeck(deckId).first() ?: return@withTransaction null
        val copy = createTestDeck("${deck.name} (test)")
        dao.setDeckFormat(copy, deck.format)
        dao.setDeckTags(copy, listOf(TEST_DECK) + (deck.tags - TEST_DECK))
        dao.observeDeckCards(deckId).first().forEach {
            dao.upsertDeckCard(DeckCard(copy, it.card.id, it.foil, it.quantity, it.commander, wanted = it.quantity))
        }
        dao.observeSideCards(deckId).first().forEach { dao.upsertSideCard(SideCard(copy, it.card.id, it.board, it.quantity)) }
        copy
    }

    /** Turns a test deck into a real one, or back. A real one takes the spare copies there are, of any version, and misses the rest. */
    suspend fun setTestDeck(deckId: Long, test: Boolean) = db.withTransaction {
        val tags = dao.observeDeck(deckId).first()?.tags ?: return@withTransaction
        dao.setDeckTags(deckId, if (test) listOf(TEST_DECK) + (tags - TEST_DECK) else tags - TEST_DECK)
        dao.observeDeckCards(deckId).first().forEach {
            if (test) adjustDeck(deckId, it.card.id, it.foil, 0, wanted = it.quantity - it.wanted)
            else fillWanted(deckId, it.card.id, it.foil, buy = false)
        }
    }

    /**
     * [wanted] is how many added copies aren't owned. Taking a copy out takes a wanted one if there is one,
     * unless it's [ownedFirst]. Returns how many are in the deck, any finish.
     */
    private suspend fun adjustDeck(
        deckId: Long, cardId: String, foil: Boolean, delta: Int, wanted: Int = 0, ownedFirst: Boolean = false,
    ): Int {
        dao.setBracket(deckId, null, null)
        val copies = dao.getDeckCards(deckId, cardId)
        val current = copies.find { it.foil == foil } ?: DeckCard(deckId, cardId, foil, 0)
        val quantity = (current.quantity + delta).coerceAtLeast(0)
        logChange(deckId, cardId, foil, quantity - current.quantity, current.commander && quantity == 0)
        if (quantity == 0) dao.deleteDeckCard(deckId, cardId, foil)
        else dao.upsertDeckCard(
            current.copy(
                quantity = quantity,
                wanted = (current.wanted + if (delta < 0 && !ownedFirst) delta else wanted).coerceIn(0, quantity),
            )
        )
        return quantity + copies.filter { it.foil != foil }.sumOf { it.quantity }
    }

    // Deck history
    fun observeChanges(deckId: Long) = dao.observeChanges(deckId)

    /** Adds to what was just done with the same card, so trying something out and taking it back leaves nothing. */
    private suspend fun logChange(deckId: Long, cardId: String, foil: Boolean, delta: Int, commander: Boolean) {
        if (delta == 0) return
        val now = System.currentTimeMillis()
        val recent = dao.findChange(deckId, cardId, foil, now - CHANGE_GAP_MS)
        when {
            recent == null -> {
                dao.upsertChange(DeckChange(deckId = deckId, cardId = cardId, foil = foil, delta = delta, commander = commander, at = now))
                dao.trimChanges(deckId, MAX_CHANGES)
            }
            recent.delta + delta == 0 -> dao.deleteChange(recent.id)
            else -> dao.upsertChange(recent.copy(delta = recent.delta + delta, commander = recent.commander || commander))
        }
    }

    /**
     * Undoes every change from [since] on. Cards that come back use spare copies, and are missing if there are none.
     * What it does is a change too, so it can be undone the same way.
     */
    suspend fun goBack(deckId: Long, since: Long) = db.withTransaction {
        val undo = netChanges(dao.observeChanges(deckId).first().filter { it.at >= since })
        undo.filter { it.delta > 0 }.forEach { change ->
            var left = change.delta
            dao.observeDeckCards(deckId).first().filter { it.card.name == change.card.name }
                .sortedByDescending { it.card.id == change.card.id && it.foil == change.foil }.forEach {
                    val gone = minOf(left, it.quantity)
                    if (gone > 0) adjustDeck(deckId, it.card.id, it.foil, -gone)
                    left -= gone
                }
        }
        undo.filter { it.delta < 0 }.forEach { listInDeck(deckId, it.card.id, it.foil, -it.delta) }
        val format = DeckFormat.of(dao.observeDeck(deckId).first()?.format)
        undo.filter { it.delta < 0 && it.commander }.forEach { change ->
            val cards = dao.observeDeckCards(deckId).first()
            val leaders = cards.filter { it.commander }.map { it.card }
            val card = cards.find { it.card.name == change.card.name } ?: return@forEach
            if (format != null && card.card.canBeCommander(format) && (leaders.isEmpty() || canJoin(leaders, card.card))) {
                dao.setCommander(deckId, card.card.id, card.foil)
            }
        }
    }

    /** Puts cards in a deck without saying they're owned: spare copies if there are any, and the rest are missing. */
    private suspend fun listInDeck(deckId: Long, cardId: String, foil: Boolean, count: Int) {
        adjustDeck(deckId, cardId, foil, count, wanted = count)
        if (!isTest(deckId)) fillWanted(deckId, cardId, foil, buy = false)
    }

    // Beside decks
    fun observeSideCards(deckId: Long) = dao.observeSideCards(deckId)

    suspend fun changeSide(deckId: Long, cardId: String, board: Board, delta: Int) = db.withTransaction {
        val now = dao.observeSideCards(deckId).first().find { it.card.id == cardId && it.board == board }?.quantity ?: 0
        val quantity = now + delta
        if (quantity <= 0) dao.deleteSideCard(deckId, cardId, board) else dao.upsertSideCard(SideCard(deckId, cardId, board, quantity))
    }

    suspend fun addBeside(deckId: Long, card: Card, board: Board) {
        saveCard(card)
        changeSide(deckId, card.id, board, 1)
    }

    /** Moves one copy from the deck to beside it. */
    suspend fun setAside(deckId: Long, cardId: String, foil: Boolean, board: Board) = db.withTransaction {
        if (dao.getDeckCards(deckId, cardId).none { it.foil == foil }) return@withTransaction
        changeDeck(deckId, cardId, foil, -1)
        changeSide(deckId, cardId, board, 1)
    }

    /** Moves one copy into the deck, a spare one if there is any. */
    suspend fun bringIn(deckId: Long, cardId: String, board: Board) = db.withTransaction {
        val card = dao.getCard(cardId)
        if (card == null || dao.observeSideCards(deckId).first().none { it.card.id == cardId && it.board == board }) return@withTransaction
        changeSide(deckId, cardId, board, -1)
        listInDeck(deckId, cardId, card.foilOnly, 1)
    }

    fun observeNote(deckId: Long) = dao.observeNote(deckId)
    suspend fun setNote(deckId: Long, text: String) {
        if (text.isBlank()) dao.deleteNote(deckId) else dao.upsertNote(DeckNote(deckId, text.trim().take(MAX_NOTE)))
    }

    /** What the deck's cards can make, and which of them do. Throws if something can't be downloaded. */
    suspend fun deckTokens(deckId: Long): List<DeckToken> {
        suspend fun cards() = dao.observeDeckCards(deckId).first().map { it.card }
        cards().filter { it.tokens == null }.map { it.id }.distinct().let { if (it.isNotEmpty()) downloadCards(it) }
        val makers = cards()
        val ids = makers.flatMap { it.tokens.orEmpty().split(",") }.filter { it.isNotEmpty() }.distinct()
        suspend fun known() = ids.chunked(500).flatMap { dao.getCards(it) }.associateBy { it.id }
        (ids - known().keys - unknownCards).let { if (it.isNotEmpty()) downloadCards(it) }
        val tokens = known()
        // Other versions of a token have other ids.
        return makers.flatMap { maker -> maker.tokens.orEmpty().split(",").mapNotNull { tokens[it] }.map { it to maker.name } }
            .groupBy { (token) -> token.oracleId ?: token.name }
            .map { (_, same) -> DeckToken(same.first().first, same.map { it.second }.distinct().sorted()) }.sortedBy { it.card.name }
    }

    /** Takes an owned copy out, listing the card it [filled] in for as missing again. */
    private suspend fun takeFromDeck(deckId: Long, cardId: String, foil: Boolean, filled: FilledSlot?) {
        if (isTest(deckId)) {
            // Nothing was really in it, so what was listed anyway stays listed.
            if (filled == null) adjustDeck(deckId, cardId, foil, -1)
            return
        }
        val copy = dao.getDeckCards(deckId, cardId).find { it.foil == foil && it.quantity > it.wanted } ?: return
        adjustDeck(deckId, cardId, foil, -1, ownedFirst = true)
        if (filled == null) return
        adjustDeck(deckId, filled.cardId, filled.foil, 1, wanted = 1)
        if (copy.commander && copy.quantity == 1) dao.setCommander(deckId, filled.cardId, filled.foil)
    }

    /** Adds an owned copy, in place of a wanted one of the same card if the deck lists any, which it returns. */
    private suspend fun putInDeck(deckId: Long, cardId: String, foil: Boolean): FilledSlot? {
        val name = dao.getCard(cardId)?.name
        val slot = dao.observeDeckCards(deckId).first().filter { it.wanted > 0 && it.card.name == name }
            .maxByOrNull { it.card.id == cardId && it.foil == foil }
        if (isTest(deckId)) {
            // Only lists the card, unless it's one that was listed already and has now been got.
            val listed = dao.observeDeckCards(deckId).first().filter { it.card.name == name }.sumOf { it.wanted }
            if (slot != null && (spareCounts.first()[name] ?: 0) <= listed) return FilledSlot(slot.card.id, slot.foil)
            adjustDeck(deckId, cardId, foil, 1, wanted = 1)
            return null
        }
        if (slot == null) adjustDeck(deckId, cardId, foil, 1) else fillSlot(deckId, slot, cardId, foil)
        return slot?.let { FilledSlot(it.card.id, it.foil) }
    }

    private suspend fun fillSlot(deckId: Long, slot: DeckCardItem, cardId: String, foil: Boolean) {
        adjustDeck(deckId, slot.card.id, slot.foil, -1)
        adjustDeck(deckId, cardId, foil, 1)
        if (slot.commander) dao.setCommander(deckId, cardId, foil)
    }

    /** Marks the wanted copies of a card as got: from spare copies of any version first, then as new ones. */
    suspend fun gotCard(deckId: Long, cardId: String, foil: Boolean) = db.withTransaction { fillWanted(deckId, cardId, foil, buy = true) }

    private suspend fun fillWanted(deckId: Long, cardId: String, foil: Boolean, buy: Boolean) {
        val item = dao.observeDeckCards(deckId).first().find { it.card.id == cardId && it.foil == foil } ?: return
        repeat(item.wanted) {
            val spare = spareCopies(collection.first(), dao.getAllDeckCards()).filter { it.card.name == item.card.name }
                .maxByOrNull { it.card.id == cardId && it.foil == foil }
            if (spare == null && !buy) return
            if (spare == null) adjustOwned(cardId, foil, 1)
            fillSlot(deckId, item, spare?.card?.id ?: cardId, spare?.foil ?: foil)
            leaveFolders(spare?.card?.id ?: cardId, spare?.foil ?: foil)
        }
    }

    /** Uses the spare copies there are for a card a deck is missing. */
    suspend fun useSpares(deckId: Long, cardId: String, foil: Boolean) = db.withTransaction { fillWanted(deckId, cardId, foil, buy = false) }

    /**
     * Adds bought cards to the collection, and to the real decks that need them. A test deck's stay unsorted.
     * Returns what was added, as a deck may have changed by then.
     */
    suspend fun buy(cards: List<DeckNeed>): List<DeckNeed> = db.withTransaction {
        cards.mapNotNull { need ->
            val test = isTest(need.deckId)
            val slot = dao.observeDeckCards(need.deckId).first().find { it.card.id == need.card.id && it.foil == need.foil }
            val count = minOf(need.count, slot?.wanted ?: 0)
            repeat(count) {
                adjustOwned(need.card.id, need.foil, 1)
                if (!test && slot != null) fillSlot(need.deckId, slot, need.card.id, need.foil)
            }
            need.copy(count = count, test = test).takeIf { count > 0 }
        }
    }

    suspend fun undoBuy(cards: List<DeckNeed>) = db.withTransaction {
        cards.forEach { need ->
            repeat(need.count) {
                if (!need.test) takeFromDeck(need.deckId, need.card.id, need.foil, FilledSlot(need.card.id, need.foil))
                adjustOwned(need.card.id, need.foil, -1)
            }
        }
    }

    /** What every deck still lacks, real decks first. */
    val deckNeeds = combine(dao.observeDecks(), dao.observeAllDeckCards(), dao.observeKeptCards()) { decks, cards, known -> deckNeeds(decks, cards, known) }

    /** How many copies no deck uses, by card name. */
    val spareCounts = combine(collection, dao.observeAllDeckCards()) { owned, decks ->
        spareCopies(owned, decks).groupBy { it.card.name }.mapValues { (_, copies) -> totalCount(copies) }
    }
    val keptCards = dao.observeKeptCards()

    /** Matches a pasted decklist to real cards. */
    suspend fun readDeckList(text: String): DeckImport {
        val parsed = parseDeckText(text)
        val (all, notFound, corrected) = matchCards(parsed.lines)
        val (cards, beside) = all.partition { it.board == null }
        return DeckImport(
            cards = cards,
            notFound = notFound,
            corrected = corrected,
            leftOut = parsed.leftOut,
            plan = planImport(cards, spareCopies(collection.first(), dao.getAllDeckCards())),
            beside = beside,
        )
    }

    /** Matches a list of cards the user owns to real ones. */
    suspend fun readCollection(text: String): CollectionImport {
        val found = matchCards(parseCollectionText(text))
        val together = found.cards.groupBy { listOf(it.card.id, it.foil || it.card.foilOnly, it.condition, it.language) }.values.map { same ->
            same.first().run { copy(quantity = same.sumOf { it.quantity }, foil = foil || card.foilOnly, commander = false, board = null) }
        }
        return found.copy(cards = together.sortedBy { it.card.name })
    }

    /** Adds copies to the collection, on top of those already in it. They go in the folder, or stay unsorted without one. */
    suspend fun importCollection(cards: List<ImportCard>, folderId: Long?) = db.withTransaction {
        cards.map { it.card }.distinctBy { it.id }.chunked(500).forEach { dao.upsertCards(it) }
        dao.applyPrices()
        cards.forEach {
            adjustOwned(it.card.id, it.foil, it.quantity)
            adjustDetail(it.card.id, it.foil, it.condition, it.language, it.quantity)
            if (folderId != null) adjustFolder(folderId, it.card.id, it.foil, it.quantity)
        }
    }

    private suspend fun matchCards(lines: List<DeckLine>): CollectionImport {
        val byId = scryfall.byIds(lines.mapNotNull { it.scryfallId }.distinct()).associateBy { it.id }
        val exact = scryfall.byNumbers(
            lines.filter { it.scryfallId !in byId }.mapNotNull { line -> line.number?.let { n -> line.setCode?.let { it to n } } }.distinct()
        ).associateBy { it.setCode.lowercase() to it.collectorNumber.lowercase() }
        fun listed(line: DeckLine) = byId[line.scryfallId] ?: exact[line.setCode?.lowercase() to line.number?.lowercase()]
            ?.takeIf { nameKey(it.name) == nameKey(line.name) }

        // Versions Scryfall doesn't know, or that don't fit the name, are looked up by name alone.
        val names = lines.filter { listed(it) == null }.map { frontName(it.name) }.distinctBy(::nameKey)
        val byName = scryfall.byNames(names).associateByTo(HashMap()) { nameKey(it.name) }
        val corrected = mutableListOf<Pair<String, String>>()
        names.filter { nameKey(it) !in byName }.take(MAX_GUESSES).forEach { name ->
            scryfall.named(name)?.let { byName[nameKey(name)] = it; corrected += name to it.name }
        }
        // Scryfall's pick can be an online-only version, or one that isn't out yet and has no price.
        byName.filterValues { it.digitalOnly || (it.eurValue(false) ?: it.eurValue(true)) == null }.forEach { (key, card) ->
            scryfall.mostPlayed("!\"${card.name}\" game:paper eur>0").firstOrNull()?.let { byName[key] = it }
        }

        val found = lines.map { it to (listed(it) ?: byName[nameKey(it.name)]) }
        val cards = found.mapNotNull { (line, card) -> card?.let { ImportCard(it, line.quantity, line.foil, line.commander, line.board, line.condition, line.language) } }
        return CollectionImport(cards, found.filter { it.second == null }.map { it.first.name }.distinct(), corrected)
    }

    /** Creates a deck from a list. Cards that aren't owned are marked as wanted unless [owns] says otherwise. */
    suspend fun importDeck(
        name: String, format: DeckFormat?, cards: List<ImportCard>, test: Boolean = false, beside: List<ImportCard> = emptyList(), owns: (PlannedCard) -> Boolean,
    ): Long =
        db.withTransaction {
            val deckId = createDeck(name)
            dao.setDeckFormat(deckId, format?.key)
            if (test) dao.setDeckTags(deckId, listOf(TEST_DECK))
            val plan = planImport(cards, if (test) emptyList() else spareCopies(collection.first(), dao.getAllDeckCards()))
            dao.upsertCards(plan.filter { it.wanted > 0 }.map { it.card })
            dao.applyPrices()
            var commanders = 0
            plan.forEach {
                val got = !test && it.wanted > 0 && owns(it)
                if (got) adjustOwned(it.card.id, it.foil, it.wanted)
                dao.upsertDeckCard(
                    DeckCard(
                        deckId, it.card.id, it.foil, it.quantity,
                        commander = it.commander && format?.hasCommander == true && commanders++ < MAX_COMMANDERS,
                        wanted = if (got) 0 else it.wanted,
                    )
                )
                leaveFolders(it.card.id, it.foil)
            }
            beside.map { it.card }.distinctBy { it.id }.forEach { saveCard(it) }
            beside.forEach { changeSide(deckId, it.card.id, it.board ?: Board.MAYBE, it.quantity) }
            deckId
        }

    // Results
    fun observeResults(deckId: Long) = dao.observeResults(deckId)
    val gameHistory: Flow<List<HistoryGame>> = combine(dao.observePastGames(), dao.observeGamesWithOthers(), ::gameHistory).flowOn(Dispatchers.Default)
    suspend fun keepGame(over: FinishedGame, me: Int?) = dao.insertPastGame(PastGame.of(over, me))
    /** Along with the results it gave. */
    suspend fun deleteGame(at: Long) = db.withTransaction {
        dao.deletePastGame(at)
        dao.deleteResultsBetween(at - SAME_GAME_MS, at + SAME_GAME_MS)
    }
    suspend fun addResults(outcomes: List<GameOutcome>, now: Long = System.currentTimeMillis()) = db.withTransaction {
        outcomes.forEach {
            // Either can be deleted while the game is still going.
            val deck = it.deckId?.let { id -> observeDeck(id).first() }
            val player = players.first().find { p -> p.id == it.playerId }
            if (deck != null || player != null) dao.insertResult(
                PlayedGame(
                    deckId = deck?.id, playerId = player?.id, deckName = deck?.name ?: it.deckName,
                    playedAt = now, result = it.result, opponents = it.opponents,
                )
            )
        }
    }

    /** A game counted on a friend's phone. It's for the deck that was played, and for the saved player called [playerName]. */
    suspend fun addFriendResult(id: String, deckId: String?, playerName: String, result: GameResult, opponents: String, playedAt: Long) =
        db.withTransaction {
            val deck = deckId?.let { syncStore.localId(Kind.DECK, it) }?.let { observeDeck(it).first() }
            val player = players.first().find { it.name.equals(playerName, ignoreCase = true) }
            if (deck != null || player != null) syncStore.addOnce(Kind.GAME, id) {
                dao.insertResult(
                    PlayedGame(
                        deckId = deck?.id, playerId = player?.id, deckName = deck?.name,
                        playedAt = playedAt, result = result, opponents = opponents,
                    )
                )
            }
        }
    suspend fun deleteResult(id: Long) = dao.deleteResult(id)

    // Players
    val players = dao.observePlayers()
    fun observePlayerGames(id: Long) = dao.observePlayerGames(id)
    suspend fun createPlayer(name: String, colour: Int): Long =
        dao.insertPlayer(PlayerProfile(name = name.trim(), colour = colour, createdAt = System.currentTimeMillis()))
    suspend fun updatePlayer(id: Long, name: String, colour: Int) = dao.updatePlayer(id, name.trim(), colour)
    /** Decks keep the results of games this player played with them. */
    suspend fun deletePlayer(id: Long) = dao.deletePlayer(id)

    suspend fun setDeckFormat(id: Long, format: DeckFormat?) = db.withTransaction {
        dao.setDeckFormat(id, format?.key)
        dao.setBracket(id, null, null)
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
        dao.setBracket(deckId, null, null)
        dao.clearCommanders(deckId)
        next.forEach { dao.setCommander(deckId, it.card.id, it.foil) }
    }

    suspend fun checkDeck(deckId: Long): DeckCheck {
        val format = DeckFormat.of(dao.observeDeck(deckId).first()?.format) ?: DeckFormat.COMMANDER
        val cards = refreshDeck(deckId)
        val isCommander = format == DeckFormat.COMMANDER
        val report = if (isCommander) runCatchingIo { spellbook.check(cards) } else null
        val bracket = if (isCommander) estimateBracket(cards, report) else null
        if (bracket != null && report != null) saveBracket(deckId, cards, bracket)
        val tags = if (dao.hasTags()) tagsOf(cards.map { it.card }) else null
        return DeckCheck(
            format = format,
            cards = cards,
            problems = deckProblems(format, cards, sideboard(dao.observeSideCards(deckId).first())),
            stats = deckStats(cards),
            bracket = bracket,
            spellbook = report,
            scores = deckScores(format, cards, tags, bracket, report),
            tagsKnown = tags != null,
        )
    }

    /** Works out a Commander deck's bracket for its badge. Leaves it unknown if Commander Spellbook can't be reached. */
    suspend fun updateBracket(deckId: Long) {
        if (DeckFormat.of(dao.observeDeck(deckId).first()?.format) != DeckFormat.COMMANDER) return
        var cards = dao.observeDeckCards(deckId).first()
        if (cards.isEmpty()) return
        // Cards saved by early versions of the app don't say whether they're Game Changers.
        if (cards.any { it.card.legalities == null }) cards = refreshDeck(deckId)
        saveBracket(deckId, cards, estimateBracket(cards, spellbook.check(cards)))
    }

    private suspend fun saveBracket(deckId: Long, checked: List<DeckCardItem>, estimate: BracketEstimate) = db.withTransaction {
        fun contents(cards: List<DeckCardItem>) = cards.map { Triple(it.card.id, it.quantity, it.commander) }.toSet()
        // The deck may have changed while it was being checked.
        if (contents(dao.observeDeckCards(deckId).first()) == contents(checked)) {
            dao.setBracket(deckId, estimate.bracket.number, System.currentTimeMillis())
        }
    }

    // Suggestions

    /** Which roles cards fill, by name. Kept while the app runs, as it hardly ever changes. */
    private val knownRoles = mutableMapOf<String, Set<Role>>()

    private suspend fun countRoles(cards: List<DeckCardItem>): List<RoleCount> {
        val spells = cards.filter { it.card.mainType != "Land" }
        val unknown = spells.map { it.card.name }.distinct().filter { it !in knownRoles }
        val found = unknown.associateWith { mutableSetOf<Role>() }
        for (role in Role.entries - Role.LANDS) {
            nameQueries(unknown.map { it.substringBefore(" // ") }, role.query.substringBefore(" -")).forEach { query ->
                scryfall.mostPlayed(query).forEach { found[it.name]?.add(role) }
            }
        }
        knownRoles += found
        return Role.entries.map { role ->
            RoleCount(
                role,
                if (role == Role.LANDS) deckStats(cards).lands
                else spells.sumOf { if (role in knownRoles[it.card.name].orEmpty()) it.quantity else 0 },
            )
        }
    }

    /** Ideas for a Commander deck with a commander, by EDHREC popularity as Scryfall publishes it. */
    fun deckIdeas(deckId: Long): Flow<DeckIdeas> = flow {
        var ideas = DeckIdeas()
        emit(ideas)
        try {
            val cards = dao.observeDeckCards(deckId).first()
            val inDeck = cards.map { it.card.name }.toSet()
            val identity = cards.filter { it.commander }.flatMap { it.card.colorIdentity.orEmpty().toList() }.distinct().joinToString("")
            val base = "id<=${identity.ifEmpty { "C" }} f:commander game:paper -t:basic"
            val used = copiesInUse(dao.getAllDeckCards())
            val owned = collection.first().groupBy { it.card.name }

            suspend fun addGroup(title: String, why: String, query: String) {
                val found = scryfall.mostPlayed("$base $query").filter { it.name !in inDeck }.map { card ->
                    val copies = owned[card.name].orEmpty()
                    Suggestion(card, copies.find { it.quantity > (used[it.card.id to it.foil] ?: 0) }, copies.isNotEmpty())
                }
                if (found.isNotEmpty()) ideas = ideas.copy(groups = ideas.groups + SuggestionGroup(title, why, found))
                emit(ideas)
            }

            ideas = ideas.copy(roles = countRoles(cards))
            emit(ideas)
            deckThemes(cards).forEach { addGroup(it.title, "Suits this deck's commander or creatures", "-t:land ${it.query}") }
            ideas.roles.filter { it.missing > 0 }.sortedByDescending { it.missing.toDouble() / it.role.guide }.forEach {
                addGroup(it.role.label, "You have ${it.count}; around ${it.role.guide} is usual", it.role.query)
            }
            addGroup("Popular in your colours", "Played most across all Commander decks", "-t:land")
            emit(ideas.copy(loading = false))
        } catch (e: IOException) {
            emit(ideas.copy(loading = false, failed = true))
        }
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

/** Misspelt names to look up one at a time. */
private const val MAX_GUESSES = 15

/** Longest history and note a deck keeps, as they're all saved to the account. */
private const val MAX_CHANGES = 500
const val MAX_NOTE = 4_000

/** A token or emblem, and the names of a deck's cards that make it. */
data class DeckToken(val card: Card, val makers: List<String>)

private fun sideboard(cards: List<SideCardItem>) =
    cards.filter { it.board == Board.SIDE }.map { DeckCardItem(it.card, it.card.foilOnly, it.quantity, commander = false) }

/** Decklist in the "4 Lightning Bolt (M10) 146" format that Moxfield, Archidekt and MTG Arena import. */
fun deckListText(cards: List<DeckCardItem>, beside: List<SideCardItem> = emptyList()): String {
    fun line(quantity: Int, card: Card) = "$quantity ${card.name} (${card.setCode}) ${card.collectorNumber}"
    val groups = listOf("Sideboard" to Board.SIDE, "Maybeboard" to Board.MAYBE).mapNotNull { (title, board) ->
        beside.filter { it.board == board }.ifEmpty { null }?.joinToString("\n", prefix = "$title\n") { line(it.quantity, it.card) }
    }
    return (listOf(cards.joinToString("\n") { line(it.quantity, it.card) }) + groups).joinToString("\n\n")
}

/** Collection as CSV with Moxfield-style column names. Copies something is noted about have a line of their own. */
fun collectionCsv(cards: List<CardWithQuantity>, extras: Map<String, CardExtras> = emptyMap()): String = buildString {
    appendLine("Count,Name,Edition,Collector Number,Foil,Condition,Language")
    cards.forEach {
        val name = "\"" + it.card.name.replace("\"", "\"\"") + "\""
        fun line(count: Int, detail: CopyDetail? = null) {
            if (count > 0) appendLine(
                "$count,$name,${it.card.setCode.lowercase()},${it.card.collectorNumber},${if (it.foil) "foil" else ""}," +
                    "${detail?.let { d -> Condition.of(d.condition)?.label }.orEmpty()},${detail?.let { d -> Language.of(d.language)?.label }.orEmpty()}",
            )
        }
        val known = extras[it.card.id]?.details.orEmpty().filter { d -> d.foil == it.foil }
        line(it.quantity - known.sumOf { d -> d.quantity })
        known.forEach { d -> line(d.quantity, d) }
    }
}

fun totalCount(cards: List<CardWithQuantity>) = cards.sumOf { it.quantity }
fun totalEur(cards: List<CardWithQuantity>) = cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }
