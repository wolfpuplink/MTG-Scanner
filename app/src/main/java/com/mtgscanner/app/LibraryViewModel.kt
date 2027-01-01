package com.mtgscanner.app

import com.mtgscanner.app.data.db.CopyDetail
import com.mtgscanner.app.data.db.Board
import com.mtgscanner.app.data.DeckToken
import com.mtgscanner.app.data.CardExtras
import com.mtgscanner.app.data.DeckNeed
import com.mtgscanner.app.data.FoundCards
import com.mtgscanner.app.data.CardOrder
import com.mtgscanner.app.data.BoxOrder
import com.mtgscanner.app.data.Sorting
import com.mtgscanner.app.data.db.PlayerSummary
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.GameOutcome
import com.mtgscanner.app.data.DeckImport
import com.mtgscanner.app.data.ImportCard
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.CardTag
import com.mtgscanner.app.data.cardTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import com.mtgscanner.app.data.DeckIdeas
import android.content.Context
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CollectionImport
import com.mtgscanner.app.data.DeckGrouping
import com.mtgscanner.app.sync.Kind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.mtgscanner.app.data.db.Filing
import com.mtgscanner.app.data.db.FolderSummary
import com.mtgscanner.app.data.db.SessionCardItem
import com.mtgscanner.app.data.db.SessionSummary
import com.mtgscanner.app.data.db.SetProgress
import com.mtgscanner.app.data.needsDownload
import kotlinx.coroutines.flow.first
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.Copy
import com.mtgscanner.app.data.DeckCheck
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.Place
import com.mtgscanner.app.data.Printing
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.db.HistoryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** Scan history, collection and decks. Shared by all the non-camera screens. */
class LibraryViewModel internal constructor(app: Application, private val repo: Repository) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, (app as MtgApp).repository)

    val history: StateFlow<List<HistoryItem>?> =
        repo.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val collection: StateFlow<List<CardWithQuantity>?> =
        repo.collection.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val decks: StateFlow<List<DeckSummary>?> =
        repo.decks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Tags
    private val tagUpdater = (app as MtgApp).tagUpdater
    val tagStatus = tagUpdater.status
    fun updateTags() = tagUpdater.update()

    /** What each card in the collection and decks does, by card id. */
    val cardTags: StateFlow<Map<String, List<CardTag>>> =
        combine(repo.keptCards, repo.storedTags) { cards, stored ->
            cards.associate { it.id to cardTags(it, stored[it.id]) }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    fun tagsFor(cardId: String) = repo.observeTags(cardId)
    fun setDeckTags(id: Long, tags: List<String>) = launch { repo.setDeckTags(id, tags) }
    fun setDeckHidden(id: Long, hidden: Boolean) = launch { repo.setDeckHidden(id, hidden) }

    // Condition, language and labels
    val extras: StateFlow<Map<String, CardExtras>> = repo.extras.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    fun setDetail(old: CopyDetail?, new: CopyDetail?) = launch { repo.setDetail(old, new) }
    fun setLabel(cardId: String, label: String, on: Boolean) = launch { repo.setLabel(cardId, label, on) }

    // Beside a deck, and about it
    fun sideCards(deckId: Long) = repo.observeSideCards(deckId)
    fun changeSide(deckId: Long, cardId: String, board: Board, delta: Int) = launch { repo.changeSide(deckId, cardId, board, delta) }
    fun addBeside(deckId: Long, card: Card, board: Board) = launch { repo.addBeside(deckId, card, board) }
    fun setAside(deckId: Long, cardId: String, foil: Boolean, board: Board) = launch { repo.setAside(deckId, cardId, foil, board) }
    fun bringIn(deckId: Long, cardId: String, board: Board) = launch { repo.bringIn(deckId, cardId, board) }
    fun moveBeside(deckId: Long, cardId: String, from: Board, to: Board) = launch { repo.changeSide(deckId, cardId, from, -1); repo.changeSide(deckId, cardId, to, 1) }
    fun note(deckId: Long) = repo.observeNote(deckId)
    fun setNote(deckId: Long, text: String) = launch { repo.setNote(deckId, text) }
    fun deckChanges(deckId: Long) = repo.observeChanges(deckId)
    fun goBack(deckId: Long, since: Long) = launch { repo.goBack(deckId, since) }
    /** Null if they couldn't be downloaded. */
    suspend fun deckTokens(deckId: Long): List<DeckToken>? = try { repo.deckTokens(deckId) } catch (e: IOException) { null }

    /** Kept while the app runs, so opening a card doesn't reset it. */
    private val _filter = MutableStateFlow(CardFilter())
    val filter = _filter.asStateFlow()
    fun setFilter(filter: CardFilter) { _filter.value = filter }

    fun card(id: String) = repo.observeCard(id)
    fun owned(cardId: String) = repo.observeOwned(cardId)
    fun price(productId: Int) = repo.observePrice(productId)
    fun decksForCard(cardId: String) = repo.observeDecksForCard(cardId)
    fun deck(id: Long) = repo.observeDeck(id)
    fun deckCards(id: Long) = repo.observeDeckCards(id)

    fun changeCollection(cardId: String, foil: Boolean, delta: Int) =
        launch { repo.changeCollection(cardId, foil, delta) }
    fun changeDeck(deckId: Long, cardId: String, foil: Boolean, delta: Int) =
        launch { repo.changeDeck(deckId, cardId, foil, delta) }

    suspend fun searchCards(text: String, query: String): FoundCards? = try { repo.search(text, query) } catch (e: IOException) { null }
    fun addToDeck(deckId: Long, card: Card, foil: Boolean, owned: Boolean, commander: Boolean) = launch { repo.addToDeck(deckId, card, foil, owned, commander) }
    fun addNew(card: Card, foil: Boolean, folderId: Long?) = launch { repo.addNew(card, foil, folderId) }
    fun takeBackNew(cardId: String, foil: Boolean, folderId: Long?) = launch { repo.takeBackNew(cardId, foil, folderId) }
    fun copyToTestDeck(deckId: Long, onCopied: (Long) -> Unit) = launch { repo.copyToTestDeck(deckId)?.let(onCopied) }
    fun setTestDeck(deckId: Long, test: Boolean) = launch { repo.setTestDeck(deckId, test) }

    /** Turns one normal copy into a foil one, or back. */
    fun setFoil(place: Place, cardId: String, foil: Boolean) =
        launch { repo.replaceCopy(place, cardId, !foil, cardId, foil) }

    /** Every version of a card, or null if they couldn't be loaded. */
    suspend fun versions(cardName: String): List<Printing>? =
        try { findVersions(cardName) } catch (e: IOException) { null }
    /** Replaced in tests, which have no connection. */
    internal var findVersions: suspend (cardName: String) -> List<Printing> = repo::printings

    /** Stores [version] so its page can open, and lists the copies of [oldId] that could really be it. */
    suspend fun prepareVersion(oldId: String, version: Printing): List<Copy> {
        repo.saveVersion(version.card)
        return repo.copies(oldId)
    }

    /** Makes a scanned card [version]. Returns false if it's no longer in its session. */
    suspend fun setScanVersion(sessionCardId: Long, version: Printing): Boolean = repo.setScanVersion(sessionCardId, version)

    /** Turns [copy], a copy of [oldId], into [version]. */
    suspend fun replaceVersion(copy: Copy, oldId: String, version: Printing) {
        repo.replaceCopy(copy.place, oldId, copy.foil, version.card.id, version.finish(copy.foil))
    }

    fun addToNewDeck(name: String, cardId: String, foil: Boolean, quantity: Int) = launch {
        val id = repo.createDeck(name)
        repo.changeDeck(id, cardId, foil, quantity)
    }

    // Folders, which the app calls boxes
    init { launch { repo.tidyFolders() } }
    val folders: StateFlow<List<FolderSummary>?> =
        repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val unsorted: StateFlow<List<CardWithQuantity>?> = repo.unsorted.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val inDecks: StateFlow<List<CardWithQuantity>?> = repo.inDecks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun folder(id: Long) = repo.observeFolder(id)
    fun folderCards(id: Long) = repo.observeFolderCards(id)
    fun foldersForCard(cardId: String) = repo.observeFoldersForCard(cardId)
    fun changeFolder(folderId: Long, cardId: String, foil: Boolean, delta: Int) =
        launch { repo.changeFolder(folderId, cardId, foil, delta) }
    fun addToFolder(folderId: Long, cards: List<CardWithQuantity>) = launch { repo.addToFolder(folderId, cards) }
    fun moveCards(cards: List<CardWithQuantity>, from: Long?, to: Long?) = launch { repo.moveCards(cards, from, to) }
    fun deleteCards(cards: List<CardWithQuantity>, from: Long?) = launch { repo.deleteCards(cards, from) }
    fun addToNewFolder(name: String, cardId: String, foil: Boolean) =
        launch { repo.changeFolder(repo.createFolder(name), cardId, foil, 1) }
    fun createFolder(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repo.createFolder(name)) }
    }
    fun renameFolder(id: Long, name: String) = launch { if (name.isNotBlank()) repo.renameFolder(id, name) }
    fun deleteFolder(id: Long) = launch { repo.deleteFolder(id) }

    // Sets
    val sets: StateFlow<List<SetProgress>?> =
        repo.sets.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun set(code: String) = repo.observeSet(code)
    suspend fun hasSet(code: String) = repo.observeSet(code).first() != null
    fun setCards(code: String) = repo.observeSetCards(code)

    /** Downloads one set's card list. Returns false if it couldn't. */
    suspend fun downloadSet(code: String): Boolean =
        try { repo.downloadSet(code) } catch (e: IOException) { false }

    /** Downloads the lists that are missing or out of date. Returns false if any couldn't be. */
    suspend fun downloadSets(): Boolean {
        var ok = true
        repo.sets.first().filter { it.needsDownload() }.forEach { if (!downloadSet(it.code)) ok = false }
        return ok
    }

    // Scan sessions
    val sessions: StateFlow<List<SessionSummary>?> =
        repo.sessions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun sessionCards(id: Long) = repo.observeSessionCards(id)
    fun setSessionFoil(card: SessionCardItem, foil: Boolean) =
        launch { repo.replaceCopy(Place.InSession(card.sessionCardId), card.card.id, card.foil, card.card.id, foil) }
    fun removeFromSession(ids: Collection<Long>) = launch { ids.forEach { repo.removeFromSession(it) } }
    fun finishSession(id: Long) = launch { repo.finishSession(id) }
    fun deleteSession(id: Long) = launch { repo.deleteSession(id) }

    /** Moves cards and, once a whole session has been dealt with, ends it. */
    fun moveSession(sessionId: Long, ids: Collection<Long>, to: Filing, whole: Boolean) = launch {
        repo.moveSessionCards(ids, to)
        if (whole) repo.finishSession(sessionId)
    }
    suspend fun newDeck(name: String): Long = repo.createDeck(name)
    suspend fun newFolder(name: String): Long = repo.createFolder(name)

    fun createDeck(name: String, format: DeckFormat?, test: Boolean, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val id = if (test) repo.createTestDeck(name) else repo.createDeck(name)
            if (format != null) repo.setDeckFormat(id, format)
            onCreated(id)
        }
    }

    fun renameDeck(id: Long, name: String) = launch { if (name.isNotBlank()) repo.renameDeck(id, name) }
    fun setDeckFormat(id: Long, format: DeckFormat?) = launch { repo.setDeckFormat(id, format) }
    fun toggleCommander(deckId: Long, cardId: String, foil: Boolean) =
        launch { repo.toggleCommander(deckId, cardId, foil) }
    suspend fun checkDeck(deckId: Long): Result<DeckCheck> = try {
        Result.success(repo.checkDeck(deckId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** Works out brackets that are missing or over a week old, as the official lists change. */
    fun updateBrackets() {
        if (bracketJob?.isActive == true) return
        bracketJob = viewModelScope.launch {
            val tried = mutableSetOf<Long>()
            while (true) {
                val due = System.currentTimeMillis() - 7 * 24 * 60 * 60 * 1000L
                val next = repo.decks.first().find {
                    it.id !in tried && it.format == DeckFormat.COMMANDER.key && it.cardCount > 0 &&
                        (it.bracket == null || (it.bracketAt ?: 0) < due)
                } ?: break
                tried += next.id
                updateBracket(next.id)
            }
        }
    }
    private var bracketJob: Job? = null

    suspend fun updateBracket(deckId: Long) {
        try {
            repo.updateBracket(deckId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The badge just stays away until the next try.
        }
    }

    // The latest suggestions, for one deck at a time.
    private var ideasDeck: Pair<Long, List<String>>? = null
    private var ideasJob: Job? = null
    private val _ideas = MutableStateFlow(DeckIdeas())
    val ideas = _ideas.asStateFlow()

    /** Loads suggestions, unless they're already here for this deck and commander. */
    fun loadIdeas(deckId: Long, commanders: List<String>, again: Boolean = false) {
        if (!again && ideasDeck == deckId to commanders) return
        ideasDeck = deckId to commanders
        ideasJob?.cancel()
        _ideas.value = DeckIdeas()
        ideasJob = viewModelScope.launch { repo.deckIdeas(deckId).collect { _ideas.value = it } }
    }

    /** Saves a card that was only suggested, so its page can open. */
    suspend fun saveCard(card: Card) = repo.saveVersion(card)

    // How decks are shown, the same for every deck.
    private val prefs = app.getSharedPreferences("deck_view", Context.MODE_PRIVATE)
    /** How cards and boxes are sorted, everywhere and until it's changed. */
    val cardSorting = MutableStateFlow(sorting("cards", CardOrder.entries, CardOrder.NAME, CardOrder::descending))
    val boxSorting = MutableStateFlow(sorting("boxes", BoxOrder.entries, BoxOrder.NAME, BoxOrder::descending))
    fun sortCards(sorting: Sorting<CardOrder>) { cardSorting.value = sorting; keep("cards", sorting) }
    fun sortBoxes(sorting: Sorting<BoxOrder>) { boxSorting.value = sorting; keep("boxes", sorting) }
    private fun keep(what: String, sorting: Sorting<out Enum<*>>) =
        prefs.edit().putString("sort $what", sorting.by.name).putBoolean("sort $what down", sorting.descending).apply()
    private fun <T : Enum<T>> sorting(what: String, all: List<T>, first: T, usual: (T) -> Boolean): Sorting<T> {
        val by = all.find { it.name == prefs.getString("sort $what", null) } ?: first
        return Sorting(by, prefs.getBoolean("sort $what down", usual(by)))
    }

    private val _deckColumns = MutableStateFlow(prefs.getBoolean("columns", false))
    val deckColumns = _deckColumns.asStateFlow()
    private val _deckGrouping = MutableStateFlow(
        DeckGrouping.entries.find { it.name == prefs.getString("grouping", null) } ?: DeckGrouping.TYPE
    )
    val deckGrouping = _deckGrouping.asStateFlow()

    fun setDeckColumns(on: Boolean) {
        _deckColumns.value = on
        prefs.edit().putBoolean("columns", on).apply()
    }

    fun setDeckGrouping(by: DeckGrouping) {
        _deckGrouping.value = by
        prefs.edit().putString("grouping", by.name).apply()
    }

    // Importing, and cards still to get
    /** How many copies no deck uses, by card name. */
    val spareCounts: StateFlow<Map<String, Int>> =
        repo.spareCounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val deckNeeds: StateFlow<List<DeckNeed>?> = repo.deckNeeds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    suspend fun buy(cards: List<DeckNeed>) = repo.buy(cards)
    suspend fun undoBuy(cards: List<DeckNeed>) = repo.undoBuy(cards)
    suspend fun useSpares(need: DeckNeed) = repo.useSpares(need.deckId, need.card.id, need.foil)
    fun gotCards(deckId: Long, cards: List<DeckCardItem>) = launch { cards.forEach { repo.gotCard(deckId, it.card.id, it.foil) } }

    /** Null if Scryfall couldn't be reached. */
    suspend fun readDeckList(text: String): DeckImport? = try { repo.readDeckList(text) } catch (e: IOException) { null }

    /** Null if Scryfall couldn't be reached. */
    suspend fun readCollection(text: String): CollectionImport? = try { repo.readCollection(text) } catch (e: IOException) { null }

    /** Into a box, a new one if [newBox] names it, or else unsorted. */
    suspend fun importCollection(cards: List<ImportCard>, folderId: Long?, newBox: String?) =
        repo.importCollection(cards, newBox?.let { repo.createFolder(it) } ?: folderId)

    /** What the deck is known by online, or null if it hasn't been saved there. */
    /** The deck with this id in the account, on this phone. */
    suspend fun localDeck(id: String): Long? = repo.syncStore.localId(Kind.DECK, id)
    /** What's known of these cards, and then the rest if it can be downloaded. */
    fun cardDetails(ids: Collection<String>): Flow<Map<String, Card>> = repo.cardDetails(ids).catch { if (it !is IOException) throw it }
    suspend fun keep(card: Card) { repo.saveVersion(card) }
    suspend fun onlineId(deckId: Long): String? = repo.syncStore.idOf(Kind.DECK, deckId)

    suspend fun importDeck(name: String, format: DeckFormat?, cards: List<ImportCard>, ownAll: Boolean, ownBasics: Boolean, test: Boolean = false, beside: List<ImportCard> = emptyList()): Long =
        repo.importDeck(name, format, cards, test, beside) { ownAll || (ownBasics && it.isBasic) }

    // Results
    fun results(deckId: Long) = repo.observeResults(deckId)
    fun addResult(deckId: Long, result: GameResult) = launch { repo.addResults(listOf(GameOutcome(result, deckId = deckId))) }
    fun deleteResult(id: Long) = launch { repo.deleteResult(id) }

    // Players
    val players: StateFlow<List<PlayerSummary>?> =
        repo.players.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val gameHistory = repo.gameHistory
    fun deleteGame(at: Long) = launch { repo.deleteGame(at) }
    fun playerGames(id: Long) = repo.observePlayerGames(id)
    suspend fun createPlayer(name: String, colour: Int): Long = repo.createPlayer(name, colour)
    fun addPlayer(name: String, colour: Int) = launch { repo.createPlayer(name, colour) }
    fun updatePlayer(id: Long, name: String, colour: Int) = launch { repo.updatePlayer(id, name, colour) }
    fun deletePlayer(id: Long) = launch { repo.deletePlayer(id) }
    fun addPlayerResult(id: Long, result: GameResult) = launch { repo.addResults(listOf(GameOutcome(result, playerId = id))) }

    suspend fun hasTwoCommanders(deckId: Long) = repo.observeDeckCards(deckId).first().count { it.commander } == 2

    fun deleteDeck(id: Long) = launch { repo.deleteDeck(id) }
    fun clearHistory() = launch { repo.clearHistory() }

    fun refreshCard(id: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = try {
                repo.refreshCard(id)
            } catch (e: Exception) {
                false
            }
            onDone(ok)
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
