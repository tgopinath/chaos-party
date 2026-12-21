package com.chaosparty.app.engine

import com.chaosparty.app.TestData
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.Prompt
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.PartySettings
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class BluffRulesTest {
    private val accepted = BluffRules.acceptedKeys("Shah Jahan|shahjahan")

    @Test fun `fakes matching the truth are rejected regardless of case, spacing, punctuation and articles`() {
        listOf("Shah Jahan", "shah jahan", "  SHAHJAHAN ", "Shah-Jahan!", "the Shah Jahan").forEach {
            assertEquals(it, FakeCheck.MATCHES_TRUTH, BluffRules.checkFake(it, accepted))
        }
        assertEquals(FakeCheck.MATCHES_TRUTH, BluffRules.checkFake("Rakesh Shárma", BluffRules.acceptedKeys("Rakesh Sharma")))
        assertEquals(FakeCheck.OK, BluffRules.checkFake("Akbar", accepted))
    }

    @Test fun `blank, overlong and unsafe fakes are rejected`() {
        assertEquals(FakeCheck.BLANK, BluffRules.checkFake("   ", accepted))
        assertEquals(FakeCheck.BLANK, BluffRules.checkFake("?!", accepted))
        assertEquals(FakeCheck.TOO_LONG, BluffRules.checkFake("x".repeat(BluffRules.MAX_FAKE_LENGTH + 1), accepted))
        assertEquals(FakeCheck.BLOCKED, BluffRules.checkFake("a gun", accepted))
        assertEquals(FakeCheck.OK, BluffRules.checkFake("Goa", accepted)) // short real answers are fine
    }

    @Test fun `identical fakes merge into one option credited to every author`() {
        val opts = BluffRules.buildOptions("Jaipur", listOf(1L to "Udaipur", 2L to "udaipur ", 3L to "Jodhpur"), Random(1))
        assertEquals(3, opts.size)
        assertEquals(1, opts.count { it.isTruth })
        assertEquals(listOf(1L, 2L), opts.single { BluffRules.key(it.text) == "udaipur" }.authors)
        assertEquals("Udaipur", opts.single { BluffRules.key(it.text) == "udaipur" }.text) // first writer's spelling
        assertEquals(opts.indices.toList(), opts.map { it.id })
    }

    @Test fun `scoring gives 2 for the truth and 1 per player fooled, to every co-author`() {
        val opts = listOf(
            BluffOption(0, "Truth", isTruth = true),
            BluffOption(1, "Fake A", listOf(1L, 2L)),
            BluffOption(2, "Fake C", listOf(3L)),
            BluffOption(3, "Fake D", listOf(4L)),
        )
        // 1 and 2 find the truth; 3 and 4 both fall for A (written by 1 and 2).
        val votes = mapOf(1L to 0, 2L to 0, 3L to 1, 4L to 1)
        assertEquals(mapOf(1L to 4, 2L to 4, 3L to 0, 4L to 0), BluffRules.score(listOf(1L, 2L, 3L, 4L), opts, votes))
        assertEquals(mapOf(0 to 2, 1 to 2), BluffRules.tally(votes))
    }

    @Test fun `nobody scores for fooling themselves and unknown options score nothing`() {
        val opts = listOf(BluffOption(0, "T", isTruth = true), BluffOption(1, "F", listOf(1L)))
        assertEquals(mapOf(1L to 0, 2L to 0), BluffRules.score(listOf(1L, 2L), opts, mapOf(1L to 1, 2L to 9)))
    }
}

class BluffTriviaEngineTest {
    private val prompts = (1..20).map { Prompt(it.toLong(), "Question $it?", alt = "Answer $it|alt $it") }

    private fun engine(n: Int = 3, rounds: Int = 2) =
        BluffTriviaEngine(TestData.players(n), PartySettings(rounds = rounds, skipLimit = 1), prompts, Random(3)).apply { initializeGame(); startGame() }

    private fun BluffTriviaEngine.write(fakes: (Long) -> String) {
        repeat(core.players.size) {
            val p = getCurrentPlayer()!!
            acknowledgeHandoff()
            assertEquals(FakeCheck.OK, submitFake(p.id, fakes(p.id)))
        }
    }

    @Test fun `players write privately in turn, then vote, then the round reveals`() {
        val e = engine()
        assertEquals(BluffStep.WRITE, e.state.value.step)
        assertTrue(e.state.value.handoff)
        val first = e.getCurrentPlayer()!!
        assertEquals(FakeCheck.BLANK, e.submitFake(first.id, "too early")) // cover screen still up
        e.write { "Fake by $it" }
        val s = e.state.value
        assertEquals(BluffStep.VOTE, s.step)
        assertEquals(4, s.options.size)
        assertEquals("Answer ${s.question!!.id}", s.options.single { it.isTruth }.text)
        repeat(3) {
            val p = e.getCurrentPlayer()!!
            e.acknowledgeHandoff()
            assertTrue(e.submitAnswer(p.id, e.state.value.options.single { it.isTruth }.id.toString()))
        }
        assertEquals(GamePhase.REVEAL, e.core.phase)
        assertEquals(mapOf(1L to 2, 2L to 2, 3L to 2), e.calculateScore())
    }

    @Test fun `the real answer or an accepted alternate can't be submitted as a fake`() {
        val e = engine()
        val p = e.getCurrentPlayer()!!
        e.acknowledgeHandoff()
        val id = e.state.value.question!!.id
        assertEquals(FakeCheck.MATCHES_TRUTH, e.submitFake(p.id, "answer $id"))
        assertEquals(FakeCheck.MATCHES_TRUTH, e.submitFake(p.id, "ALT $id"))
        assertEquals(p, e.getCurrentPlayer()) // still their turn
        assertEquals(FakeCheck.OK, e.submitFake(p.id, "Something else"))
    }

    @Test fun `players can't vote for their own fake or vote twice`() {
        val e = engine()
        e.write { "Fake by $it" }
        val p = e.getCurrentPlayer()!!
        e.acknowledgeHandoff()
        val own = e.state.value.options.single { p.id in it.authors }
        assertFalse(e.submitAnswer(p.id, own.id.toString()))
        assertFalse(e.submitAnswer(p.id, "99"))
        assertEquals(3, e.state.value.choicesFor(p.id).size)
        assertTrue(e.submitAnswer(p.id, e.state.value.choicesFor(p.id).first().id.toString()))
        assertFalse(e.submitAnswer(p.id, own.id.toString()))
    }

    @Test fun `duplicate fakes share the fooling points`() {
        val e = engine(n = 4)
        e.write { id -> if (id <= 2L) "Same bluff" else "Other $id" }
        val shared = e.state.value.options.single { it.authors == listOf(1L, 2L) }
        repeat(4) {
            val p = e.getCurrentPlayer()!!
            e.acknowledgeHandoff()
            val pick = if (p.id >= 3L) shared else e.state.value.options.single { it.isTruth }
            assertTrue(e.submitAnswer(p.id, pick.id.toString()))
        }
        // 1 and 2: +2 truth +2 fooled (3 and 4 each picked their shared bluff). 3 and 4: nothing.
        assertEquals(mapOf(1L to 4, 2L to 4, 3L to 0, 4L to 0), e.calculateScore())
    }

    @Test fun `scores are recorded once per round and the game ends after the last round`() {
        val e = engine(rounds = 2)
        repeat(2) { round ->
            e.write { "Fake $it r$round" }
            repeat(3) { val p = e.getCurrentPlayer()!!; e.acknowledgeHandoff(); e.submitAnswer(p.id, e.state.value.choicesFor(p.id).first().id.toString()) }
            assertEquals(round + 1, e.core.log.size)
            e.nextRound()
        }
        assertEquals(GamePhase.GAME_COMPLETED, e.core.phase)
        assertEquals(2, e.core.log.size)
    }

    @Test fun `the first writer rotates every round`() {
        val e = engine(rounds = 3)
        val firsts = mutableListOf<Long>()
        repeat(3) {
            firsts += e.getCurrentPlayer()!!.id
            e.write { "x$it" }
            repeat(3) { val p = e.getCurrentPlayer()!!; e.acknowledgeHandoff(); e.submitAnswer(p.id, e.state.value.choicesFor(p.id).first().id.toString()) }
            e.nextRound()
        }
        assertEquals(listOf(1L, 2L, 3L), firsts)
    }

    @Test fun `skipping is only allowed before anyone writes and respects the limit`() {
        val e = engine()
        val q1 = e.state.value.question!!.id
        assertTrue(e.skipTurn())
        assertNotEquals(q1, e.state.value.question!!.id)
        assertFalse(e.skipTurn()) // limit 1
        val e2 = engine()
        val p = e2.getCurrentPlayer()!!; e2.acknowledgeHandoff(); e2.submitFake(p.id, "bluff")
        assertFalse(e2.skipTurn())
    }

    @Test fun `snapshot restores mid-vote`() {
        val e = engine()
        e.write { "Fake $it" }
        val p = e.getCurrentPlayer()!!; e.acknowledgeHandoff(); e.submitAnswer(p.id, e.state.value.choicesFor(p.id).first().id.toString())
        val restored = BluffTriviaEngine(TestData.players(3), PartySettings(rounds = 2), prompts, Random(9))
        assertTrue(restored.restore(e.snapshot()))
        assertEquals(e.state.value, restored.state.value)
    }
}
