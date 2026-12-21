package com.chaosparty.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.rules.ContentModerator
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Validates the bundled content packs that ship in the APK. */
@RunWith(RobolectricTestRunner::class)
class ContentAssetsTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun load(file: String): List<RawPrompt> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return json.decodeFromString(ctx.assets.open("content/$file").bufferedReader().readText())
    }

    @Test fun `content volume meets the spec`() {
        assertTrue(load("most_likely.json").size >= 200)
        val td = load("truth_or_dare.json")
        assertTrue(td.size >= 300)
        assertTrue(td.count { it.type == "truth" } >= 150 && td.count { it.type == "dare" } >= 150)
        assertTrue(load("would_you_rather.json").size >= 200)
        assertTrue(load("guess_clues.json").size >= 100)
        val trivia = load("trivia.json")
        assertTrue(trivia.size >= 150)
        assertTrue(trivia.count { it.category == "india" } >= 30 && trivia.count { it.category == "tamil_nadu" } >= 25)
        assertTrue(trivia.map { it.category }.toSet().size >= 8)
    }

    @Test fun `trivia answers are short, present, not given away by the question and unique`() {
        val trivia = load("trivia.json")
        trivia.forEach { t ->
            assertTrue(t.text, t.answer.isNotBlank() && t.answer.length <= 30)
            assertFalse(t.text, t.text.lowercase().contains(t.answer.lowercase()))
            assertTrue(t.text, ContentModerator.isSafe(t.text) && ContentModerator.blockedWord(t.answer) == null)
        }
        assertEquals(trivia.size, trivia.map { it.text.lowercase() }.toSet().size)
        val rows = ContentSeeder.parse(trivia, GameId.BLUFF_TRIVIA)
        assertEquals(trivia.size, rows.size)
        assertTrue(rows.all { it.altContent.startsWith(it.altContent.split('|').first()) && it.altContent.isNotBlank() })
    }

    @Test fun `every bundled prompt passes moderation and parses`() {
        mapOf("most_likely.json" to GameId.MOST_LIKELY, "truth_or_dare.json" to GameId.TRUTH_OR_DARE,
            "would_you_rather.json" to GameId.WOULD_YOU_RATHER, "guess_clues.json" to GameId.GUESS_PERSON).forEach { (f, g) ->
            val rows = ContentSeeder.parse(load(f), g)
            assertEquals(f, load(f).size, rows.size)
            rows.forEach { r ->
                assertTrue("$f unsafe: ${r.content}", ContentModerator.isSafe(r.content))
                if (g == GameId.WOULD_YOU_RATHER) assertTrue(r.altContent.isNotBlank())
                assertTrue(r.contentRating in setOf("kids", "teen", "adult"))
            }
            assertEquals("$f has duplicates", rows.size, rows.map { it.content + "|" + it.altContent }.toSet().size)
        }
    }
}
