package com.mtgscanner.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtgscanner.app.data.BoxProduct
import com.mtgscanner.app.data.db.BoxSummary
import com.mtgscanner.app.data.parseBoxCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Booster boxes, the pack folders inside them, and Cardmarket prices. */
class BoxesViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = (app as MtgApp).repository
    private val prices = (app as MtgApp).priceUpdater

    val boxes: StateFlow<List<BoxSummary>?> =
        repo.boxes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Every booster box the app knows, newest first. */
    val catalog: StateFlow<List<BoxProduct>?> =
        flow { emit(parseBoxCatalog(app.assets.open("booster_boxes.json").bufferedReader().use { it.readText() })) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val priceStatus = prices.status
    fun updatePrices() = prices.update()

    fun box(id: Long) = repo.boxes.map { list -> list.find { it.box.id == id } }
    fun packs(boxId: Long) = repo.observePacks(boxId)
    fun pack(packId: Long) = repo.observePack(packId)
    fun nextPackId(packId: Long) = repo.observeNextPackId(packId)
    fun packCards(packId: Long) = repo.observePackCards(packId)
    fun price(productId: Int) = repo.observePrice(productId)

    fun createBox(
        name: String,
        setCode: String?,
        cardmarketId: Int?,
        packs: Int,
        toppers: Int,
        onCreated: (Long) -> Unit,
    ) {
        viewModelScope.launch { onCreated(repo.createBox(name, setCode, cardmarketId, packs, toppers)) }
    }

    fun addPack(boxId: Long) = launch { repo.addPack(boxId) }
    fun renameBox(id: Long, name: String) = launch { repo.renameBox(id, name) }
    fun deleteBox(id: Long) = launch { repo.deleteBox(id) }
    fun removeFromPack(packCardId: Long) = launch { repo.removeFromPack(packCardId) }
    fun setFoil(packCardId: Long, foil: Boolean) = launch { repo.setFoil(packCardId, foil) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
