package com.chaosparty.app.online.room

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.Avatars
import com.chaosparty.app.domain.model.GameId
import java.time.Instant
import kotlinx.serialization.json.*

/**
 * Games that work with everyone on their own phone. Turn/vote based only; the others stay local-only:
 * Guess the Person (one secret player picks clues in person), Fastest Finger (reaction timing on one shared screen,
 * network latency would decide the winner), Tilt Charades and Spin the Bottle (physical, one phone in the room).
 */
enum class OnlineGame(val id: String, val gameId: GameId, val minPlayers: Int, val emoji: String) {
    MOST_LIKELY("most_likely", GameId.MOST_LIKELY, 3, "👉"),
    WOULD_YOU_RATHER("would_you_rather", GameId.WOULD_YOU_RATHER, 2, "🤔"),
    BLUFF_TRIVIA("bluff_trivia", GameId.BLUFF_TRIVIA, 3, "🎭"),
    TRUTH_OR_DARE("truth_or_dare", GameId.TRUTH_OR_DARE, 2, "🔥");

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: MOST_LIKELY
    }
}

enum class Phase(val id: String) {
    LOBBY("lobby"), WRITE("write"), VOTE("vote"), REVEAL("reveal"), FINAL("final");
    companion object { fun from(id: String?) = entries.firstOrNull { it.id == id } ?: LOBBY }
}

/** The fixed reactions (no free-text chat). The index is what is stored. */
object Reactions {
    val all = listOf("😂", "😱", "🔥", "👏", "🤯", "😇", "💀", "🙈")
}

data class RoomPlayer(val uid: String, val name: String, val avatar: Int, val lang: String, val joinedAt: Instant, val seen: Instant, val seat: Int = 0) {
    val emoji get() = Avatars.all.getOrElse(avatar) { Avatars.all.first() }
}

data class Submission(val round: Int, val value: String, val at: Instant?)
data class Reaction(val emoji: Int, val at: Instant)

/**
 * One round. [prompt] is a bundled prompt id ("ml-0042"); every phone shows it in its own language.
 * Truth or Dare: [prompt] is the truth, [alt] the dare, [target] the player in the hot seat, [result] "done"/"skip".
 * Bluff Trivia: [options] maps option id → authors ("T" is the truth, no authors); [order] is the shuffled display order.
 */
data class Round(
    val n: Int = 0,
    val phase: Phase = Phase.LOBBY,
    val prompt: String = "",
    val alt: String = "",
    val target: String = "",
    val deadline: Instant? = null,
    val options: Map<String, List<String>> = emptyMap(),
    val order: List<String> = emptyList(),
    val result: String = "",
    /** Set by the host just before scoring: no more votes or answers are accepted. */
    val closed: Boolean = false,
)

data class Room(
    val code: String,
    val hostUid: String,
    val game: OnlineGame,
    val tier: AgeTier,
    val packs: List<String>,
    val rounds: Int,
    /** Round numbers never restart (so last game's votes can't count again); this game's round k is n = base + k. */
    val base: Int = 0,
    val createdAt: Instant,
    val expiresAt: Instant,
    val players: Map<String, RoomPlayer>,
    val scores: Map<String, Int> = emptyMap(),
    val last: Map<String, Int> = emptyMap(),
    val round: Round = Round(),
    val votes: Map<String, Submission> = emptyMap(),
    val answers: Map<String, Submission> = emptyMap(),
    val reactions: Map<String, Reaction> = emptyMap(),
    val used: List<String> = emptyList(),
    val kicked: List<String> = emptyList(),
) {
    /** Players in seat order (join order, uid as tie-break). */
    val seated: List<RoomPlayer> get() = players.values.sortedWith(compareBy({ it.joinedAt }, { it.uid }))
    fun vote(uid: String) = votes[uid]?.takeIf { it.round == round.n }
    fun answer(uid: String) = answers[uid]?.takeIf { it.round == round.n }
    val roundVotes get() = votes.filterValues { it.round == round.n }
    val roundAnswers get() = answers.filterValues { it.round == round.n }
    /** 1-based round number within the current game. */
    val roundInGame get() = (round.n - base).coerceAtLeast(0)

    companion object {
        const val MAX_PLAYERS = 12
        const val CODE_LENGTH = 6
        /** No I or O, so a code read aloud or from a screen is never mistaken for 1 or 0. */
        const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        const val COLLECTION = "cp_rooms"
        val LIFETIME: java.time.Duration = java.time.Duration.ofHours(3)

        fun isCode(s: String) = s.length == CODE_LENGTH && s.all { it in CODE_ALPHABET }
        fun normalizeCode(s: String) = s.uppercase().filter { it.isLetter() }.take(CODE_LENGTH)
        fun newCode(random: kotlin.random.Random) = (1..CODE_LENGTH).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
    }
}

/**
 * Realtime Database JSON ⇄ [Room]. Layout of cp_rooms/{CODE}:
 * meta {host, game, tier, packs "a,b", rounds, base, created, expires}, seats/{0–11}: uid, players/{uid} {seat, name, avatar, lang, joined, seen},
 * round {n, phase, prompt, alt, target, deadline, closed, opts/{option}/{author}: true, order "o2,T,o1", result},
 * scores/{uid}, last/{uid}, votes/{uid} {r, c, t}, answers/{uid} {r, text, t}, reactions/{uid} {e, t}, used "id,id", kicked/{uid}: true.
 * Times are server milliseconds. Malformed fields fall back to safe defaults.
 */
object RoomCodec {
    fun decode(code: String, root: JsonElement): Room? {
        val o = root as? JsonObject ?: return null
        val meta = o.obj("meta")
        val players = o.obj("players").mapNotNull { (uid, v) ->
            val p = v as? JsonObject ?: return@mapNotNull null
            uid to RoomPlayer(uid, p.str("name") ?: "?", p.long("avatar")?.toInt() ?: 0, p.str("lang") ?: "en", p.time("joined") ?: Instant.EPOCH, p.time("seen") ?: Instant.EPOCH,
                p.long("seat")?.toInt() ?: 0)
        }.toMap()
        val r = o.obj("round")
        val opts = r.obj("opts").mapValues { (_, v) -> (v as? JsonObject)?.keys?.sorted().orEmpty() }
        val order = r.str("order")?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        val round = Round(
            n = r.long("n")?.toInt() ?: 0, phase = Phase.from(r.str("phase")), prompt = r.str("prompt").orEmpty(), alt = r.str("alt").orEmpty(),
            target = r.str("target").orEmpty(), deadline = r.time("deadline"),
            options = if (order.isEmpty()) opts else opts + (RoomMachine.TRUTH to emptyList()),
            order = order, result = r.str("result").orEmpty(), closed = (r["closed"] as? JsonPrimitive)?.booleanOrNull == true,
        )
        return Room(
            code = code, hostUid = meta.str("host").orEmpty(), game = OnlineGame.from(meta.str("game")),
            tier = AgeTier.entries.firstOrNull { it.rating == meta.str("tier") } ?: AgeTier.KIDS,
            packs = meta.str("packs")?.split(',')?.filter { it.isNotEmpty() }.orEmpty(), rounds = meta.long("rounds")?.toInt() ?: 5,
            base = meta.long("base")?.toInt() ?: 0, createdAt = meta.time("created") ?: Instant.EPOCH, expiresAt = meta.time("expires") ?: Instant.EPOCH,
            players = players, scores = o.ints("scores"), last = o.ints("last"), round = round,
            votes = o.submissions("votes", "c"), answers = o.submissions("answers", "text"),
            reactions = o.obj("reactions").mapNotNull { (uid, v) ->
                val m = v as? JsonObject ?: return@mapNotNull null
                uid to Reaction(m.long("e")?.toInt() ?: 0, m.time("t") ?: Instant.EPOCH)
            }.toMap(),
            used = o.str("used")?.split(',')?.filter { it.isNotEmpty() }.orEmpty(),
            kicked = o.obj("kicked").keys.toList(),
        )
    }

    /** The round as stored: empty fields left out, the truth option implicit (it is in [Round.order] only). */
    fun encodeRound(r: Round): Map<String, Any?> = buildMap {
        put("n", r.n.toLong()); put("phase", r.phase.id)
        if (r.prompt.isNotEmpty()) put("prompt", r.prompt)
        if (r.alt.isNotEmpty()) put("alt", r.alt)
        if (r.target.isNotEmpty()) put("target", r.target)
        r.deadline?.let { put("deadline", it) }
        if (r.closed) put("closed", true)
        val opts = r.options.filter { (k, v) -> k != RoomMachine.TRUTH && v.isNotEmpty() }
        if (opts.isNotEmpty()) put("opts", opts.mapValues { (_, authors) -> authors.associateWith { true } })
        if (r.order.isNotEmpty()) put("order", r.order.joinToString(","))
        if (r.result.isNotEmpty()) put("result", r.result)
    }

    fun encodePlayer(p: RoomPlayer): Map<String, Any?> = mapOf("name" to p.name, "avatar" to p.avatar.toLong(), "lang" to p.lang)

    /** Kotlin value → RTDB JSON: Instant → epoch ms, maps → objects (null entries left out), lists → "a,b" strings. */
    fun json(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is JsonElement -> v
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is String -> JsonPrimitive(v)
        is Instant -> JsonPrimitive(v.toEpochMilli())
        is Map<*, *> -> JsonObject(v.entries.filter { it.value != null }.associate { (k, x) -> k as String to json(x) })
        is List<*> -> JsonPrimitive(v.joinToString(","))
        else -> error("Unsupported value ${v::class}")
    }

    private fun JsonObject.obj(k: String) = this[k] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.time(k: String) = long(k)?.let(Instant::ofEpochMilli)
    private fun JsonObject.ints(k: String) = obj(k).mapNotNull { (uid, v) -> (v as? JsonPrimitive)?.longOrNull?.let { uid to it.toInt() } }.toMap()
    private fun JsonObject.submissions(k: String, field: String) = obj(k).mapNotNull { (uid, v) ->
        val m = v as? JsonObject ?: return@mapNotNull null
        val r = m.long("r")?.toInt() ?: return@mapNotNull null
        uid to Submission(r, m.str(field).orEmpty(), m.time("t"))
    }.toMap()
}
