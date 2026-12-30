package com.chaosparty.app.data.repository

import com.chaosparty.app.data.content.PromptI18n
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
    suspend fun promptsFor(game: GameId, party: PartySettings, type: PartyType, premium: Boolean, language: String = "en"): List<Prompt> {
        val all = db.questions().forGame(game.id)
        return preferLanguage(filter(all, game, party, type, premium), game, language).map { it.toPrompt(language) }
    }

    fun observeCustom(): Flow<List<Question>> = db.questions().observeCustom().map { l -> l.map { it.toDomain() } }

    /** Custom prompts are tagged with the tier they were written under, so they never show below it. */
    suspend fun addCustom(game: GameId, text: String, alt: String?, type: String, premium: Boolean, tier: AgeTier = AgeTier.DEFAULT): AddResult {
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
                altContent = alt?.trim().orEmpty(), difficulty = "medium", contentRating = tier.rating,
                isPremium = false, isCustom = true,
            )
        )
        return AddResult.Added
    }

    suspend fun deleteCustom(id: Long) = db.questions().deleteCustom(id)

    suspend fun counts(): Map<String, Int> = db.questions().countsByGame().associate { it.gameId to it.plays }

    /** Same challenge for everyone on a given day; works offline. */
    suspend fun dailyChallenge(date: LocalDate = LocalDate.now(), language: String = "en"): DailyChallenge? {
        val seed = date.toEpochDay()
        val random = Random(seed)
        val useDare = random.nextBoolean()
        val pool = if (useDare) db.questions().forGame(GameId.TRUTH_OR_DARE.id).filter { it.type == "dare" }
        else db.questions().forGame(GameId.MOST_LIKELY.id)
        val safe = pool.filter { !it.isCustom && !it.isPremium && AgeTier.KIDS.allows(it.contentRating) }.sortedBy { it.questionId }
        if (safe.isEmpty()) return null
        val q = safe[random.nextInt(safe.size)]
        return DailyChallenge(date, if (useDare) "Today's Dare" else "Today's Question", q.toPrompt(language).text,
            if (useDare) GameId.TRUTH_OR_DARE else GameId.MOST_LIKELY)
    }

    /** One free truth or dare for Spin the Bottle, within the age tier. */
    suspend fun randomTruthOrDare(type: String, tier: AgeTier = AgeTier.DEFAULT, language: String = "en", random: Random = Random.Default): String? {
        val pool = db.questions().forGame(GameId.TRUTH_OR_DARE.id)
            .filter { it.type == type && !it.isPremium && tier.allows(it.contentRating) }
        val translated = pool.filter { it.hasTranslation(language) }
        val pick = translated.ifEmpty { pool }
        return pick.takeIf { it.isNotEmpty() }?.let { it[random.nextInt(it.size)].toPrompt(language).text }
    }

    companion object {
        const val FREE_CUSTOM_LIMIT = 10
        private const val MIN_POOL = 15

        fun filter(all: List<QuestionEntity>, game: GameId, party: PartySettings, type: PartyType, premium: Boolean): List<QuestionEntity> {
            val tier = party.ageTier
            // Picked themed decks replace the party type's packs (and the general trivia pool) while they have enough content.
            val packs = party.packs.ifEmpty { type.packs + "trivia" } + "custom"
            // The age tier is a hard filter: no relaxation step below ever widens it.
            val allowed = all.filter { it.isActive && tier.allows(it.contentRating) }
            val base = allowed.filter { q -> (premium || !q.isPremium) && q.category !in party.disabledCategories }
            val diff = when (party.difficulty) {
                Difficulty.EASY -> setOf("easy", "medium")
                Difficulty.MEDIUM -> setOf("easy", "medium", "hard")
                Difficulty.HARD -> setOf("medium", "hard")
            }
            fun enough(l: List<QuestionEntity>) = enough(l, game)
            val strict = base.filter { it.packId in packs && (it.isCustom || it.difficulty in diff) }
            if (enough(strict)) return strict
            val noPack = base.filter { it.isCustom || it.difficulty in diff }
            if (enough(noPack)) return noPack
            if (enough(base)) return base
            // Last resort: everything free in this tier, ignoring disabled categories.
            return allowed.filter { premium || !it.isPremium }
        }

        fun enough(l: List<QuestionEntity>, game: GameId) = if (game == GameId.TRUTH_OR_DARE)
            l.count { it.type == "truth" } >= 5 && l.count { it.type == "dare" } >= 5 else l.size >= MIN_POOL

        /**
         * In a non-English language, play only translated prompts when there are enough of them
         * (every bundled prompt is translated; custom questions stay as written);
         * otherwise mix in English so the game can still start.
         */
        fun preferLanguage(l: List<QuestionEntity>, game: GameId, language: String): List<QuestionEntity> {
            if (language == "en") return l
            val translated = l.filter { it.hasTranslation(language) }
            return if (enough(translated, game)) translated else l
        }
    }
}

fun QuestionEntity.hasTranslation(language: String) = when {
    language == "en" -> true
    PromptI18n.translate(this, language) != null -> true
    // Legacy v2 columns (only Tamil and Hindi existed then).
    language == "ta" -> contentTa.isNotBlank()
    language == "hi" -> contentHi.isNotBlank()
    else -> false
}

/** Prompt text in [language] when translated, English otherwise. Custom questions are shown as written. */
fun QuestionEntity.toPrompt(language: String = "en"): Prompt {
    val tr = if (language == "en") null else PromptI18n.translate(this, language)
    val (text, alt) = when {
        tr != null -> tr.text to tr.alt.ifBlank { altContent }
        language == "ta" && contentTa.isNotBlank() -> contentTa to altTa.ifBlank { altContent }
        language == "hi" && contentHi.isNotBlank() -> contentHi to altHi.ifBlank { altContent }
        else -> content to altContent
    }
    return Prompt(questionId, text, alt.ifBlank { null }, category, type, difficulty)
}
fun QuestionEntity.toDomain() = Question(questionId, gameId, packId, category, content, altContent.ifBlank { null }, difficulty, contentRating, isPremium, isCustom)
