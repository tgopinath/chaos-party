package com.chaosparty.app.online.room

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.Avatars
import com.chaosparty.app.domain.model.GameId
import java.time.Instant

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

data class RoomPlayer(val uid: String, val name: String, val avatar: Int, val lang: String, val joinedAt: Instant, val seen: Instant) {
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

/** Firestore document ⇄ [Room]. Unknown or malformed fields fall back to safe defaults. */
object RoomCodec {
    fun decode(code: String, f: Map<String, Any?>): Room {
        val players = f.map("players").mapNotNull { (uid, v) ->
            val p = v as? Map<*, *> ?: return@mapNotNull null
            uid to RoomPlayer(uid, p["name"] as? String ?: "?", (p["avatar"] as? Long)?.toInt() ?: 0, p["lang"] as? String ?: "en",
                p["joinedAt"] as? Instant ?: Instant.EPOCH, p["seen"] as? Instant ?: Instant.EPOCH)
        }.toMap()
        val r = f.map("round")
        val round = Round(
            n = (r["n"] as? Long)?.toInt() ?: 0, phase = Phase.from(r["phase"] as? String), prompt = r["prompt"] as? String ?: "",
            alt = r["alt"] as? String ?: "", target = r["target"] as? String ?: "", deadline = r["deadline"] as? Instant,
            options = (r["opts"] as? Map<*, *>)?.entries?.associate { (k, v) -> k as String to (v as? List<*>)?.filterIsInstance<String>().orEmpty() }.orEmpty(),
            order = (r["order"] as? List<*>)?.filterIsInstance<String>().orEmpty(), result = r["result"] as? String ?: "",
        )
        return Room(
            code = code, hostUid = f["hostUid"] as? String ?: "", game = OnlineGame.from(f["game"] as? String),
            tier = AgeTier.entries.firstOrNull { it.rating == f["tier"] } ?: AgeTier.KIDS,
            packs = (f["packs"] as? List<*>)?.filterIsInstance<String>().orEmpty(), rounds = (f["rounds"] as? Long)?.toInt() ?: 5,
            base = (f["base"] as? Long)?.toInt() ?: 0,
            createdAt = f["createdAt"] as? Instant ?: Instant.EPOCH, expiresAt = f["expiresAt"] as? Instant ?: Instant.EPOCH,
            players = players, scores = f.ints("scores"), last = f.ints("last"), round = round,
            votes = f.submissions("votes", "c"), answers = f.submissions("answers", "text"),
            reactions = f.map("reactions").mapNotNull { (uid, v) ->
                val m = v as? Map<*, *> ?: return@mapNotNull null
                uid to Reaction((m["e"] as? Long)?.toInt() ?: 0, m["t"] as? Instant ?: Instant.EPOCH)
            }.toMap(),
            used = (f["used"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
            kicked = (f["kicked"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
        )
    }

    fun encodeRound(r: Round): Map<String, Any?> = mapOf(
        "n" to r.n.toLong(), "phase" to r.phase.id, "prompt" to r.prompt, "alt" to r.alt, "target" to r.target,
        "deadline" to r.deadline, "opts" to r.options, "order" to r.order, "result" to r.result,
    )

    fun encodePlayer(p: RoomPlayer): Map<String, Any?> = mapOf("name" to p.name, "avatar" to p.avatar.toLong(), "lang" to p.lang)

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.map(k: String) = this[k] as? Map<String, Any?> ?: emptyMap()
    private fun Map<String, Any?>.ints(k: String) = map(k).mapNotNull { (uid, v) -> (v as? Long)?.let { uid to it.toInt() } }.toMap()
    private fun Map<String, Any?>.submissions(k: String, field: String) = map(k).mapNotNull { (uid, v) ->
        val m = v as? Map<*, *> ?: return@mapNotNull null
        val r = (m["r"] as? Long)?.toInt() ?: return@mapNotNull null
        uid to Submission(r, m[field] as? String ?: "", m["t"] as? Instant)
    }.toMap()
}
