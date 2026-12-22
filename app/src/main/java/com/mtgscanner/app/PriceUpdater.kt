package com.mtgscanner.app

import android.content.Context
import android.net.ConnectivityManager
import com.mtgscanner.app.data.CardmarketClient
import com.mtgscanner.app.data.Repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class PriceStatus(
    /** When the price guide was last stored, or null if it never was. */
    val updatedAt: Long?,
    val updating: Boolean = false,
    val error: String? = null,
)

/** Keeps the Cardmarket price guide fresh. Cardmarket publishes a new one each day. */
class PriceUpdater(private val context: Context, private val repo: Repository) {

    private val client = CardmarketClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("prices", Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(PriceStatus(prefs.getLong(KEY, 0L).takeIf { it > 0 }))
    val status = _status.asStateFlow()

    /** Called at app start. Skips mobile data, because the file covers every Cardmarket product. */
    fun updateIfStale() {
        val updatedAt = _status.value.updatedAt ?: 0L
        val metered = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        if (!metered && System.currentTimeMillis() - updatedAt > MAX_AGE_MS) update()
    }

    @Synchronized
    fun update() {
        if (_status.value.updating) return
        _status.value = _status.value.copy(updating = true, error = null)
        scope.launch {
            val file = File(context.cacheDir, "price_guide.json")
            _status.value = try {
                client.downloadPriceGuide(file)
                repo.importPriceGuide(file)
                val now = System.currentTimeMillis()
                prefs.edit().putLong(KEY, now).apply()
                PriceStatus(now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value.copy(updating = false, error = e.message ?: "Couldn't update prices")
            } finally {
                file.delete()
            }
        }
    }

    private companion object {
        const val KEY = "updatedAt"
        const val MAX_AGE_MS = 20 * 60 * 60 * 1000L
    }
}
