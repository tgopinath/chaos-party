package com.chaosparty.app.online.room

import android.content.Context
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.domain.engine.games.BluffRules
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.PartyType
import com.chaosparty.app.domain.model.Packs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** A prompt as one phone shows it. Would You Rather: [text] = A, [alt] = B. Bluff Trivia: [alt] = the shown answer. */
data class LocalPrompt(
    val id: String,
    val text: String,
    val alt: String = "",
    val type: String = "",
    val rating: String = "kids",
    /** Bluff Trivia: every accepted answer key in this language and in English. */
    val accepted: Set<String> = emptySet(),
)

/**
 * Bundled prompts by stable id. The room stores only ids, so every player sees the same prompt in their own language
 * (assets/content/i18n/<lang>/), falling back to English for a missing translation. Custom questions are never used
 * online: they have no id and no translations.
 */
class OnlinePrompts(private val read: (String) -> String?) {
    private val json = Json { ignoreUnknownKeys = true }
    private val english = ConcurrentHashMap<String, Map<String, RawPrompt>>()
    private val translations = ConcurrentHashMap<String, JsonObject>()

    private fun file(game: OnlineGame) = when (game) {
        OnlineGame.MOST_LIKELY -> "most_likely"
        OnlineGame.WOULD_YOU_RATHER -> "would_you_rather"
        OnlineGame.BLUFF_TRIVIA -> "trivia"
        OnlineGame.TRUTH_OR_DARE -> "truth_or_dare"
    }

    fun all(game: OnlineGame): Map<String, RawPrompt> = english.getOrPut(file(game)) {
        read("content/${file(game)}.json")?.let { json.decodeFromString<List<RawPrompt>>(it) }.orEmpty()
            .filter { it.id.isNotBlank() }.associateBy { it.id }
    }

    private fun table(game: OnlineGame, lang: String): JsonObject? = if (lang == "en") null else
        translations.getOrPut("$lang/${file(game)}") {
            read("content/i18n/$lang/${file(game)}.json")?.let { json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
        }

    /** The prompt in [lang], or null for an unknown id. */
    fun get(game: OnlineGame, id: String, lang: String): LocalPrompt? {
        val en = all(game)[id] ?: return null
        val t = table(game, lang)?.get(id)
        fun field(k: String) = ((t as? JsonObject)?.get(k) as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
        return when (game) {
            OnlineGame.WOULD_YOU_RATHER -> LocalPrompt(id, field("a") ?: en.a, field("b") ?: en.b, rating = en.rating)
            OnlineGame.BLUFF_TRIVIA -> {
                val answer = field("answer") ?: en.answer
                val alts = ((t as? JsonObject)?.get("alts") as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
                val accepted = (listOf(answer, en.answer) + alts + en.alts).map(BluffRules::key).filter { it.isNotEmpty() }.toSet()
                LocalPrompt(id, field("text") ?: en.text, answer, rating = en.rating, accepted = accepted)
            }
            else -> LocalPrompt(id, (t as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: en.text, type = en.type, rating = en.rating)
        }
    }

    /**
     * Host side: a fresh prompt id for [game] within the room's age tier and packs. The tier is a hard filter; the packs
     * and premium filters relax (never the tier) when too little is left. [type] picks truths or dares.
     */
    fun pick(game: OnlineGame, tier: AgeTier, packs: Set<String>, premium: Boolean, used: Collection<String>, random: Random, type: String? = null): String? {
        val inTier = all(game).values.filter { tier.allows(it.rating) && (type == null || it.type == type) }
        val free = inTier.filter { premium || Packs.byId(it.pack)?.isPremium != true }
        val wanted = if (game == OnlineGame.BLUFF_TRIVIA) packs + "trivia" else packs
        val steps = listOf(free.filter { it.pack in wanted && it.id !in used }, free.filter { it.id !in used }, free, inTier)
        val pool = steps.firstOrNull { it.isNotEmpty() } ?: return null
        return pool[random.nextInt(pool.size)].id
    }

    /** Is [id] allowed for a room with this tier? Phones re-check, so a prompt above the room's tier is never shown. */
    fun allowed(game: OnlineGame, id: String, tier: AgeTier) = all(game)[id]?.let { tier.allows(it.rating) } == true

    companion object {
        fun assets(context: Context): OnlinePrompts {
            val app = context.applicationContext
            return OnlinePrompts { p -> runCatching { app.assets.open(p).bufferedReader().use { it.readText() } }.getOrNull() }
        }

        /** Packs for a room: the party type's packs, or the picked themed decks. */
        fun packsFor(type: PartyType, themed: Set<String> = emptySet()): Set<String> = themed.ifEmpty { type.packs }
    }
}
