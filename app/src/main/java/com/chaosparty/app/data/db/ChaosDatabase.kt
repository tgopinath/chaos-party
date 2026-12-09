package com.chaosparty.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        PlayerEntity::class, PartySessionEntity::class, SessionPlayerEntity::class, GameEntity::class,
        QuestionEntity::class, GamePlayEntity::class, GameRoundEntity::class, PlayerAnswerEntity::class,
        AchievementEntity::class, UserAchievementEntity::class, FavoriteGameEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ChaosDatabase : RoomDatabase() {
    abstract fun players(): PlayerDao
    abstract fun sessions(): SessionDao
    abstract fun plays(): PlayDao
    abstract fun questions(): QuestionDao
    abstract fun achievements(): AchievementDao
    abstract fun games(): GameDao
    abstract fun maintenance(): MaintenanceDao

    companion object {
        const val NAME = "chaos_party.db"

        /**
         * Schema history lives in app/schemas (exportSchema = true). When the schema changes:
         * bump [version], add a Migration(old, new) here and list it in ALL_MIGRATIONS.
         * Destructive fallback is never used, so players never lose parties or stats.
         */
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()
    }
}
