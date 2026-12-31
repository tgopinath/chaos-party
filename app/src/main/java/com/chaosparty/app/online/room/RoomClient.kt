package com.chaosparty.app.online.room

import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.online.net.FirestoreRest
import com.chaosparty.app.online.net.FsException
import com.chaosparty.app.online.net.FsValue.path
import com.chaosparty.app.online.net.FsWrite
import java.time.Instant
import kotlin.random.Random

/** What a player shows the room: nickname, avatar index into [com.chaosparty.app.domain.model.Avatars] and content language. */
data class Profile(val name: String, val avatar: Int, val lang: String)

/** A room as last read, with the document's update time (for host writes that must not race a late vote). */
data class RoomSnapshot(val room: Room, val updateTime: Instant?)

/**
 * The room protocol over Firestore REST: one document per room (cp_rooms/CODE). Every write touches only the fields
 * the rules allow for that action, through an update mask, and stamps times with the server's request time.
 */
class RoomClient(private val fs: FirestoreRest, private val uid: suspend () -> String) {
    private fun doc(code: String) = "${Room.COLLECTION}/$code"

    suspend fun get(code: String): RoomSnapshot? = fs.get(doc(code))?.let { RoomSnapshot(RoomCodec.decode(code, it.fields), it.updateTime) }

    /**
     * Creates a room with a fresh code (retrying on a taken code) and the caller as host and first player.
     * [serverNow] is the caller's estimate of server time, used for the expiry.
     */
    suspend fun create(me: Profile, game: OnlineGame, tier: AgeTier, packs: List<String>, rounds: Int, serverNow: Instant, random: Random = Random.Default): String {
        val u = uid()
        repeat(8) {
            val code = Room.newCode(random)
            val fields = mapOf(
                "v" to 1L, "code" to code, "hostUid" to u, "game" to game.id, "tier" to tier.rating, "packs" to packs,
                "rounds" to rounds.toLong(), "base" to 0L, "expiresAt" to serverNow.plus(Room.LIFETIME),
                "players" to mapOf(u to RoomCodec.encodePlayer(RoomPlayer(u, me.name, me.avatar, me.lang, Instant.EPOCH, Instant.EPOCH))),
                "scores" to emptyMap<String, Any?>(), "last" to emptyMap<String, Any?>(), "round" to RoomCodec.encodeRound(Round()),
                "votes" to emptyMap<String, Any?>(), "answers" to emptyMap<String, Any?>(), "reactions" to emptyMap<String, Any?>(),
                "used" to emptyList<String>(), "kicked" to emptyList<String>(),
            )
            try {
                fs.commit(listOf(FsWrite.Update(doc(code), fields, mask = null, exists = false,
                    serverTime = listOf("createdAt", path("players", u, "joinedAt"), path("players", u, "seen")))))
                return code
            } catch (e: FsException) {
                // A taken code (or a not-yet-deleted expired room) shows up as a failed precondition / denied write.
                if (!e.conflict && !e.denied) throw e
            }
        }
        throw FsException(409, "ALREADY_EXISTS", "no free room code")
    }

    /** Takes a seat. Throws [FsException] with PERMISSION_DENIED when the room is full, expired, gone or you were removed. */
    suspend fun join(code: String, me: Profile) {
        val u = uid()
        fs.commit(listOf(FsWrite.Update(doc(code), mapOf("players" to mapOf(u to RoomCodec.encodePlayer(RoomPlayer(u, me.name, me.avatar, me.lang, Instant.EPOCH, Instant.EPOCH)))),
            mask = listOf(path("players", u)), exists = true,
            serverTime = listOf(path("players", u, "joinedAt"), path("players", u, "seen")))))
    }

    /** "I'm still here", and the current nickname/avatar/language (they may change between visits). */
    suspend fun heartbeat(code: String, me: Profile): Instant? {
        val u = uid()
        return fs.commit(listOf(FsWrite.Update(doc(code), mapOf("players" to mapOf(u to mapOf("name" to me.name, "avatar" to me.avatar.toLong(), "lang" to me.lang))),
            mask = listOf(path("players", u, "name"), path("players", u, "avatar"), path("players", u, "lang")), exists = true,
            serverTime = listOf(path("players", u, "seen")))))
    }

    suspend fun vote(code: String, round: Int, choice: String) = submit(code, "votes", "c", round, choice)
    suspend fun answer(code: String, round: Int, text: String) = submit(code, "answers", "text", round, text.trim())

    private suspend fun submit(code: String, field: String, key: String, round: Int, value: String): Instant? {
        val u = uid()
        return fs.commit(listOf(FsWrite.Update(doc(code), mapOf(field to mapOf(u to mapOf("r" to round.toLong(), key to value))),
            mask = listOf(path(field, u, "r"), path(field, u, key)), exists = true, serverTime = listOf(path(field, u, "t")))))
    }

    suspend fun react(code: String, emoji: Int): Instant? {
        val u = uid()
        return fs.commit(listOf(FsWrite.Update(doc(code), mapOf("reactions" to mapOf(u to mapOf("e" to emoji.toLong()))),
            mask = listOf(path("reactions", u, "e")), exists = true, serverTime = listOf(path("reactions", u, "t")))))
    }

    /** Host only. With [ifUnchangedSince], fails (FAILED_PRECONDITION) if anyone wrote after that snapshot. */
    suspend fun host(code: String, patch: HostPatch, ifUnchangedSince: Instant? = null): Instant? =
        fs.commit(listOf(FsWrite.Update(doc(code), patch.fields, mask = patch.fields.keys.toList(), exists = true, updateTime = ifUnchangedSince)))

    /** Claims the host role (the rules allow it only when the host's heartbeat is over 30 s old). */
    suspend fun takeOver(code: String): Instant? =
        fs.commit(listOf(FsWrite.Update(doc(code), mapOf("hostUid" to uid()), mask = listOf("hostUid"), exists = true)))

    /** Host only: removes a player, who can't rejoin this room. */
    suspend fun kick(code: String, room: Room, who: String): Instant? =
        fs.commit(listOf(FsWrite.Update(doc(code), mapOf("kicked" to (room.kicked + who).distinct().takeLast(50)),
            mask = listOf(path("players", who), "kicked"), exists = true)))

    /**
     * Leaves the room. A host hands over to [nextHost] in the same write; the last player deletes the room.
     */
    suspend fun leave(code: String, room: Room, nextHost: String?) {
        val u = uid()
        val writes = when {
            room.players.keys.none { it != u } -> listOf(FsWrite.Delete(doc(code)))
            room.hostUid == u && nextHost != null ->
                listOf(FsWrite.Update(doc(code), mapOf("hostUid" to nextHost), mask = listOf("hostUid", path("players", u)), exists = true))
            else -> listOf(FsWrite.Update(doc(code), emptyMap(), mask = listOf(path("players", u)), exists = true))
        }
        fs.commit(writes)
    }
}
