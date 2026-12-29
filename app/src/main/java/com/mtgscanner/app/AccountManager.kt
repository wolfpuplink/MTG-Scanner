package com.mtgscanner.app

import android.content.Context
import androidx.core.content.edit
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.sync.AccountException
import com.mtgscanner.app.sync.AccountSync
import com.mtgscanner.app.sync.ChoiceNeededException
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.FirebaseProject
import com.mtgscanner.app.sync.FirstSync
import com.mtgscanner.app.sync.LoggedOutException
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.Write
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class AccountState(
    /** Null when logged out. */
    val email: String? = null,
    val working: Boolean = false,
    val savedAt: Long? = null,
    /** Cards whose details are still being downloaded. */
    val cardsToGet: Int = 0,
    /** Both the phone and the account hold something, and the user hasn't said what to do yet. */
    val choosing: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/** The user's login, and when to bring the phone and the account into line. */
class AccountManager(
    context: Context,
    private val repo: Repository,
    folder: File,
    project: FirebaseProject = FirebaseProject.LIVE,
    /** Where the server can reach this phone, if it can. */
    private val phoneToken: suspend () -> String? = { null },
) {
    /** False until there's a Firebase project to keep accounts in. */
    val available = project.id.isNotEmpty()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val firebase = FirebaseClient(project)
    private val sync = AccountSync(repo.syncStore, firebase, folder)
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var waiting: Job? = null
    val friends = FriendsManager(repo, firebase, context.getSharedPreferences("friends", Context.MODE_PRIVATE), scope) { login }
    val news = News(context, repo, firebase, friends) { login }
    fun checkNews() { if (available) scope.launch { news.check() } }
    val uid get() = login?.uid
    /** Whose phone the server knows this as, and whether it's to be woken. */
    @Volatile private var registered: Pair<String, Boolean>? = null
    /** The game that friends count along with, on either side. */
    val game get() = friends.game

    @Volatile private var login: Login? = prefs.getString("uid", null)?.let {
        Login(it, prefs.getString("email", null).orEmpty(), prefs.getString("refreshToken", null).orEmpty())
    }
    private val _state = MutableStateFlow(AccountState(login?.email, savedAt = prefs.getLong("savedAt", 0).takeIf { it > 0 }))
    val state = _state.asStateFlow()

    init {
        if (available) scope.launch {
            repo.syncChanges().collect { if (login != null) syncSoon() }
        }
    }

    /** Called when the app is opened, and when it's left. Nothing puts this off, as the app may be closed any moment. */
    fun syncNow() {
        if (available && login != null) scope.launch { sync() }
    }

    /** Waits for a pause, so that a run of scans is sent in one go. */
    @Synchronized
    private fun syncSoon() {
        waiting?.cancel()
        waiting = scope.launch {
            delay(QUIET_MS)
            // From here on it isn't to be cancelled by the next change.
            scope.launch { sync(quiet = true) }
        }
    }

    private suspend fun sync(quiet: Boolean = false, first: FirstSync? = null) = lock.withLock {
        val current = login ?: return@withLock
        if (_state.value.choosing && first == null) return@withLock
        try {
            if (quiet && !sync.hasChanges()) return@withLock
            _state.update { it.copy(working = true, error = null) }
            sync.sync(current, first)
            val now = System.currentTimeMillis()
            prefs.edit { putLong("savedAt", now) }
            _state.update { it.copy(savedAt = now, choosing = false) }
            friends.afterSync()
            register()
            repo.downloadMissingCards { left -> _state.update { it.copy(cardsToGet = left) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChoiceNeededException) {
            _state.update { it.copy(choosing = true) }
        } catch (e: LoggedOutException) {
            clearLogin()
            friends.forget()
            _state.value = AccountState(error = "You've been logged out. Log in again to carry on saving.")
        } catch (e: AccountException) {
            _state.update { it.copy(error = e.message) }
        } catch (e: IOException) {
            _state.update { it.copy(error = "Couldn't reach your account. Trying again shortly.") }
            retry()
        } finally {
            _state.update { it.copy(working = false, cardsToGet = 0) }
        }
    }

    /** Unless a change is about to try anyway. */
    @Synchronized
    private fun retry() {
        if (waiting?.isActive != true) waiting = scope.launch {
            delay(RETRY_MS)
            scope.launch { sync() }
        }
    }

    fun logIn(email: String, password: String) = act { start(firebase.logIn(email.trim(), password)) }
    /** [name] is what friends will see. */
    fun signUp(email: String, password: String, name: String = "") = act {
        start(firebase.signUp(email.trim(), password).also { friends.setFirstName(it.uid, name) })
    }

    /** Called for a new token too. */
    fun registerPhone() { registered = null; if (available) scope.launch { register() } }

    /** Tells the server where to reach this phone, or no longer to. Without it, the phone still looks for news now and then. */
    private suspend fun register(wanted: Boolean = news.wanted()) {
        val current = login ?: return
        if (registered == current.uid to wanted) return
        try {
            val token = phoneToken() ?: return
            val id = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
            firebase.write(current, listOf(Write("devices/${current.uid}/phones/$id", if (wanted) mapOf("token" to token) else null)))
            registered = current.uid to wanted
        } catch (e: IOException) {
            // Tried again after the next sync.
        }
    }

    private suspend fun start(new: Login) {
        // Whoever was logged in before keeps their own.
        sync.switchTo(new)
        login = new
        prefs.edit { putString("uid", new.uid); putString("email", new.email); putString("refreshToken", new.refreshToken); remove("savedAt") }
        _state.value = AccountState(new.email, working = true)
        syncNow()
    }

    fun choose(first: FirstSync) { scope.launch { sync(first = first) } }

    fun resetPassword(email: String) = act {
        firebase.sendPasswordReset(email.trim())
        // Firebase doesn't say whether there's such an account.
        _state.update { it.copy(message = "If there's an account for ${email.trim()}, an email is on its way with a link to choose a new password.") }
    }

    /** Everything stays on the phone until someone else logs in, and is theirs again when they do. */
    fun logOut() = act {
        // The last changes may not have been sent yet. If they can't be now, they're kept here.
        login?.takeIf { !_state.value.choosing }?.let {
            try { sync.sync(it) } catch (e: IOException) { } catch (e: ChoiceNeededException) { }
        }
        register(wanted = false)
        clearLogin()
        friends.forget()
        _state.value = AccountState()
    }

    /** Deletes everything in the account, here and online, but not the account. */
    fun empty() = act {
        val current = login?.takeIf { !_state.value.choosing } ?: return@act
        sync.clear(current)
        val now = System.currentTimeMillis()
        prefs.edit { putLong("savedAt", now) }
        _state.update { it.copy(savedAt = now, message = "This account is empty now.") }
        friends.afterSync()
    }

    /** Deletes the account and everything saved in it, but nothing on the phone. */
    fun deleteAccount(password: String) = act {
        val fresh = firebase.logIn(login?.email ?: return@act, password)
        friends.deleteData(fresh)
        firebase.deleteData(fresh)
        firebase.deleteLogin(fresh)
        sync.forget()
        clearLogin()
        news.forget(fresh.uid)
        _state.value = AccountState(message = "Your account has been deleted. Everything is still on this phone.")
    }

    private fun clearLogin() {
        login = null
        registered = null
        prefs.edit { clear() }
        news.clear()
    }

    private fun act(block: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                _state.update { it.copy(working = true, error = null, message = null) }
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AccountException) {
                    _state.update { it.copy(error = e.message) }
                } catch (e: IOException) {
                    _state.update { it.copy(error = "Couldn't connect. Check your connection and try again.") }
                } finally {
                    _state.update { it.copy(working = false) }
                }
            }
        }
    }

    private companion object {
        const val QUIET_MS = 15_000L
        const val RETRY_MS = 60_000L
    }
}
