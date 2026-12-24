package com.mtgscanner.app

import com.mtgscanner.app.sync.Document
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.LoggedOutException
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.newId

data class Rating(val deck: String, val author: String, val name: String, val stars: Int)
data class Comment(val id: String, val deck: String, val author: String, val name: String, val text: String, val at: Long)

/** What friends think of someone's decks. */
data class Reviews(val ratings: List<Rating>, val comments: List<Comment>) {
    fun of(deck: String) = Reviews(ratings.filter { it.deck == deck }, comments.filter { it.deck == deck })
    val average get() = if (ratings.isEmpty()) null else ratings.map { it.stars }.average()
    /** Such as "★ 4.5 (2) · 3 comments", or null if there's nothing yet. */
    val summary: String?
        get() = listOfNotNull(
            average?.let { "★ %.1f (%d)".format(it, ratings.size) },
            comments.size.takeIf { it > 0 }?.let { if (it == 1) "1 comment" else "$it comments" },
        ).joinToString(" · ").ifEmpty { null }
}

/**
 * Ratings and comments on decks, kept with the decks' owner. Everyone who may see the owner's decks can read and add
 * them. They end with the friendship.
 */
class DeckReviews(private val firebase: FirebaseClient, private val login: () -> Login?) {

    /** Null when the owner's decks aren't shared with the user. */
    suspend fun of(owner: String): Reviews? {
        val login = login() ?: return null
        return try {
            Reviews(
                firebase.find(login, "reviews/$owner/ratings").mapNotNull { d ->
                    d.text("stars").toIntOrNull()?.takeIf { it in 1..MAX_STARS }?.let { Rating(d.text("deck"), d.author(), d.name(), it) }
                },
                firebase.find(login, "reviews/$owner/comments").map { d ->
                    Comment(d.name, d.text("deck"), d.author(), d.name(), d.text("text").take(MAX_COMMENT), (d.text("at").toLongOrNull() ?: 0).coerceIn(0, System.currentTimeMillis()))
                }.sortedByDescending { it.at },
            )
        } catch (e: NotAllowedException) {
            null
        }
    }

    /** One rating each. Null takes it back. */
    suspend fun rate(owner: String, deck: String, stars: Int?) {
        val login = login() ?: throw LoggedOutException()
        val path = "reviews/$owner/ratings/${deck}_${login.uid}"
        firebase.write(login, listOf(Write(path, stars?.let { signed(login, deck) + ("stars" to "$it") })))
    }

    suspend fun comment(owner: String, deck: String, text: String) {
        val login = login() ?: throw LoggedOutException()
        val fields = signed(login, deck) + mapOf("text" to text.trim().take(MAX_COMMENT), "at" to System.currentTimeMillis().toString())
        firebase.write(login, listOf(Write("reviews/$owner/comments/${newId()}", fields, exists = false)))
    }

    suspend fun delete(owner: String, comment: Comment) {
        firebase.write(login() ?: throw LoggedOutException(), listOf(Write("reviews/$owner/comments/${comment.id}", null)))
    }

    /** The rules want the name that friends know the user by, which another phone may have changed. */
    private suspend fun signed(login: Login, deck: String): Map<String, Any> {
        val name = firebase.read(login, listOf("profiles/${login.uid}")).single()?.text("name").orEmpty()
        return mapOf("deck" to deck, "users" to listOf(login.uid), "name" to name)
    }

    private fun Document.author() = (fields["users"] as? List<*>)?.firstOrNull() as? String ?: ""
    private fun Document.name() = text("name").take(MAX_FRIEND_NAME).ifBlank { "Someone" }

    /** Everything on [owner]'s decks, or only what [author] wrote. */
    internal suspend fun paths(login: Login, owner: String, author: String? = null): List<String> = try {
        listOf("ratings", "comments").flatMap { firebase.find(login, "reviews/$owner/$it", member = author) }.map { it.path }
    } catch (e: NotAllowedException) {
        emptyList()
    }

    companion object {
        const val MAX_STARS = 5
        const val MAX_COMMENT = 500
    }
}
