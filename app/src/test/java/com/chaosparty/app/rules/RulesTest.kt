package com.chaosparty.app.rules

import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.data.db.QuestionEntity
import com.chaosparty.app.data.repository.ContentRepository
import com.chaosparty.app.data.repository.PartyLauncher
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.*
import com.chaosparty.app.features.games.LibraryFilter
import com.chaosparty.app.features.games.LibraryFiltering
import com.chaosparty.app.features.wheel.WheelMath
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PlayerRulesTest {
    @Test fun `empty, whitespace, too long and duplicate names are flagged`() {
        val errors = PlayerRules.validate(listOf("Alex", "  ", "alex", "A".repeat(17), "Sam"))
        assertEquals(setOf(1, 2, 3), errors.keys)
    }
    @Test fun `names are trimmed and collapsed`() = assertEquals("Mary Jane", PlayerRules.clean("  Mary   Jane "))
    @Test fun `twenty players is the cap`() { assertTrue(PlayerRules.canAddMore(19)); assertFalse(PlayerRules.canAddMore(20)) }
    @Test fun `random name avoids used names`() {
        repeat(50) { assertEquals("B", PlayerRules.randomName(listOf("a", "c"), listOf("A", "B", "C"), Random(it))) }
        assertEquals("Player 3", PlayerRules.randomName(listOf("a", "b"), listOf("A", "B")))
    }
}

class AchievementsTest {
    @Test fun `achievements unlock at thresholds and only once`() {
        val stats = Stats(totalParties = 5, totalWins = 1, bestReactionMs = 240, marathonsCompleted = 1)
        val ids = Achievements.newlyUnlocked(stats, emptySet()).map { it.id }.toSet()
        assertEquals(setOf("first_party", "first_victory", "chaos_starter", "speed_demon", "ultimate_champion"), ids)
        assertTrue(Achievements.newlyUnlocked(stats, ids).isEmpty())
    }
    @Test fun `speed demon needs under 250ms`() {
        assertFalse(Achievements.byId("speed_demon")!!.isUnlocked(Stats(bestReactionMs = 250)))
        assertFalse(Achievements.byId("speed_demon")!!.isUnlocked(Stats(bestReactionMs = null)))
    }
}

class ModerationTest {
    @Test fun `unsafe and junk content is rejected`() {
        listOf("Take a shot of vodka", "kill a bug", "Punches everyone", "Killing it with drugs", "hi", "!!!!!", "x".repeat(200)).forEach { assertFalse(it, ContentModerator.isSafe(it)) }
    }
    @Test fun `friendly content passes, including words that merely contain blocked ones`() {
        listOf("Who is most likely to get fired up about board games?", "Sing like a pirate", "Show everyone your best screenshots", "Forget the punchline").forEach {
            assertTrue(it, ContentModerator.isSafe(it))
        }
    }
}

class AwardsTest {
    @Test fun `fun awards pick the right players`() {
        val rows = listOf(
            AnswerRow(1, "most_likely", "vote:2", 1), AnswerRow(3, "most_likely", "vote:2", 1), AnswerRow(2, "most_likely", "vote:1", 0),
            AnswerRow(1, "truth_or_dare", "dare:done", 2), AnswerRow(1, "truth_or_dare", "dare:done", 2), AnswerRow(2, "truth_or_dare", "truth:done", 1),
            AnswerRow(3, "fastest_finger", "reaction:210", 3), AnswerRow(2, "fastest_finger", "reaction:330", 2),
        )
        val a = AwardsCalculator.compute(rows).associate { it.title to it.playerId }
        assertEquals(2L, a["Most Likely to Be Famous"]); assertEquals(1L, a["Biggest Drama Queen"])
        assertEquals(2L, a["Ultimate Truth Teller"]); assertEquals(3L, a["Fastest Finger"])
    }
}

class ContentFilterTest {
    private fun q(id: Long, pack: String, rating: String = "everyone", premium: Boolean = false, cat: String = "funny", diff: String = "medium", type: String = "") =
        QuestionEntity(questionId = id, gameId = "most_likely", packId = pack, category = cat, type = type, content = "Q$id", difficulty = diff, contentRating = rating, isPremium = premium)

    @Test fun `filters by pack, rating, category and premium`() {
        val all = (1L..20).map { q(it, "family") } + (21L..40).map { q(it, "college", rating = "teen") } + (41L..60).map { q(it, "ultimate", premium = true) }
        val out = ContentRepository.filter(all, GameId.MOST_LIKELY, PartySettings(), PartyType.FAMILY, premium = false)
        assertTrue(out.all { it.packId == "family" && it.contentRating == "everyone" && !it.isPremium })
        val premiumOut = ContentRepository.filter(all, GameId.MOST_LIKELY, PartySettings(packs = setOf("ultimate")), PartyType.CUSTOM, premium = true)
        assertTrue(premiumOut.all { it.packId == "ultimate" })
    }

    @Test fun `relaxes filters when the pool is too small`() {
        val all = (1L..3).map { q(it, "office") } + (4L..30).map { q(it, "funny") }
        val out = ContentRepository.filter(all, GameId.MOST_LIKELY, PartySettings(), PartyType.OFFICE, premium = false)
        assertTrue(out.size >= 15)
    }

    @Test fun `disabled categories are excluded`() {
        val all = (1L..40).map { q(it, "funny", cat = if (it % 2 == 0L) "relationship" else "funny") }
        val out = ContentRepository.filter(all, GameId.MOST_LIKELY, PartySettings(disabledCategories = setOf("relationship")), PartyType.FRIENDS, false)
        assertTrue(out.none { it.category == "relationship" })
    }

    @Test fun `seeder parses would-you-rather pairs and premium packs`() {
        val rows = ContentSeeder.parse(listOf(RawPrompt("ultimate", "deep", a = "Fly", b = "Swim")), GameId.WOULD_YOU_RATHER)
        assertEquals("Fly", rows[0].content); assertEquals("Swim", rows[0].altContent); assertTrue(rows[0].isPremium)
    }
}

class LibraryAndWheelTest {
    @Test fun `library filters by search, players, duration and type`() {
        val all = GameCatalog.all
        assertEquals(listOf(GameId.TRUTH_OR_DARE), LibraryFiltering.apply(all, LibraryFilter(query = "dare"), emptySet()).map { it.id })
        assertEquals(listOf(GameId.FASTEST_FINGER), LibraryFiltering.apply(all, LibraryFilter(players = 1), emptySet()).map { it.id })
        assertTrue(LibraryFiltering.apply(all, LibraryFilter(maxDuration = 10), emptySet()).all { it.durationMinutes <= 10 })
        assertEquals(setOf(GameId.MOST_LIKELY), LibraryFiltering.apply(all, LibraryFilter(category = LibraryCategory.FAVORITES), setOf(GameId.MOST_LIKELY)).map { it.id }.toSet())
    }

    @Test fun `wheel lands exactly on the chosen segment`() {
        val random = Random(11)
        var rot = 0f
        repeat(500) {
            val count = 2 + random.nextInt(15)
            val target = random.nextInt(count)
            rot = WheelMath.targetFor(rot, target, count, random)
            assertEquals(target, WheelMath.landedIndex(rot, count))
        }
    }

    @Test fun `marathon plan has requested length, playable games and no back-to-back repeats`() {
        listOf(3, 5, 10).forEach { len ->
            val plan = PartyLauncher.marathonPlan(players = 2, length = len, random = Random(len))
            assertEquals(len, plan.games.size)
            assertTrue(plan.games.none { it == GameId.GUESS_PERSON.id || it == GameId.MOST_LIKELY.id }) // need 3+
            plan.games.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        }
    }
}
