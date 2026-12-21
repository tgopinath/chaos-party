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
    /** "kids", "teen" or "adult" — see AgeTier. */
    val rating: String = "kids",
    /** Bluff Trivia: the true answer and other accepted spellings. */
    val answer: String = "",
    val alts: List<String> = emptyList(),
    /** Translations (Tamil, Hindi). Would-you-rather option B uses the _b fields. */
    val ta: String = "",
    val hi: String = "",
    val ta_b: String = "",
    val hi_b: String = "",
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
            addAll(load("trivia.json", GameId.BLUFF_TRIVIA))
        }
        db.withTransaction {
            // Existing built-in rows get the current tags and translations; rows dropped from the packs are retired.
            val fresh = rows.associateBy { it.key }
            val existing = db.questions().builtIn()
            db.questions().updateAll(existing.map { old ->
                fresh[old.key]?.copy(questionId = old.questionId, isActive = true) ?: old.copy(isActive = false)
            })
            val known = existing.map { it.key }.toSet()
            db.questions().insertAll(rows.filter { it.key !in known })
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
        const val SEED_VERSION = 2

        private val QuestionEntity.key get() = Triple(gameId, content, altContent)

        fun parse(raw: List<RawPrompt>, game: GameId): List<QuestionEntity> = raw.mapNotNull { r ->
            val content = if (game == GameId.WOULD_YOU_RATHER) r.a else r.text
            if (content.isBlank()) return@mapNotNull null
            val alt = if (game == GameId.BLUFF_TRIVIA) (listOf(r.answer) + r.alts).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("|")
            else r.b.trim()
            if (game == GameId.BLUFF_TRIVIA && r.answer.isBlank()) return@mapNotNull null
            QuestionEntity(
                gameId = game.id, packId = r.pack, category = r.category, type = r.type,
                content = content.trim(), altContent = alt, difficulty = r.difficulty,
                contentRating = r.rating, isPremium = Packs.byId(r.pack)?.isPremium == true,
                contentTa = r.ta.trim(), altTa = r.ta_b.trim(), contentHi = r.hi.trim(), altHi = r.hi_b.trim(),
            )
        }
    }
}
