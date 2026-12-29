package com.mtgscanner.app

import com.mtgscanner.app.sync.Document
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.LoggedOutException
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.newId

/** What a deck is like, from one end of a scale to the other. */
enum class Mood(val field: String, val low: String, val high: String) {
    SALT("salt", "Friendly", "Salty"),
    POWER("power", "Casual", "Cutthroat"),
    COMPLEX("complex", "Simple", "Complicated");

    /** Such as "Very salty", for an average from 1 to 5. */
    fun word(points: Double): String = when {
        points <= 1.5 -> "Very ${low.lowercase()}"
        points < 2.5 -> low
        points <= 3.5 -> "In between"
        points < 4.5 -> high
        else -> "Very ${high.lowercase()}"
    }
}

/** Has stars, moods or both. */
data class Rating(val deck: String, val author: String, val name: String, val stars: Int?, val moods: Map<Mood, Int> = emptyMap())
data class Comment(
    val id: String, val deck: String, val author: String, val name: String, val text: String, val at: Long,
    /** The comment that this one answers. */
    val replyTo: String? = null,
    /** The Scryfall id of a card that's suggested. */
    val card: String? = null,
    /** Who likes it. */
    val likes: Set<String> = emptySet(),
)

/** What friends think of someone's decks. */
data class Reviews(val ratings: List<Rating>, val comments: List<Comment>) {
    fun of(deck: String) = Reviews(ratings.filter { it.deck == deck }, comments.filter { it.deck == deck })
    val stars get() = ratings.mapNotNull { it.stars }
    val average get() = if (stars.isEmpty()) null else stars.average()
    fun average(mood: Mood): Double? = ratings.mapNotNull { it.moods[mood] }.let { if (it.isEmpty()) null else it.average() }
    /** Such as "Salty · Very casual", leaving out what's in between. */
    val moods: String?
        get() = Mood.entries.mapNotNull { m -> average(m)?.takeIf { it < 2.5 || it > 3.5 }?.let(m::word) }.joinToString(" · ").ifEmpty { null }

    /** The newest first, each with its answers in the order they came. An answer to something that's gone stands by itself. */
    val threads: List<Pair<Comment, List<Comment>>>
        get() {
            val ids = comments.map { it.id }.toSet()
            val (answers, others) = comments.partition { it.replyTo in ids }
            return others.sortedByDescending { it.at }.map { c -> c to answers.filter { it.replyTo == c.id }.sortedBy { it.at } }
        }

    /** Such as "★ 4.5 (2) · 3 comments", or null if there's nothing yet. */
    val summary: String?
        get() = listOfNotNull(
            average?.let { "★ %.1f (%d)".format(it, stars.size) } ?: ratings.size.takeIf { it > 0 }?.let { if (it == 1) "1 rating" else "$it ratings" },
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
            val likes = try {
                firebase.find(login, "reviews/$owner/likes").groupBy({ it.text("comment") }, { it.author() })
            } catch (e: NotAllowedException) {
                emptyMap() // The rules are from before there were any.
            }
            Reviews(
                firebase.find(login, "reviews/$owner/ratings").mapNotNull { d ->
                    fun points(field: String) = d.text(field).toIntOrNull()?.takeIf { it in 1..MAX_STARS }
                    val moods = Mood.entries.mapNotNull { m -> points(m.field)?.let { m to it } }.toMap()
                    Rating(d.text("deck"), d.author(), d.name(), points("stars"), moods).takeIf { it.stars != null || moods.isNotEmpty() }
                },
                firebase.find(login, "reviews/$owner/comments").map { d ->
                    Comment(
                        d.name, d.text("deck"), d.author(), d.name(), d.text("text").take(MAX_COMMENT), (d.text("at").toLongOrNull() ?: 0).coerceIn(0, System.currentTimeMillis()),
                        d.text("reply").ifEmpty { null }, d.text("card").ifEmpty { null }, likes[d.name].orEmpty().toSet(),
                    )
                }.sortedByDescending { it.at },
            )
        } catch (e: NotAllowedException) {
            null
        }
    }

    /** One rating each, which replaces the one before. With nothing in it, it's taken back. */
    suspend fun rate(owner: String, deck: String, stars: Int?, moods: Map<Mood, Int> = emptyMap()) {
        val login = login() ?: throw LoggedOutException()
        val path = "reviews/$owner/ratings/${deck}_${login.uid}"
        val given = moods.entries.associate { it.key.field to "${it.value}" } + (if (stars == null) emptyMap() else mapOf("stars" to "$stars"))
        firebase.write(login, listOf(Write(path, if (given.isEmpty()) null else signed(login, deck) + given)))
    }

    suspend fun comment(owner: String, deck: String, text: String, replyTo: String? = null, card: String? = null) {
        val login = login() ?: throw LoggedOutException()
        val fields = signed(login, deck) + mapOf("text" to text.trim().take(MAX_COMMENT), "at" to System.currentTimeMillis().toString()) +
            listOfNotNull(replyTo?.let { "reply" to it }, card?.let { "card" to it })
        firebase.write(login, listOf(Write("reviews/$owner/comments/${newId()}", fields, exists = false)))
    }

    suspend fun like(owner: String, comment: Comment, on: Boolean) {
        val login = login() ?: throw LoggedOutException()
        firebase.write(login, listOf(Write("reviews/$owner/likes/${comment.id}_${login.uid}", if (on) signed(login, comment.deck) + ("comment" to comment.id) else null)))
    }

    /** Its likes go too, as far as the user may delete them. */
    suspend fun delete(owner: String, comment: Comment) {
        val login = login() ?: throw LoggedOutException()
        val likes = comment.likes.filter { it == login.uid || owner == login.uid }
        firebase.write(login, listOf(Write("reviews/$owner/comments/${comment.id}", null)) + likes.map { Write("reviews/$owner/likes/${comment.id}_$it", null) })
    }

    /** The rules want the name that friends know the user by, which another phone may have changed. */
    private suspend fun signed(login: Login, deck: String): Map<String, Any> {
        val name = firebase.read(login, listOf("profiles/${login.uid}")).single()?.text("name").orEmpty()
        return mapOf("deck" to deck, "users" to listOf(login.uid), "name" to name)
    }

    private fun Document.author() = (fields["users"] as? List<*>)?.firstOrNull() as? String ?: ""
    private fun Document.name() = text("name").take(MAX_FRIEND_NAME).ifBlank { "Someone" }

    /** Everything on [owner]'s decks, or only what [author] wrote. */
    internal suspend fun paths(login: Login, owner: String, author: String? = null): List<String> =
        listOf("ratings", "comments", "likes").flatMap {
            try { firebase.find(login, "reviews/$owner/$it", member = author) } catch (e: NotAllowedException) { emptyList() }
        }.map { it.path }

    companion object {
        const val MAX_STARS = 5
        const val MAX_COMMENT = 500
    }
}
