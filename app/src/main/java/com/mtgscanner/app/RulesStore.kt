package com.mtgscanner.app

import com.mtgscanner.app.data.RuleBook
import com.mtgscanner.app.data.ScryfallClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** [failed] is about the last try. There can be a [book] from before. */
data class RulesState(val book: RuleBook? = null, val loading: Boolean = false, val failed: Boolean = false)

/** Keeps Magic's rules on the phone, so they're there without a connection. */
class RulesStore(private val file: File, private val download: () -> String = ::downloadRules) {
    private val _state = MutableStateFlow(RulesState())
    val state = _state.asStateFlow()
    private val lock = Mutex()

    /** Reads the stored rules, and gets them if there are none or they may have changed: new ones come with every set. */
    suspend fun open(now: Long = System.currentTimeMillis()) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (_state.value.book == null) {
                _state.value = RulesState(loading = true)
                file.takeIf { it.exists() }?.readText()?.let(RuleBook::parse)?.let { _state.value = RulesState(it) }
            }
            val old = _state.value.book
            if (old != null && now - file.lastModified() < MAX_AGE_MS) return@withContext
            _state.value = RulesState(old, loading = old == null)
            _state.value = try {
                val text = download()
                val book = RuleBook.parse(text) ?: throw IOException("The rules aren't laid out as expected")
                val part = File(file.path + ".part")
                part.writeText(text)
                if (!part.renameTo(file)) throw IOException("Couldn't keep the rules")
                RulesState(book)
            } catch (e: CancellationException) {
                _state.value = RulesState(old)
                throw e
            } catch (e: IOException) {
                RulesState(old, failed = true)
            }
        }
    }

    private companion object { const val MAX_AGE_MS = 14 * 24 * 60 * 60 * 1000L }
}

private val LINK = Regex("""https://media\.wizards\.com/[^"<>]+?CompRules[^"<>]*?\.txt""")

/** The rules page links to the latest file, whose name has its date in it. */
internal fun rulesLink(page: String): String? = LINK.find(page)?.value?.replace("&amp;", "&")?.replace(" ", "%20")

private fun downloadRules(): String {
    val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    fun get(url: String): ByteArray = http.newCall(Request.Builder().url(url).header("User-Agent", ScryfallClient.USER_AGENT).build()).execute().use {
        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
        it.body?.bytes() ?: throw IOException("Empty answer")
    }
    val link = rulesLink(get("https://magic.wizards.com/en/rules").decodeToString()) ?: throw IOException("No link to the rules")
    val bytes = get(link)
    // Some of the older files aren't in UTF-8.
    return bytes.decodeToString().takeIf { '\uFFFD' !in it } ?: String(bytes, charset("windows-1252"))
}
