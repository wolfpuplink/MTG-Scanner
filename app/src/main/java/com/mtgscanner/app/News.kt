package com.mtgscanner.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.Login
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** What the user can be told about. Android has a channel for each. */
enum class NewsKind(val id: String, val label: String, /** What the keys start with. */ val prefix: String, val importance: Int) {
    REQUESTS("requests", "Friend requests", "friend:", NotificationManager.IMPORTANCE_DEFAULT),
    GAMES("games", "Game invitations", "game:", NotificationManager.IMPORTANCE_HIGH),
    REVIEWS("reviews", "Ratings and comments", "deck:", NotificationManager.IMPORTANCE_DEFAULT),
}

/**
 * Notifications of what friends do. The server only says that there's something, through [NewsPush]. In case it doesn't,
 * the phone looks now and then too: while the app is open, and through [NewsJob] when it isn't. Everything is told once.
 */
class News(
    private val context: Context, private val repo: Repository, private val firebase: FirebaseClient, private val friends: FriendsManager,
    private val login: () -> Login?,
) {
    private class Item(val key: String, val title: String, val text: String, val open: String = OPEN_FRIENDS)

    private val prefs = context.getSharedPreferences("news", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()
    private val _on = MutableStateFlow(NewsKind.entries.filter { prefs.getBoolean(it.id, true) }.toSet())
    val on = _on.asStateFlow()

    /** Whether the server has ever woken this phone. Then there's less need to look. */
    var pushed: Boolean
        get() = prefs.getBoolean("pushed", false)
        set(value) = prefs.edit { putBoolean("pushed", value) }

    /** While the app is in view it shows invitations itself. */
    @Volatile var appShown = false

    /** Whether Android lets the app show any. */
    fun allowed() = manager.areNotificationsEnabled()
    fun wanted() = login() != null && allowed() && _on.value.isNotEmpty()

    fun set(kind: NewsKind, on: Boolean) {
        _on.value = if (on) _on.value + kind else _on.value - kind
        prefs.edit {
            putBoolean(kind.id, on)
            // What comes in while they're off isn't told afterwards.
            if (kind == NewsKind.REVIEWS) prefs.all.keys.filter { it.startsWith(COUNTS) }.forEach { remove(it) }
        }
        if (!on) cancel { it.startsWith(kind.prefix) }
    }

    suspend fun check() = lock.withLock {
        val login = login()?.takeIf { wanted() } ?: return@withLock
        val kinds = _on.value
        try {
            if (NewsKind.REQUESTS in kinds || NewsKind.GAMES in kinds) {
                val (requests, tables) = friends.waiting(login, games = NewsKind.GAMES in kinds)
                if (NewsKind.REQUESTS in kinds) tell(login, NewsKind.REQUESTS, requests.map {
                    Item(NewsKind.REQUESTS.prefix + it.uid, "${it.name} wants to be friends", "Tap to answer.")
                })
                if (NewsKind.GAMES in kinds && !appShown) tell(login, NewsKind.GAMES, tables.map {
                    Item(NewsKind.GAMES.prefix + it.id, "${it.hostName} invited you to a game", "Tap to join.")
                })
            }
            if (NewsKind.REVIEWS in kinds) checkReviews(login)
        } catch (e: IOException) {
            // There's always a next time.
        }
    }

    /** Counting costs next to nothing, so everything is only fetched when there's a different number. */
    private suspend fun checkReviews(login: Login) {
        val counts = listOf("ratings", "comments").map { firebase.count(login, "reviews/${login.uid}/$it") }.joinToString(",")
        val before = prefs.getString(COUNTS + login.uid, null)
        if (counts == before) return
        val all = friends.reviews.of(login.uid) ?: return
        val decks = repo.decks.first().associateBy { it.id }
        // Friends write the deck's id, so it may be anything.
        suspend fun item(deck: String, id: String, what: String, text: String): Item {
            val known = repo.syncStore.localId(Kind.DECK, deck)?.let { decks[it] }
            return Item("${NewsKind.REVIEWS.prefix}$deck:$id", "$what ${known?.name ?: "one of your decks"}", text, if (known != null) OPEN_DECK + deck else OPEN_FRIENDS)
        }
        val items = all.ratings.map { r ->
            val stars = r.stars?.let { "★".repeat(it) + "☆".repeat(DeckReviews.MAX_STARS - it) }
            item(r.deck, r.author, "${r.name} rated", listOfNotNull(stars, Reviews(listOf(r), emptyList()).moods).joinToString(" · ").ifEmpty { "Tap to see." })
        } + all.comments.filter { it.author != login.uid }.sortedBy { it.at }.map { item(it.deck, it.id, "${it.name} commented on", it.text) }
        // What was there before the first look isn't news.
        tell(login, NewsKind.REVIEWS, items, quietly = before == null)
        prefs.edit { putString(COUNTS + login.uid, counts) }
    }

    /** [items] is all there is of this kind. Those that weren't there before are shown, and those that are gone are taken away. */
    private fun tell(login: Login, kind: NewsKind, items: List<Item>, quietly: Boolean = false) {
        if (this.login()?.uid != login.uid || kind !in _on.value) return
        val keys = items.map { it.key }.toSet()
        val old = synchronized(this) {
            val seen = seen(login.uid)
            prefs.edit { putStringSet(SEEN + login.uid, seen.filterNot { it.startsWith(kind.prefix) }.toSet() + keys) }
            seen
        }
        cancel { it.startsWith(kind.prefix) && it !in keys }
        if (!quietly) items.filter { it.key !in old }.forEach { show(kind, it) }
    }

    private fun seen(uid: String): Set<String> = prefs.getStringSet(SEEN + uid, null).orEmpty()

    /** The app shows these itself. */
    fun markSeen(kind: NewsKind, ids: List<String>) {
        val uid = login()?.uid ?: return
        val keys = ids.map { kind.prefix + it }.toSet()
        if (keys.isEmpty()) return
        synchronized(this) {
            val seen = seen(uid)
            if (!seen.containsAll(keys)) prefs.edit { putStringSet(SEEN + uid, seen + keys) }
        }
        cancel { it in keys }
    }

    /** What's said about this deck is on the screen. */
    fun deckOpened(deck: String) = cancel { it.startsWith("${NewsKind.REVIEWS.prefix}$deck:") }

    /** After logging out. What was told isn't told again to the same person. */
    fun clear() = cancel { true }
    fun forget(uid: String) = prefs.edit { remove(SEEN + uid); remove(COUNTS + uid) }

    private fun cancel(which: (String) -> Boolean) =
        manager.activeNotifications.mapNotNull { it.tag }.filter { tag -> NewsKind.entries.any { tag.startsWith(it.prefix) } && which(tag) }.forEach { manager.cancel(it, ID) }

    private fun show(kind: NewsKind, item: Item) {
        manager.createNotificationChannel(NotificationChannel(kind.id, kind.label, kind.importance))
        val intent = Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, item.open)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification: Notification = NotificationCompat.Builder(context, kind.id)
            .setSmallIcon(R.drawable.ic_notification).setColor(0xFF1F3E80.toInt())
            .setContentTitle(item.title).setContentText(item.text).setStyle(NotificationCompat.BigTextStyle().bigText(item.text))
            .setContentIntent(PendingIntent.getActivity(context, item.key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true).build()
        manager.notify(item.key, ID, notification)
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_FRIENDS = "friends"
        /** Followed by the deck's id in the account. */
        const val OPEN_DECK = "deck:"
        private const val SEEN = "seen "
        private const val COUNTS = "counts "
        private const val ID = 1
    }
}
