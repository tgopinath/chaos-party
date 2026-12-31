package com.chaosparty.app.online.room

import com.chaosparty.app.domain.engine.games.BluffRules
import com.chaosparty.app.domain.engine.games.FakeCheck
import com.chaosparty.app.domain.model.AgeTier
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/** Host-side prompt choice for the room's game, tier and packs. [type]: "truth"/"dare" for Truth or Dare. */
fun interface PromptPicker {
    fun pick(game: OnlineGame, type: String?, used: Collection<String>): String?
}

/** What the host writes in one atomic multi-path update: room-relative path → value (null deletes). */
data class HostPatch(val fields: Map<String, Any?>)

/**
 * The room state machine. Pure: every phone runs the same functions on the same document, and only the host's
 * results are written. Phases: LOBBY → (WRITE →) VOTE → REVEAL → … → FINAL → LOBBY.
 *
 * - Who's Most Likely / Would You Rather: VOTE (everyone) → REVEAL.
 * - Bluff Trivia: WRITE (everyone types a fake) → VOTE (pick the truth) → REVEAL.
 * - Truth or Dare: VOTE (only the player in the hot seat picks truth or dare; everyone then sees the prompt and a timer
 *   while they answer by voice in their own call) → REVEAL when the host marks it done or skipped.
 */
object RoomMachine {
    /** A player counts as present while their heartbeat is fresher than this. */
    val ACTIVE_WINDOW: Duration = Duration.ofSeconds(45)
    /** The host may be replaced once its heartbeat is older than this (the rules allow it after 30 s). */
    val HOST_TIMEOUT: Duration = Duration.ofSeconds(40)
    val HEARTBEAT: Duration = Duration.ofSeconds(15)
    const val PERFORM_SECONDS = 60
    const val MIN_ROUNDS = 1
    const val MAX_ROUNDS = 15

    fun seconds(game: OnlineGame, phase: Phase): Int = when {
        phase == Phase.WRITE -> 60
        game == OnlineGame.BLUFF_TRIVIA -> 30
        game == OnlineGame.WOULD_YOU_RATHER -> 20
        game == OnlineGame.TRUTH_OR_DARE -> 30
        else -> 30
    }

    // ---------- presence and host migration ----------

    fun isActive(p: RoomPlayer, now: Instant) = Duration.between(p.seen, now) < ACTIVE_WINDOW

    fun active(room: Room, now: Instant): List<RoomPlayer> = room.seated.filter { isActive(it, now) && it.uid !in room.kicked }

    fun hostStale(room: Room, now: Instant): Boolean {
        val host = room.players[room.hostUid] ?: return true
        return Duration.between(host.seen, now) >= HOST_TIMEOUT
    }

    /** Who takes over when the host is gone: the longest-seated present player. Only that phone tries. */
    fun successor(room: Room, now: Instant): String? =
        if (!hostStale(room, now)) null else active(room, now).firstOrNull { it.uid != room.hostUid }?.uid

    /** Host hand-over when the host leaves on purpose. */
    fun nextHost(room: Room, now: Instant): String? =
        (active(room, now).firstOrNull { it.uid != room.hostUid } ?: room.seated.firstOrNull { it.uid != room.hostUid })?.uid

    // ---------- what a phone may do ----------

    fun canAnswer(room: Room, uid: String, now: Instant) =
        room.round.phase == Phase.WRITE && !room.round.closed && uid in room.players && room.answer(uid) == null && before(room, now)

    fun canVote(room: Room, uid: String, now: Instant): Boolean {
        val r = room.round
        if (r.phase != Phase.VOTE || r.closed || uid !in room.players || room.vote(uid) != null || !before(room, now)) return false
        return room.game != OnlineGame.TRUTH_OR_DARE || r.target == uid
    }

    /** Valid choices for [uid] this round, as the rules check them. */
    fun choices(room: Room, uid: String): List<String> = when (room.game) {
        OnlineGame.MOST_LIKELY -> room.seated.map { it.uid }
        OnlineGame.WOULD_YOU_RATHER -> listOf("a", "b")
        OnlineGame.TRUTH_OR_DARE -> listOf("truth", "dare")
        OnlineGame.BLUFF_TRIVIA -> room.round.order.filter { uid !in room.round.options[it].orEmpty() }
    }

    private fun before(room: Room, now: Instant) = room.round.deadline?.let { now.isBefore(it) } ?: true

    /** Players still expected to act this phase (present ones who haven't). */
    fun waitingFor(room: Room, now: Instant): List<RoomPlayer> = when (room.round.phase) {
        Phase.WRITE -> active(room, now).filter { room.answer(it.uid) == null }
        Phase.VOTE -> if (room.game == OnlineGame.TRUTH_OR_DARE) active(room, now).filter { it.uid == room.round.target && room.vote(it.uid) == null }
            else active(room, now).filter { room.vote(it.uid) == null }
        else -> emptyList()
    }

    enum class Step { CLOSE_WRITE, REVEAL }

    /** What the host's phone should do on its own now: close the writing or reveal when everyone is in or time is up. */
    fun autoStep(room: Room, now: Instant): Step? {
        val r = room.round
        val late = r.deadline?.let { !now.isBefore(it) } ?: false
        return when (r.phase) {
            Phase.WRITE -> if (late || (room.roundAnswers.isNotEmpty() && waitingFor(room, now).isEmpty())) Step.CLOSE_WRITE else null
            Phase.VOTE -> when {
                room.game == OnlineGame.TRUTH_OR_DARE -> {
                    // The hot-seat player chose: the host ends the dare by hand. Didn't choose in time, or left: skip.
                    val chose = room.vote(r.target) != null
                    if (!chose && (late || room.players[r.target]?.let { !isActive(it, now) } != false)) Step.REVEAL else null
                }
                late -> Step.REVEAL
                room.roundVotes.isNotEmpty() && waitingFor(room, now).isEmpty() -> Step.REVEAL
                else -> null
            }
            else -> null
        }
    }

    // ---------- host transitions ----------

    fun start(
        room: Room, game: OnlineGame, rounds: Int, tier: AgeTier, packs: List<String>, picker: PromptPicker, now: Instant, random: Random,
    ): HostPatch {
        val fresh = room.copy(game = game, rounds = rounds.coerceIn(MIN_ROUNDS, MAX_ROUNDS), tier = tier, packs = packs,
            scores = room.players.keys.associateWith { 0 }, last = emptyMap(), base = room.round.n)
        val opened = openRound(fresh, room.round.n + 1, picker, now, random)
        return HostPatch(mapOf(
            "meta/game" to game.id, "meta/rounds" to fresh.rounds.toLong(), "meta/tier" to tier.rating, "meta/packs" to packs.joinToString(","),
            "meta/base" to room.round.n.toLong(), "meta/expires" to now.plus(Room.LIFETIME),
            "scores" to fresh.scores.mapValues { it.value.toLong() }, "last" to null,
        ) + opened.fields)
    }

    /** Opens round [n] (always the current n + 1): a fresh prompt (two for Truth or Dare) and, for Truth or Dare, the next player in the hot seat. */
    fun openRound(room: Room, n: Int, picker: PromptPicker, now: Instant, random: Random): HostPatch {
        val game = room.game
        val used = room.used
        val round = when (game) {
            OnlineGame.TRUTH_OR_DARE -> {
                val truth = picker.pick(game, "truth", used).orEmpty()
                val dare = picker.pick(game, "dare", used).orEmpty()
                val seats = active(room, now).ifEmpty { room.seated }
                Round(n, Phase.VOTE, truth, dare, target = seats[(n - room.base - 1).mod(seats.size)].uid, deadline = now.plusSeconds(seconds(game, Phase.VOTE).toLong()))
            }
            OnlineGame.BLUFF_TRIVIA -> Round(n, Phase.WRITE, picker.pick(game, null, used).orEmpty(), deadline = now.plusSeconds(seconds(game, Phase.WRITE).toLong()))
            else -> Round(n, Phase.VOTE, picker.pick(game, null, used).orEmpty(), deadline = now.plusSeconds(seconds(game, Phase.VOTE).toLong()))
        }
        val newUsed = (used + listOf(round.prompt, round.alt).filter { it.isNotEmpty() }).takeLast(300)
        return HostPatch(mapOf("round" to RoomCodec.encodeRound(round), "used" to newUsed.joinToString(",")))
    }

    /**
     * Bluff Trivia: the writing is over. Fakes that match the truth (in the host's language or English) or contain blocked
     * words are dropped; identical fakes are merged into one option credited to every author; the truth "T" is added and
     * the order shuffled.
     */
    fun closeWrite(room: Room, accepted: Set<String>, now: Instant, random: Random): HostPatch {
        val fakes = room.roundAnswers.entries.sortedWith(compareBy({ it.value.at ?: Instant.EPOCH }, { it.key }))
            .filter { BluffRules.checkFake(it.value.value, accepted) == FakeCheck.OK }
        val grouped = LinkedHashMap<String, MutableList<String>>()
        fakes.forEach { (uid, s) -> grouped.getOrPut(BluffRules.key(s.value)) { mutableListOf() } += uid }
        val options = LinkedHashMap<String, List<String>>()
        grouped.values.forEachIndexed { i, authors -> options["o${i + 1}"] = authors.toList() }
        options[TRUTH] = emptyList()
        val round = room.round.copy(phase = Phase.VOTE, options = options, order = options.keys.shuffled(random), closed = false,
            deadline = now.plusSeconds(seconds(room.game, Phase.VOTE).toLong()))
        return HostPatch(mapOf("round" to RoomCodec.encodeRound(round)))
    }

    /** Scores the round and shows the results. [result] is the host's call for Truth or Dare ("done" or "skip"). */
    fun reveal(room: Room, result: String = ""): HostPatch {
        val points = points(room, result)
        val scores = (room.scores.keys + room.players.keys + points.keys).associateWith { (room.scores[it] ?: 0) + (points[it] ?: 0) }
        val round = room.round.copy(phase = Phase.REVEAL, deadline = null, closed = false,
            result = if (room.game == OnlineGame.TRUTH_OR_DARE) result.ifEmpty { "skip" } else "")
        return HostPatch(mapOf(
            "round" to RoomCodec.encodeRound(round),
            "scores" to scores.mapValues { it.value.toLong() },
            "last" to points.filterValues { it != 0 }.mapValues { it.value.toLong() }.ifEmpty { null },
        ))
    }

    /** Before scoring, the host closes the round so the read it scores from is complete (the rules then refuse late votes). */
    fun close(): HostPatch = HostPatch(mapOf("round/closed" to true))

    fun next(room: Room, picker: PromptPicker, now: Instant, random: Random): HostPatch =
        if (room.roundInGame >= room.rounds) HostPatch(mapOf("round" to RoomCodec.encodeRound(room.round.copy(phase = Phase.FINAL, deadline = null))))
        else openRound(room, room.round.n + 1, picker, now, random)

    fun backToLobby(room: Room): HostPatch = HostPatch(mapOf("round" to RoomCodec.encodeRound(Round(n = room.round.n, phase = Phase.LOBBY))))

    // ---------- scoring (also used by every phone to explain the reveal) ----------

    const val TRUTH = "T"

    fun points(room: Room, result: String = room.round.result): Map<String, Int> {
        val votes = room.roundVotes.filterKeys { it in room.players }.mapValues { it.value.value }
        return when (room.game) {
            OnlineGame.MOST_LIKELY -> {
                val counts = tally(votes.values.filter { it in room.players })
                val top = counts.values.maxOrNull() ?: 0
                val winners = counts.filterValues { it == top && top > 0 }.keys
                votes.mapValues { (_, c) -> if (c in winners) 1 else 0 }
            }
            OnlineGame.WOULD_YOU_RATHER -> {
                val a = votes.values.count { it == "a" }
                val b = votes.values.count { it == "b" }
                val popular = when { a > b -> "a"; b > a -> "b"; else -> null }
                votes.mapValues { (_, c) -> if (c == popular) 1 else 0 }
            }
            OnlineGame.BLUFF_TRIVIA -> {
                val out = HashMap<String, Int>()
                votes.forEach { (voter, c) ->
                    val authors = room.round.options[c] ?: return@forEach
                    if (c == TRUTH) out[voter] = (out[voter] ?: 0) + BluffRules.TRUTH_POINTS
                    else authors.filter { it != voter }.forEach { a -> out[a] = (out[a] ?: 0) + BluffRules.FOOL_POINTS }
                }
                room.players.keys.associateWith { out[it] ?: 0 }
            }
            OnlineGame.TRUTH_OR_DARE -> {
                val choice = votes[room.round.target]
                if (result == "done" && choice != null) mapOf(room.round.target to if (choice == "dare") 2 else 1) else emptyMap()
            }
        }
    }

    fun tally(values: Collection<String>): Map<String, Int> = values.groupingBy { it }.eachCount()

    /** Players with their scores, best first (stable: seat order breaks ties). */
    fun standings(room: Room): List<Pair<RoomPlayer, Int>> =
        room.seated.map { it to (room.scores[it.uid] ?: 0) }.sortedByDescending { it.second }
}
