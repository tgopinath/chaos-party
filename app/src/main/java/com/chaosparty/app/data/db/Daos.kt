package com.chaosparty.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayerDao {
    @Insert suspend fun insert(player: PlayerEntity): Long
    @Update suspend fun update(player: PlayerEntity)
    @Query("SELECT * FROM player WHERE playerId IN (:ids)") suspend fun byIds(ids: List<Long>): List<PlayerEntity>
}

@Dao
interface SessionDao {
    @Insert suspend fun insertSession(s: PartySessionEntity): Long
    @Update suspend fun updateSession(s: PartySessionEntity)
    @Insert suspend fun insertSessionPlayers(rows: List<SessionPlayerEntity>)
    @Query("DELETE FROM session_player WHERE sessionId = :sessionId AND playerId NOT IN (:keep)")
    suspend fun removePlayersExcept(sessionId: Long, keep: List<Long>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertSessionPlayerIgnore(row: SessionPlayerEntity): Long
    @Query("UPDATE session_player SET position = :position WHERE sessionId = :sessionId AND playerId = :playerId")
    suspend fun setPosition(sessionId: Long, playerId: Long, position: Int)

    @Query("SELECT * FROM party_session WHERE sessionId = :id") suspend fun get(id: Long): PartySessionEntity?
    @Query("SELECT * FROM party_session WHERE sessionId = :id") fun observe(id: Long): Flow<PartySessionEntity?>
    @Query("SELECT * FROM party_session WHERE status = 'ACTIVE' ORDER BY startedAt DESC LIMIT 1") fun observeActive(): Flow<PartySessionEntity?>
    @Query("SELECT * FROM party_session WHERE status = 'ACTIVE' ORDER BY startedAt DESC LIMIT 1") suspend fun active(): PartySessionEntity?
    @Query("SELECT * FROM party_session WHERE status = 'ENDED' ORDER BY startedAt DESC LIMIT 20") fun observePast(): Flow<List<PartySessionEntity>>
    @Query("UPDATE party_session SET status = 'ENDED', endedAt = :now WHERE status = 'ACTIVE' AND sessionId != :except")
    suspend fun endOthers(except: Long, now: Long)

    @Query("""
        SELECT sp.playerId, p.name, p.avatarId, p.avatarColor, sp.totalScore, sp.gamesPlayed, sp.wins, sp.position
        FROM session_player sp JOIN player p ON p.playerId = sp.playerId
        WHERE sp.sessionId = :sessionId ORDER BY sp.position
    """)
    fun observeStandings(sessionId: Long): Flow<List<StandingRow>>

    @Query("""
        SELECT sp.playerId, p.name, p.avatarId, p.avatarColor, sp.totalScore, sp.gamesPlayed, sp.wins, sp.position
        FROM session_player sp JOIN player p ON p.playerId = sp.playerId
        WHERE sp.sessionId = :sessionId ORDER BY sp.position
    """)
    suspend fun standings(sessionId: Long): List<StandingRow>

    @Query("UPDATE session_player SET totalScore = totalScore + :points WHERE sessionId = :sessionId AND playerId = :playerId")
    suspend fun addScore(sessionId: Long, playerId: Long, points: Int)
    @Query("UPDATE session_player SET gamesPlayed = gamesPlayed + 1 WHERE sessionId = :sessionId")
    suspend fun incrementGamesPlayed(sessionId: Long)
    @Query("UPDATE session_player SET wins = wins + 1 WHERE sessionId = :sessionId AND playerId IN (:ids)")
    suspend fun addWins(sessionId: Long, ids: List<Long>)
    @Query("UPDATE session_player SET totalScore = 0, gamesPlayed = 0, wins = 0 WHERE sessionId = :sessionId")
    suspend fun resetScores(sessionId: Long)
    @Query("UPDATE party_session SET totalGames = totalGames + 1 WHERE sessionId = :sessionId")
    suspend fun incrementTotalGames(sessionId: Long)
}

@Dao
interface PlayDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPlay(p: GamePlayEntity): Long
    @Query("SELECT * FROM game_play WHERE playId = :id") suspend fun get(id: String): GamePlayEntity?
    @Query("UPDATE game_play SET completedAt = :now, winnerIds = :winners WHERE playId = :id AND completedAt IS NULL")
    suspend fun complete(id: String, now: Long, winners: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRound(r: GameRoundEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAnswers(a: List<PlayerAnswerEntity>)

    @Query("""
        SELECT a.playerId, r.gameId, a.answerValue, a.points FROM player_answer a
        JOIN game_round r ON r.roundId = a.roundId WHERE r.sessionId = :sessionId
    """)
    suspend fun answersForSession(sessionId: Long): List<AnswerJoinRow>

    @Query("""
        SELECT a.playerId AS playerId, SUM(a.points) AS points FROM player_answer a
        JOIN game_round r ON r.roundId = a.roundId WHERE r.playId = :playId GROUP BY a.playerId
    """)
    suspend fun pointsForPlay(playId: String): List<PlayerPoints>

    @Query("""
        SELECT r.roundId, r.playId, r.gameId, r.roundNumber, r.summary, r.completedAt, a.playerId, a.points
        FROM game_round r LEFT JOIN player_answer a ON a.roundId = r.roundId
        WHERE r.sessionId = :sessionId ORDER BY r.roundId DESC
    """)
    fun observeHistory(sessionId: Long): Flow<List<RoundHistoryRow>>

    @Query("SELECT * FROM game_play WHERE completedAt IS NOT NULL ORDER BY completedAt DESC LIMIT 30")
    fun observeRecent(): Flow<List<GamePlayEntity>>

    @Query("SELECT gameId, COUNT(*) AS plays FROM game_play WHERE completedAt IS NOT NULL GROUP BY gameId ORDER BY plays DESC")
    fun observeGameCounts(): Flow<List<GameCount>>
}

@Dao
interface QuestionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAll(q: List<QuestionEntity>)
    @Insert suspend fun insert(q: QuestionEntity): Long
    @Update suspend fun updateAll(q: List<QuestionEntity>)
    @Query("SELECT * FROM question WHERE isCustom = 0") suspend fun builtIn(): List<QuestionEntity>
    @Query("SELECT COUNT(*) FROM question WHERE isCustom = 0") suspend fun builtInCount(): Int
    @Query("SELECT * FROM question WHERE gameId = :gameId AND isActive = 1") suspend fun forGame(gameId: String): List<QuestionEntity>
    @Query("SELECT * FROM question WHERE isCustom = 1 ORDER BY questionId DESC") fun observeCustom(): Flow<List<QuestionEntity>>
    @Query("SELECT COUNT(*) FROM question WHERE isCustom = 1") suspend fun customCount(): Int
    @Query("DELETE FROM question WHERE questionId = :id AND isCustom = 1") suspend fun deleteCustom(id: Long)
    @Query("SELECT gameId, COUNT(*) AS plays FROM question WHERE isActive = 1 GROUP BY gameId") suspend fun countsByGame(): List<GameCount>
}

@Dao
interface AchievementDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDefinitions(a: List<AchievementEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun unlock(u: UserAchievementEntity): Long
    @Query("SELECT * FROM user_achievement") fun observeUnlocked(): Flow<List<UserAchievementEntity>>
    @Query("SELECT achievementId FROM user_achievement") suspend fun unlockedIds(): List<String>
    @Query("DELETE FROM user_achievement") suspend fun clear()
}

@Dao
interface GameDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(games: List<GameEntity>)
    @Query("SELECT gameId FROM favorite_game") fun observeFavorites(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFavorite(f: FavoriteGameEntity)
    @Query("DELETE FROM favorite_game WHERE gameId = :gameId") suspend fun removeFavorite(gameId: String)
}

@Dao
interface MaintenanceDao {
    @Query("DELETE FROM party_session WHERE status = 'ENDED'") suspend fun deleteEndedSessions()
    @Query("DELETE FROM game_play WHERE sessionId NOT IN (SELECT sessionId FROM party_session WHERE status = 'ACTIVE')")
    suspend fun deleteOrphanPlays()
}
