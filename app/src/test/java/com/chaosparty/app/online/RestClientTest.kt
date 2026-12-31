package com.chaosparty.app.online

import com.chaosparty.app.online.net.*
import com.chaosparty.app.online.room.*
import kotlinx.coroutines.flow.toList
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
    private val config = OnlineConfig(apiKey = "KEY", databaseUrl = "https://db.example", namespace = "")

    @Test fun `the mirror applies stream puts and patches, and deletes empty branches`() {
        var m: JsonElement = JsonNull
        m = Mirror.put(m, "/", Json.parseToJsonElement("""{"meta":{"host":"a"},"players":{"a":{"seen":1}}}"""))
        m = Mirror.patch(m, "/players", Json.parseToJsonElement("""{"b":{"seen":2},"a/seen":3}"""))
        m = Mirror.put(m, "/votes/a", Json.parseToJsonElement("""{"r":1,"c":"b"}"""))
        assertEquals(Json.parseToJsonElement("""{"meta":{"host":"a"},"players":{"a":{"seen":3},"b":{"seen":2}},"votes":{"a":{"r":1,"c":"b"}}}"""), m)
        m = Mirror.put(m, "/votes/a", JsonNull)
        assertNull((m as JsonObject)["votes"])
        assertEquals(JsonNull, Mirror.put(m, "/", JsonNull))
    }

    @Test fun `rooms decode from the database tree, the truth option implicit`() {
        val room = RoomCodec.decode("ABCDEF", Json.parseToJsonElement("""{
            "meta":{"host":"a","game":"bluff_trivia","tier":"teen","packs":"funny,crazy","rounds":5,"base":2,"created":1000,"expires":99000},
            "seats":{"0":"a","1":"b"},
            "players":{"a":{"seat":0,"name":"Asha","avatar":3,"lang":"ta","joined":1000,"seen":5000},"b":{"seat":1,"name":"Ben","avatar":1,"lang":"es","joined":2000,"seen":5000}},
            "round":{"n":3,"phase":"vote","prompt":"tv-0001","deadline":9000,"opts":{"o1":{"b":true}},"order":"o1,T"},
            "votes":{"a":{"r":3,"c":"o1","t":4000}},"used":"tv-0001","kicked":{"z":true}}""".trimIndent()))!!
        assertEquals("a", room.hostUid)
        assertEquals(OnlineGame.BLUFF_TRIVIA, room.game)
        assertEquals(com.chaosparty.app.domain.model.AgeTier.TEENS, room.tier)
        assertEquals(listOf("funny", "crazy"), room.packs)
        assertEquals(1, room.roundInGame)
        assertEquals(mapOf("o1" to listOf("b"), "T" to emptyList()), room.round.options)
        assertEquals(listOf("o1", "T"), room.round.order)
        assertEquals("o1", room.vote("a")?.value)
        assertEquals(1, room.players["b"]?.seat)
        assertEquals(listOf("z"), room.kicked)
        assertEquals(Instant.ofEpochMilli(9000), room.round.deadline)
        assertNull(RoomCodec.decode("ABCDEF", JsonNull))
        // And back: empty fields left out, the truth not stored.
        val enc = RoomCodec.json(RoomCodec.encodeRound(room.round)).jsonObject
        assertEquals(setOf("n", "phase", "prompt", "deadline", "opts", "order"), enc.keys)
        assertEquals("""{"o1":{"b":true}}""", enc["opts"].toString())
    }

    @Test fun `requests carry the token, PATCH is a multi-path update and errors are classified`() = runBlocking {
        val http = FakeHttp { m, url, _ ->
            when {
                url.contains("/denied") -> HttpResponse(401, """{"error":"Permission denied"}""")
                url.contains("/stale") -> HttpResponse(401, """{"error":"Auth token is expired"}""")
                m == "PATCH" -> HttpResponse(200, """{"votes":{"9me":{"r":4,"c":"b","t":1767182400123}}}""")
                else -> HttpResponse(200, "null")
            }
        }
        val db = Rtdb(http, config, { "tok en" })
        assertEquals(JsonNull, db.get("cp_rooms/X"))
        assertEquals("https://db.example/cp_rooms/X.json?auth=tok+en", http.calls.last().second)
        val client = RoomClient(db) { "9me" }
        assertEquals(Instant.ofEpochMilli(1767182400123), client.vote("ABCDEF", 4, "b"))
        val (method, url, body) = http.calls.last()
        assertEquals("PATCH", method)
        assertTrue(url.startsWith("https://db.example/cp_rooms/ABCDEF.json"))
        assertEquals("""{"votes/9me":{"r":4,"c":"b","t":{".sv":"timestamp"}}}""", body)
        val denied = runCatching { db.get("denied") }.exceptionOrNull() as RtdbException
        assertTrue(denied.denied)
        val stale = runCatching { db.get("stale") }.exceptionOrNull() as RtdbException
        assertTrue(stale.expiredToken)
        assertFalse(stale.denied)
        // Emulator namespace.
        Rtdb(http, config.copy(namespace = "demo-x"), { null }).get("a")
        assertEquals("https://db.example/a.json?ns=demo-x", http.calls.last().second)
    }

    @Test fun `listen mirrors the event stream into rooms`() = runBlocking {
        val events = listOf(
            "put" to """{"path":"/","data":{"meta":{"host":"a","expires":9},"players":{"a":{"seat":0,"name":"Asha","seen":1}},"round":{"n":0,"phase":"lobby"}}}""",
            "keep-alive" to "null",
            "patch" to """{"path":"/players","data":{"b":{"seat":1,"name":"Ben","seen":2}}}""",
            "put" to """{"path":"/round/phase","data":"vote"}""",
        )
        val stream = EventStream { _, onEvent -> events.forEach { (e, d) -> if (!onEvent(e, d)) return@EventStream } }
        val db = Rtdb(FakeHttp { _, _, _ -> HttpResponse(200, "null") }, config, { "t" }, stream)
        val rooms = RoomClient(db) { "a" }.listen("ABCDEF").toList()
        assertEquals(3, rooms.size)
        assertEquals(setOf("a", "b"), rooms.last()!!.players.keys)
        assertEquals(Phase.VOTE, rooms.last()!!.round.phase)
    }

    @Test fun `a cancelled stream (access revoked) surfaces as denied`() = runBlocking {
        val stream = EventStream { _, onEvent -> onEvent("cancel", "null") }
        val db = Rtdb(FakeHttp { _, _, _ -> HttpResponse(200, "null") }, config, { "t" }, stream)
        val e = runCatching { db.listen("x").toList() }.exceptionOrNull()
        assertTrue("$e", e is RtdbException && e.denied)
    }

    @Test fun `joining takes the lowest free seat`() = runBlocking {
        val http = FakeHttp { m, url, _ -> if (m == "GET" && url.contains("/seats")) HttpResponse(200, """["a",null,"c"]""") else HttpResponse(200, "{}") }
        RoomClient(Rtdb(http, config, { "t" })) { "me" }.join("ABCDEF", Profile("Asha", 2, "hi"))
        val body = Json.parseToJsonElement(http.calls.last().third!!).jsonObject
        assertEquals(JsonPrimitive("me"), body["seats/1"])
        assertEquals(JsonPrimitive(1), body["players/me"]!!.jsonObject["seat"])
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

    @Test fun `creating retries when a code is taken`() = runBlocking {
        var n = 0
        val http = FakeHttp { _, _, _ -> if (n++ == 0) HttpResponse(401, """{"error":"Permission denied"}""") else HttpResponse(200, "{}") }
        val client = RoomClient(Rtdb(http, config, { "t" })) { "me" }
        val code = client.create(Profile("Asha", 2, "hi"), OnlineGame.MOST_LIKELY, com.chaosparty.app.domain.model.AgeTier.KIDS, emptyList(), 5,
            Instant.parse("2026-12-31T10:00:00Z"), kotlin.random.Random(1))
        assertTrue(Room.isCode(code))
        assertEquals(2, http.calls.size)
        assertEquals("PUT", http.calls.last().first)
        assertTrue(http.calls.last().second.contains("/cp_rooms/$code.json"))
        val doc = Json.parseToJsonElement(http.calls.last().third!!).jsonObject
        assertEquals(JsonPrimitive("me"), doc["seats"]!!.jsonObject["0"])
        assertEquals("""{".sv":"timestamp"}""", doc["meta"]!!.jsonObject["created"].toString())
    }

    @Test fun `the server clock follows echoed server times and Date headers`() = runBlocking {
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
