package com.chaosparty.app.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.chaosparty.app.TestData
import com.chaosparty.app.core.design.ChaosTheme
import com.chaosparty.app.core.design.PassPhoneCover
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.MostLikelyEngine
import com.chaosparty.app.domain.engine.games.TruthOrDareEngine
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.features.party.DraftFactory
import com.chaosparty.app.features.party.PlayerDraftUi
import com.chaosparty.app.features.party.PlayerListEditor
import com.chaosparty.app.features.party.Scoreboard
import com.chaosparty.app.features.play.MostLikelyGame
import com.chaosparty.app.features.play.TruthOrDareGame
import androidx.compose.runtime.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class GameUiTest {
    @get:Rule val rule = createComposeRule()

    private fun session(settings: PartySettings) = PartySession(1, "Test", PartyType.FRIENDS, 0, null, 0, PartySession.STATUS_ACTIVE, settings, null)

    @Test fun `pass the phone cover hides content until the named player confirms`() {
        var revealed = false
        rule.setContent { ChaosTheme { PassPhoneCover(Player(1, "Alex"), countdownSeconds = 0, onReveal = { revealed = true }) } }
        rule.onNodeWithText("Alex").assertExists()
        assertFalse(revealed)
        rule.onNodeWithText("I'M ALEX — SHOW ME").performClick()
        rule.runOnIdle { assertTrue(revealed) }
    }

    @Test fun `adding, validating and removing players`() {
        var players by mutableStateOf(DraftFactory.defaults(2))
        rule.setContent { ChaosTheme { PlayerListEditor(players, emptyMap(), { players = it }) } }
        rule.onNodeWithText("Add player").performClick()
        rule.runOnIdle { assertEquals(3, players.size) }
        rule.onNodeWithContentDescription("Remove Alex").performClick()
        rule.runOnIdle { assertEquals(listOf("Sam", ""), players.map { it.name }) }
    }

    @Test fun `complete a Who's Most Likely round with secret votes`() {
        val engine = MostLikelyEngine(TestData.players(3), PartySettings(rounds = 1, privacyCountdown = 0), TestData.prompts(10), Random(1))
            .apply { initializeGame(); startGame() }
        rule.mainClock.autoAdvance = true
        rule.setContent { ChaosTheme { MostLikelyGame(engine, session(PartySettings(privacyCountdown = 0))) } }
        listOf("P1", "P2", "P3").forEach { voter ->
            rule.onNodeWithText("I'M $voter — SHOW ME").performClick()
            rule.onAllNodesWithText("P2").onFirst().performClick()
        }
        rule.runOnIdle { assertEquals(GamePhase.REVEAL, engine.core.phase) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithText("FINISH GAME").performClick()
        rule.runOnIdle { assertEquals(GamePhase.GAME_COMPLETED, engine.core.phase) }
        assertEquals(3, engine.calculateScore().values.sum())
    }

    @Test fun `complete a Truth or Dare turn`() {
        val engine = TruthOrDareEngine(TestData.players(2), PartySettings(rounds = 1, votingMode = VotingMode.GROUP, timerEnabled = false), TestData.truthDare(10), Random(2))
            .apply { initializeGame(); startGame() }
        rule.setContent { ChaosTheme { TruthOrDareGame(engine, session(PartySettings(timerEnabled = false, votingMode = VotingMode.GROUP))) { } } }
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("I'M READY").performClick()
        rule.onNodeWithText("DARE").performClick()
        rule.onNodeWithText("DONE ✓").performClick()
        rule.runOnIdle { assertEquals(GamePhase.ROUND_COMPLETED, engine.core.phase) }
        assertEquals(2, engine.calculateScore().values.sum())
    }

    @Test fun `scoreboard shows ranks and scores`() {
        val st = listOf(
            PlayerStanding(Player(1, "Alex"), 7, 2, 1, 1), PlayerStanding(Player(2, "Sam"), 7, 2, 1, 1), PlayerStanding(Player(3, "Jo"), 2, 2, 0, 3),
        )
        rule.setContent { ChaosTheme { Scoreboard(st) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onAllNodesWithText("🥇").assertCountEquals(2)
        rule.onNodeWithText("🥉").assertExists()
        rule.onNodeWithText("Jo").assertExists()
    }
}
