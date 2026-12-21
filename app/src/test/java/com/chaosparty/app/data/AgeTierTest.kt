package com.chaosparty.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.data.repository.ContentRepository
import com.chaosparty.app.data.repository.toPrompt
import com.chaosparty.app.domain.model.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Enforces Kids / Teens / Adults tagging of the bundled packs and the tier filter. */
@RunWith(RobolectricTestRunner::class)
class AgeTierTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val files = listOf("most_likely", "truth_or_dare", "would_you_rather", "guess_clues", "trivia")
    private fun load(file: String): List<RawPrompt> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return json.decodeFromString(ctx.assets.open("content/$file.json").bufferedReader().readText())
    }
    private fun RawPrompt.allText() = listOf(text, a, b, answer).filter { it.isNotBlank() }.joinToString(" / ")

    @Test fun `every bundled prompt carries an explicit kids, teen or adult tag`() {
        files.forEach { f ->
            load(f).forEach { r -> assertTrue("$f: '${r.rating}' on ${r.allText()}", r.rating in AgeTier.ratings) }
        }
    }

    @Test fun `no prompt is tagged below the tier its wording needs`() {
        val bad = files.flatMap { f ->
            load(f).filter { r -> AgeTierRules.minimumTier(r.allText()).rank > AgeTier.rankOf(r.rating) }
                .map { "$f [${it.rating}, needs ${AgeTierRules.minimumTier(it.allText())}]: ${it.allText()}" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun `couples pack is never shown to kids`() {
        files.forEach { f -> load(f).filter { it.pack == "couples" }.forEach { assertNotEquals(it.allText(), "kids", it.rating) } }
    }

    @Test fun `every tier has enough content to play each prompt game`() {
        val kids = load("most_likely").count { it.rating == "kids" }
        assertTrue(kids >= 100)
        assertTrue(load("truth_or_dare").count { it.rating == "adult" } >= 10)
        assertTrue(load("trivia").count { it.rating == "kids" } >= 150)
    }

    private fun q(id: Long, rating: String, pack: String = "funny", premium: Boolean = false, type: String = "") = QuestionEntity(
        questionId = id, gameId = "truth_or_dare", packId = pack, category = "funny", type = type, content = "Q$id",
        difficulty = "medium", contentRating = rating, isPremium = premium,
    )

    @Test fun `tier filter never lets an older tier through, even when relaxing filters`() {
        // Tiny kids pool, big teen/adult pools: every relaxation step must still respect the tier.
        val all = (1L..3).map { q(it, "kids") } + (4L..40).map { q(it, "teen") } + (41L..80).map { q(it, "adult") }
        GameId.entries.filter { it != GameId.FASTEST_FINGER }.forEach { game ->
            PartyType.entries.forEach { type ->
                val kids = ContentRepository.filter(all, game, PartySettings(ageTier = AgeTier.KIDS), type, premium = true)
                assertTrue("$game/$type kids", kids.all { it.contentRating == "kids" })
                val teens = ContentRepository.filter(all, game, PartySettings(ageTier = AgeTier.TEENS), type, premium = true)
                assertTrue("$game/$type teens", teens.none { it.contentRating == "adult" })
            }
        }
        val adults = ContentRepository.filter(all, GameId.MOST_LIKELY, PartySettings(ageTier = AgeTier.ADULTS), PartyType.CUSTOM, true)
        assertEquals(80, adults.size)
    }

    @Test fun `unknown ratings count as adult and the v1 everyone tag counts as kids`() {
        assertFalse(AgeTier.TEENS.allows("spicy"))
        assertTrue(AgeTier.ADULTS.allows("spicy"))
        assertTrue(AgeTier.KIDS.allows("everyone"))
        assertFalse(AgeTier.KIDS.allows("teen"))
        assertEquals(AgeTier.KIDS, PartySettings().ageTier)
        assertEquals(AgeTier.KIDS, AgeTier.fromName("nonsense"))
    }

    @Test fun `kids is the default for a party restored from v1 settings json`() {
        val old = """{"rounds":4,"allowTeenContent":true}"""
        val s = com.chaosparty.app.domain.engine.EngineJson.decodeFromString(PartySettings.serializer(), old)
        assertEquals(AgeTier.KIDS, s.ageTier)
        assertEquals(4, s.rounds)
    }

    @Test fun `translated prompts are preferred when there are enough, English fills in otherwise`() {
        val translated = (1L..20).map { q(it, "kids", type = if (it % 2 == 0L) "dare" else "truth").copy(contentTa = "தமிழ் $it") }
        val english = (21L..40).map { q(it, "kids", type = if (it % 2 == 0L) "dare" else "truth") }
        val ta = ContentRepository.preferLanguage(translated + english, GameId.TRUTH_OR_DARE, "ta")
        assertEquals(translated, ta)
        assertEquals("தமிழ் 1", ta.first().toPrompt("ta").text)
        val hi = ContentRepository.preferLanguage(translated + english, GameId.TRUTH_OR_DARE, "hi")
        assertEquals(40, hi.size) // no Hindi here: English keeps the game playable
        assertEquals("Q21", english.first().toPrompt("hi").text)
    }

    @Test fun `core packs are fully translated into Tamil and Hindi`() {
        listOf("most_likely", "truth_or_dare", "would_you_rather").forEach { f ->
            load(f).filter { it.pack in setOf("friendship", "funny") && it.rating != "adult" }.forEach { r ->
                assertTrue("$f ta: ${r.allText()}", r.ta.isNotBlank() && r.ta.any { it in '஀'..'௿' })
                assertTrue("$f hi: ${r.allText()}", r.hi.isNotBlank() && r.hi.any { it in 'ऀ'..'ॿ' })
                if (f == "would_you_rather") assertTrue(r.ta_b.isNotBlank() && r.hi_b.isNotBlank())
            }
        }
    }
}
