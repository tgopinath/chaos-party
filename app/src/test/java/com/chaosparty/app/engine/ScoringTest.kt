package com.chaosparty.app.engine

import com.chaosparty.app.domain.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ScoringTest {
    @Test fun `competition ranking shares ranks on ties`() {
        val r = Ranking.ranks(mapOf(1L to 10, 2L to 10, 3L to 5, 4L to 0))
        assertEquals(1, r[1L]); assertEquals(1, r[2L]); assertEquals(3, r[3L]); assertEquals(4, r[4L])
    }

    @Test fun `winners include everyone tied for first and nobody when all zero`() {
        assertEquals(setOf(1L, 2L), Ranking.winners(mapOf(1L to 4, 2L to 4, 3L to 1)).toSet())
        assertTrue(Ranking.winners(mapOf(1L to 0, 2L to 0)).isEmpty())
    }

    @Test fun `placement points 3-2-1 with shared ties`() {
        val lower = Ranking.placementPoints(mapOf(1L to 200L, 2L to 200L, 3L to 300L, 4L to 500L), higherIsBetter = false)
        assertEquals(mapOf(1L to 3, 2L to 3, 3L to 1, 4L to 0), lower)
        val higher = Ranking.placementPoints(mapOf(1L to 50L, 2L to 40L), higherIsBetter = true)
        assertEquals(3, higher[1L]); assertEquals(2, higher[2L])
    }

    @Test fun `vote tally top returns all tied targets`() {
        assertEquals(listOf(1L, 2L), VoteTally.top(VoteTally.count(listOf(1L, 2L, 1L, 2L, 3L))))
        assertTrue(VoteTally.top(emptyMap()).isEmpty())
    }

    @Test fun `deck never repeats until exhausted and never repeats across reshuffle boundary`() {
        val random = Random(7)
        var deck = Deck.of((1L..20L).toList(), random)
        val seen = mutableListOf<Long>()
        repeat(20) { val (id, d) = deck.draw(random); seen += id!!; deck = d }
        assertEquals(20, seen.toSet().size)
        repeat(200) {
            val last = seen.last()
            val (id, d) = deck.draw(random); deck = d
            if (seen.size % 20 == 0) assertNotEquals(last, id)
            seen += id!!
        }
    }

    @Test fun `turn order avoids the previous last player going first`() {
        repeat(100) { seed ->
            val order = TurnOrder.next(listOf(1L, 2L, 3L), previousLast = 2L, random = Random(seed))
            assertNotEquals(2L, order.first())
            assertEquals(setOf(1L, 2L, 3L), order.toSet())
        }
    }
}
