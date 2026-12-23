package com.mtgscanner.app

import android.content.Context
import android.net.ConnectivityManager
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.TAGS_VERSION
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** [ready] once a tag list is stored. */
data class TagStatus(val ready: Boolean, val updating: Boolean = false, val error: String? = null)

/** Keeps the list of what each card does fresh. It changes slowly, so once a month will do. */
class TagUpdater(private val context: Context, private val repo: Repository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("card_tags", Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(TagStatus(ready = prefs.getLong(UPDATED_AT, 0) > 0))
    val status = _status.asStateFlow()

    /** Called at app start. Skips mobile data, because the file covers every card. */
    fun updateIfStale() {
        val fresh = System.currentTimeMillis() - prefs.getLong(UPDATED_AT, 0) < MAX_AGE_MS &&
            prefs.getInt(VERSION, 0) == TAGS_VERSION
        val metered = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        if (!fresh && !metered) update()
    }

    @Synchronized
    fun update() {
        if (_status.value.updating) return
        _status.value = _status.value.copy(updating = true, error = null)
        scope.launch {
            val file = File(context.cacheDir, "card_tags.jsonl.gz")
            _status.value = try {
                repo.scryfall.downloadTags(file)
                repo.importTags(file)
                prefs.edit().putLong(UPDATED_AT, System.currentTimeMillis()).putInt(VERSION, TAGS_VERSION).apply()
                TagStatus(ready = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value.copy(updating = false, error = "Couldn't download the card tags. Check your connection.")
            } finally {
                file.delete()
            }
        }
    }

    private companion object {
        const val UPDATED_AT = "updatedAt"
        const val VERSION = "version"
        const val MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000L
    }
}
