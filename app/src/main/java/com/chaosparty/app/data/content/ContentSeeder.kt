package com.chaosparty.app.data.content

import android.content.Context
import com.chaosparty.app.data.db.AchievementEntity
import com.chaosparty.app.data.db.ChaosDatabase
import com.chaosparty.app.data.db.GameEntity
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.domain.model.GameCatalog
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.Packs
import com.chaosparty.app.domain.rules.Achievements
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import androidx.room.withTransaction

@Serializable
data class RawPrompt(
    val pack: String,
    val category: String,
    val text: String = "",
    val a: String = "",
    val b: String = "",
    val type: String = "",
    val difficulty: String = "medium",
    val rating: String = "everyone",
)

/** Loads the bundled question packs from assets into Room. Idempotent and versioned. */
@Singleton
class ContentSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: ChaosDatabase,
    private val settings: SettingsRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun seedIfNeeded() = withContext(Dispatchers.IO) {
        if (settings.seededVersion() >= SEED_VERSION && db.questions().builtInCount() > 0) return@withContext
        val rows = buildList {
            addAll(load("most_likely.json", GameId.MOST_LIKELY))
            addAll(load("truth_or_dare.json", GameId.TRUTH_OR_DARE))
            addAll(load("would_you_rather.json", GameId.WOULD_YOU_RATHER))
            addAll(load("guess_clues.json", GameId.GUESS_PERSON))
        }
        db.withTransaction {
            db.questions().insertAll(rows)
            db.games().upsert(GameCatalog.all.map {
                GameEntity(it.id.id, it.name, it.description, it.type.name, it.minPlayers, it.maxPlayers, it.durationMinutes, it.isPremium)
            })
            db.achievements().upsertDefinitions(Achievements.all.map { AchievementEntity(it.id, it.title, it.description, it.icon) })
        }
        settings.setSeededVersion(SEED_VERSION)
    }

    private fun load(file: String, game: GameId): List<QuestionEntity> {
        val text = context.assets.open("content/$file").bufferedReader().use { it.readText() }
        val raw = json.decodeFromString<List<RawPrompt>>(text)
        return parse(raw, game)
    }

    companion object {
        const val SEED_VERSION = 1

        fun parse(raw: List<RawPrompt>, game: GameId): List<QuestionEntity> = raw.mapNotNull { r ->
            val content = if (game == GameId.WOULD_YOU_RATHER) r.a else r.text
            if (content.isBlank()) return@mapNotNull null
            QuestionEntity(
                gameId = game.id, packId = r.pack, category = r.category, type = r.type,
                content = content.trim(), altContent = r.b.trim(), difficulty = r.difficulty,
                contentRating = r.rating, isPremium = Packs.byId(r.pack)?.isPremium == true,
            )
        }
    }
}
