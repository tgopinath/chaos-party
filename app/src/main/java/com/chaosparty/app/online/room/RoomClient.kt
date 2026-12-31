package com.chaosparty.app.online.room

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.online.net.Rtdb
import com.chaosparty.app.online.net.RtdbException
import com.chaosparty.app.online.net.ServerTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import kotlin.random.Random

/** What a player shows the room: nickname, avatar index into [com.chaosparty.app.domain.model.Avatars] and content language. */
data class Profile(val name: String, val avatar: Int, val lang: String)

/**
 * The room protocol over the Realtime Database REST API: one tree per room (cp_rooms/CODE). Every write is one atomic
 * multi-path update touching only the paths the rules allow for that action; times are server timestamps (`now`).
 * Writes return the server time they were stamped with (from the echoed `t`/`seen`), for the phone's clock offset.
 */
class RoomClient(private val db: Rtdb, private val uid: suspend () -> String) {
    private fun room(code: String) = "${Room.COLLECTION}/$code"

    suspend fun get(code: String): Room? = RoomCodec.decode(code, db.get(room(code)))

    /** The room, live: a new [Room] after every change (null once it is gone). */
    fun listen(code: String): Flow<Room?> = db.listen(room(code)).map { RoomCodec.decode(code, it) }

    /** Creates a room with a fresh code (retrying on a taken code), with the caller as host and first player. */
    suspend fun create(me: Profile, game: OnlineGame, tier: AgeTier, packs: List<String>, rounds: Int, serverNow: Instant, random: Random = Random.Default): String {
        val u = uid()
        repeat(8) {
            val code = Room.newCode(random)
            val value = RoomCodec.json(mapOf(
                "meta" to mapOf("host" to u, "game" to game.id, "tier" to tier.rating, "packs" to packs.joinToString(","), "rounds" to rounds.toLong(),
                    "base" to 0L, "created" to ServerTime, "expires" to serverNow.plus(Room.LIFETIME)),
                "seats" to mapOf("0" to u),
                "players" to mapOf(u to player(me) + mapOf("seat" to 0L, "joined" to ServerTime, "seen" to ServerTime)),
                "round" to RoomCodec.encodeRound(Round()),
            ))
            try {
                db.put(room(code), value)
                return code
            } catch (e: RtdbException) {
                // A live room already has this code: the rules refuse to overwrite it.
                if (!e.denied) throw e
            }
        }
        throw RtdbException(409, "no free room code")
    }

    private fun player(me: Profile) = mapOf("name" to me.name, "avatar" to me.avatar.toLong(), "lang" to me.lang)

    /**
     * Takes the lowest free seat (0–11) with your entry, in one write; another joiner taking the same seat first just
     * means trying the next one. Refused (denied) when the room is full, expired, gone or you were removed.
     */
    suspend fun join(code: String, me: Profile) {
        val u = uid()
        var last: RtdbException? = null
        repeat(3) {
            val taken = when (val seats = db.get("${room(code)}/seats")) {
                is JsonObject -> seats.keys.mapNotNull { it.toIntOrNull() }.toSet()
                is JsonArray -> seats.indices.filter { seats[it] !is JsonNull }.toSet()
                else -> emptySet()
            }
            val seat = (0 until Room.MAX_PLAYERS).firstOrNull { it !in taken } ?: throw RtdbException(401, "Permission denied (room full)")
            try {
                update(code, mapOf("seats/$seat" to u, "players/$u" to player(me) + mapOf("seat" to seat.toLong(), "joined" to ServerTime, "seen" to ServerTime)))
                return
            } catch (e: RtdbException) {
                if (!e.denied) throw e
                last = e
            }
        }
        throw last!!
    }

    /** "I'm still here", with the current nickname/avatar/language. */
    suspend fun heartbeat(code: String, me: Profile): Instant? {
        val u = uid()
        return stamp(update(code, mapOf("players/$u/name" to me.name, "players/$u/avatar" to me.avatar.toLong(), "players/$u/lang" to me.lang,
            "players/$u/seen" to ServerTime)), "players/$u/seen")
    }

    suspend fun vote(code: String, round: Int, choice: String): Instant? = submit(code, "votes", "c", round, choice)
    suspend fun answer(code: String, round: Int, text: String): Instant? = submit(code, "answers", "text", round, text.trim())

    private suspend fun submit(code: String, field: String, key: String, round: Int, value: String): Instant? {
        val u = uid()
        return stamp(update(code, mapOf("$field/$u" to mapOf("r" to round.toLong(), key to value, "t" to ServerTime))), "$field/$u", "t")
    }

    suspend fun react(code: String, emoji: Int): Instant? {
        val u = uid()
        return stamp(update(code, mapOf("reactions/$u" to mapOf("e" to emoji.toLong(), "t" to ServerTime))), "reactions/$u", "t")
    }

    /** Host only. */
    suspend fun host(code: String, patch: HostPatch) { update(code, patch.fields) }

    /** Claims the host role (the rules allow it only when the host's heartbeat is over 30 s old). */
    suspend fun takeOver(code: String) { update(code, mapOf("meta/host" to uid())) }

    /** Host only: removes a player, who can't rejoin this room. */
    suspend fun kick(code: String, room: Room, who: String) {
        val seat = room.players[who]?.seat
        update(code, buildMap { put("players/$who", null); put("kicked/$who", true); if (seat != null) put("seats/$seat", null) })
    }

    /** Leaves the room. A host hands over to [nextHost] in the same write; the last player deletes the room. */
    suspend fun leave(code: String, room: Room, nextHost: String?) {
        val u = uid()
        val seat = room.players[u]?.seat
        val mine = buildMap<String, Any?> { put("players/$u", null); if (seat != null) put("seats/$seat", null) }
        when {
            room.players.keys.none { it != u } -> db.delete(room(code))
            room.hostUid == u && nextHost != null -> update(code, mine + ("meta/host" to nextHost))
            else -> update(code, mine)
        }
    }

    /** Anyone may delete an expired room (clients also ignore expired rooms). */
    suspend fun deleteExpired(code: String) = db.delete(room(code))

    private suspend fun update(code: String, values: Map<String, Any?>): JsonElement =
        db.update(room(code), values.mapValues { RoomCodec.json(it.value) })

    /** The server time a write was stamped with, read from the echoed value at [path] (then [key]). */
    private fun stamp(echo: JsonElement, path: String, key: String? = null): Instant? {
        // The server echoes a multi-path update as a nested tree: {"players":{"u1":{"seen":…}}}.
        val segs = path.split('/') + listOfNotNull(key)
        val v = segs.fold<String, JsonElement?>(echo) { node, k -> (node as? JsonObject)?.get(k) } ?: return null
        return (v as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli)
    }
}
