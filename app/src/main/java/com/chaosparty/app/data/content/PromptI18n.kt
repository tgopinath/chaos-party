package com.chaosparty.app.data.content

import android.content.Context
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.domain.model.GameId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/** A translated prompt: its text and, for Would You Rather option B / Bluff Trivia accepted answers, the alt field. */
data class PromptText(val text: String, val alt: String = "")

/** A translated Tilt Charades deck: same word count and order as the English deck. */
data class DeckText(val name: String, val words: List<String>)

/**
 * Translations of the bundled prompt packs and charades decks.
 *
 * NOTE: every non-English translation in assets/content/i18n/<lang>/ is MACHINE-WRITTEN and still needs review by a
 * native speaker. Items are matched to the English pack entries by their "id". Shapes:
 *  - most_likely, truth_or_dare, guess_clues: {"id": "text"}
 *  - would_you_rather: {"id": {"a": "...", "b": "..."}}
 *  - trivia: {"id": {"text": "...", "answer": "...", "alts": ["..."]}}
 *  - charades: {"deckId": {"name": "...", "words": ["..."]}}
 *
 * Tables load lazily, one language at a time, the first time that language is asked for.
 */
object PromptI18n {
    /** Pack files and the game each belongs to. */
    val files = listOf(
        "most_likely" to GameId.MOST_LIKELY,
        "truth_or_dare" to GameId.TRUTH_OR_DARE,
        "would_you_rather" to GameId.WOULD_YOU_RATHER,
        "guess_clues" to GameId.GUESS_PERSON,
        "trivia" to GameId.BLUFF_TRIVIA,
    )

    data class Table(val prompts: Map<Key, PromptText>, val decks: Map<String, DeckText>)
    data class Key(val gameId: String, val content: String, val alt: String)

    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var reader: ((String) -> String?)? = null
    private val tables = ConcurrentHashMap<String, Table>()
    @Volatile private var english: Map<String, List<RawPrompt>>? = null

    /** Called once from Application.onCreate (cheap: nothing is read until a language is used). */
    fun init(context: Context) {
        val app = context.applicationContext
        install { path -> runCatching { app.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() }
    }

    /** Sets where files are read from (asset path → text, null when missing). Tests point this at src/main/assets. */
    fun install(read: (String) -> String?) {
        reader = read
        tables.clear()
        english = null
    }

    fun table(language: String): Table? {
        if (language == "en") return null
        val read = reader ?: return null
        return tables.getOrPut(language) { build(language, englishPacks(read), read) }
    }

    fun translate(q: QuestionEntity, language: String): PromptText? =
        if (q.isCustom) null else table(language)?.prompts?.get(Key(q.gameId, q.content, q.altContent))

    fun deck(id: String, language: String): DeckText? = table(language)?.decks?.get(id)

    private fun englishPacks(read: (String) -> String?): Map<String, List<RawPrompt>> = english ?: files.associate { (f, _) ->
        f to (read("content/$f.json")?.let { json.decodeFromString<List<RawPrompt>>(it) } ?: emptyList())
    }.also { english = it }

    /** Pure builder (unit-tested): joins a language's files to the English entries by id. */
    fun build(language: String, english: Map<String, List<RawPrompt>>, read: (String) -> String?): Table {
        val prompts = HashMap<Key, PromptText>()
        files.forEach { (f, game) ->
            val src = english[f].orEmpty()
            val tr = read("content/i18n/$language/$f.json")?.let { json.parseToJsonElement(it).jsonObject } ?: return@forEach
            val rows = ContentSeeder.parse(src, game)
            // parse() drops blank items, so match rows back to their source by position among the kept items.
            val kept = src.filter { r -> (if (game == GameId.WOULD_YOU_RATHER) r.a else r.text).isNotBlank() && (game != GameId.BLUFF_TRIVIA || r.answer.isNotBlank()) }
            kept.zip(rows).forEach { (raw, row) ->
                val t = tr[raw.id] ?: return@forEach
                val text = when (game) {
                    GameId.WOULD_YOU_RATHER -> t.field("a")?.let { a -> PromptText(a, t.field("b").orEmpty()) }
                    GameId.BLUFF_TRIVIA -> t.field("text")?.let { q ->
                        val answer = t.field("answer").orEmpty()
                        val alts = (t as? JsonObject)?.get("alts")?.let { it as? JsonArray }?.map { it.jsonPrimitive.content }.orEmpty()
                        // The translated answer comes first (it is shown); the English answers stay accepted so nobody can
                        // "bluff" with the real answer typed in English.
                        val all = (listOf(answer) + alts + row.altContent.split('|')).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                        if (answer.isBlank()) null else PromptText(q, all.joinToString("|"))
                    }
                    else -> (t as? JsonPrimitive)?.content?.let { PromptText(it) }
                }
                if (text != null && text.text.isNotBlank()) prompts[Key(row.gameId, row.content, row.altContent)] = text
            }
        }
        val decks = read("content/i18n/$language/charades.json")?.let { json.parseToJsonElement(it).jsonObject }?.mapNotNull { (id, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null
            val name = o.field("name") ?: return@mapNotNull null
            id to DeckText(name, o["words"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty())
        }?.toMap().orEmpty()
        return Table(prompts, decks)
    }

    private fun JsonElement.field(name: String): String? =
        ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
}
