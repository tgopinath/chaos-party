package com.chaosparty.app.data.repository

import com.chaosparty.app.data.db.ChaosDatabase
import com.chaosparty.app.data.db.UserAchievementEntity
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.domain.rules.AchievementDef
import com.chaosparty.app.domain.rules.Achievements
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AchievementRepository @Inject constructor(
    private val db: ChaosDatabase,
    private val settings: SettingsRepository,
) {
    private val _unlocked = MutableSharedFlow<AchievementDef>(extraBufferCapacity = 10)
    /** Fires once per newly unlocked achievement, for the animated toast. */
    val unlockEvents: SharedFlow<AchievementDef> = _unlocked
    private val mutex = Mutex()

    fun observeUnlocked(): Flow<Map<String, Long>> = db.achievements().observeUnlocked().map { l -> l.associate { it.achievementId to it.unlockedAt } }

    suspend fun check(now: Long = System.currentTimeMillis()) = mutex.withLock {
        val stats = settings.currentStats()
        val have = db.achievements().unlockedIds().toSet()
        Achievements.newlyUnlocked(stats, have).forEach { def ->
            if (db.achievements().unlock(UserAchievementEntity(achievementId = def.id, unlockedAt = now)) != -1L) _unlocked.tryEmit(def)
        }
    }

    suspend fun reset() = db.achievements().clear()
}
