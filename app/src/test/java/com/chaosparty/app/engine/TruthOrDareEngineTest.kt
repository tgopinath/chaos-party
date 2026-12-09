package com.chaosparty.app.engine

import com.chaosparty.app.TestData
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.TruthOrDareEngine
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.VotingMode
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TruthOrDareEngineTest {
    private fun engine(n: Int = 3, rounds: Int = 2, skips: Int = 1, mode: VotingMode = VotingMode.GROUP) =
        TruthOrDareEngine(TestData.players(n), PartySettings(rounds = rounds, skipLimit = skips, votingMode = mode), TestData.truthDare(40), Random(3))
            .apply { initializeGame(); startGame() }

    private fun TruthOrDareEngine.turn(type: String, done: Boolean = true): Long {
        val pid = getCurrentPlayer()!!.id
        beginTurn(); assertTrue(choose(type))
        if (done) assertTrue(submitAnswer(pid, "done")) else assertTrue(skipTurn())
        nextRound()
        return pid
    }

    @Test fun `every player gets exactly one turn per round`() {
        val e = engine(n = 4, rounds = 3)
        repeat(3) {
            val ids = (1..4).map { e.turn(TruthOrDareEngine.TRUTH) }
            assertEquals(setOf(1L, 2L, 3L, 4L), ids.toSet())
        }
        assertEquals(GamePhase.GAME_COMPLETED, e.core.phase)
    }

    @Test fun `truth scores 1 and dare scores 2`() {
        val e = engine(n = 2, rounds = 1)
        val a = e.turn(TruthOrDareEngine.TRUTH)
        val b = e.turn(TruthOrDareEngine.DARE)
        assertEquals(1, e.calculateScore()[a]); assertEquals(2, e.calculateScore()[b])
    }

    @Test fun `prompt matches chosen type`() {
        val e = engine()
        e.beginTurn(); e.choose(TruthOrDareEngine.DARE)
        assertEquals("dare", e.state.value.prompt!!.type)
    }

    @Test fun `double done is ignored and only the current player can finish`() {
        val e = engine()
        val pid = e.getCurrentPlayer()!!.id
        e.beginTurn(); e.choose(TruthOrDareEngine.TRUTH)
        val other = e.core.players.first { it.id != pid }.id
        assertFalse(e.submitAnswer(other, "done"))
        assertTrue(e.submitAnswer(pid, "done"))
        assertFalse(e.submitAnswer(pid, "done"))
        assertEquals(1, e.calculateScore()[pid])
    }

    @Test fun `skip limit is per player and skipped turns score zero`() {
        val e = engine(n = 2, rounds = 3, skips = 1)
        val first = e.turn(TruthOrDareEngine.DARE, done = false)
        assertEquals(0, e.calculateScore()[first])
        assertEquals("skip", e.core.log.last().answers[first]?.substringAfter(":"))
        assertEquals(0, e.skipsLeft(first))
    }

    @Test fun `pass the phone mode hides the prompt until revealed`() {
        val e = engine(mode = VotingMode.PASS_PHONE)
        e.beginTurn(); e.choose(TruthOrDareEngine.TRUTH)
        assertFalse(e.state.value.revealed)
        e.revealPrompt()
        assertTrue(e.state.value.revealed)
    }
}
