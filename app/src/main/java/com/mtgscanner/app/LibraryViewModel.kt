package com.mtgscanner.app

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
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.db.HistoryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** Scan history, collection and decks. Shared by all the non-camera screens. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = (app as MtgApp).repository

    val history: StateFlow<List<HistoryItem>?> =
        repo.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val collection: StateFlow<List<CardWithQuantity>?> =
        repo.collection.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val decks: StateFlow<List<DeckSummary>?> =
        repo.decks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

    /** Turns one normal copy into a foil one, or back. */
    fun setFoil(place: Place, cardId: String, foil: Boolean) =
        launch { repo.replaceCopy(place, cardId, !foil, cardId, foil) }

    /** Every version of a card, or null if they couldn't be loaded. */
    suspend fun versions(cardName: String): List<Printing>? =
        try { repo.printings(cardName) } catch (e: IOException) { null }

    /** Stores [version] so its page can open, and lists the copies of [oldId] that could really be it. */
    suspend fun prepareVersion(oldId: String, version: Printing): List<Copy> {
        repo.saveVersion(version.card)
        return repo.copies(oldId)
    }

    /** Turns [copy], a copy of [oldId], into [version]. */
    suspend fun replaceVersion(copy: Copy, oldId: String, version: Printing) {
        repo.replaceCopy(copy.place, oldId, copy.foil, version.card.id, version.finish(copy.foil))
    }

    fun addToNewDeck(name: String, cardId: String, foil: Boolean, quantity: Int) = launch {
        val id = repo.createDeck(name)
        repo.changeDeck(id, cardId, foil, quantity)
    }

    // Folders
    val folders: StateFlow<List<FolderSummary>?> =
        repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val outsideFolders = repo.outsideFolders
    fun folder(id: Long) = repo.observeFolder(id)
    fun folderCards(id: Long) = repo.observeFolderCards(id)
    fun foldersForCard(cardId: String) = repo.observeFoldersForCard(cardId)
    fun changeFolder(folderId: Long, cardId: String, foil: Boolean, delta: Int) =
        launch { repo.changeFolder(folderId, cardId, foil, delta) }
    fun addToFolder(folderId: Long, cards: List<CardWithQuantity>) = launch { repo.addToFolder(folderId, cards) }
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

    fun createDeck(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repo.createDeck(name)) }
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
