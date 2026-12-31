package com.chaosparty.app.online

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.online.net.*
import com.chaosparty.app.online.room.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.time.Instant
import java.util.Base64
import kotlin.random.Random

/**
 * The Realtime Database rules (stand-in shared rules + firebase/chaos-party.rules.jsonc, as built by
 * scripts/rules/build-test-rules.mjs) and the app's REST room client — writes and the event stream — end to end on the
 * local Database emulator. Run with scripts/test-online.sh (skipped when CP_DATABASE_EMULATOR is not set). Never
 * touches live Firebase.
 */
class EmulatorRoomTest {
    companion object {
        private val host: String? = System.getenv("CP_DATABASE_EMULATOR")
        private const val PROJECT = "demo-chaos-party"
        private const val NS = "demo-chaos-party-default-rtdb"
        private val config get() = OnlineConfig(apiKey = "demo", databaseUrl = "http://$host", namespace = NS)
        private val http = UrlConnectionHttp()
        private val owner = mapOf("Authorization" to "Bearer owner")

        @BeforeClass @JvmStatic fun loadRules() {
            if (host == null) return
            val built = listOf(File("../firebase/.build/database.rules.json"), File("firebase/.build/database.rules.json")).firstOrNull { it.exists() }
                ?: error("Run node scripts/rules/build-test-rules.mjs first (scripts/test-online.sh does)")
            val r = runBlocking { http.send("PUT", "http://$host/.settings/rules.json?ns=$NS", owner, built.readText()) }
            assertEquals("rules rejected: ${r.body}", 200, r.code)
        }

        /** An unsigned ID token for [uid]; the emulator accepts it without verifying a signature. */
        fun token(uid: String): String {
            val enc = Base64.getUrlEncoder().withoutPadding()
            val now = System.currentTimeMillis() / 1000
            val header = """{"alg":"none","typ":"JWT"}"""
            val payload = """{"iss":"https://securetoken.google.com/$PROJECT","aud":"$PROJECT","auth_time":$now,"user_id":"$uid","sub":"$uid","iat":$now,"exp":${now + 3600},"firebase":{"identities":{},"sign_in_provider":"anonymous"}}"""
            return enc.encodeToString(header.toByteArray()) + "." + enc.encodeToString(payload.toByteArray()) + "."
        }
    }

    private fun db(uid: String?) = Rtdb(http, config, { uid?.let(::token) })
    private fun client(uid: String) = RoomClient(db(uid)) { uid }
    private fun profile(name: String, avatar: Int = 1, lang: String = "en") = Profile(name, avatar, lang)
    private val random = Random(7)
    private val picker = PromptPicker { _, type, _ -> mapOf("truth" to "td-0001", "dare" to "td-0163")[type] ?: "ml-0001" }

    private fun admin(method: String, path: String, body: String? = null) =
        runBlocking { http.send(method, "http://$host/$path.json?ns=$NS", owner, body) }.also { assertEquals(it.body, 200, it.code) }

    @Before fun setUp() {
        assumeTrue("set CP_DATABASE_EMULATOR (scripts/test-online.sh)", host != null)
        admin("PUT", "cp_rooms", "null")
    }

    private fun denied(block: suspend () -> Unit) = runBlocking {
        val e = runCatching { block() }.exceptionOrNull()
        assertTrue("expected the rules to refuse this, got $e", e is RtdbException && e.denied)
    }

    private fun now() = Instant.now()

    /** A room with a host and [guests] joined players. */
    private fun room(vararg guests: String): String = runBlocking {
        val code = client("host").create(profile("Host"), OnlineGame.MOST_LIKELY, AgeTier.KIDS, listOf("funny"), 3, now(), random)
        guests.forEach { client(it).join(code, profile("Player $it")) }
        code
    }

    private fun read(code: String, uid: String = "host") = runBlocking { client(uid).get(code)!! }
    private fun hostPatch(code: String, patch: HostPatch, uid: String = "host") = runBlocking { client(uid).host(code, patch) }
    private fun raw(uid: String, code: String, values: Map<String, Any?>) = runBlocking { db(uid).update("cp_rooms/$code", values.mapValues { RoomCodec.json(it.value) }) }

    /** Host scoring exactly as the app does it: close the round, read once, write the result. */
    private fun scored(code: String, patch: (Room) -> HostPatch) {
        hostPatch(code, RoomMachine.close())
        hostPatch(code, patch(read(code)))
    }

    // ---------- reading, joining, size ----------

    @Test fun `only members read a room, joining makes it readable`() {
        val code = room()
        assertTrue(Room.isCode(code))
        assertEquals("Host", read(code).players["host"]?.name)
        denied { client("stranger").get(code) }
        denied { db(null).get("cp_rooms/$code") }
        denied { db("stranger").get("cp_rooms") } // nobody lists rooms
        runBlocking { client("stranger").join(code, profile("Stranger")) }
        assertEquals(2, read(code, "stranger").players.size)
    }

    @Test fun `a room holds at most 12 players`() {
        val code = room(*(1..11).map { "p$it" }.toTypedArray())
        assertEquals(12, read(code).players.size)
        assertEquals((0..11).toSet(), read(code).players.values.map { it.seat }.toSet())
        denied { client("p12").join(code, profile("Twelve")) }
        // A 13th seat number doesn't exist.
        denied { raw("p12", code, mapOf("seats/12" to "p12", "players/p12" to mapOf("seat" to 12L, "name" to "Twelve", "avatar" to 1L, "lang" to "en", "joined" to ServerTime, "seen" to ServerTime))) }
        // Someone leaves: their seat is free again.
        runBlocking { client("p5").leave(code, read(code), null) }
        runBlocking { client("p12").join(code, profile("Twelve")) }
        assertEquals(5, read(code).players["p12"]?.seat)
    }

    @Test fun `rules reject bad nicknames, avatars and languages even from a modified app`() {
        val code = room()
        denied { client("a").join(code, profile("idiot fuckface")) }
        denied { client("a").join(code, profile("x")) }
        denied { client("a").join(code, profile("<script>")) }
        denied { client("a").join(code, profile("Okay", avatar = 25)) }
        denied { client("a").join(code, profile("Okay", lang = "de")) }
        runBlocking { client("a").join(code, profile("மீனாட்சி", lang = "ta")) }
    }

    @Test fun `a player can only write their own seat`() {
        val code = room("a", "b")
        denied { raw("a", code, mapOf("players/b/name" to "Hacked", "players/b/seen" to ServerTime)) }
        denied { raw("a", code, mapOf("seats/2" to "a")) } // someone else's seat
        denied { raw("a", code, mapOf("players/a/seen" to 5L)) } // times are server times
        runBlocking { client("a").heartbeat(code, profile("Renamed", 3)) }
        assertEquals("Renamed", read(code).players["a"]?.name)
    }

    @Test fun `creating needs a valid code, the caller as the only player, and never overwrites a live room`() {
        denied {
            db("x").put("cp_rooms/abc", RoomCodec.json(mapOf("meta" to mapOf("host" to "x"))))
        }
        val code = room()
        // Another player's fresh room under the same code: refused while the first one is live.
        denied {
            db("y").put("cp_rooms/$code", RoomCodec.json(mapOf(
                "meta" to mapOf("host" to "y", "game" to "most_likely", "tier" to "kids", "packs" to "", "rounds" to 3L, "base" to 0L, "created" to ServerTime, "expires" to now().plusSeconds(3600)),
                "seats" to mapOf("0" to "y"),
                "players" to mapOf("y" to mapOf("seat" to 0L, "name" to "Yara", "avatar" to 1L, "lang" to "en", "joined" to ServerTime, "seen" to ServerTime)),
                "round" to mapOf("n" to 0L, "phase" to "lobby"),
            )))
        }
        // Two players at creation: refused.
        denied {
            db("x").put("cp_rooms/ZZZZZZ", RoomCodec.json(mapOf(
                "meta" to mapOf("host" to "x", "game" to "most_likely", "tier" to "kids", "packs" to "", "rounds" to 3L, "base" to 0L, "created" to ServerTime, "expires" to now().plusSeconds(3600)),
                "seats" to mapOf("0" to "x", "1" to "y"),
                "players" to mapOf("x" to mapOf("seat" to 0L, "name" to "Xavi", "avatar" to 1L, "lang" to "en", "joined" to ServerTime, "seen" to ServerTime),
                    "y" to mapOf("seat" to 1L, "name" to "Yara", "avatar" to 1L, "lang" to "en", "joined" to ServerTime, "seen" to ServerTime)),
                "round" to mapOf("n" to 0L, "phase" to "lobby"),
            )))
        }
        assertEquals("Host", read(code).players["host"]?.name)
    }

    // ---------- the host runs the game ----------

    @Test fun `only the host advances rounds`() {
        val code = room("a", "b")
        val r = read(code)
        denied { client("a").host(code, RoomMachine.start(r, OnlineGame.MOST_LIKELY, 3, AgeTier.KIDS, listOf("funny"), picker, now(), random)) }
        hostPatch(code, RoomMachine.start(r, OnlineGame.MOST_LIKELY, 3, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val started = read(code)
        assertEquals(Phase.VOTE, started.round.phase)
        assertEquals(1, started.roundInGame)
        // The host can't skip a round number or set a deadline far away either.
        denied { client("host").host(code, HostPatch(mapOf("round" to RoomCodec.encodeRound(started.round.copy(n = started.round.n + 2))))) }
        denied { client("host").host(code, HostPatch(mapOf("round" to RoomCodec.encodeRound(started.round.copy(deadline = now().plusSeconds(3600)))))) }
        denied { client("a").host(code, RoomMachine.close()) }
    }

    @Test fun `a full Who's Most Likely round, votes once each, scored on reveal`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).round.n
        runBlocking {
            client("host").vote(code, n, "a")
            client("a").vote(code, n, "a")
            client("b").vote(code, n, "host")
        }
        denied { client("a").vote(code, n, "b") } // once per round
        denied { client("b").vote(code, n, "nobody") } // must be a player
        val r = read(code)
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(r, now()))
        scored(code) { RoomMachine.reveal(it) }
        val revealed = read(code)
        assertEquals(Phase.REVEAL, revealed.round.phase)
        assertEquals(mapOf("host" to 1, "a" to 1, "b" to 0), revealed.scores)
        denied { client("b").vote(code, n, "a") } // not in the vote phase any more
        hostPatch(code, RoomMachine.next(revealed, picker, now(), random))
        assertEquals(2, read(code).roundInGame)
        runBlocking { client("b").vote(code, n + 1, "a") } // a new round: voting again is fine
    }

    @Test fun `votes after the deadline are refused`() {
        val code = room("a")
        val r = read(code)
        val round = Round(n = r.round.n + 1, phase = Phase.VOTE, prompt = "wyr-0001", deadline = now().plusMillis(1500))
        hostPatch(code, HostPatch(mapOf("meta/game" to "would_you_rather", "round" to RoomCodec.encodeRound(round))))
        runBlocking { client("a").vote(code, round.n, "a") }
        Thread.sleep(2000)
        denied { client("host").vote(code, round.n, "b") }
    }

    @Test fun `a closed round refuses late votes, so the host's read is complete`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).round.n
        runBlocking { client("a").vote(code, n, "b") }
        hostPatch(code, RoomMachine.close())
        denied { client("b").vote(code, n, "a") }
        hostPatch(code, RoomMachine.reveal(read(code)))
        assertEquals(1, read(code).scores["a"])
    }

    @Test fun `a player writes only their own vote`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).round.n.toLong()
        denied { raw("a", code, mapOf("votes/b" to mapOf("r" to n, "c" to "a", "t" to ServerTime))) }
        denied { client("stranger").vote(code, n.toInt(), "a") }
        // Faking the time is refused: t must be the server time.
        denied { raw("a", code, mapOf("votes/a" to mapOf("r" to n, "c" to "b", "t" to now().minusSeconds(60)))) }
        // A non-host can't touch scores, meta or the round.
        denied { raw("a", code, mapOf("scores/a" to 99L)) }
        denied { raw("a", code, mapOf("meta/rounds" to 15L)) }
        denied { raw("a", code, mapOf("round/phase" to "reveal")) }
    }

    @Test fun `Bluff Trivia - fakes once in the write phase, never vote for your own`() {
        val code = room("a", "b")
        val bluffPicker = PromptPicker { _, _, _ -> "tv-0001" }
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.BLUFF_TRIVIA, 1, AgeTier.KIDS, emptyList(), bluffPicker, now(), random))
        val n = read(code).round.n
        runBlocking {
            client("a").answer(code, n, "Udaipur")
            Thread.sleep(5)
            client("b").answer(code, n, "udaipur!")
            client("host").answer(code, n, "Jodhpur")
        }
        denied { client("a").answer(code, n, "Again") }
        denied { client("a").vote(code, n, RoomMachine.TRUTH) } // still writing
        scored(code) { RoomMachine.closeWrite(it, setOf("jaipur"), now(), random) }
        val voting = read(code)
        assertEquals(Phase.VOTE, voting.round.phase)
        assertFalse(voting.round.closed)
        val merged = voting.round.options.entries.first { "a" in it.value }.key
        assertEquals(listOf("a", "b"), voting.round.options[merged])
        denied { client("a").vote(code, n, merged) } // own answer
        denied { client("a").answer(code, n, "Late") } // writing is over
        runBlocking {
            client("a").vote(code, n, RoomMachine.TRUTH)
            client("b").vote(code, n, voting.round.options.entries.first { "host" in it.value }.key)
            client("host").vote(code, n, merged)
        }
        scored(code) { RoomMachine.reveal(it) }
        assertEquals(mapOf("a" to 3, "b" to 1, "host" to 1), read(code).scores)
    }

    @Test fun `Truth or Dare - only the player in the hot seat chooses`() {
        val code = room("a")
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.TRUTH_OR_DARE, 2, AgeTier.KIDS, emptyList(), picker, now(), random))
        val r = read(code)
        val target = r.round.target
        val other = if (target == "host") "a" else "host"
        denied { client(other).vote(code, r.round.n, "truth") }
        denied { client(target).vote(code, r.round.n, "maybe") }
        runBlocking { client(target).vote(code, r.round.n, "dare") }
        scored(code) { RoomMachine.reveal(it, "done") }
        assertEquals(2, read(code).scores[target])
    }

    @Test fun `a full 12-player round stays within the rules`() {
        val guests = (1..11).map { "p$it" }
        val code = room(*guests.toTypedArray())
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 15, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).round.n
        runBlocking {
            (guests + "host").map { u ->
                async(Dispatchers.IO) {
                    client(u).vote(code, n, "p1")
                    client(u).heartbeat(code, profile("Player $u", 2, "ta"))
                    client(u).react(code, 1)
                }
            }.awaitAll()
        }
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(read(code), now()))
        scored(code) { RoomMachine.reveal(it) }
        assertEquals(12, read(code).scores.values.sum())
        hostPatch(code, RoomMachine.next(read(code), picker, now(), random))
        runBlocking { client("p5").vote(code, n + 1, "host") }
    }

    // ---------- the event stream ----------

    @Test fun `players see each other's changes through the event stream`() = runBlocking {
        val code = room("a")
        val seen = async(Dispatchers.IO) {
            withTimeout(10_000) { client("a").listen(code).filterNotNull().first { it.vote("host") != null } }
        }
        delay(500)
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.WOULD_YOU_RATHER, 2, AgeTier.KIDS, emptyList(), PromptPicker { _, _, _ -> "wyr-0001" }, now(), random))
        client("host").vote(code, read(code).round.n, "b")
        val room = seen.await()
        assertEquals("b", room.vote("host")?.value)
        assertEquals(OnlineGame.WOULD_YOU_RATHER, room.game)
    }

    @Test fun `a removed player's stream is cancelled`() = runBlocking {
        val code = room("a", "pest")
        val stream = async(Dispatchers.IO) { runCatching { withTimeout(10_000) { client("pest").listen(code).collect { } } }.exceptionOrNull() }
        delay(800)
        client("host").kick(code, read(code), "pest")
        val e = stream.await()
        assertTrue("$e", e is RtdbException && e.denied)
    }

    // ---------- reactions ----------

    @Test fun `reactions are a fixed set, at most one every 2 seconds`() {
        val code = room("a")
        runBlocking { client("a").react(code, 3) }
        denied { client("a").react(code, 4) } // too soon
        denied { client("host").react(code, 8) } // not in the set
        denied { client("stranger").react(code, 1) }
        Thread.sleep(2100)
        runBlocking { client("a").react(code, 4) }
        assertEquals(4, read(code).reactions["a"]?.emoji)
        // No free text anywhere: an unknown path is refused.
        denied { raw("a", code, mapOf("chat/a" to "hello")) }
    }

    // ---------- host migration, leaving, kicking, expiry ----------

    @Test fun `a player takes over only when the host has been silent for 30 seconds`() {
        val code = room("a", "b")
        denied { client("a").takeOver(code) }
        // Make the host's heartbeat 2 minutes old (admin write, bypassing the rules).
        admin("PUT", "cp_rooms/$code/players/host/seen", (System.currentTimeMillis() - 120_000).toString())
        val r = read(code, "a")
        assertEquals("a", RoomMachine.successor(r, now()))
        runBlocking { client("a").takeOver(code) }
        assertEquals("a", read(code, "a").hostUid)
        hostPatch(code, RoomMachine.start(read(code, "a"), OnlineGame.WOULD_YOU_RATHER, 2, AgeTier.KIDS, emptyList(), PromptPicker { _, _, _ -> "wyr-0001" }, now(), random), "a")
        denied { client("host").host(code, RoomMachine.backToLobby(read(code, "a"))) }
        denied { client("b").takeOver(code) } // the new host is alive
    }

    @Test fun `a leaving host hands over and the last player out deletes the room`() {
        val code = room("a")
        runBlocking { client("host").leave(code, read(code), "a") }
        val r = read(code, "a")
        assertEquals("a", r.hostUid)
        assertFalse("host" in r.players)
        // The host can't just walk out without handing over.
        val code2 = room("b")
        denied { raw("host", code2, mapOf("players/host" to null, "seats/0" to null)) }
        runBlocking { client("a").leave(code, r, null) }
        assertEquals("null", admin("GET", "cp_rooms/$code").body.trim())
    }

    @Test fun `a non-host leaves by removing only their seat`() {
        val code = room("a", "b")
        runBlocking { client("b").leave(code, read(code), null) }
        assertEquals(setOf("host", "a"), read(code).players.keys)
        denied { client("b").get(code) }
        denied { raw("a", code, mapOf("players/host" to null)) } // can't remove someone else
    }

    @Test fun `a removed player can't read or rejoin`() {
        val code = room("a", "pest")
        runBlocking { client("host").kick(code, read(code), "pest") }
        denied { client("pest").get(code) }
        denied { client("pest").join(code, profile("Pest")) }
        denied { client("a").kick(code, read(code), "host") }
    }

    @Test fun `expired rooms can't be read or joined, and anyone may delete them`() {
        val code = room("a")
        admin("PUT", "cp_rooms/$code/meta/expires", (System.currentTimeMillis() - 1000).toString())
        denied { client("host").get(code) }
        denied { client("b").join(code, profile("Bee")) }
        denied { client("a").react(code, 1) }
        denied { client("host").host(code, HostPatch(mapOf("meta/rounds" to 4L))) }
        runBlocking { client("cleaner").deleteExpired(code) }
        assertEquals("null", admin("GET", "cp_rooms/$code").body.trim())
    }

    @Test fun `a non-host can't delete a live room`() {
        val code = room("a")
        denied { db("a").delete("cp_rooms/$code") }
        runBlocking { db("host").delete("cp_rooms/$code") }
    }

    @Test fun `restarting a game keeps round numbers increasing, so old votes don't count`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 1, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).round.n
        runBlocking { client("a").vote(code, n, "b") }
        scored(code) { RoomMachine.reveal(it) }
        hostPatch(code, RoomMachine.next(read(code), picker, now(), random))
        assertEquals(Phase.FINAL, read(code).round.phase)
        denied { client("newbie").join(code, profile("Newbie")) } // no joining at the final
        hostPatch(code, RoomMachine.backToLobby(read(code)))
        hostPatch(code, RoomMachine.start(read(code), OnlineGame.MOST_LIKELY, 1, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val again = read(code)
        assertEquals(1, again.roundInGame)
        assertNull(again.vote("a"))
        runBlocking { client("a").vote(code, again.round.n, "host") }
    }
}
