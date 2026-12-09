package com.chaosparty.app.data.repository

import androidx.room.withTransaction
import com.chaosparty.app.data.db.*
import com.chaosparty.app.domain.engine.EngineJson
import com.chaosparty.app.domain.engine.Ranking
import com.chaosparty.app.domain.engine.RoundRecord
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.AnswerRow
import com.chaosparty.app.domain.rules.AwardsCalculator
import com.chaosparty.app.domain.rules.FunAward
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class PlayerDraft(val name: String, val avatar: String, val color: Long, val existingId: Long? = null)

data class RoundGroup(val playId: String, val gameId: String, val rounds: List<RoundLine>)
data class RoundLine(val roundNumber: Int, val summary: String, val points: Map<Long, Int>)

data class PlayCompletion(val firstCompletion: Boolean, val winners: List<Long>, val topScore: Int)

@Singleton
class PartyRepository @Inject constructor(private val db: ChaosDatabase) {

    private val sessions get() = db.sessions()
    private val plays get() = db.plays()

    suspend fun createParty(
        name: String,
        type: PartyType,
        players: List<PlayerDraft>,
        settings: PartySettings,
        marathon: MarathonPlan?,
        now: Long = System.currentTimeMillis(),
    ): Long = db.withTransaction {
        val sessionId = sessions.insertSession(
            PartySessionEntity(
                partyName = name, partyType = type.name, startedAt = now, status = PartySession.STATUS_ACTIVE,
                settingsJson = EngineJson.encodeToString(PartySettings.serializer(), settings),
                marathonJson = marathon?.let { EngineJson.encodeToString(MarathonPlan.serializer(), it) },
            )
        )
        sessions.endOthers(sessionId, now)
        val ids = players.map { d ->
            db.players().insert(PlayerEntity(name = d.name, avatarId = d.avatar, avatarColor = colorHex(d.color), createdAt = now))
        }
        sessions.insertSessionPlayers(ids.mapIndexed { i, id -> SessionPlayerEntity(sessionId = sessionId, playerId = id, position = i) })
        sessionId
    }

    fun observeActive(): Flow<PartySession?> = sessions.observeActive().map { it?.toDomain() }
    fun observeSession(id: Long): Flow<PartySession?> = sessions.observe(id).map { it?.toDomain() }
    fun observePast(): Flow<List<PartySession>> = sessions.observePast().map { l -> l.map { it.toDomain() } }
    suspend fun session(id: Long): PartySession? = sessions.get(id)?.toDomain()

    fun observeStandings(id: Long): Flow<List<PlayerStanding>> = sessions.observeStandings(id).map(::rank)
    suspend fun standings(id: Long) = rank(sessions.standings(id))
    suspend fun players(id: Long): List<Player> = sessions.standings(id).map { it.toPlayer() }

    suspend fun updateSettings(id: Long, settings: PartySettings) {
        val s = sessions.get(id) ?: return
        sessions.updateSession(s.copy(settingsJson = EngineJson.encodeToString(PartySettings.serializer(), settings)))
    }

    /** Rename, add or remove players in a running party while keeping everyone's points. */
    suspend fun updateRoster(sessionId: Long, drafts: List<PlayerDraft>, now: Long = System.currentTimeMillis()) = db.withTransaction {
        val keep = mutableListOf<Long>()
        drafts.forEachIndexed { i, d ->
            val id = if (d.existingId != null) {
                db.players().update(PlayerEntity(d.existingId, d.name, d.avatar, colorHex(d.color), now)); d.existingId
            } else db.players().insert(PlayerEntity(name = d.name, avatarId = d.avatar, avatarColor = colorHex(d.color), createdAt = now))
            sessions.insertSessionPlayerIgnore(SessionPlayerEntity(sessionId = sessionId, playerId = id, position = i))
            sessions.setPosition(sessionId, id, i)
            keep += id
        }
        sessions.removePlayersExcept(sessionId, keep)
    }

    suspend fun startPlay(sessionId: Long, gameId: GameId, playId: String, now: Long = System.currentTimeMillis()) {
        plays.insertPlay(GamePlayEntity(playId, sessionId, gameId.id, now))
    }

    /** Persists a scored round once. Returns false when it was already stored (no double scoring). */
    suspend fun recordRound(
        sessionId: Long, playId: String, gameId: GameId, record: RoundRecord, scoreTracking: Boolean,
        now: Long = System.currentTimeMillis(),
    ): Boolean = db.withTransaction {
        val roundId = plays.insertRound(
            GameRoundEntity(sessionId = sessionId, playId = playId, gameId = gameId.id, roundNumber = record.seq,
                summary = record.summary, startedAt = now, completedAt = now)
        )
        if (roundId == -1L) return@withTransaction false
        val ids = (record.points.keys + record.answers.keys).toSet()
        plays.insertAnswers(ids.map { pid ->
            PlayerAnswerEntity(roundId = roundId, playerId = pid, answerValue = record.answers[pid] ?: "", points = record.points[pid] ?: 0)
        })
        if (scoreTracking) record.points.forEach { (pid, p) -> if (p != 0) sessions.addScore(sessionId, pid, p) }
        true
    }

    /** Marks a play complete once; awards a session win to everyone tied for first. */
    suspend fun completePlay(sessionId: Long, playId: String, gameScores: Map<Long, Int>, now: Long = System.currentTimeMillis()) =
        db.withTransaction {
            val winners = Ranking.winners(gameScores)
            val updated = plays.complete(playId, now, winners.joinToString(","))
            if (updated == 1) {
                sessions.incrementGamesPlayed(sessionId)
                if (winners.isNotEmpty()) sessions.addWins(sessionId, winners)
                sessions.incrementTotalGames(sessionId)
            }
            PlayCompletion(updated == 1, winners, gameScores.values.maxOrNull() ?: 0)
        }

    /** Moves the marathon to its next game. Returns the updated plan. */
    suspend fun advanceMarathon(sessionId: Long, fromIndex: Int): MarathonPlan? = db.withTransaction {
        val s = sessions.get(sessionId) ?: return@withTransaction null
        val plan = s.marathonJson?.let { EngineJson.decodeFromString(MarathonPlan.serializer(), it) } ?: return@withTransaction null
        if (plan.index != fromIndex) return@withTransaction plan // already advanced (double tap)
        val next = plan.copy(index = plan.index + 1)
        sessions.updateSession(s.copy(marathonJson = EngineJson.encodeToString(MarathonPlan.serializer(), next)))
        next
    }

    suspend fun endParty(id: Long, now: Long = System.currentTimeMillis()) {
        val s = sessions.get(id) ?: return
        if (s.status == PartySession.STATUS_ACTIVE) sessions.updateSession(s.copy(status = PartySession.STATUS_ENDED, endedAt = now))
    }

    suspend fun pointsForPlay(playId: String): Map<Long, Int> = plays.pointsForPlay(playId).associate { it.playerId to it.points }

    suspend fun resetScores(id: Long) = sessions.resetScores(id)

    fun observeHistory(id: Long): Flow<List<RoundGroup>> = plays.observeHistory(id).map { rows ->
        rows.groupBy { it.playId }.map { (playId, list) ->
            RoundGroup(
                playId, list.first().gameId,
                list.groupBy { it.roundId }.values.map { r ->
                    RoundLine(r.first().roundNumber, r.first().summary,
                        r.mapNotNull { a -> a.playerId?.let { it to (a.points ?: 0) } }.toMap())
                }.sortedBy { it.roundNumber },
            )
        }
    }

    suspend fun awards(id: Long): List<FunAward> =
        AwardsCalculator.compute(plays.answersForSession(id).map { AnswerRow(it.playerId, it.gameId, it.answerValue, it.points) })

    fun observeRecentGames(): Flow<List<GameId>> = plays.observeRecent().map { l -> l.mapNotNull { GameId.fromOrNull(it.gameId) }.distinct() }
    fun observeGameCounts(): Flow<Map<GameId, Int>> = plays.observeGameCounts().map { l ->
        l.mapNotNull { c -> GameId.fromOrNull(c.gameId)?.let { it to c.plays } }.toMap()
    }

    suspend fun clearHistory() = db.withTransaction {
        db.maintenance().deleteEndedSessions()
        db.maintenance().deleteOrphanPlays()
    }

    companion object {
        fun colorHex(c: Long) = "#%08X".format(c)
        fun parseColor(s: String): Long = s.removePrefix("#").toLongOrNull(16) ?: AvatarColors.all.first()

        fun rank(rows: List<StandingRow>): List<PlayerStanding> {
            val ranks = Ranking.ranks(rows.associate { it.playerId to it.totalScore })
            return rows.map { PlayerStanding(it.toPlayer(), it.totalScore, it.gamesPlayed, it.wins, ranks[it.playerId] ?: 0) }
                .sortedWith(compareBy<PlayerStanding> { it.rank }.thenBy { rows.indexOfFirst { r -> r.playerId == it.player.id } })
        }
    }
}

fun StandingRow.toPlayer() = Player(playerId, name, avatarId, PartyRepository.parseColor(avatarColor))

fun PartySessionEntity.toDomain() = PartySession(
    id = sessionId, name = partyName,
    type = runCatching { PartyType.valueOf(partyType) }.getOrDefault(PartyType.FRIENDS),
    startedAt = startedAt, endedAt = endedAt, totalGames = totalGames, status = status,
    settings = runCatching { EngineJson.decodeFromString(PartySettings.serializer(), settingsJson) }.getOrDefault(PartySettings()),
    marathon = marathonJson?.let { runCatching { EngineJson.decodeFromString(MarathonPlan.serializer(), it) }.getOrNull() },
)
