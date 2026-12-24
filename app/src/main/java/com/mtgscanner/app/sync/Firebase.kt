package com.mtgscanner.app.sync

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Which Firebase project holds the accounts. These only name it: firestore.rules is what keeps data private. */
data class FirebaseProject(
    val id: String,
    val apiKey: String,
    val auth: String = "https://identitytoolkit.googleapis.com/v1",
    val tokens: String = "https://securetoken.googleapis.com/v1",
    val store: String = "https://firestore.googleapis.com/v1",
) {
    companion object {
        /** Leave the id blank to hide accounts from the app. */
        val LIVE = FirebaseProject(id = "scrywolf-c46e7", apiKey = "AIzaSyCt41A1oEytXdTXljUQVgwffV5r3cVONiM")
    }
}

/** A login. The [refreshToken] stays valid until the password changes or the account goes. */
data class Login(val uid: String, val email: String, val refreshToken: String)

/** Something to tell the user. */
open class AccountException(message: String) : IOException(message)

/** The login no longer works, so the user has to log in again. */
class LoggedOutException : AccountException("Please log in again.")

/** Another device saved at the same moment. */
class ConflictException : IOException()

/** The first document of an account: which parts exist, how recent they are, and the latest saves. */
data class Head(val revisions: List<Long>, val saves: List<String>, val format: Int, val updateTime: String)

/** Talks to Firebase's login service and its Firestore database. */
class FirebaseClient(private val project: FirebaseProject) {

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private var token: String? = null
    private var tokenOwner: String? = null
    private var tokenExpires = 0L

    // ---------- Logging in ----------

    suspend fun signUp(email: String, password: String) = authenticate("signUp", email, password)
    suspend fun logIn(email: String, password: String) = authenticate("signInWithPassword", email, password)

    private suspend fun authenticate(action: String, email: String, password: String): Login {
        val answer = auth(action, JSONObject().put("email", email).put("password", password).put("returnSecureToken", true))
        val login = Login(answer.getString("localId"), answer.optString("email", email), answer.getString("refreshToken"))
        remember(login.uid, answer.getString("idToken"), answer.getString("expiresIn"))
        return login
    }

    suspend fun sendPasswordReset(email: String) {
        auth("sendOobCode", JSONObject().put("requestType", "PASSWORD_RESET").put("email", email))
    }

    /** Firebase asks for a recent login before this. */
    suspend fun deleteLogin(login: Login) {
        auth("delete", JSONObject().put("idToken", token(login)))
        token = null
    }

    private suspend fun auth(action: String, body: JSONObject): JSONObject {
        val (code, text) = post("${project.auth}/accounts:$action?key=${project.apiKey}", body)
        if (code in 200..299) return JSONObject(text)
        val error = errorIn(text).orEmpty()
        throw when {
            "EMAIL_EXISTS" in error -> AccountException("There's already an account with this email. Log in instead.")
            "INVALID_LOGIN" in error || "INVALID_PASSWORD" in error || "EMAIL_NOT_FOUND" in error ->
                AccountException("The email or password isn't right.")
            "INVALID_EMAIL" in error || "MISSING_EMAIL" in error -> AccountException("That isn't an email address.")
            "WEAK_PASSWORD" in error || "PASSWORD_DOES_NOT_MEET" in error -> AccountException("Choose a longer password.")
            "TOO_MANY_ATTEMPTS" in error -> AccountException("Too many tries. Wait a while, or reset your password.")
            "USER_DISABLED" in error -> AccountException("This account has been turned off.")
            "TOKEN" in error || "USER_NOT_FOUND" in error -> LoggedOutException()
            else -> IOException("Firebase said: ${error.ifEmpty { "HTTP $code" }}")
        }
    }

    private fun remember(uid: String, newToken: String, seconds: String) {
        token = newToken
        tokenOwner = uid
        tokenExpires = System.currentTimeMillis() + (seconds.toLong() - 300) * 1000
    }

    /** A token for the database. Each lasts an hour. */
    private suspend fun token(login: Login): String {
        token?.takeIf { tokenOwner == login.uid && System.currentTimeMillis() < tokenExpires }?.let { return it }
        val body = JSONObject().put("grant_type", "refresh_token").put("refresh_token", login.refreshToken)
        val (code, text) = post("${project.tokens}/token?key=${project.apiKey}", body)
        // Only these mean the login itself is no good, rather than the service having trouble.
        val error = errorIn(text).orEmpty()
        if (code == 400 && listOf("TOKEN_EXPIRED", "USER_", "INVALID_REFRESH_TOKEN").any { it in error }) throw LoggedOutException()
        if (code !in 200..299) throw IOException("Firebase said: ${error.ifEmpty { "HTTP $code" }}")
        val answer = JSONObject(text)
        remember(login.uid, answer.getString("id_token"), answer.getString("expires_in"))
        return token!!
    }

    // ---------- Database ----------

    private val documents = "projects/${project.id}/databases/(default)/documents"
    private fun headName(login: Login) = "$documents/users/${login.uid}"
    private fun partName(login: Login, part: Int) = "${headName(login)}/parts/$part"

    /** Null for an account that has nothing saved. */
    suspend fun head(login: Login): Head? = documents(login, listOf(headName(login))).single()?.let(::parseHead)

    /** The contents of [parts], and the head they belong with. */
    suspend fun parts(login: Login, parts: List<Int>): Pair<Head?, List<ByteArray>> {
        val found = documents(login, listOf(headName(login)) + parts.map { partName(login, it) })
        return found.first()?.let(::parseHead) to found.drop(1).map {
            Base64.decode(it?.getJSONObject("fields")?.getJSONObject("data")?.getString("bytesValue").orEmpty(), Base64.DEFAULT)
        }
    }

    /** Saves [parts] along with the new head. All or nothing, and only if the head is still [old]. */
    suspend fun save(login: Login, old: Head?, revisions: List<Long>, saves: List<String>, parts: Map<Int, ByteArray>) {
        fun text(value: String) = JSONObject().put("stringValue", value)
        val writes = JSONArray()
        writes.put(
            JSONObject().put(
                "update",
                JSONObject().put("name", headName(login)).put(
                    "fields",
                    JSONObject().put("format", text("${Kind.FORMAT}")).put("revisions", text(revisions.joinToString(",")))
                        .put("saves", text(saves.joinToString(","))),
                ),
            ).put("currentDocument", if (old == null) JSONObject().put("exists", false) else JSONObject().put("updateTime", old.updateTime))
        )
        parts.forEach { (part, data) ->
            val bytes = JSONObject().put("bytesValue", Base64.encodeToString(data, Base64.NO_WRAP))
            writes.put(JSONObject().put("update", JSONObject().put("name", partName(login, part)).put("fields", JSONObject().put("data", bytes))))
        }
        commit(login, writes)
    }

    suspend fun deleteData(login: Login) {
        val writes = JSONArray()
        (0 until PARTS).forEach { writes.put(JSONObject().put("delete", partName(login, it))) }
        writes.put(JSONObject().put("delete", headName(login)))
        commit(login, writes)
    }

    private suspend fun commit(login: Login, writes: JSONArray) {
        val (code, text) = post("${project.store}/$documents:commit", JSONObject().put("writes", writes), token(login))
        if (code in 200..299) return
        val status = statusIn(text)
        if (status in setOf("ABORTED", "FAILED_PRECONDITION", "ALREADY_EXISTS", "NOT_FOUND")) throw ConflictException()
        throw storeError(code, text)
    }

    /** All read at one moment. Null for those that don't exist. */
    private suspend fun documents(login: Login, names: List<String>): List<JSONObject?> {
        val (code, text) = post("${project.store}/$documents:batchGet", JSONObject().put("documents", JSONArray(names)), token(login))
        if (code !in 200..299) throw storeError(code, text)
        val answers = JSONArray(text)
        val found = (0 until answers.length()).mapNotNull { answers.getJSONObject(it).optJSONObject("found") }.associateBy { it.getString("name") }
        return names.map { found[it] }
    }

    private fun parseHead(document: JSONObject): Head {
        fun text(field: String) = document.getJSONObject("fields").getJSONObject(field).getString("stringValue")
        return Head(
            text("revisions").split(",").map { it.toLong() }, text("saves").split(",").filter { it.isNotEmpty() },
            text("format").toInt(), document.getString("updateTime"),
        )
    }

    private fun storeError(code: Int, text: String): IOException = when (code) {
        401 -> { token = null; IOException("Firebase didn't accept the login") }
        403 -> AccountException("The account's data can't be opened. The database's rules may need setting up.")
        404 -> AccountException("The account database hasn't been created yet.")
        429 -> AccountException("The free limit for today has been reached. Saving carries on tomorrow.")
        else -> IOException("Firebase said: ${errorIn(text) ?: "HTTP $code"}")
    }

    // Errors come as an object, or as a list holding one.
    private fun error(text: String): JSONObject? = try {
        (if (text.trimStart().startsWith("[")) JSONArray(text).getJSONObject(0) else JSONObject(text)).optJSONObject("error")
    } catch (e: JSONException) {
        null
    }
    private fun errorIn(text: String) = error(text)?.optString("message")
    private fun statusIn(text: String) = error(text)?.optString("status")

    private suspend fun post(url: String, body: JSONObject, token: String? = null): Pair<Int, String> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url.toHttpUrl()).post(body.toString().toRequestBody("application/json".toMediaType()))
        if (token != null) request.header("Authorization", "Bearer $token")
        http.newCall(request.build()).execute().use { it.code to it.body?.string().orEmpty() }
    }

    companion object {
        /** Records are spread over this many documents, so that a change only sends the parts it touches. */
        const val PARTS = 32
    }
}
