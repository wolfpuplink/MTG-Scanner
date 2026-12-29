package com.mtgscanner.app

import android.content.Context
import com.mtgscanner.app.data.db.Filing
import kotlinx.coroutines.flow.map
import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.Place
import com.mtgscanner.app.data.Printing
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.db.PackTarget
import com.mtgscanner.app.scan.CardScanner
import com.mtgscanner.app.scan.NamedCard
import com.mtgscanner.app.scan.ParsedCard
import com.mtgscanner.app.scan.ScanOutcome
import com.mtgscanner.app.scan.normaliseName
import com.mtgscanner.app.scan.similarity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** Where ordinary scanning puts each card. */
sealed interface AddTarget {
    /** Only in the session, to be sorted later. */
    data object Session : AddTarget
    /** Nowhere: open the card's page instead. */
    data object None : AddTarget
    data object Collection : AddTarget
    data class InFolder(val id: Long, val name: String) : AddTarget
    data class InDeck(val id: Long, val name: String) : AddTarget
}

/** Cards in folders and decks count in the collection too. */
fun AddTarget.filing(): Filing = when (this) {
    AddTarget.Session, AddTarget.None -> Filing()
    AddTarget.Collection -> Filing(owned = true)
    is AddTarget.InFolder -> Filing(owned = true, folderId = id)
    is AddTarget.InDeck -> Filing(owned = true, deckId = id)
}

sealed interface UiState {
    data object Idle : UiState
    data object Working : UiState
    /** Card identified: open its page. */
    data class Result(val card: Card) : UiState
    /** Card identified and filed in [place]. */
    data class Added(
        val card: Card,
        val place: Place,
        /** Deck or folder name, or null for anywhere else. */
        val into: String?,
        /** What's there now, e.g. "2 in deck". Null for packs. */
        val tally: String?,
        val foil: Boolean = card.foilOnly,
        /** False when the exact version is a guess. */
        val sure: Boolean = true,
    ) : UiState
    /** Manual scan found nothing: show a dialog. */
    data class NotFound(val readText: List<String>) : UiState
    /** Auto scan found nothing: show a short, non-blocking message. */
    data class Hint(val message: String) : UiState
    data class Error(val message: String) : UiState
}

class ScannerViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = (app as MtgApp).repository
    private val alert = (app as MtgApp).valueAlert
    /** Replaced in tests. */
    internal var scanner = CardScanner(repo.scryfall)

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state = _state.asStateFlow()

    /** Scan continuously while the camera is open, without pressing the shutter. */
    private val _autoScan = MutableStateFlow(true)
    val autoScan = _autoScan.asStateFlow()

    // Shared, so that a scan makes each list be read once and not once for everything that uses it.
    val decks = repo.decks.shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)
    val folders = repo.folders.shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    private val _addTarget = MutableStateFlow<AddTarget>(AddTarget.Session)

    /** Follows renames, and falls back to the session if the deck or folder is deleted. */
    val addTarget: StateFlow<AddTarget> = combine(_addTarget, decks, folders) { target, decks, folders ->
        when (target) {
            is AddTarget.InDeck -> decks.find { it.id == target.id }?.let { AddTarget.InDeck(it.id, it.name) }
            is AddTarget.InFolder -> folders.find { it.id == target.id }?.let { AddTarget.InFolder(it.id, it.name) }
            else -> target
        } ?: AddTarget.Session
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AddTarget.Session)

    /** The session the next scan joins, or null if it will start one. */
    val session = repo.sessions.map { list -> list.firstOrNull()?.takeIf { it.isOpen() } }

    fun setAutoScan(on: Boolean) {
        _autoScan.value = on
    }

    fun setAddTarget(target: AddTarget) {
        _addTarget.value = target
        remember(target)
    }

    private val prefs = app.getSharedPreferences("scan", Context.MODE_PRIVATE)
    /** Such as "d12" for a deck and "f3" for a box, the last one used first. */
    private val _recent = MutableStateFlow(prefs.getString("recent", null).orEmpty().split(",").filter { it.length > 1 })

    /** The boxes and decks chosen lately, as far as they still exist. */
    val recent: StateFlow<List<AddTarget>> = combine(_recent, decks, folders) { keys, decks, folders ->
        val there = decks.associate { "d${it.id}" to AddTarget.InDeck(it.id, it.name) } + folders.associate { "f${it.id}" to AddTarget.InFolder(it.id, it.name) }
        keys.mapNotNull { there[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun remember(target: AddTarget) {
        val key = when (target) {
            is AddTarget.InDeck -> "d${target.id}"
            is AddTarget.InFolder -> "f${target.id}"
            else -> return
        }
        _recent.value = (listOf(key) + (_recent.value - key)).take(MAX_RECENT)
        prefs.edit().putString("recent", _recent.value.joinToString(",")).apply()
    }

    fun addToNewDeck(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { setAddTarget(AddTarget.InDeck(repo.createDeck(name), name.trim())) }
    }

    fun addToNewFolder(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { setAddTarget(AddTarget.InFolder(repo.createFolder(name), name.trim())) }
    }

    // ---------- Pack mode ----------

    /** The pack that scanned cards go into, or null for ordinary scanning. */
    @Volatile private var packId: Long? = null

    fun setPack(id: Long?) {
        packId = id
    }

    // ---------- Correcting the card just added ----------

    fun setFoil(added: UiState.Added, foil: Boolean) = correct(added, added.copy(foil = foil))

    private fun correct(old: UiState.Added, new: UiState.Added) {
        if (!_state.compareAndSet(old, new)) return
        alert.onCorrected(old.card.eurValue(old.foil), new.card.eurValue(new.foil))
        viewModelScope.launch { repo.replaceCopy(old.place, old.card.id, old.foil, new.card.id, new.foil) }
    }

    /** The card whose version is being chosen. Scanning waits meanwhile. */
    private val _choosing = MutableStateFlow<UiState.Added?>(null)
    val choosing = _choosing.asStateFlow()

    fun chooseVersion(added: UiState.Added) {
        _choosing.value = added
    }

    fun cancelVersion() {
        _choosing.value = null
    }

    /** Every version of a card, or null if they couldn't be loaded. */
    suspend fun versions(cardName: String): List<Printing>? =
        try { repo.printings(cardName) } catch (e: IOException) { null }

    fun setVersion(version: Printing) {
        val old = _choosing.value ?: return
        _choosing.value = null
        viewModelScope.launch {
            val card = repo.saveVersion(version.card)
            if (card.id != old.card.id) repo.correctHistory(old.card.id, card.id)
            correct(old, old.copy(card = card, foil = version.finish(old.foil), sure = true))
        }
    }

    fun undoAdd(added: UiState.Added) {
        viewModelScope.launch {
            when (val place = added.place) {
                is Place.InPack -> repo.removeFromPack(place.packCardId)
                is Place.InSession -> repo.removeFromSession(place.sessionCardId)
                else -> Unit // Scans only ever go to those two.
            }
        }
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
            is ScanOutcome.Found -> handleFound(r.card, pack, r.sure)
            is ScanOutcome.NotFound -> UiState.NotFound(r.readText)
        }
    }

    fun onCaptureFailed(message: String) {
        _state.value = UiState.Error(message)
    }

    // ---------- Automatic scanning (called on the camera thread) ----------

    /** Name read in the previous frame, waiting for a second matching frame. */
    @Volatile private var pendingName: String? = null
    /** Small print read so far on the card in view, and from how many frames. */
    private var pendingInfo = emptyList<String>()
    private var pendingFrames = 0
    private var pendingSince = 0L
    /** The last frame had another name. */
    private var strayed = false
    private var firstReadMs = 0L
    private var readTotalMs = 0L
    /** Looked up by name while the small print is still being read. */
    private var early: Early? = null

    private class Early {
        @Volatile var found: NamedCard? = null
        @Volatile var expectedSet: String? = null
        lateinit var job: Job
    }

    /** Starts finding the card, so that's done by the time it's been read. */
    private fun startEarly(name: String) = Early().also { early ->
        val id = packId
        early.job = viewModelScope.launch {
            try {
                early.expectedSet = id?.let { repo.packTarget(it) }?.setCode
                early.found = scanner.byName(name)
            } catch (e: IOException) {
                // The lookup itself tries again, and says so if that fails too.
            }
        }
    }

    /** How long to leave between frames. Short while a card is being read, and longer when there's nothing to do, for the battery. */
    val frameGapMs: Long get() = if (pendingName != null) 60 else 250
    /** The card (or failed read) most recently looked up. Ignored until it leaves the frame. */
    @Volatile private var lastHandledName: String? = null
    private var namelessSince: Long? = null
    private var lastAutoLookupAt = 0L

    /** Set while something covers the camera, such as choosing where scans go. */
    @Volatile var covered = false

    /** True when the camera should bother reading frames. */
    fun wantsFrames(): Boolean {
        val s = _state.value
        return _autoScan.value && !covered && _choosing.value == null &&
            (s is UiState.Idle || s is UiState.Added || s is UiState.Hint)
    }

    /** Reads a picture that came at [startedAt]. The small print only matters once there's a name. */
    fun readFrame(bitmap: Bitmap, size: String, startedAt: Long): ParsedCard {
        pictureSize = size
        return scanner.readFrame(bitmap, withInfo = pendingName != null).also { readMs = SystemClock.elapsedRealtime() - startedAt }
    }

    @Volatile private var pictureSize = ""
    /** How long the last picture took, from the camera to its text. */
    @Volatile private var readMs = 0L
    private val _times = MutableStateFlow<String?>(null)
    /** How long the last card took, if that's to be shown. */
    val times = _times.asStateFlow()

    @Synchronized
    fun onFrame(parsed: ParsedCard) {
        val now = SystemClock.elapsedRealtime()
        val name = parsed.nameCandidates.firstOrNull()?.let(::normaliseName)?.takeIf { it.length >= 3 }

        if (name == null) {
            // About a second with no card in view: forget the last card so it can be scanned again.
            val since = namelessSince ?: now.also { namelessSince = it }
            if (now - since >= FORGET_MS) {
                lastHandledName = null
                pendingName = null
            }
            return
        }
        namelessSince = null

        if (!wantsFrames()) return
        if (lastHandledName?.let { similarity(it, name) >= 0.7 } == true) return

        // Only act once two consecutive frames agree, which filters out blurry misreads.
        val previous = pendingName
        pendingName = name
        if (previous != null && similarity(previous, name) < 0.8 && !strayed && pendingFrames >= 2) {
            // One misread doesn't undo what's been read already.
            strayed = true
            pendingName = previous
            return
        }
        if (previous == null || similarity(previous, name) < 0.8) {
            strayed = false
            readTotalMs = readMs
            pendingInfo = parsed.info
            pendingFrames = 1
            pendingSince = now
            firstReadMs = readMs
            // A name that was misread, or a card that's gone.
            early?.job?.cancel()
            early = startEarly(parsed.nameCandidates.first())
            return
        }
        strayed = false
        readTotalMs += readMs
        // Different frames catch different bits of the small print, so put them together.
        val combined = parsed.withInfo(pendingInfo)
        pendingInfo = combined.info
        pendingFrames++
        if (combined.setCode == null || combined.collectorNumber == null) {
            val started = early ?: startEarly(parsed.nameCandidates.first()).also { early = it }
            val clear = started.found?.let { scanner.isClear(it, combined, started.expectedSet) } == true
            // Look a little longer before settling for less.
            val looked = now - pendingSince
            val enough = (pendingFrames >= MAX_FRAMES && looked >= MIN_READ_MS) || (pendingFrames >= MIN_FRAMES && looked >= MAX_READ_MS)
            if (!clear && !enough) return
        }

        if (now - lastAutoLookupAt < MIN_LOOKUP_GAP_MS) return
        lastAutoLookupAt = now
        lastHandledName = name
        pendingName = null
        var begun = early
        early = null
        // The set and number find the card by themselves, sooner than what's still being looked up.
        if (combined.setCode != null && combined.collectorNumber != null && begun?.found == null) {
            begun?.job?.cancel()
            begun = null
        }
        val frames = pendingFrames
        val reading = readTotalMs
        val seenAt = pendingSince - firstReadMs

        _state.value = UiState.Working
        launchLookup { pack ->
            begun?.job?.join()
            when (val r = scanner.lookup(combined, pack?.setCode, begun?.found)) {
                is ScanOutcome.Found -> {
                    lastHandledName = normaliseName(r.card.name)
                    val foundAt = SystemClock.elapsedRealtime()
                    handleFound(r.card, pack, r.sure).also {
                        _times.value = if (!ScanTimes.shown(getApplication())) null else
                            ScanTimes.describe(SystemClock.elapsedRealtime() - seenAt, frames, reading / frames, pictureSize, foundAt - now, SystemClock.elapsedRealtime() - foundAt)
                    }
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
            card?.let { handleFound(it, pack, sure = false, camera = false) }
                ?: UiState.NotFound(listOf(name.trim()))
        }
    }

    internal suspend fun handleFound(found: Card, pack: PackTarget?, sure: Boolean, camera: Boolean = true): UiState {
        val card = repo.recordScan(found)
        alert.onScanned(card, camera)
        if (pack != null) {
            return UiState.Added(card, Place.InPack(repo.addToPack(pack.packId, card)), null, null, sure = sure)
        }
        val target = addTarget.value
        if (target == AddTarget.None) return UiState.Result(card)
        val place = Place.InSession(repo.addToSession(card, target.filing()))
        return when (target) {
            is AddTarget.InDeck ->
                UiState.Added(card, place, target.name, "${repo.copiesInDeck(target.id, card.id)} in deck", sure = sure)
            is AddTarget.InFolder ->
                UiState.Added(card, place, target.name, "${repo.copiesInFolder(target.id, card.id)} in box", sure = sure)
            AddTarget.Collection -> UiState.Added(card, place, null, "${repo.copiesOwned(card.id)} owned", sure = sure)
            else -> UiState.Added(card, place, null, null, sure = sure)
        }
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

    private companion object {
        /** Frames to read, over at least this long, before settling for the version that fits best. Quick phones fit in more. */
        const val MAX_FRAMES = 5
        const val MIN_READ_MS = 1_200L
        /** The same for slow phones: this long, and at least so many frames. */
        const val MAX_READ_MS = 1_500L
        const val MIN_FRAMES = 3
        const val MIN_LOOKUP_GAP_MS = 500L
        /** With no card in view for this long, the last one can be scanned again. */
        const val FORGET_MS = 1_000L
        const val MAX_RECENT = 8
    }
}
