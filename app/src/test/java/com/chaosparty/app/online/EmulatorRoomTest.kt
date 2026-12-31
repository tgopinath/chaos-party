package com.chaosparty.app.online

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.online.net.*
import com.chaosparty.app.online.net.FsValue.path
import com.chaosparty.app.online.room.*
import kotlinx.coroutines.runBlocking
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
 * The Firestore rules (firebase/chaos-party.rules) and the app's REST room client, end to end, on the local Firestore
 * emulator. Run with scripts/test-online.sh (skipped when CP_FIRESTORE_EMULATOR is not set). Never touches live Firebase.
 */
class EmulatorRoomTest {
    companion object {
        private val host: String? = System.getenv("CP_FIRESTORE_EMULATOR")
        private const val PROJECT = "demo-chaos-party"
        private val config get() = OnlineConfig(apiKey = "demo", projectId = PROJECT, firestoreHost = "http://$host")
        private val http = UrlConnectionHttp()

        /** The block wrapped in a minimal rules file, exactly as it is spliced into the shared rules. */
        fun rulesFile(): String {
            val block = listOf(File("../firebase/chaos-party.rules"), File("firebase/chaos-party.rules")).first { it.exists() }.readText()
            return "rules_version = '2';\nservice cloud.firestore {\n  match /databases/{database}/documents {\n$block\n  }\n}\n"
        }

        @BeforeClass @JvmStatic fun loadRules() {
            if (host == null) return
            val body = buildJsonObject {
                put("rules", buildJsonObject { put("files", JsonArray(listOf(buildJsonObject { put("name", "firestore.rules"); put("content", rulesFile()) }))) })
            }.toString()
            val r = runBlocking { http.send("PUT", "http://$host/emulator/v1/projects/$PROJECT:securityRules", emptyMap(), body) }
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

    private fun fs(uid: String?) = FirestoreRest(http, config) { uid?.let(::token) }
    private val admin get() = FirestoreRest(http, config) { "owner" }
    private fun client(uid: String) = RoomClient(fs(uid)) { uid }
    private fun profile(name: String, avatar: Int = 1, lang: String = "en") = Profile(name, avatar, lang)
    private val random = Random(7)
    private val picker = PromptPicker { game, type, used -> mapOf("truth" to "td-0001", "dare" to "td-0163")[type] ?: "ml-0001" }

    @Before fun setUp() {
        assumeTrue("set CP_FIRESTORE_EMULATOR (scripts/test-online.sh)", host != null)
        runBlocking { http.send("DELETE", "http://$host/emulator/v1/projects/$PROJECT/databases/(default)/documents", emptyMap(), null) }
    }

    private fun denied(block: suspend () -> Unit) = runBlocking {
        val e = runCatching { block() }.exceptionOrNull()
        assertTrue("expected PERMISSION_DENIED, got $e", e is FsException && e.denied)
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

    // ---------- reading, joining, size ----------

    @Test fun `only members read a room, joining makes it readable`() {
        val code = room()
        assertTrue(Room.isCode(code))
        assertEquals("Host", read(code).room.players["host"]?.name)
        denied { client("stranger").get(code) }
        denied { fs(null).get("cp_rooms/$code") }
        runBlocking { client("stranger").join(code, profile("Stranger")) }
        assertEquals(2, read(code, "stranger").room.players.size)
    }

    @Test fun `a room holds at most 12 players`() {
        val code = room(*(1..11).map { "p$it" }.toTypedArray())
        assertEquals(12, read(code).room.players.size)
        denied { client("p12").join(code, profile("Twelve")) }
    }

    @Test fun `a full 12-player round stays within the rules' evaluation limits`() {
        val guests = (1..11).map { "p$it" }
        val code = room(*guests.toTypedArray())
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 15, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).room.round.n
        runBlocking {
            (guests + "host").forEach { u ->
                client(u).vote(code, n, "p1")
                client(u).heartbeat(code, profile("Player $u", 2, "ta"))
                client(u).react(code, 1)
            }
        }
        hostPatch(code, RoomMachine.reveal(read(code).room))
        assertEquals(12, read(code).room.scores.values.sum())
        hostPatch(code, RoomMachine.next(read(code).room, picker, now(), random))
        runBlocking { client("p5").vote(code, n + 1, "host") }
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
        denied {
            fs("a").commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("players" to mapOf("b" to mapOf("name" to "Hacked", "avatar" to 1L, "lang" to "en"))),
                mask = listOf(path("players", "b", "name"), path("players", "b", "avatar"), path("players", "b", "lang")), exists = true,
                serverTime = listOf(path("players", "b", "seen")))))
        }
        runBlocking { client("a").heartbeat(code, profile("Renamed", 3)) }
        assertEquals("Renamed", read(code).room.players["a"]?.name)
    }

    @Test fun `creating needs a valid code and the caller as the only player`() {
        denied {
            fs("x").commit(listOf(FsWrite.Update("cp_rooms/abc", mapOf("code" to "abc"), exists = false)))
        }
        val code = room()
        // A taken code can't be overwritten.
        val e = runCatching {
            runBlocking { fs("y").commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("v" to 1L), exists = false))) }
        }.exceptionOrNull()
        assertTrue("$e", e is FsException)
    }

    // ---------- the host runs the game ----------

    @Test fun `only the host advances rounds`() {
        val code = room("a", "b")
        val r = read(code).room
        denied { client("a").host(code, RoomMachine.start(r, OnlineGame.MOST_LIKELY, 3, AgeTier.KIDS, listOf("funny"), picker, now(), random)) }
        hostPatch(code, RoomMachine.start(r, OnlineGame.MOST_LIKELY, 3, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val started = read(code).room
        assertEquals(Phase.VOTE, started.round.phase)
        assertEquals(1, started.roundInGame)
        // The host can't skip a round number or set a deadline far away either.
        denied { client("host").host(code, HostPatch(mapOf("round" to RoomCodec.encodeRound(started.round.copy(n = started.round.n + 2))))) }
        denied { client("host").host(code, HostPatch(mapOf("round" to RoomCodec.encodeRound(started.round.copy(deadline = now().plusSeconds(3600)))))) }
    }

    @Test fun `a full Who's Most Likely round, votes once each, scored on reveal`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).room.round.n
        runBlocking {
            client("host").vote(code, n, "a")
            client("a").vote(code, n, "a")
            client("b").vote(code, n, "host")
        }
        denied { client("a").vote(code, n, "b") } // once per round
        denied { client("b").vote(code, n, "nobody") } // must be a player
        val r = read(code).room
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(r, now()))
        hostPatch(code, RoomMachine.reveal(r))
        val revealed = read(code).room
        assertEquals(Phase.REVEAL, revealed.round.phase)
        assertEquals(mapOf("host" to 1, "a" to 1, "b" to 0), revealed.scores)
        denied { client("b").vote(code, n, "a") } // not in the vote phase any more
        hostPatch(code, RoomMachine.next(revealed, picker, now(), random))
        assertEquals(2, read(code).room.roundInGame)
        runBlocking { client("b").vote(code, n + 1, "a") } // a new round: voting again is fine
    }

    @Test fun `votes after the deadline are refused`() {
        val code = room("a")
        val r = read(code).room
        val round = Round(n = r.round.n + 1, phase = Phase.VOTE, prompt = "wyr-0001", deadline = now().plusMillis(1500))
        hostPatch(code, HostPatch(mapOf("game" to "would_you_rather", "rounds" to 3L, "tier" to "kids", "packs" to listOf("funny"),
            "base" to 0L, "expiresAt" to now().plusSeconds(3600), "round" to RoomCodec.encodeRound(round))))
        runBlocking { client("a").vote(code, round.n, "a") }
        Thread.sleep(2000)
        denied { client("host").vote(code, round.n, "b") }
        denied { client("a").vote(code, round.n, "c") }
    }

    @Test fun `a player writes only their own vote`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).room.round.n
        denied {
            fs("a").commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("votes" to mapOf("b" to mapOf("r" to n.toLong(), "c" to "a"))),
                mask = listOf(path("votes", "b", "r"), path("votes", "b", "c")), exists = true, serverTime = listOf(path("votes", "b", "t")))))
        }
        denied { client("stranger").vote(code, n, "a") }
        // Faking the time is refused: t must be the request time.
        denied {
            fs("a").commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("votes" to mapOf("a" to mapOf("r" to n.toLong(), "c" to "b", "t" to now().minusSeconds(60)))),
                mask = listOf(path("votes", "a")), exists = true)))
        }
        // A non-host can't touch scores.
        denied { client("a").host(code, HostPatch(mapOf("scores" to mapOf("a" to 99L)))) }
    }

    @Test fun `Bluff Trivia - fakes once in the write phase, never vote for your own`() {
        val code = room("a", "b")
        val bluffPicker = PromptPicker { _, _, _ -> "tv-0001" }
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.BLUFF_TRIVIA, 1, AgeTier.KIDS, emptyList(), bluffPicker, now(), random))
        val n = read(code).room.round.n
        runBlocking {
            client("a").answer(code, n, "Udaipur")
            client("b").answer(code, n, "udaipur!")
            client("host").answer(code, n, "Jodhpur")
        }
        denied { client("a").answer(code, n, "Again") }
        denied { client("a").vote(code, n, RoomMachine.TRUTH) } // still writing
        val written = read(code).room
        hostPatch(code, RoomMachine.closeWrite(written, setOf("jaipur"), now(), random))
        val voting = read(code).room
        assertEquals(Phase.VOTE, voting.round.phase)
        val merged = voting.round.options.entries.first { "a" in it.value }.key
        assertEquals(listOf("a", "b"), voting.round.options[merged])
        denied { client("a").vote(code, n, merged) } // own answer
        denied { client("a").answer(code, n, "Late") } // writing is over
        runBlocking {
            client("a").vote(code, n, RoomMachine.TRUTH)
            client("b").vote(code, n, voting.round.options.entries.first { "host" in it.value }.key)
            client("host").vote(code, n, merged)
        }
        hostPatch(code, RoomMachine.reveal(read(code).room))
        assertEquals(mapOf("a" to 3, "b" to 1, "host" to 1), read(code).room.scores)
    }

    @Test fun `Truth or Dare - only the player in the hot seat chooses`() {
        val code = room("a")
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.TRUTH_OR_DARE, 2, AgeTier.KIDS, emptyList(), picker, now(), random))
        val r = read(code).room
        val target = r.round.target
        val other = if (target == "host") "a" else "host"
        denied { client(other).vote(code, r.round.n, "truth") }
        denied { client(target).vote(code, r.round.n, "maybe") }
        runBlocking { client(target).vote(code, r.round.n, "dare") }
        hostPatch(code, RoomMachine.reveal(read(code).room, "done"))
        assertEquals(2, read(code).room.scores[target])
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
        assertEquals(4, read(code).room.reactions["a"]?.emoji)
        // No free text anywhere: an extra field is refused.
        denied {
            fs("a").commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("chat" to "hello"), mask = listOf("chat"), exists = true)))
        }
    }

    // ---------- host migration, leaving, kicking, expiry ----------

    @Test fun `a player takes over only when the host has been silent for 30 seconds`() {
        val code = room("a", "b")
        denied { client("a").takeOver(code) }
        // Make the host's heartbeat 2 minutes old (admin write, bypassing the rules).
        runBlocking {
            admin.commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("players" to mapOf("host" to mapOf("seen" to now().minusSeconds(120)))),
                mask = listOf(path("players", "host", "seen")))))
        }
        val r = read(code, "a").room
        assertEquals("a", RoomMachine.successor(r, now()))
        runBlocking { client("a").takeOver(code) }
        assertEquals("a", read(code, "a").room.hostUid)
        // The new host runs the game; the old one no longer can.
        val r2 = read(code, "a").room
        hostPatch(code, RoomMachine.start(r2, OnlineGame.WOULD_YOU_RATHER, 2, AgeTier.KIDS, emptyList(), PromptPicker { _, _, _ -> "wyr-0001" }, now(), random), "a")
        denied { client("host").host(code, RoomMachine.backToLobby(read(code, "a").room)) }
    }

    @Test fun `a leaving host hands over and the last player out deletes the room`() {
        val code = room("a")
        runBlocking { client("host").leave(code, read(code).room, "a") }
        val r = read(code, "a").room
        assertEquals("a", r.hostUid)
        assertFalse("host" in r.players)
        runBlocking { client("a").leave(code, r, null) }
        assertNull(runBlocking { admin.get("cp_rooms/$code") })
    }

    @Test fun `a non-host leaves by removing only their seat`() {
        val code = room("a", "b")
        runBlocking { client("b").leave(code, read(code).room, null) }
        assertEquals(setOf("host", "a"), read(code).room.players.keys)
        denied { client("b").get(code) }
        // A player can't remove someone else.
        denied { fs("a").commit(listOf(FsWrite.Update("cp_rooms/$code", emptyMap(), mask = listOf(path("players", "host")), exists = true))) }
    }

    @Test fun `a removed player can't read or rejoin`() {
        val code = room("a", "pest")
        runBlocking { client("host").kick(code, read(code).room, "pest") }
        denied { client("pest").get(code) }
        denied { client("pest").join(code, profile("Pest")) }
        denied { client("a").kick(code, read(code).room, "host") }
    }

    @Test fun `expired rooms can't be read or joined, and anyone may delete them`() {
        val code = room("a")
        runBlocking {
            admin.commit(listOf(FsWrite.Update("cp_rooms/$code", mapOf("expiresAt" to now().minusSeconds(1)), mask = listOf("expiresAt"))))
        }
        denied { client("host").get(code) }
        denied { client("b").join(code, profile("Bee")) }
        denied { client("a").vote(code, 0, "a") }
        runBlocking { fs("cleaner").commit(listOf(FsWrite.Delete("cp_rooms/$code"))) }
        assertNull(runBlocking { admin.get("cp_rooms/$code") })
    }

    @Test fun `a non-host can't delete a live room and nobody can list rooms`() {
        val code = room("a")
        denied { fs("a").commit(listOf(FsWrite.Delete("cp_rooms/$code"))) }
        val r = runBlocking { http.send("GET", "${config.root}/cp_rooms", mapOf("Authorization" to "Bearer ${token("a")}"), null) }
        assertEquals(403, r.code)
    }

    @Test fun `a host write based on a stale snapshot fails instead of losing a late vote`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val snap = read(code)
        runBlocking { client("a").vote(code, snap.room.round.n, "b") }
        val e = runCatching { runBlocking { client("host").host(code, RoomMachine.reveal(snap.room), snap.updateTime) } }.exceptionOrNull()
        assertTrue("$e", e is FsException && e.conflict)
        val fresh = read(code)
        runBlocking { client("host").host(code, RoomMachine.reveal(fresh.room), fresh.updateTime) }
        assertEquals(1, read(code).room.scores["a"])
    }

    @Test fun `restarting a game keeps round numbers increasing, so old votes don't count`() {
        val code = room("a", "b")
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 1, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val n = read(code).room.round.n
        runBlocking { client("a").vote(code, n, "b") }
        hostPatch(code, RoomMachine.reveal(read(code).room))
        hostPatch(code, RoomMachine.next(read(code).room, picker, now(), random))
        assertEquals(Phase.FINAL, read(code).room.round.phase)
        hostPatch(code, RoomMachine.backToLobby(read(code).room))
        hostPatch(code, RoomMachine.start(read(code).room, OnlineGame.MOST_LIKELY, 1, AgeTier.KIDS, listOf("funny"), picker, now(), random))
        val again = read(code).room
        assertEquals(1, again.roundInGame)
        assertNull(again.vote("a"))
        runBlocking { client("a").vote(code, again.round.n, "host") }
    }
}
