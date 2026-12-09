package com.chaosparty.app.engine

import com.chaosparty.app.TestData
import com.chaosparty.app.domain.engine.GROUP_SKIP_KEY
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.MostLikelyEngine
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.VotingMode
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MostLikelyEngineTest {
    private fun engine(n: Int = 4, mode: VotingMode = VotingMode.PASS_PHONE, rounds: Int = 2, skips: Int = 1) =
        MostLikelyEngine(TestData.players(n), PartySettings(rounds = rounds, votingMode = mode, skipLimit = skips), TestData.prompts(30), Random(1))
            .apply { initializeGame(); startGame() }

    private fun MostLikelyEngine.vote(voter: Long, target: Long): Boolean { acknowledgeHandoff(); return submitAnswer(voter, target.toString()) }

    @Test fun `starts waiting for input with a question and privacy cover`() {
        val e = engine()
        assertEquals(GamePhase.WAITING_FOR_INPUT, e.core.phase)
        assertNotNull(e.state.value.question)
        assertTrue(e.state.value.handoff)
        assertEquals(1L, e.getCurrentPlayer()?.id)
    }

    @Test fun `vote is rejected until the voter confirms the handoff`() {
        val e = engine()
        assertFalse(e.submitAnswer(1, "2"))
        assertTrue(e.vote(1, 2))
    }

    @Test fun `out-of-turn and double votes are rejected`() {
        val e = engine()
        e.acknowledgeHandoff()
        assertFalse(e.submitAnswer(2, "1"))
        assertTrue(e.submitAnswer(1, "2"))
        e.acknowledgeHandoff()
        assertFalse(e.submitAnswer(1, "3"))
    }

    @Test fun `votes stay hidden until everyone voted, then reveal scores majority voters`() {
        val e = engine()
        e.vote(1, 2); e.vote(2, 2); e.vote(3, 4)
        assertNull(e.state.value.result)
        e.vote(4, 2)
        assertEquals(GamePhase.REVEAL, e.core.phase)
        assertEquals(listOf(2L), e.state.value.result!!.winners)
        assertEquals(mapOf(1L to 1, 2L to 1, 3L to 0, 4L to 1), e.calculateScore())
    }

    @Test fun `tie lists every top player and scores all matching voters`() {
        val e = engine()
        e.vote(1, 2); e.vote(2, 1); e.vote(3, 2); e.vote(4, 1)
        assertEquals(listOf(1L, 2L), e.state.value.result!!.winners)
        assertEquals(4, e.calculateScore().values.sum())
    }

    @Test fun `round is scored once even if reveal state is re-emitted`() {
        val e = engine()
        (1L..4L).forEach { e.vote(it, 1) }
        val before = e.calculateScore()
        e.nextRound(); e.nextRound() // second call is ignored outside REVEAL
        assertEquals(2, e.core.round)
        assertEquals(before, e.calculateScore())
        assertEquals(1, e.core.log.size)
    }

    @Test fun `game completes after configured rounds`() {
        val e = engine(rounds = 2)
        repeat(2) { (1L..4L).forEach { id -> e.vote(id, 1) }; e.nextRound() }
        assertEquals(GamePhase.GAME_COMPLETED, e.core.phase)
        assertFalse(e.vote(1, 1))
    }

    @Test fun `skip respects the group skip limit`() {
        val e = engine(skips = 1)
        val q = e.state.value.question
        assertTrue(e.skipTurn())
        assertNotEquals(q, e.state.value.question)
        assertEquals(0, e.skipsLeft(GROUP_SKIP_KEY))
        assertFalse(e.skipTurn())
    }

    @Test fun `group vote cannot exceed player count or go negative`() {
        val e = engine(n = 3, mode = VotingMode.GROUP)
        assertFalse(e.adjustGroupVote(1, -1))
        repeat(3) { assertTrue(e.adjustGroupVote(1, +1)) }
        assertFalse(e.adjustGroupVote(2, +1))
        assertTrue(e.finishGroupVote())
        assertEquals(1, e.calculateScore()[1L])
    }

    @Test fun `paused game ignores input`() {
        val e = engine()
        e.acknowledgeHandoff(); e.pauseGame()
        assertFalse(e.submitAnswer(1, "2"))
        e.resumeGame()
        assertTrue(e.submitAnswer(1, "2"))
    }

    @Test fun `snapshot restore resumes the exact state`() {
        val e = engine()
        e.vote(1, 3); e.vote(2, 3)
        val snap = e.snapshot()
        val restored = MostLikelyEngine(TestData.players(4), PartySettings(rounds = 2), TestData.prompts(30), Random(99))
        assertTrue(restored.restore(snap))
        assertEquals(e.state.value, restored.state.value)
        restored.vote(3, 3); restored.vote(4, 3)
        assertEquals(GamePhase.REVEAL, restored.core.phase)
    }

    @Test fun `works for 2, 3, 10 and 20 players`() {
        listOf(2, 3, 10, 20).forEach { n ->
            val e = engine(n = n, rounds = 1)
            (1L..n).forEach { e.vote(it, 1) }
            assertEquals("n=$n", GamePhase.REVEAL, e.core.phase)
            assertEquals(n, e.calculateScore().values.sum())
        }
    }
}
