package com.chaosparty.app.engine

import com.chaosparty.app.TestData
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.Difficulty
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.VotingMode
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GuessPersonEngineTest {
    private fun engine(n: Int = 4, mode: VotingMode = VotingMode.GROUP, difficulty: Difficulty = Difficulty.MEDIUM) =
        GuessPersonEngine(TestData.players(n), PartySettings(rounds = 2, votingMode = mode, difficulty = difficulty), TestData.prompts(40), Random(5))
            .apply { initializeGame(); startGame() }

    /** Walk every private turn: the secret picks real clues, everyone else confirms a decoy. */
    private fun GuessPersonEngine.privateTurns() {
        repeat(core.players.size) {
            assertEquals(GuessStage.HANDOFF_SECRET, state.value.stage)
            acknowledgeHandoff()
            if (state.value.isSecretTurn) {
                assertFalse(confirmClues()) // needs clues first
                state.value.clueOptions.take(state.value.cluesNeeded).forEach { toggleClue(it.text) }
            }
            assertTrue(confirmClues())
        }
    }

    @Test fun `every player gets a private turn so the secret stays hidden`() {
        val e = engine()
        val pickers = mutableListOf<Long>()
        repeat(4) {
            pickers += e.getCurrentPlayer()!!.id
            e.acknowledgeHandoff()
            if (e.state.value.isSecretTurn) e.state.value.clueOptions.take(3).forEach { e.toggleClue(it.text) }
            e.confirmClues()
        }
        assertEquals(listOf(1L, 2L, 3L, 4L), pickers)
        assertEquals(GuessStage.HANDOFF_GROUP, e.state.value.stage)
        assertEquals(3, e.state.value.chosenClues.size)
    }

    @Test fun `clue count follows difficulty`() {
        assertEquals(4, engine(difficulty = Difficulty.EASY).state.value.cluesNeeded)
        assertEquals(2, engine(difficulty = Difficulty.HARD).state.value.cluesNeeded)
    }

    @Test fun `decoys cannot change the secret's clues`() {
        val e = engine()
        e.acknowledgeHandoff()
        if (!e.state.value.isSecretTurn) assertFalse(e.toggleClue(e.state.value.clueOptions.first().text))
    }

    @Test fun `clues reveal progressively then guessing scores correctly`() {
        val e = engine()
        e.privateTurns()
        e.acknowledgeHandoff()
        assertEquals(1, e.state.value.revealedCount)
        assertTrue(e.revealNextClue()); assertEquals(2, e.state.value.revealedCount)
        assertTrue(e.startGuessing())
        val secret = e.state.value.secretId!!
        val guessers = e.state.value.guessers
        assertFalse(secret in guessers)
        guessers.forEachIndexed { i, g ->
            assertFalse("cannot guess self", e.submitAnswer(g, g.toString()))
            val target = if (i == 0) secret else e.core.players.first { it.id != g && it.id != secret }.id
            assertTrue(e.submitAnswer(g, target.toString()))
        }
        assertEquals(GamePhase.REVEAL, e.core.phase)
        assertEquals(GuessPersonEngine.CORRECT_POINTS, e.calculateScore()[guessers[0]])
        assertEquals(1, e.calculateScore()[secret])
    }

    @Test fun `secret scores nothing when everyone guesses right`() {
        val e = engine(n = 3)
        e.privateTurns(); e.acknowledgeHandoff(); e.startGuessing()
        val secret = e.state.value.secretId!!
        e.state.value.guessers.forEach { e.submitAnswer(it, secret.toString()) }
        assertEquals(0, e.calculateScore()[secret])
    }

    @Test fun `secret player rotates before repeating`() {
        val e = GuessPersonEngine(TestData.players(3), PartySettings(rounds = 3, votingMode = VotingMode.GROUP), TestData.prompts(40), Random(9))
            .apply { initializeGame(); startGame() }
        val secrets = mutableListOf<Long>()
        repeat(3) {
            secrets += e.state.value.secretId!!
            e.privateTurns(); e.acknowledgeHandoff(); e.startGuessing()
            e.state.value.guessers.forEach { g -> e.submitAnswer(g, e.state.value.secretId.toString()) }
            e.nextRound()
        }
        assertEquals(3, secrets.toSet().size)
        assertEquals(GamePhase.GAME_COMPLETED, e.core.phase)
    }
}

class FastestFingerEngineTest {
    private fun engine(n: Int = 3, mode: FingerMode? = FingerMode.REACTION, rounds: Int = 2) =
        FastestFingerEngine(TestData.players(n), PartySettings(rounds = rounds, skipLimit = 1), mode, Random(2)).apply { initializeGame(); startGame() }

    @Test fun `players take turns and the fastest reaction wins the round`() {
        val e = engine()
        listOf(1L to "300", 2L to "180", 3L to "fail").forEach { (id, v) ->
            assertEquals(id, e.getCurrentPlayer()!!.id)
            assertNotNull(e.startTurn())
            assertTrue(e.submitAnswer(id, v))
        }
        assertEquals(GamePhase.REVEAL, e.core.phase)
        assertEquals(mapOf(1L to 2, 2L to 3, 3L to 0), e.calculateScore())
        assertEquals(180L, e.state.value.bestReactionMs)
    }

    @Test fun `submissions only count during an active turn and once per player`() {
        val e = engine()
        assertFalse(e.submitAnswer(1, "200"))
        e.startTurn()
        assertTrue(e.submitAnswer(1, "200"))
        assertFalse(e.submitAnswer(1, "100"))
    }

    @Test fun `restarting a turn lets the same player retry`() {
        val e = engine()
        e.startTurn(); e.restartTurn()
        assertEquals(GamePhase.READY, e.core.phase)
        assertEquals(1L, e.getCurrentPlayer()!!.id)
    }

    @Test fun `mix mode rotates through every challenge`() {
        val e = engine(mode = null, n = 1, rounds = 5)
        val modes = mutableListOf<FingerMode>()
        repeat(5) { modes += e.state.value.mode; e.startTurn(); e.submitAnswer(1, "10"); e.nextRound() }
        assertEquals(FingerMode.entries.toSet(), modes.toSet())
    }

    @Test fun `generated challenges are valid`() {
        val e = engine(n = 1)
        FingerMode.entries.forEach { m ->
            val c = e.generate(m)
            when (m) {
                FingerMode.REACTION -> assertTrue(c.delayMs in 1_500..4_500)
                FingerMode.NUMBER -> { assertEquals(c.gridSize * c.gridSize, c.grid.size); assertTrue(c.grid.containsAll(c.targets)); assertEquals(c.grid.size, c.grid.toSet().size) }
                FingerMode.COLOR -> { assertEquals(3, c.colorSequence.count { it == c.targetColor }); assertNotEquals(c.targetColor, c.colorSequence.first()) }
                FingerMode.MEMORY -> { assertTrue(c.memorySequence.all { it in 0 until c.gridSize * c.gridSize }); c.memorySequence.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) } }
                FingerMode.TAP_RACE -> assertEquals(10_000, c.durationMs)
            }
        }
    }

    @Test fun `memory score orders by correct tiles then time`() {
        assertTrue(FastestFingerEngine.memoryScore(5, 9000) > FastestFingerEngine.memoryScore(4, 100))
        assertTrue(FastestFingerEngine.memoryScore(5, 1000) > FastestFingerEngine.memoryScore(5, 2000))
        assertEquals(5, FastestFingerEngine.memoryCorrect(FastestFingerEngine.memoryScore(5, 1234)))
    }

    @Test fun `solo play completes`() {
        val e = engine(n = 1, rounds = 1)
        e.startTurn(); e.submitAnswer(1, "250"); e.nextRound()
        assertEquals(GamePhase.GAME_COMPLETED, e.core.phase)
        assertEquals(3, e.calculateScore()[1L])
    }
}

class WouldYouRatherEngineTest {
    private fun engine(n: Int, mode: VotingMode = VotingMode.PASS_PHONE) =
        WouldYouRatherEngine(TestData.players(n), PartySettings(rounds = 1, votingMode = mode), TestData.prompts(20), Random(4)).apply { initializeGame(); startGame() }

    @Test fun `percentages and popular side`() {
        val e = engine(4)
        listOf("A", "A", "A", "B").forEachIndexed { i, v -> e.acknowledgeHandoff(); assertTrue(e.submitAnswer(i + 1L, v)) }
        val r = e.state.value.result!!
        assertEquals(75, r.percentA); assertEquals(25, r.percentB); assertEquals("A", r.popular)
        assertEquals(mapOf(1L to 1, 2L to 1, 3L to 1, 4L to 0), e.calculateScore())
    }

    @Test fun `even split has no popular answer and no points`() {
        val e = engine(2)
        e.acknowledgeHandoff(); e.submitAnswer(1, "A"); e.acknowledgeHandoff(); e.submitAnswer(2, "B")
        assertNull(e.state.value.result!!.popular)
        assertEquals(0, e.calculateScore().values.sum())
    }

    @Test fun `invalid choices are rejected`() {
        val e = engine(2)
        e.acknowledgeHandoff()
        assertFalse(e.submitAnswer(1, "C"))
    }

    @Test fun `group mode tallies counts`() {
        val e = engine(3, VotingMode.GROUP)
        e.adjustGroup("A", 1); e.adjustGroup("B", 1); e.adjustGroup("B", 1)
        assertFalse(e.adjustGroup("A", 1))
        assertTrue(e.finishGroupVote())
        assertEquals(67, e.state.value.result!!.percentB)
    }
}
