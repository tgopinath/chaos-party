package com.chaosparty.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlayerEntity::class, PartySessionEntity::class, SessionPlayerEntity::class, GameEntity::class,
        QuestionEntity::class, GamePlayEntity::class, GameRoundEntity::class, PlayerAnswerEntity::class,
        AchievementEntity::class, UserAchievementEntity::class, FavoriteGameEntity::class,
    ],
    version = 2,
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
        /** v2: Tamil/Hindi prompt text and Kids/Teens/Adults tiers ("everyone" becomes "kids"). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("contentTa", "altTa", "contentHi", "altHi").forEach {
                    db.execSQL("ALTER TABLE question ADD COLUMN $it TEXT NOT NULL DEFAULT ''")
                }
                db.execSQL("UPDATE question SET contentRating = 'kids' WHERE contentRating = 'everyone'")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
    }
}
