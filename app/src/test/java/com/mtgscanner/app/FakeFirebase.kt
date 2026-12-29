package com.mtgscanner.app

import com.mtgscanner.app.sync.FirebaseProject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject

/** As much of Firebase as the app uses, in memory. */
class FakeFirebase : Dispatcher() {
    private class User(val uid: String, val email: String, var password: String)

    private val server = MockWebServer().also { it.dispatcher = this; it.start() }
    private val users = ArrayList<User>()
    private val documents = HashMap<String, JSONObject>()
    private var clock = 0L
    /** Carries out the next save, but breaks the connection before saying so. */
    @Volatile var loseNextAnswer = false
    @Volatile var saves = 0
    /** Runs once, just before the next save. */
    @Volatile var beforeSave: (() -> Unit)? = null

    val project = server.url("").toString().trimEnd('/').let { FirebaseProject("test", "key", "$it/auth", "$it/tokens", "$it/store") }

    @Volatile var offline = false
    fun paths() = synchronized(this) { documents.keys.map { it.substringAfter("/documents/") } }
    /** As if someone else had saved it. */
    fun put(path: String, texts: Map<String, String>) = synchronized(this) {
        val name = documents.keys.first().substringBefore("/documents/") + "/documents/" + path
        val fields = JSONObject(texts.mapValues { JSONObject().put("stringValue", it.value) })
        documents[name] = JSONObject().put("name", name).put("fields", fields).put("updateTime", "t${++clock}")
    }
    fun documentCount() = synchronized(this) { documents.size }
    fun setFormat(format: Int) = synchronized(this) {
        documents.values.first { it.getJSONObject("fields").has("format") }.getJSONObject("fields").getJSONObject("format").put("stringValue", "$format")
    }
    fun removeUsers() = synchronized(this) { users.clear() }
    fun close() = server.shutdown()

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (offline) return MockResponse().setResponseCode(503)
        val path = request.requestUrl!!.encodedPath
        val body = JSONObject(request.body.readUtf8())
        if (path.endsWith(":commit")) beforeSave?.let { beforeSave = null; it() }
        return synchronized(this) {
            when {
                path.startsWith("/auth/") -> auth(path.substringAfter("accounts:"), body)
                path == "/tokens/token" -> user(body.getString("refresh_token"))?.let {
                    answer(JSONObject().put("id_token", it.uid).put("expires_in", "3600"))
                } ?: error(400, "INVALID_REFRESH_TOKEN")
                else -> {
                    val uid = user(request.getHeader("Authorization")!!.removePrefix("Bearer "))?.uid
                    if (uid == null) error(401, "bad token", "UNAUTHENTICATED") else store(path, uid, body)
                }
            }
        }
    }

    private fun user(uid: String) = users.find { it.uid == uid }

    private fun auth(action: String, body: JSONObject): MockResponse {
        val email = body.optString("email")
        val known = users.find { it.email == email }
        fun login(user: User) = answer(
            JSONObject().put("localId", user.uid).put("email", user.email).put("idToken", user.uid).put("refreshToken", user.uid).put("expiresIn", "3600")
        )
        return when (action) {
            "signUp" -> if (known != null) error(400, "EMAIL_EXISTS")
            else login(User("u${++clock}", email, body.getString("password")).also { users += it })
            "signInWithPassword" -> if (known?.password == body.getString("password")) login(known!!) else error(400, "INVALID_LOGIN_CREDENTIALS")
            "delete" -> { users.removeAll { it.uid == body.getString("idToken") }; answer(JSONObject()) }
            else -> answer(JSONObject())
        }
    }

    private fun store(path: String, uid: String, body: JSONObject): MockResponse {
        fun data(path: String) = documents.entries.find { it.key.endsWith("/documents/$path") }?.value?.getJSONObject("fields")
        fun friendship(other: String) = data("friends/" + listOf(uid, other).sorted().joinToString("_"))
        fun friend(other: String) = friendship(other)?.getJSONObject("accepted")?.getBoolean("booleanValue") == true
        // About what firestore.rules says. The emulator goes by the real ones.
        fun allowed(name: String, reading: Boolean = false, write: JSONObject? = null): Boolean {
            val p = name.substringAfter("/documents/").split("/")
            return when (p[0]) {
                "users", "devices" -> p[1] == uid
                "profiles" -> p[1] == uid || reading && friendship(p[1]) != null
                "codes" -> true
                "friends" -> uid in p[1].split("_")
                "shares" -> p[1] == uid || (if (p[2] == "with") p[3] == uid else reading && friend(p[1]) &&
                    data("shares/${p[1]}/with/$uid")?.optJSONObject(p[3])?.optBoolean("booleanValue") == true)
                "reviews" -> p[1] == uid || friend(p[1]) && data("shares/${p[1]}/with/$uid")?.optJSONObject("decks")?.optBoolean("booleanValue") == true ||
                    "\"$uid\"" in documents[name]?.getJSONObject("fields")?.getJSONObject("users").toString()
                "games" -> p[1] == uid || data("games/${p[1]}").let { g -> if (g == null) reading else "\"$uid\"" in g.getJSONObject("players").toString() }
                "tables" -> p[1] == uid || (if (p.size > 2) p[3] == uid && (reading || friend(p[1]) || write?.has("delete") == true) else reading && friend(p[1]))
                "invites" -> true
                "groups" -> {
                    val group = data("groups/${p[1]}")
                    val inside = group != null && "\"$uid\"" in group.getJSONObject("users").toString()
                    val proof = write?.optJSONObject("update")?.getJSONObject("fields")?.optJSONObject("proof")?.getString("stringValue")
                    inside || !reading && if (p.size > 2) p[2] == "members" && p[3] == uid else group == null || proof == group.getJSONObject("code").getString("stringValue")
                }
                "inbox" -> p[1] == uid || !reading && friend(p[1])
                else -> false
            }
        }
        if (path.endsWith(":runQuery")) {
            val query = body.getJSONObject("structuredQuery")
            val collection = path.removePrefix("/store/").removeSuffix(":runQuery") + "/" + query.getJSONArray("from").getJSONObject(0).getString("collectionId")
            val member = query.optJSONObject("where")?.getJSONObject("fieldFilter")?.getJSONObject("value")?.getString("stringValue")
            val found = documents.filter { (name, d) ->
                name.substringBeforeLast("/") == collection && (member == null || "\"$member\"" in d.getJSONObject("fields").getJSONObject("users").toString())
            }
            if (member == null && !allowed("$collection/any", reading = true) || !found.keys.all { allowed(it, reading = true) }) return error(403, "no", "PERMISSION_DENIED")
            return answer(JSONArray(found.values.map { JSONObject().put("document", it) }.ifEmpty { listOf(JSONObject().put("readTime", "now")) }))
        }
        if (path.endsWith(":runAggregationQuery")) {
            val from = body.getJSONObject("structuredAggregationQuery").getJSONObject("structuredQuery").getJSONArray("from")
            val collection = path.removePrefix("/store/").removeSuffix(":runAggregationQuery") + "/" + from.getJSONObject(0).getString("collectionId")
            if (!allowed("$collection/any", reading = true)) return error(403, "no", "PERMISSION_DENIED")
            val n = JSONObject().put("integerValue", "${documents.keys.count { it.substringBeforeLast("/") == collection }}")
            return answer(JSONArray().put(JSONObject().put("result", JSONObject().put("aggregateFields", JSONObject().put("n", n)))))
        }
        if (path.endsWith(":batchGet")) {
            val names = body.getJSONArray("documents").let { a -> List(a.length(), a::getString) }
            if (!names.all { allowed(it, reading = true) }) return error(403, "no", "PERMISSION_DENIED")
            return answer(JSONArray(names.map { n -> documents[n]?.let { JSONObject().put("found", it) } ?: JSONObject().put("missing", n) }))
        }
        val writes = body.getJSONArray("writes").let { a -> List(a.length(), a::getJSONObject) }
        writes.forEach { write ->
            val name = write.optJSONObject("update")?.getString("name") ?: write.getString("delete")
            if (!allowed(name, write = write)) return error(403, "no", "PERMISSION_DENIED")
            val condition = write.optJSONObject("currentDocument") ?: return@forEach
            val time = documents[name]?.getString("updateTime")
            if (condition.has("exists") && condition.getBoolean("exists") && time == null) return error(404, "missing", "NOT_FOUND")
            if (condition.has("exists") && !condition.getBoolean("exists") && time != null) return error(409, "exists", "ALREADY_EXISTS")
            if (condition.has("updateTime") && condition.getString("updateTime") != time) return error(400, "changed", "FAILED_PRECONDITION")
        }
        clock++
        writes.forEach { write ->
            write.optJSONObject("update")?.let {
                val name = it.getString("name")
                if (write.has("updateMask")) documents[name]?.getJSONObject("fields")?.let { old ->
                    val fields = it.getJSONObject("fields")
                    old.keys().forEach { key -> if (!fields.has(key)) fields.put(key, old.get(key)) }
                }
                write.optJSONArray("updateTransforms")?.let { a -> List(a.length(), a::getJSONObject) }?.forEach { change ->
                    val list = it.getJSONObject("fields").getJSONObject(change.getString("fieldPath")).getJSONObject("arrayValue")
                    val old = list.getJSONArray("values").let { a -> List(a.length()) { i -> a.getJSONObject(i).getString("stringValue") } }
                    fun text(kind: String) = change.optJSONObject(kind)?.getJSONArray("values")?.getJSONObject(0)?.getString("stringValue")
                    val new = (old - listOfNotNull(text("removeAllFromArray")).toSet()) + listOfNotNull(text("appendMissingElements")?.takeIf { t -> t !in old })
                    it.getJSONObject("fields").put(change.getString("fieldPath"), JSONObject().put("arrayValue", JSONObject().put("values", JSONArray(new.map { t -> JSONObject().put("stringValue", t) }))))
                }
                documents[name] = it.put("updateTime", "t$clock")
            }
                ?: documents.remove(write.getString("delete"))
        }
        if (writes.any { "/documents/users/" in (it.optJSONObject("update")?.getString("name") ?: it.getString("delete")) }) saves++
        if (loseNextAnswer) {
            loseNextAnswer = false
            return MockResponse().setBody(" ".repeat(100_000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        return answer(JSONObject())
    }

    private fun answer(json: Any) = MockResponse().setBody(json.toString())
    private fun error(code: Int, message: String, status: String = "INVALID_ARGUMENT") =
        MockResponse().setResponseCode(code).setBody(JSONObject().put("error", JSONObject().put("message", message).put("status", status)).toString())
}
