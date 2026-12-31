package com.chaosparty.app.online

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.online.net.Mirror
import kotlinx.serialization.json.JsonElement
import com.chaosparty.app.online.room.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import kotlin.random.Random

/** The room state machine, scoring, presence and host migration, without any network. */
class RoomMachineTest {
    private val t0 = Instant.parse("2026-12-31T12:00:00Z")
    private val random = Random(11)
    private var counter = 0
    private val picker = PromptPicker { game, type, _ -> "${type ?: game.id}-${++counter}" }

    private fun player(uid: String, joined: Long, seen: Instant = t0) = RoomPlayer(uid, uid.uppercase(), 0, "en", t0.plusSeconds(joined), seen, joined.toInt())

    private fun room(vararg uids: String, game: OnlineGame = OnlineGame.MOST_LIKELY, rounds: Int = 3) = Room(
        code = "ABCDEF", hostUid = uids.first(), game = game, tier = AgeTier.KIDS, packs = emptyList(), rounds = rounds,
        createdAt = t0, expiresAt = t0.plusSeconds(3600), players = uids.mapIndexed { i, u -> u to player(u, i.toLong()) }.toMap(),
    )

    /** Applies a host patch the way the Realtime Database would (a multi-path update), via the room's JSON codec. */
    private fun Room.apply(p: HostPatch): Room {
        val tree = p.fields.entries.fold(encode(this)) { acc, (path, v) -> Mirror.put(acc, path, RoomCodec.json(v)) }
        return RoomCodec.decode(code, tree)!!
    }

    private fun encode(r: Room): JsonElement = RoomCodec.json(mapOf(
        "meta" to mapOf("host" to r.hostUid, "game" to r.game.id, "tier" to r.tier.rating, "packs" to r.packs.joinToString(","),
            "rounds" to r.rounds.toLong(), "base" to r.base.toLong(), "created" to r.createdAt, "expires" to r.expiresAt),
        "seats" to r.players.values.associate { it.seat.toString() to it.uid },
        "players" to r.players.mapValues { (_, p) -> RoomCodec.encodePlayer(p) + mapOf("seat" to p.seat.toLong(), "joined" to p.joinedAt, "seen" to p.seen) },
        "scores" to r.scores.mapValues { it.value.toLong() }, "last" to r.last.mapValues { it.value.toLong() },
        "round" to RoomCodec.encodeRound(r.round),
        "votes" to r.votes.mapValues { (_, s) -> mapOf("r" to s.round.toLong(), "c" to s.value, "t" to s.at) },
        "answers" to r.answers.mapValues { (_, s) -> mapOf("r" to s.round.toLong(), "text" to s.value, "t" to s.at) },
        "reactions" to r.reactions.mapValues { (_, x) -> mapOf("e" to x.emoji.toLong(), "t" to x.at) },
        "used" to r.used.joinToString(",").ifEmpty { null }, "kicked" to r.kicked.associateWith { true },
    ))

    private fun Room.vote(uid: String, c: String, at: Instant = t0) = copy(votes = votes + (uid to Submission(round.n, c, at)))
    private fun Room.answer(uid: String, text: String, at: Instant = t0) = copy(answers = answers + (uid to Submission(round.n, text, at)))

    @Test fun `codes are 6 letters without I or O`() {
        repeat(200) { assertTrue(Room.isCode(Room.newCode(Random(it)))) }
        assertEquals("ABCDEF", Room.normalizeCode(" abc-def9 "))
        assertFalse(Room.isCode("ABCDEI"))
        assertFalse(Room.isCode("ABCDE"))
    }

    @Test fun `start opens round 1 with a fresh prompt and zero scores`() {
        val r = room("h", "a", "b").let { it.apply(RoomMachine.start(it, OnlineGame.WOULD_YOU_RATHER, 4, AgeTier.TEENS, listOf("funny"), picker, t0, random)) }
        assertEquals(OnlineGame.WOULD_YOU_RATHER, r.game)
        assertEquals(AgeTier.TEENS, r.tier)
        assertEquals(1, r.roundInGame)
        assertEquals(Phase.VOTE, r.round.phase)
        assertEquals(t0.plusSeconds(20), r.round.deadline)
        assertEquals(mapOf("h" to 0, "a" to 0, "b" to 0), r.scores)
        assertEquals(listOf(r.round.prompt), r.used)
        assertEquals(t0.plus(Room.LIFETIME), r.expiresAt)
    }

    @Test fun `Who's Most Likely - voters who picked the top player score, ties share`() {
        var r = room("h", "a", "b", "c").let { it.apply(RoomMachine.start(it, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        r = r.vote("h", "a").vote("a", "b").vote("b", "a").vote("c", "b")
        assertEquals(mapOf("h" to 1, "a" to 1, "b" to 1, "c" to 1), RoomMachine.points(r))
        r = r.copy(votes = r.votes + ("c" to Submission(r.round.n, "h", t0)))
        assertEquals(mapOf("h" to 1, "a" to 0, "b" to 1, "c" to 0), RoomMachine.points(r))
        val revealed = r.apply(RoomMachine.reveal(r))
        assertEquals(Phase.REVEAL, revealed.round.phase)
        assertNull(revealed.round.deadline)
        assertEquals(mapOf("h" to 1, "a" to 0, "b" to 1, "c" to 0), revealed.scores)
        assertEquals(mapOf("h" to 1, "b" to 1), revealed.last)
    }

    @Test fun `Would You Rather - the popular side scores, a tie scores nobody`() {
        var r = room("h", "a", "b", game = OnlineGame.WOULD_YOU_RATHER).let { it.apply(RoomMachine.start(it, OnlineGame.WOULD_YOU_RATHER, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        r = r.vote("h", "a").vote("a", "a").vote("b", "b")
        assertEquals(mapOf("h" to 1, "a" to 1, "b" to 0), RoomMachine.points(r))
        assertEquals(mapOf("h" to 0, "a" to 0), RoomMachine.points(room("h", "a", game = OnlineGame.WOULD_YOU_RATHER).vote("h", "a").vote("a", "b")))
    }

    @Test fun `Bluff Trivia - merged duplicates, the truth dropped from fakes, scoring`() {
        var r = room("h", "a", "b", "c", game = OnlineGame.BLUFF_TRIVIA).let { it.apply(RoomMachine.start(it, OnlineGame.BLUFF_TRIVIA, 1, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        assertEquals(Phase.WRITE, r.round.phase)
        assertEquals(t0.plusSeconds(60), r.round.deadline)
        assertTrue(RoomMachine.canAnswer(r, "a", t0))
        r = r.answer("a", "Udaipur", t0.plusSeconds(1)).answer("b", "udaipur!", t0.plusSeconds(2)).answer("c", "Jaipur", t0.plusSeconds(3)).answer("h", "Kota", t0.plusSeconds(4))
        assertFalse(RoomMachine.canAnswer(r, "a", t0))
        assertEquals(RoomMachine.Step.CLOSE_WRITE, RoomMachine.autoStep(r, t0.plusSeconds(5)))
        r = r.apply(RoomMachine.closeWrite(r, setOf("jaipur"), t0.plusSeconds(5), random))
        assertEquals(Phase.VOTE, r.round.phase)
        // c wrote the real answer: dropped. a and b wrote the same fake: one option, both credited.
        assertEquals(setOf(listOf("a", "b"), listOf("h"), emptyList()), r.round.options.values.toSet())
        assertEquals(r.round.options.keys, r.round.order.toSet())
        val ab = r.round.options.entries.first { "a" in it.value }.key
        val kota = r.round.options.entries.first { "h" in it.value }.key
        assertFalse(ab in RoomMachine.choices(r, "a"))
        assertTrue(ab in RoomMachine.choices(r, "c"))
        r = r.vote("a", RoomMachine.TRUTH).vote("b", kota).vote("c", ab).vote("h", ab)
        // a: truth 2 + fooled c and h = 4; b: fooled c and h = 2; h: fooled b = 1; c: 0.
        assertEquals(mapOf("a" to 4, "b" to 2, "h" to 1, "c" to 0), RoomMachine.points(r))
    }

    @Test fun `Truth or Dare - the hot seat rotates, only that player chooses, done scores 1 or 2`() {
        var r = room("h", "a", "b", game = OnlineGame.TRUTH_OR_DARE).let { it.apply(RoomMachine.start(it, OnlineGame.TRUTH_OR_DARE, 3, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        assertEquals("h", r.round.target)
        assertTrue(r.round.prompt.startsWith("truth-") && r.round.alt.startsWith("dare-"))
        assertTrue(RoomMachine.canVote(r, "h", t0))
        assertFalse(RoomMachine.canVote(r, "a", t0))
        assertEquals(listOf("truth", "dare"), RoomMachine.choices(r, "h"))
        r = r.vote("h", "dare")
        assertNull("the host ends a dare by hand", RoomMachine.autoStep(r, t0.plusSeconds(600)))
        r = r.apply(RoomMachine.reveal(r, "done"))
        assertEquals(2, r.scores["h"])
        r = r.apply(RoomMachine.next(r, picker, t0, random))
        assertEquals("a", r.round.target)
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(r, t0.plusSeconds(31))) // a never chose
        r = r.apply(RoomMachine.reveal(r, "skip"))
        assertEquals(0, r.scores["a"])
        assertEquals("skip", r.round.result)
        r = r.apply(RoomMachine.next(r, picker, t0, random))
        assertEquals("b", r.round.target)
        r = r.vote("b", "truth").apply(RoomMachine.reveal(r.vote("b", "truth"), "done"))
        assertEquals(1, r.scores["b"])
    }

    @Test fun `the host reveals when everyone present has voted or time is up`() {
        var r = room("h", "a", "b").let { it.apply(RoomMachine.start(it, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        assertNull(RoomMachine.autoStep(r, t0.plusSeconds(1)))
        r = r.vote("h", "a").vote("a", "b")
        assertEquals(listOf("b"), RoomMachine.waitingFor(r, t0.plusSeconds(1)).map { it.uid })
        assertNull(RoomMachine.autoStep(r, t0.plusSeconds(1)))
        // b went quiet (last heartbeat 50 s ago at t0+15): not waited for.
        val quiet = r.copy(players = r.players.mapValues { (u, p) -> if (u == "b") p.copy(seen = t0.minusSeconds(35)) else p })
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(quiet, t0.plusSeconds(15)))
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(r, t0.plusSeconds(30)))
        assertFalse(RoomMachine.canVote(r, "b", t0.plusSeconds(30)))
        // Nobody voted and time is up: reveal anyway (nobody scores).
        val empty = room("h", "a").let { it.apply(RoomMachine.start(it, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        assertEquals(RoomMachine.Step.REVEAL, RoomMachine.autoStep(empty, t0.plusSeconds(30)))
        assertEquals(mapOf<String, Int>(), RoomMachine.points(empty))
    }

    @Test fun `last round leads to the final, a restart keeps numbering and old votes don't count`() {
        var r = room("h", "a").let { it.apply(RoomMachine.start(it, OnlineGame.WOULD_YOU_RATHER, 1, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        val firstN = r.round.n
        r = r.vote("a", "a")
        r = r.apply(RoomMachine.reveal(r)).apply(RoomMachine.next(r.apply(RoomMachine.reveal(r)), picker, t0, random))
        assertEquals(Phase.FINAL, r.round.phase)
        r = r.apply(RoomMachine.backToLobby(r))
        assertEquals(Phase.LOBBY, r.round.phase)
        r = r.apply(RoomMachine.start(r, OnlineGame.WOULD_YOU_RATHER, 2, AgeTier.KIDS, emptyList(), picker, t0, random))
        assertEquals(firstN + 1, r.round.n)
        assertEquals(1, r.roundInGame)
        assertNull(r.vote("a"))
        assertTrue(RoomMachine.canVote(r, "a", t0))
        assertEquals(mapOf("h" to 0, "a" to 0), r.scores)
    }

    @Test fun `host migration picks the longest-seated present player once the host is silent for 40 s`() {
        val r = room("h", "a", "b", "c")
        assertNull(RoomMachine.successor(r, t0.plusSeconds(10)))
        val later = t0.plusSeconds(45)
        val fresh = r.copy(players = r.players.mapValues { (u, p) -> if (u == "h" || u == "a") p else p.copy(seen = later) })
        // a joined before b but is silent too, so b takes over.
        assertEquals("b", RoomMachine.successor(fresh, later))
        // The host left the room entirely.
        val gone = r.copy(players = r.players - "h")
        assertEquals("a", RoomMachine.successor(gone, t0))
        assertEquals("a", RoomMachine.nextHost(r, t0))
    }

    @Test fun `a phone can't act after the deadline, in the wrong phase or twice`() {
        var r = room("h", "a").let { it.apply(RoomMachine.start(it, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        assertTrue(RoomMachine.canVote(r, "a", t0))
        assertFalse(RoomMachine.canVote(r, "a", t0.plusSeconds(30)))
        assertFalse(RoomMachine.canVote(r, "stranger", t0))
        assertFalse(RoomMachine.canAnswer(r, "a", t0))
        r = r.vote("a", "h")
        assertFalse(RoomMachine.canVote(r, "a", t0))
    }

    @Test fun `standings are best first`() {
        val r = room("h", "a", "b").copy(scores = mapOf("h" to 2, "a" to 5, "b" to 2))
        assertEquals(listOf("a", "h", "b"), RoomMachine.standings(r).map { it.first.uid })
    }

    @Test fun `a closed round takes no more votes on the phone either`() {
        val r = room("h", "a").let { it.apply(RoomMachine.start(it, OnlineGame.MOST_LIKELY, 2, AgeTier.KIDS, emptyList(), picker, t0, random)) }
        val closed = r.apply(RoomMachine.close())
        assertTrue(closed.round.closed)
        assertFalse(RoomMachine.canVote(closed, "a", t0))
        assertFalse(closed.apply(RoomMachine.reveal(closed)).round.closed)
    }

    @Test fun `the Kotlin protocol and the rules agree on the paths`() {
        val rules = listOf(File("../firebase/chaos-party.rules.jsonc"), File("firebase/chaos-party.rules.jsonc")).first { it.exists() }.readText()
        listOf("meta", "seats", "players", "round", "scores", "last", "used", "kicked", "votes", "answers", "reactions",
            "host", "expires", "base", "seat", "seen", "joined", "deadline", "closed", "opts", "order", "result").forEach {
            assertTrue(it, rules.contains("\"$it\""))
        }
        OnlineGame.entries.forEach { assertTrue(it.id, rules.contains(it.id)) }
        assertTrue(rules.contains("1[01]")) // seats 0–11 = 12 players
        assertEquals(12, Room.MAX_PLAYERS)
        assertTrue(rules.contains("newData.val() < ${Reactions.all.size}"))
        assertTrue(rules.contains("newData.val() < ${com.chaosparty.app.domain.model.Avatars.all.size}"))
        com.chaosparty.app.core.locale.AppLocale.supported.forEach { assertTrue(it, Regex("\\b$it\\b").containsMatchIn(rules)) }
        assertTrue(rules.trimStart().startsWith("// ── CHAOS PARTY (begin)"))
        assertTrue(rules.trimEnd().endsWith("// ── CHAOS PARTY (end)"))
        assertTrue(rules.contains("\"cp_rooms\""))
    }
}
