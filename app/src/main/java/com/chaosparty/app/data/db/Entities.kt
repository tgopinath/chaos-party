package com.chaosparty.app.data.db

import androidx.room.*

@Entity(tableName = "player", indices = [Index("name")])
data class PlayerEntity(
    @PrimaryKey(autoGenerate = true) val playerId: Long = 0,
    val name: String,
    val avatarId: String,
    val avatarColor: String,
    val createdAt: Long,
)

@Entity(tableName = "party_session", indices = [Index("status"), Index("startedAt")])
data class PartySessionEntity(
    @PrimaryKey(autoGenerate = true) val sessionId: Long = 0,
    val partyName: String,
    val partyType: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val totalGames: Int = 0,
    val status: String,
    val settingsJson: String,
    val marathonJson: String? = null,
)

@Entity(
    tableName = "session_player",
    foreignKeys = [
        ForeignKey(PartySessionEntity::class, ["sessionId"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PlayerEntity::class, ["playerId"], ["playerId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["sessionId", "playerId"], unique = true), Index("playerId")],
)
data class SessionPlayerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val playerId: Long,
    val totalScore: Int = 0,
    val gamesPlayed: Int = 0,
    val wins: Int = 0,
    val position: Int = 0,
)

@Entity(tableName = "game")
data class GameEntity(
    @PrimaryKey val gameId: String,
    val name: String,
    val description: String,
    val category: String,
    val minimumPlayers: Int,
    val maximumPlayers: Int,
    val estimatedDuration: Int,
    val isPremium: Boolean,
)

@Entity(
    tableName = "question",
    indices = [Index("gameId"), Index("packId"), Index(value = ["gameId", "content", "altContent"], unique = true)],
)
data class QuestionEntity(
    @PrimaryKey(autoGenerate = true) val questionId: Long = 0,
    val gameId: String,
    val packId: String,
    val category: String,
    val type: String = "",
    val content: String,
    val altContent: String = "",
    val difficulty: String,
    val language: String = "en",
    /** "kids", "teen" or "adult" — see AgeTier. */
    val contentRating: String,
    val isPremium: Boolean,
    val isActive: Boolean = true,
    val isCustom: Boolean = false,
    @ColumnInfo(defaultValue = "") val contentTa: String = "",
    @ColumnInfo(defaultValue = "") val altTa: String = "",
    @ColumnInfo(defaultValue = "") val contentHi: String = "",
    @ColumnInfo(defaultValue = "") val altHi: String = "",
)

/** One play-through of a mini-game inside a session. */
@Entity(
    tableName = "game_play",
    foreignKeys = [ForeignKey(PartySessionEntity::class, ["sessionId"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId"), Index("gameId"), Index("startedAt")],
)
data class GamePlayEntity(
    @PrimaryKey val playId: String,
    val sessionId: Long,
    val gameId: String,
    val startedAt: Long,
    val completedAt: Long? = null,
    val winnerIds: String = "",
)

@Entity(
    tableName = "game_round",
    foreignKeys = [
        ForeignKey(PartySessionEntity::class, ["sessionId"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(GamePlayEntity::class, ["playId"], ["playId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["playId", "roundNumber"], unique = true), Index("sessionId")],
)
data class GameRoundEntity(
    @PrimaryKey(autoGenerate = true) val roundId: Long = 0,
    val sessionId: Long,
    val playId: String,
    val gameId: String,
    val roundNumber: Int,
    val summary: String,
    val startedAt: Long,
    val completedAt: Long?,
)

@Entity(
    tableName = "player_answer",
    foreignKeys = [
        ForeignKey(GameRoundEntity::class, ["roundId"], ["roundId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PlayerEntity::class, ["playerId"], ["playerId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["roundId", "playerId"], unique = true), Index("playerId")],
)
data class PlayerAnswerEntity(
    @PrimaryKey(autoGenerate = true) val answerId: Long = 0,
    val roundId: Long,
    val playerId: Long,
    val answerValue: String,
    val points: Int,
)

@Entity(tableName = "achievement")
data class AchievementEntity(
    @PrimaryKey val achievementId: String,
    val title: String,
    val description: String,
    val icon: String,
)

@Entity(
    tableName = "user_achievement",
    foreignKeys = [ForeignKey(AchievementEntity::class, ["achievementId"], ["achievementId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["achievementId"], unique = true)],
)
data class UserAchievementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val achievementId: String,
    val unlockedAt: Long,
)

@Entity(tableName = "favorite_game", indices = [Index(value = ["gameId"], unique = true)])
data class FavoriteGameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: String,
)

data class StandingRow(
    val playerId: Long,
    val name: String,
    val avatarId: String,
    val avatarColor: String,
    val totalScore: Int,
    val gamesPlayed: Int,
    val wins: Int,
    val position: Int,
)

data class AnswerJoinRow(val playerId: Long, val gameId: String, val answerValue: String, val points: Int)

data class RoundHistoryRow(
    val roundId: Long,
    val playId: String,
    val gameId: String,
    val roundNumber: Int,
    val summary: String,
    val completedAt: Long?,
    val playerId: Long?,
    val points: Int?,
)

data class GameCount(val gameId: String, val plays: Int)

data class PlayerPoints(val playerId: Long, val points: Int)
