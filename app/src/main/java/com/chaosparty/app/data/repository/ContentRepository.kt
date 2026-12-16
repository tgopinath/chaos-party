package com.chaosparty.app.data.repository

import com.chaosparty.app.data.db.ChaosDatabase
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.domain.engine.Prompt
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.ContentModerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

sealed interface AddResult {
    data object Added : AddResult
    data class Rejected(val reason: String) : AddResult
    data object LimitReached : AddResult
}

data class DailyChallenge(val date: LocalDate, val title: String, val text: String, val gameId: GameId)

@Singleton
class ContentRepository @Inject constructor(private val db: ChaosDatabase) {

    /**
     * Prompts for a game, filtered by party packs, content rating, categories, difficulty and entitlement.
     * Filters relax step by step so there is always enough content to play.
     */
    suspend fun promptsFor(game: GameId, party: PartySettings, type: PartyType, premium: Boolean): List<Prompt> {
        val all = db.questions().forGame(game.id)
        return filter(all, game, party, type, premium).map { it.toPrompt() }
    }

    fun observeCustom(): Flow<List<Question>> = db.questions().observeCustom().map { l -> l.map { it.toDomain() } }

    suspend fun addCustom(game: GameId, text: String, alt: String?, type: String, premium: Boolean): AddResult {
        ContentModerator.check(text).let { if (it is ContentModerator.Result.Rejected) return AddResult.Rejected(it.reason) }
        if (alt != null) ContentModerator.check(alt).let { if (it is ContentModerator.Result.Rejected) return AddResult.Rejected(it.reason) }
        if (!premium && db.questions().customCount() >= FREE_CUSTOM_LIMIT) return AddResult.LimitReached
        val cleaned = when (game) {
            GameId.MOST_LIKELY -> text.trim().let { if (it.endsWith("?")) it else "$it?" }
            else -> text.trim()
        }
        db.questions().insert(
            QuestionEntity(
                gameId = game.id, packId = "custom", category = "custom", type = type, content = cleaned,
                altContent = alt?.trim().orEmpty(), difficulty = "medium", contentRating = "everyone",
                isPremium = false, isCustom = true,
            )
        )
        return AddResult.Added
    }

    suspend fun deleteCustom(id: Long) = db.questions().deleteCustom(id)

    suspend fun counts(): Map<String, Int> = db.questions().countsByGame().associate { it.gameId to it.plays }

    /** Same challenge for everyone on a given day; works offline. */
    suspend fun dailyChallenge(date: LocalDate = LocalDate.now()): DailyChallenge? {
        val seed = date.toEpochDay()
        val random = Random(seed)
        val useDare = random.nextBoolean()
        val pool = if (useDare) db.questions().forGame(GameId.TRUTH_OR_DARE.id).filter { it.type == "dare" }
        else db.questions().forGame(GameId.MOST_LIKELY.id)
        val safe = pool.filter { !it.isCustom && !it.isPremium && it.contentRating == "everyone" }.sortedBy { it.questionId }
        if (safe.isEmpty()) return null
        val q = safe[random.nextInt(safe.size)]
        return DailyChallenge(date, if (useDare) "Today's Dare" else "Today's Question", q.content,
            if (useDare) GameId.TRUTH_OR_DARE else GameId.MOST_LIKELY)
    }

    /** One family-safe, free truth or dare for Spin the Bottle. */
    suspend fun randomTruthOrDare(type: String, random: Random = Random.Default): String? =
        db.questions().forGame(GameId.TRUTH_OR_DARE.id)
            .filter { it.type == type && !it.isPremium && it.contentRating == "everyone" }
            .takeIf { it.isNotEmpty() }?.let { it[random.nextInt(it.size)].content }

    companion object {
        const val FREE_CUSTOM_LIMIT = 10
        private const val MIN_POOL = 15

        fun filter(all: List<QuestionEntity>, game: GameId, party: PartySettings, type: PartyType, premium: Boolean): List<QuestionEntity> {
            val packs = (party.packs.ifEmpty { type.packs }) + "custom"
            val base = all.filter { q ->
                q.isActive && (premium || !q.isPremium) &&
                    (party.allowTeenContent || q.contentRating == "everyone") &&
                    q.category !in party.disabledCategories
            }
            val diff = when (party.difficulty) {
                Difficulty.EASY -> setOf("easy", "medium")
                Difficulty.MEDIUM -> setOf("easy", "medium", "hard")
                Difficulty.HARD -> setOf("medium", "hard")
            }
            fun enough(l: List<QuestionEntity>) = if (game == GameId.TRUTH_OR_DARE)
                l.count { it.type == "truth" } >= 5 && l.count { it.type == "dare" } >= 5 else l.size >= MIN_POOL
            val strict = base.filter { it.packId in packs && (it.isCustom || it.difficulty in diff) }
            if (enough(strict)) return strict
            val noPack = base.filter { it.isCustom || it.difficulty in diff }
            if (enough(noPack)) return noPack
            if (enough(base)) return base
            // Last resort: everything safe and free, ignoring disabled categories.
            return all.filter { it.isActive && (premium || !it.isPremium) && it.contentRating == "everyone" }
        }
    }
}

fun QuestionEntity.toPrompt() = Prompt(questionId, content, altContent.ifBlank { null }, category, type, difficulty)
fun QuestionEntity.toDomain() = Question(questionId, gameId, packId, category, content, altContent.ifBlank { null }, difficulty, contentRating, isPremium, isCustom)
