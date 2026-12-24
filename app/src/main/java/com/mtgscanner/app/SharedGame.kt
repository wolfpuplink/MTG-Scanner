package com.mtgscanner.app

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.mergeGames
import com.mtgscanner.app.sync.ConflictException
import com.mtgscanner.app.sync.Document
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException

/** A game that several phones count together. */
data class Shared(
    /** Whose game it is. */
    val host: String,
    val hostName: String,
    /** The table that people joined it by. */
    val table: String,
    /** Whether it's the user's own game. */
    val mine: Boolean,
    val deckName: String? = null,
    /** As this phone shows it. Null while waiting for the host to start. */
    val game: LifeGame? = null,
    /** What the phones last agreed on. */
    val agreed: LifeGame? = null,
    /** The last save, and what it held, until it's known whether it arrived. */
    val sent: String? = null,
    val sentGame: LifeGame? = null,
    /** When something last happened. */
    val at: Long = 0,
    val offline: Boolean = false,
)

/**
 * Keeps a game the same on the phones of everyone in it. Each phone adds what it counted to what's online, so two
 * people can change something at once. firestore.rules lets only those with a seat in.
 */
class SharedGame(
    private val firebase: FirebaseClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val login: () -> Login?,
) {
    private val _state = MutableStateFlow(prefs.getString(KEY, null)?.let { runCatching { read(it) }.getOrNull() })
    val state = _state.asStateFlow()
    private val lock = Mutex()
    @Volatile private var due = false

    /** One change at a time, so that none gets lost. */
    @Synchronized
    private fun update(change: (Shared?) -> Shared?): Shared? {
        val new = change(_state.value)
        if (new != _state.value) {
            _state.value = new
            prefs.edit { putString(KEY, new?.let(::text)) }
        }
        return new
    }

    /** The user has a seat at a friend's table. */
    fun join(host: String, hostName: String, table: String, deckName: String?) {
        update { Shared(host, hostName, table, mine = false, deckName = deckName, at = System.currentTimeMillis()) }
    }

    /** Shows the user's own game to the friends in it. */
    fun host(game: LifeGame, table: String?) {
        val me = login()?.uid ?: return
        update {
            val before = it?.takeIf { s -> s.mine && s.host == me }
            Shared(
                me, "", table ?: before?.table.orEmpty(), mine = true, game = game,
                // Without this the game replaces whatever was online.
                agreed = before?.agreed?.takeIf { a -> a.startedAt == game.startedAt },
                sent = before?.sent, sentGame = before?.sentGame, at = System.currentTimeMillis(),
            )
        }
        syncSoon()
    }

    /** Stops following or sharing the game on this phone. */
    fun leave() {
        val old = _state.value ?: return
        update { null }
        if (old.mine) scope.launch {
            lock.withLock {
                val login = login()?.takeIf { it.uid == old.host } ?: return@withLock
                // Unless another has started in the meantime.
                if (_state.value?.mine != true) quietly { firebase.write(login, listOf(Write("games/${old.host}", null))) }
            }
        }
    }

    fun forget() { update { null } }

    fun change(edit: LifeGame.() -> LifeGame) {
        update { it?.copy(game = it.game?.edit(), at = System.currentTimeMillis()) }
        syncSoon()
    }

    /** Waits a moment, so that a run of taps is sent in one go. */
    private fun syncSoon() {
        if (due) return
        due = true
        scope.launch { delay(PAUSE_MS); due = false; sync() }
    }

    fun refresh() { scope.launch { sync() } }

    suspend fun sync(): Unit = lock.withLock {
        val login = login() ?: return@withLock
        val now = _state.value ?: return@withLock
        // Yesterday's game is over, whether or not anyone said so.
        if (!now.mine && System.currentTimeMillis() - now.at > OVER_MS) { update { null }; return@withLock }
        val offline = !quietly { if (now.mine || now.game != null) agree(login, now.host) else lookForStart(login, now) }
        update { it?.copy(offline = offline) }
    }

    private suspend fun quietly(block: suspend () -> Unit): Boolean = try { block(); true } catch (e: IOException) { false }

    private suspend fun load(login: Login, host: String): Document? =
        try { firebase.read(login, listOf("games/$host")).single() } catch (e: NotAllowedException) { null }

    private suspend fun lookForStart(login: Login, waiting: Shared) {
        // In this order, as the game is there before the table goes.
        val (table, seat) = firebase.read(login, listOf("tables/${waiting.host}", "tables/${waiting.host}/seats/${login.uid}"))
        val game = load(login, waiting.host)
        val open = table?.text("id") == waiting.table && seat != null && !table.expired()
        if (open && game?.text("table") != waiting.table) return
        update {
            when {
                it?.table != waiting.table || it.host != waiting.host || it.mine -> it
                game == null -> null
                else -> game.game().let { g -> it.copy(game = g, agreed = g, at = System.currentTimeMillis()) }
            }
        }
    }

    private suspend fun agree(login: Login, host: String) {
        repeat(TRIES) {
            val before = _state.value?.takeIf { it.host == host } ?: return
            val local = before.game ?: return
            val online = load(login, host)
            if (online == null && !before.mine) {
                // The host has stopped it, or taken the user out.
                update { if (it?.host == host && !it.mine) null else it }
                return
            }
            val there = online?.game()
            // The last save may have arrived without this phone hearing of it.
            val arrived = before.sent != null && online?.saves()?.get(login.uid) == before.sent
            val agreed = if (arrived) before.sentGame else before.agreed
            val merged = if (there == null || agreed == null) local else mergeGames(agreed, local, there)
            val people = (merged.seats.mapNotNull { it.friendId } + host).distinct().sorted()
            val listed = !before.mine || online != null && online.fields["players"] == people && online.text("table") == before.table
            if (merged != there || !listed) {
                val id = newId()
                update { it?.copy(sent = id, sentGame = local) }
                val saves = online?.saves().orEmpty() + (login.uid to id)
                val fields = mapOf("state" to merged.toJson(), "sent" to JSONObject(saves).toString()) +
                    if (before.mine) mapOf("players" to people, "table" to before.table) else emptyMap()
                try {
                    firebase.write(
                        login,
                        listOf(Write("games/$host", fields, exists = if (online == null) false else null, partly = !before.mine, unchangedSince = online?.updateTime)),
                    )
                } catch (e: ConflictException) {
                    // Someone else was first, so theirs is added too.
                    update { it?.copy(sent = null, sentGame = null, agreed = agreed) }
                    return@repeat
                }
            }
            update {
                if (it?.host != host || it.game == null) it
                else it.copy(
                    // With what was tapped in the meantime.
                    game = mergeGames(local, it.game, merged), agreed = merged, sent = null, sentGame = null,
                    at = if (there != before.agreed) System.currentTimeMillis() else it.at,
                )
            }
            return
        }
    }

    private fun Document.game() = LifeGame.fromJson(text("state"))
    private fun Document.saves() = JSONObject(text("sent").ifEmpty { "{}" }).let { o -> o.keys().asSequence().associateWith(o::getString) }

    private fun text(s: Shared) = JSONObject().put("host", s.host).put("hostName", s.hostName).put("table", s.table).put("mine", s.mine)
        .put("deckName", s.deckName).put("game", s.game?.toJson()).put("agreed", s.agreed?.toJson())
        .put("sent", s.sent).put("sentGame", s.sentGame?.toJson()).put("at", s.at).toString()

    private fun read(text: String): Shared {
        val o = JSONObject(text)
        fun string(name: String) = if (o.has(name)) o.getString(name) else null
        fun game(name: String) = string(name)?.let(LifeGame::fromJson)
        return Shared(
            o.getString("host"), o.getString("hostName"), o.getString("table"), o.getBoolean("mine"), string("deckName"),
            game("game"), game("agreed"), string("sent"), game("sentGame"), o.getLong("at"),
        )
    }

    private companion object {
        const val KEY = "shared game"
        const val PAUSE_MS = 500L
        const val TRIES = 5
        const val OVER_MS = 6 * 3_600_000L
    }
}
