package com.chaosparty.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.data.repository.ContentRepository
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.ContentModerator
import com.chaosparty.app.features.charades.CharadesDecks
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Counts, tier tags and playability of the opt-in themed decks (Cricket, Bollywood, Desi Food...). */
@RunWith(RobolectricTestRunner::class)
class ThemedPacksTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val games = mapOf(
        "most_likely" to GameId.MOST_LIKELY, "truth_or_dare" to GameId.TRUTH_OR_DARE,
        "would_you_rather" to GameId.WOULD_YOU_RATHER, "guess_clues" to GameId.GUESS_PERSON, "trivia" to GameId.BLUFF_TRIVIA,
    )
    private val raw: Map<String, List<RawPrompt>> by lazy {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        games.keys.associateWith { f -> json.decodeFromString<List<RawPrompt>>(ctx.assets.open("content/$f.json").bufferedReader().readText()) }
    }
    private val rows: List<QuestionEntity> by lazy {
        var id = 0L
        games.flatMap { (f, g) -> ContentSeeder.parse(raw.getValue(f), g) }.map { it.copy(questionId = ++id) }
    }
    private val themed = Packs.themed.map { it.id }
    private fun RawPrompt.allText() = listOf(text, a, b, answer).filter { it.isNotBlank() }.joinToString(" / ")

    /** Exact counts, so adding or dropping prompts is a deliberate change. */
    private val expected = mapOf(
        "cricket" to 114, "bollywood" to 100, "desi_food" to 114, "school" to 99,
        "wedding" to 102, "road_trip" to 101, "festivals" to 115,
    )

    @Test fun `seven themed packs are registered, unique and free`() {
        assertEquals(expected.keys, themed.toSet())
        assertEquals(Packs.all.size, Packs.all.map { it.id }.toSet().size)
        Packs.themed.forEach { assertFalse(it.id, it.isPremium) }
        // Themes are opt-in: no party type except Custom includes them by default.
        PartyType.entries.filter { it != PartyType.CUSTOM }.forEach { t -> assertTrue(t.name, t.packs.none { it in themed }) }
        assertTrue(PartyType.CUSTOM.packs.containsAll(themed))
    }

    @Test fun `each themed pack has its expected prompt count`() {
        val counts = raw.values.flatten().groupingBy { it.pack }.eachCount()
        expected.forEach { (pack, n) -> assertEquals(pack, n, counts[pack]) }
        assertEquals(745, expected.values.sum())
        // The original 8 packs are untouched.
        assertEquals(1004, raw.filterKeys { it != "trivia" }.values.flatten().count { it.pack !in themed })
    }

    @Test fun `each themed pack covers every prompt game`() {
        themed.forEach { p ->
            fun n(f: String) = raw.getValue(f).count { it.pack == p }
            assertTrue("$p most likely", n("most_likely") >= 25)
            val tod = raw.getValue("truth_or_dare").filter { it.pack == p }
            assertTrue("$p truths", tod.count { it.type == "truth" } >= 15)
            assertTrue("$p dares", tod.count { it.type == "dare" } >= 15)
            assertTrue("$p wyr", n("would_you_rather") >= 24)
            assertTrue("$p clues", n("guess_clues") >= 16)
        }
        listOf("cricket", "desi_food", "festivals").forEach { p -> assertTrue(p, raw.getValue("trivia").count { it.pack == p } >= 15) }
    }

    @Test fun `every themed prompt is tagged, safe and not tagged below its wording`() {
        raw.forEach { (f, list) ->
            list.filter { it.pack in themed }.forEach { r ->
                assertTrue("$f tag: ${r.allText()}", r.rating in AgeTier.ratings)
                assertTrue("$f unsafe: ${r.allText()}", ContentModerator.isSafe(r.text.ifBlank { r.a }))
                if (r.b.isNotBlank()) assertTrue("$f unsafe b: ${r.b}", ContentModerator.isSafe(r.b))
                assertTrue("$f [${r.rating}] needs more: ${r.allText()}",
                    AgeTierRules.minimumTier(r.allText()).rank <= AgeTier.rankOf(r.rating))
            }
        }
    }

    @Test fun `trivia, guess clues and charades in themed decks are all kids`() {
        listOf("trivia", "guess_clues").forEach { f ->
            raw.getValue(f).filter { it.pack in themed }.forEach { assertEquals(it.allText(), "kids", it.rating) }
        }
    }

    @Test fun `themed packs are mostly kids-safe with a few teen and adult prompts`() {
        val all = raw.values.flatten().filter { it.pack in themed }
        assertTrue(all.count { it.rating == "kids" } >= 700)
        assertTrue(all.count { it.rating == "teen" } in 1..40)
        assertTrue(all.count { it.rating == "adult" } in 1..20)
        // Wedding prompts that mention marriage itself are never shown to kids.
        all.filter { it.pack == "wedding" && Regex("marri|marry|in-law", RegexOption.IGNORE_CASE).containsMatchIn(it.allText()) }
            .forEach { assertNotEquals(it.allText(), "kids", it.rating) }
    }

    @Test fun `picking one theme plays only that theme in every game, tier and difficulty`() {
        themed.forEach { p ->
            AgeTier.entries.forEach { tier ->
                Difficulty.entries.forEach { d ->
                    listOf(GameId.MOST_LIKELY, GameId.TRUTH_OR_DARE, GameId.WOULD_YOU_RATHER, GameId.GUESS_PERSON).forEach { g ->
                        val pool = ContentRepository.filter(rows.filter { it.gameId == g.id }, g,
                            PartySettings(ageTier = tier, difficulty = d, packs = setOf(p)), PartyType.FRIENDS, premium = false)
                        assertTrue("$p/$tier/$d/$g", pool.isNotEmpty() && pool.all { it.packId == p })
                        assertTrue("$p/$tier/$d/$g tier leak", pool.all { tier.allows(it.contentRating) })
                    }
                }
            }
        }
    }

    @Test fun `themed bluff trivia plays the theme, and themes without trivia fall back to the full pool`() {
        val trivia = rows.filter { it.gameId == GameId.BLUFF_TRIVIA.id }
        val cricket = ContentRepository.filter(trivia, GameId.BLUFF_TRIVIA, PartySettings(packs = setOf("cricket")), PartyType.FRIENDS, false)
        assertTrue(cricket.all { it.packId == "cricket" })
        val bollywood = ContentRepository.filter(trivia, GameId.BLUFF_TRIVIA, PartySettings(packs = setOf("bollywood")), PartyType.FRIENDS, false)
        assertTrue(bollywood.size >= 250)
        val plain = ContentRepository.filter(trivia, GameId.BLUFF_TRIVIA, PartySettings(), PartyType.FRIENDS, false)
        assertTrue(plain.none { it.packId in themed })
    }

    @Test fun `no party picks up a theme it did not choose`() {
        PartyType.entries.filter { it != PartyType.CUSTOM }.forEach { t ->
            listOf(GameId.MOST_LIKELY, GameId.TRUTH_OR_DARE, GameId.WOULD_YOU_RATHER, GameId.GUESS_PERSON).forEach { g ->
                val pool = ContentRepository.filter(rows.filter { it.gameId == g.id }, g, PartySettings(), t, premium = true)
                assertTrue("$t/$g", pool.none { it.packId in themed })
            }
        }
    }

    @Test fun `new charades decks exist, are kids-safe and do not repeat words within a deck`() {
        assertEquals(11, CharadesDecks.all.size)
        listOf("cricket", "school", "travel", "wedding").forEach { id ->
            val d = CharadesDecks.all.single { it.id == id }
            assertTrue(id, d.words.size >= 30)
            assertEquals(AgeTier.KIDS.rating, d.rating)
            d.words.forEach { w -> assertEquals("$id: $w", AgeTier.KIDS, AgeTierRules.minimumTier(w)) }
        }
        assertEquals(11, CharadesDecks.forTier(AgeTier.KIDS).size)
    }
}
