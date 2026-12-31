package com.chaosparty.app.online

import com.chaosparty.app.online.net.*
import com.chaosparty.app.online.room.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** Records requests and answers from a script, so the REST clients are tested without a network. */
class FakeHttp(private val answer: (method: String, url: String, body: String?) -> HttpResponse) : Http {
    val calls = mutableListOf<Triple<String, String, String?>>()
    val headers = mutableListOf<Map<String, String>>()
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
        calls += Triple(method, url, body)
        this.headers += headers
        return answer(method, url, body)
    }
}

class RestClientTest {
    private val config = OnlineConfig(apiKey = "KEY", projectId = "p")

    @Test fun `values survive a Firestore round trip`() {
        val t = Instant.parse("2026-12-31T10:15:30.123456Z")
        val v = mapOf("s" to "தமிழ்", "n" to 42L, "i" to 7, "b" to true, "d" to 1.5, "t" to t, "z" to null,
            "l" to listOf("a", 1L), "m" to mapOf("x" to mapOf("y" to "z")), "e" to emptyMap<String, Any?>(), "el" to emptyList<Any?>())
        val back = FsValue.decodeFields(FsValue.encodeFields(v))
        assertEquals(v + ("i" to 7L), back)
        assertEquals("""{"integerValue":"7"}""", FsValue.encode(7).toString())
        // Empty containers as the server sends them.
        assertEquals(emptyList<Any?>(), FsValue.decode(Json.parseToJsonElement("""{"arrayValue":{}}""")))
        assertEquals(emptyMap<String, Any?>(), FsValue.decode(Json.parseToJsonElement("""{"mapValue":{}}""")))
    }

    @Test fun `field paths quote user ids that are not identifiers`() {
        assertEquals("votes.`9xY`.c", FsValue.path("votes", "9xY", "c"))
        assertEquals("players.abc_1", FsValue.path("players", "abc_1"))
        assertEquals("a.`we\\`ird`", FsValue.path("a", "we`ird"))
    }

    @Test fun `a masked update with server times and a precondition`() {
        val fs = FirestoreRest(FakeHttp { _, _, _ -> HttpResponse(200, "{}") }, config) { "tok" }
        val t = Instant.parse("2026-12-31T10:00:00Z")
        val w = fs.encodeWrite(FsWrite.Update("cp_rooms/ABCDEF", mapOf("votes" to mapOf("u1" to mapOf("r" to 3L, "c" to "a"))),
            mask = listOf("votes.u1.r", "votes.u1.c"), exists = true, serverTime = listOf("votes.u1.t"), updateTime = t))
        assertEquals("projects/p/databases/(default)/documents/cp_rooms/ABCDEF", w["update"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(listOf("votes.u1.r", "votes.u1.c"), w["updateMask"]!!.jsonObject["fieldPaths"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("REQUEST_TIME", w["updateTransforms"]!!.jsonArray[0].jsonObject["setToServerValue"]!!.jsonPrimitive.content)
        // updateTime wins over exists: Firestore allows only one precondition.
        assertEquals("""{"updateTime":"2026-12-31T10:00:00Z"}""", w["currentDocument"].toString())
        assertEquals("""{"delete":"projects/p/databases/(default)/documents/cp_rooms/X"}""", fs.encodeWrite(FsWrite.Delete("cp_rooms/X")).toString())
    }

    @Test fun `get returns null for a missing document, and errors carry the gRPC status`() = runBlocking {
        val http = FakeHttp { _, url, _ ->
            when {
                url.endsWith("/missing") -> HttpResponse(404, """{"error":{"code":404,"status":"NOT_FOUND"}}""")
                url.endsWith("/secret") -> HttpResponse(403, """{"error":{"code":403,"message":"Missing or insufficient permissions.","status":"PERMISSION_DENIED"}}""")
                url.endsWith(":commit") -> HttpResponse(400, """{"error":{"code":400,"status":"FAILED_PRECONDITION","message":"stale"}}""")
                else -> HttpResponse(200, """{"name":"x","fields":{"a":{"stringValue":"b"}},"updateTime":"2026-12-31T10:00:00.5Z"}""")
            }
        }
        val fs = FirestoreRest(http, config) { "tok" }
        assertNull(fs.get("cp_rooms/missing"))
        val d = fs.get("cp_rooms/ok")!!
        assertEquals(mapOf("a" to "b"), d.fields)
        assertEquals(Instant.parse("2026-12-31T10:00:00.5Z"), d.updateTime)
        assertEquals("Bearer tok", http.headers.last()["Authorization"])
        val denied = runCatching { fs.get("cp_rooms/secret") }.exceptionOrNull() as FsException
        assertTrue(denied.denied)
        val stale = runCatching { fs.commit(emptyList()) }.exceptionOrNull() as FsException
        assertTrue(stale.conflict)
        assertEquals("https://firestore.googleapis.com/v1/projects/p/databases/(default)/documents:commit", http.calls.last().second)
    }

    // ---------- anonymous auth ----------

    private fun authHttp(signUps: MutableList<String>, refreshCode: Int = 200) = FakeHttp { _, url, body ->
        when {
            url.contains("accounts:signUp") -> {
                val uid = "uid${signUps.size + 1}"
                signUps += uid
                HttpResponse(200, """{"localId":"$uid","idToken":"id-$uid","refreshToken":"rt-$uid","expiresIn":"3600"}""")
            }
            url.contains("/v1/token") -> if (refreshCode != 200) HttpResponse(refreshCode, """{"error":{"message":"TOKEN_EXPIRED"}}""")
                else HttpResponse(200, """{"user_id":"uid1","id_token":"fresh","refresh_token":"rt2","expires_in":"3600"}""")
            else -> HttpResponse(500, "")
        }
    }

    @Test fun `signs up once and keeps the same user across restarts`() = runBlocking {
        val ups = mutableListOf<String>()
        val store = MemorySessionStore()
        var clock = 1_000_000L
        val http = authHttp(ups)
        val a = AnonAuth(http, config, store) { clock }
        assertEquals("uid1", a.session().uid)
        assertEquals("id-uid1", a.token())
        assertTrue(http.calls.first().second.startsWith("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=KEY"))
        // A new process with the same store: same user, no new sign-up.
        val b = AnonAuth(http, config, store) { clock }
        assertEquals("uid1", b.session().uid)
        assertEquals(listOf("uid1"), ups)
        // Near expiry: refreshed with the refresh token, same uid.
        clock += 58 * 60_000
        assertEquals("fresh", b.token())
        assertEquals("rt2", store.load()!!.refreshToken)
        assertTrue(http.calls.last().third!!.contains("\"grant_type\":\"refresh_token\""))
        assertEquals(listOf("uid1"), ups)
    }

    @Test fun `a revoked refresh token starts a new anonymous user`() = runBlocking {
        val ups = mutableListOf<String>()
        val store = MemorySessionStore(AuthSession("old", "x", "rt", expiresAt = 0))
        val a = AnonAuth(authHttp(ups, refreshCode = 400), config, store) { 1L }
        assertEquals("uid1", a.session().uid)
        assertEquals("uid1", store.load()!!.uid)
    }

    @Test fun `a network failure during refresh is reported, not turned into a new user`() = runBlocking {
        val store = MemorySessionStore(AuthSession("old", "x", "rt", expiresAt = 0))
        val a = AnonAuth(FakeHttp { _, _, _ -> HttpResponse(503, "") }, config, store) { 1L }
        assertTrue(runCatching { a.session() }.exceptionOrNull() is AuthException)
        assertEquals("old", store.load()!!.uid)
    }

    // ---------- room client on the wire ----------

    @Test fun `a vote touches only the caller's entry, stamped with the request time`() = runBlocking {
        val http = FakeHttp { _, _, _ -> HttpResponse(200, """{"commitTime":"2026-12-31T10:00:01Z"}""") }
        val client = RoomClient(FirestoreRest(http, config) { "tok" }) { "9me" }
        assertEquals(Instant.parse("2026-12-31T10:00:01Z"), client.vote("ABCDEF", 4, "b"))
        val write = Json.parseToJsonElement(http.calls.single().third!!).jsonObject["writes"]!!.jsonArray.single().jsonObject
        assertEquals(listOf("votes.`9me`.r", "votes.`9me`.c"), write["updateMask"]!!.jsonObject["fieldPaths"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("votes.`9me`.t", write["updateTransforms"]!!.jsonArray.single().jsonObject["fieldPath"]!!.jsonPrimitive.content)
        assertEquals("""{"exists":true}""", write["currentDocument"].toString())
        val fields = FsValue.decodeFields(write["update"]!!.jsonObject["fields"]!!.jsonObject)
        assertEquals(mapOf("votes" to mapOf("9me" to mapOf("r" to 4L, "c" to "b"))), fields)
    }

    @Test fun `creating retries when a code is taken`() = runBlocking {
        var n = 0
        val http = FakeHttp { _, _, _ -> if (n++ == 0) HttpResponse(409, """{"error":{"status":"ALREADY_EXISTS"}}""") else HttpResponse(200, "{}") }
        val client = RoomClient(FirestoreRest(http, config) { "tok" }) { "me" }
        val code = client.create(Profile("Asha", 2, "hi"), OnlineGame.MOST_LIKELY, com.chaosparty.app.domain.model.AgeTier.KIDS, emptyList(), 5,
            Instant.parse("2026-12-31T10:00:00Z"), kotlin.random.Random(1))
        assertTrue(Room.isCode(code))
        assertEquals(2, http.calls.size)
        val doc = Json.parseToJsonElement(http.calls.last().third!!).jsonObject["writes"]!!.jsonArray.single().jsonObject["update"]!!.jsonObject
        assertTrue(doc["name"]!!.jsonPrimitive.content.endsWith("/cp_rooms/$code"))
    }

    @Test fun `the server clock follows commit times and Date headers`() = runBlocking {
        var local = 10_000L
        val clock = ServerClock { local }
        clock.observe(Instant.ofEpochMilli(70_000), sentAt = 10_000, receivedAt = 10_200, precise = true)
        assertEquals(70_000 - 10_100, clock.offsetMs)
        local = 20_000
        assertEquals(Instant.ofEpochMilli(20_000 + 59_900), clock.now())
        // A coarse Date header never overrides a precise commit time.
        val http = clock.wrap(FakeHttp { _, _, _ -> HttpResponse(200, "{}", mapOf("date" to "Thu, 31 Dec 2026 10:00:00 GMT")) })
        http.send("GET", "x", emptyMap(), null)
        assertEquals(70_000 - 10_100, clock.offsetMs)
        val fresh = ServerClock { local }
        fresh.wrap(FakeHttp { _, _, _ -> HttpResponse(200, "{}", mapOf("date" to "Thu, 31 Dec 2026 10:00:00 GMT")) }).send("GET", "x", emptyMap(), null)
        assertEquals(Instant.parse("2026-12-31T10:00:00.500Z").toEpochMilli() - 20_000, fresh.offsetMs)
    }
}
