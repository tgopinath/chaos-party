package com.chaosparty.app.rules

import com.chaosparty.app.domain.rules.ContentModerator
import com.chaosparty.app.features.bottle.BottleMath
import com.chaosparty.app.features.charades.CharadesDecks
import com.chaosparty.app.features.charades.TiltDetector
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PartyToolsTest {
    @Test fun `bottle always lands on the chosen seat`() {
        val r = Random(7)
        for (n in 2..12) for (seat in 0 until n) repeat(5) {
            val target = BottleMath.targetFor(r.nextFloat() * 5000f, seat, n, r)
            assertEquals("n=$n seat=$seat", seat, BottleMath.pointedSeat(target, n))
        }
    }

    @Test fun `bottle seat boundaries`() {
        assertEquals(0, BottleMath.pointedSeat(0f, 4))
        assertEquals(1, BottleMath.pointedSeat(90f, 4))
        assertEquals(0, BottleMath.pointedSeat(359f, 4))
        assertEquals(3, BottleMath.pointedSeat(-90f, 4))
    }

    @Test fun `tilt needs upright before each gesture`() {
        val t = TiltDetector()
        assertNull(t.onGravity(-9f)) // starts tipped: ignored until upright
        assertNull(t.onGravity(0.5f))
        assertEquals(TiltDetector.Gesture.CORRECT, t.onGravity(-8f))
        assertNull(t.onGravity(-9f)) // still down: no double count
        assertNull(t.onGravity(1f))
        assertEquals(TiltDetector.Gesture.PASS, t.onGravity(8f))
        assertNull(t.onGravity(5f))
    }

    @Test fun `charades decks are safe, unique and big enough`() {
        CharadesDecks.all.forEach { d ->
            assertTrue(d.name, d.words.size >= 30)
            assertEquals(d.name, d.words.size, d.words.map { it.lowercase() }.toSet().size)
            d.words.forEach { w -> assertTrue("${d.name}: $w", ContentModerator.isSafe(w)) }
        }
        assertEquals(CharadesDecks.all.size, CharadesDecks.all.map { it.id }.toSet().size)
    }
}
