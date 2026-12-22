package com.mtgscanner.app

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.db.PackTarget
import com.mtgscanner.app.scan.CardScanner
import com.mtgscanner.app.scan.ParsedCard
import com.mtgscanner.app.scan.ScanOutcome
import com.mtgscanner.app.scan.normaliseName
import com.mtgscanner.app.scan.similarity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where ordinary scanning puts each card. */
sealed interface AddTarget {
    /** Nowhere: open the card's page instead. */
    data object None : AddTarget
    data object Collection : AddTarget
    data class InDeck(val id: Long, val name: String) : AddTarget
}

sealed interface UiState {
    data object Idle : UiState
    data object Working : UiState
    /** Card identified: open its page. */
    data class Result(val card: Card) : UiState
    /** Card identified and added to the chosen place, which now holds [count] copies. */
    data class Added(val card: Card, val count: Int, val target: AddTarget) : UiState
    /** Pack mode: card identified and filed in the pack's folder. */
    data class AddedToPack(val card: Card, val packCardId: Long, val foil: Boolean) : UiState
    /** Manual scan found nothing: show a dialog. */
    data class NotFound(val readText: List<String>) : UiState
    /** Auto scan found nothing: show a short, non-blocking message. */
    data class Hint(val message: String) : UiState
    data class Error(val message: String) : UiState
}

class ScannerViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = (app as MtgApp).repository
    private val alert = (app as MtgApp).valueAlert
    private val scanner = CardScanner(repo.scryfall)

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state = _state.asStateFlow()

    /** Scan continuously while the camera is open, without pressing the shutter. */
    private val _autoScan = MutableStateFlow(true)
    val autoScan = _autoScan.asStateFlow()

    private val _addTarget = MutableStateFlow<AddTarget>(AddTarget.None)

    /** Follows renames, and falls back to None if the deck is deleted. */
    val addTarget: StateFlow<AddTarget> = combine(_addTarget, repo.decks) { target, decks ->
        if (target !is AddTarget.InDeck) target
        else decks.find { it.id == target.id }?.let { AddTarget.InDeck(it.id, it.name) } ?: AddTarget.None
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AddTarget.None)

    val decks = repo.decks

    fun setAutoScan(on: Boolean) {
        _autoScan.value = on
    }

    fun setAddTarget(target: AddTarget) {
        _addTarget.value = target
    }

    fun addToNewDeck(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { _addTarget.value = AddTarget.InDeck(repo.createDeck(name), name.trim()) }
    }

    // ---------- Pack mode ----------

    /** The pack that scanned cards go into, or null for ordinary scanning. */
    @Volatile private var packId: Long? = null

    fun setPack(id: Long?) {
        packId = id
    }

    fun setFoil(added: UiState.AddedToPack, foil: Boolean) {
        _state.compareAndSet(added, added.copy(foil = foil))
        if (foil) alert.onMarkedFoil(added.card)
        viewModelScope.launch { repo.setFoil(added.packCardId, foil) }
    }

    fun undoAdd(added: UiState.AddedToPack) {
        viewModelScope.launch { repo.removeFromPack(added.packCardId) }
        dismiss(added)
    }

    // ---------- Manual capture ----------

    @Synchronized
    fun startCapture(): Boolean {
        if (_state.value is UiState.Working) return false
        _state.value = UiState.Working
        return true
    }

    fun onCaptured(bitmap: Bitmap) = launchLookup { pack ->
        when (val r = scanner.scan(bitmap, pack?.setCode)) {
            is ScanOutcome.Found -> handleFound(r.card, pack)
            is ScanOutcome.NotFound -> UiState.NotFound(r.readText)
        }
    }

    fun onCaptureFailed(message: String) {
        _state.value = UiState.Error(message)
    }

    // ---------- Automatic scanning (called on the camera thread) ----------

    /** Name read in the previous frame, waiting for a second matching frame. */
    @Volatile private var pendingName: String? = null
    /** The card (or failed read) most recently looked up. Ignored until it leaves the frame. */
    @Volatile private var lastHandledName: String? = null
    private var framesWithoutName = 0
    private var lastAutoLookupAt = 0L

    /** True when the camera should bother reading frames. */
    fun wantsFrames(): Boolean {
        val s = _state.value
        return _autoScan.value && (s is UiState.Idle || s is UiState.Added || s is UiState.AddedToPack || s is UiState.Hint)
    }

    fun readBlocking(bitmap: Bitmap): ParsedCard = scanner.readBlocking(bitmap)

    @Synchronized
    fun onFrame(parsed: ParsedCard) {
        val name = parsed.nameCandidates.firstOrNull()?.let(::normaliseName)?.takeIf { it.length >= 3 }

        if (name == null) {
            // About a second with no card in view: forget the last card so it can be scanned again.
            if (++framesWithoutName >= 3) {
                lastHandledName = null
                pendingName = null
            }
            return
        }
        framesWithoutName = 0

        if (!wantsFrames()) return
        if (lastHandledName?.let { similarity(it, name) >= 0.7 } == true) return

        // Only act once two consecutive frames agree, which filters out blurry misreads.
        val previous = pendingName
        pendingName = name
        if (previous == null || similarity(previous, name) < 0.8) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoLookupAt < 1_500) return
        lastAutoLookupAt = now
        lastHandledName = name
        pendingName = null

        _state.value = UiState.Working
        launchLookup { pack ->
            when (val r = scanner.lookup(parsed, pack?.setCode)) {
                is ScanOutcome.Found -> {
                    lastHandledName = normaliseName(r.card.name)
                    handleFound(r.card, pack)
                }
                is ScanOutcome.NotFound ->
                    UiState.Hint("Couldn't match “${parsed.nameCandidates.first()}”. Hold steady, or use search.")
            }
        }
    }

    // ---------- Search & results ----------

    fun search(name: String) {
        if (name.isBlank()) return
        _state.value = UiState.Working
        launchLookup { pack ->
            val card = pack?.setCode?.let { repo.scryfall.named(name.trim(), it) } ?: repo.scryfall.named(name.trim())
            card?.let { handleFound(it, pack) }
                ?: UiState.NotFound(listOf(name.trim()))
        }
    }

    internal suspend fun handleFound(found: Card, pack: PackTarget?): UiState {
        val card = repo.recordScan(found)
        alert.onScanned(card)
        val target = addTarget.value
        return when {
            pack != null -> UiState.AddedToPack(card, repo.addToPack(pack.packId, card), card.foilOnly)
            target is AddTarget.Collection -> UiState.Added(card, repo.changeCollection(card.id, 1), target)
            target is AddTarget.InDeck -> UiState.Added(card, repo.changeDeck(target.id, card.id, 1), target)
            else -> UiState.Result(card)
        }
    }

    fun undoAdd(added: UiState.Added) {
        viewModelScope.launch {
            when (val target = added.target) {
                is AddTarget.InDeck -> repo.changeDeck(target.id, added.card.id, -1)
                else -> repo.changeCollection(added.card.id, -1)
            }
        }
        dismiss(added)
    }

    /** Clears a banner, unless something newer has replaced it. */
    fun dismiss(expected: UiState) {
        _state.compareAndSet(expected, UiState.Idle)
    }

    fun reset() {
        _state.value = UiState.Idle
    }

    /** Runs a lookup for the pack that was active when it started, even if the user moves on meanwhile. */
    private fun launchLookup(block: suspend (PackTarget?) -> UiState) {
        val id = packId
        viewModelScope.launch {
            _state.value = try {
                block(id?.let { repo.packTarget(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: "Lookup failed. Check your connection and try again.")
            }
        }
    }

    override fun onCleared() {
        scanner.close()
    }
}
