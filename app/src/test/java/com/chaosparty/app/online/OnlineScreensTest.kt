package com.chaosparty.app.online

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.chaosparty.app.core.design.ChaosTheme
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.features.online.OnlineEntryContent
import com.chaosparty.app.features.online.OnlineRoomContent
import com.chaosparty.app.features.online.RoomActions
import com.chaosparty.app.online.room.*
import com.chaosparty.app.record.saveShot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/**
 * Online room screens at 360 dp in a language: create/join, the lobby, voting, Bluff Trivia, Truth or Dare, the reveal
 * and the final scores. Screenshots go to app/build/screens/online-<lang>-*.png; no visible text may be cut off.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class OnlineScreensBase(private val lang: String) {
    @get:Rule val rule = createComposeRule()
    private val root = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.exists() }
    private val prompts = OnlinePrompts { p -> File(root, p).takeIf { it.exists() }?.readText() }
    private val t0 = Instant.parse("2026-12-31T12:00:00Z")
    private val actions = object : RoomActions {
        val votes = mutableListOf<String>()
        override fun vote(choice: String) { votes += choice }
    }

    private val names = listOf("Aarav", "Meenakshi", "Lucía", "Subramaniyapuram")
    private fun room(game: OnlineGame, round: Round, vararg extra: Pair<String, Any>): Room {
        val players = names.mapIndexed { i, n -> "u$i" to RoomPlayer("u$i", n, i * 3, lang, t0.plusSeconds(i.toLong()), t0) }.toMap()
        return Room("KQRTZM", "u0", game, AgeTier.KIDS, listOf("funny"), 5, createdAt = t0,
            expiresAt = t0.plusSeconds(3600), players = players, round = round, scores = players.keys.associateWith { 0 })
    }

    private fun assertNoClippedText(screen: String) {
        rule.onAllNodes(SemanticsMatcher("has text layout") { it.config.contains(SemanticsActions.GetTextLayoutResult) })
            .fetchSemanticsNodes().forEach { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
                results.filter { r -> r.layoutInput.text.any { it.isLetter() } }.forEach { r ->
                    val widest = (0 until r.lineCount).maxOfOrNull { r.getLineRight(it) - r.getLineLeft(it) } ?: 0f
                    // Player names are allowed to end in "…" (the 16-character maximum on a narrow row); nothing else may.
                    val ellipsized = r.lineCount > 0 && r.isLineEllipsized(r.lineCount - 1) && r.layoutInput.text.text !in names
                    assertFalse("$lang/$screen clipped (line $widest px > box ${r.size.width} px): ${r.layoutInput.text}",
                        widest > r.size.width + 2f || ellipsized)
                }
            }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        assertNoClippedText(name)
        saveShot(rule.onRoot().captureToImage().asAndroidBitmap(), "online-$lang-$name")
    }

    private fun show(room: Room, me: String = "u1", now: Instant = t0.plusSeconds(5)) = rule.setContent {
        ChaosTheme {
            OnlineRoomContent(room, me, now, Connection.LIVE, null, { g, id -> prompts.get(g, id, lang) }, AgeTier.KIDS, actions, onLeave = {})
        }
    }

    @Test fun `create or join`() {
        rule.setContent {
            ChaosTheme {
                OnlineEntryContent("Meenakshi", 4, "KQRTZM", savedRoom = null, nameError = null, busy = false, error = null,
                    onName = {}, onAvatar = {}, onCode = {}, onCreate = {}, onJoin = {}, onRejoin = {}, onBack = {})
            }
        }
        shot("join")
    }

    @Test fun `create or join with a blocked nickname`() {
        rule.setContent {
            ChaosTheme {
                OnlineEntryContent("Idiot", 0, "", savedRoom = "KQRTZM", nameError = Nickname.check("Idiot"), busy = false, error = com.chaosparty.app.online.OnlineError.CANT_JOIN,
                    onName = {}, onAvatar = {}, onCode = {}, onCreate = {}, onJoin = {}, onRejoin = {}, onBack = {})
            }
        }
        shot("join-errors")
    }

    @Test fun `host lobby`() {
        show(room(OnlineGame.MOST_LIKELY, Round()), me = "u0")
        shot("lobby-host")
    }

    @Test fun `who's most likely vote`() {
        val r = room(OnlineGame.MOST_LIKELY, Round(1, Phase.VOTE, "ml-0001", deadline = t0.plusSeconds(30)))
            .copy(votes = mapOf("u0" to Submission(1, "u2", t0)))
        show(r)
        shot("most-likely-vote")
        rule.onNodeWithText(names[3]).performClick()
        assertEquals(listOf("u3"), actions.votes)
        if (lang != "en") assertNotEquals(prompts.get(OnlineGame.MOST_LIKELY, "ml-0001", "en")!!.text, prompts.get(OnlineGame.MOST_LIKELY, "ml-0001", lang)!!.text)
    }

    @Test fun `would you rather vote`() {
        show(room(OnlineGame.WOULD_YOU_RATHER, Round(1, Phase.VOTE, "wyr-0002", deadline = t0.plusSeconds(20)))
            .copy(votes = mapOf("u1" to Submission(1, "a", t0))))
        shot("would-you-rather-voted")
    }

    @Test fun `bluff trivia vote`() {
        val opts = mapOf("o1" to listOf("u0"), "o2" to listOf("u1", "u3"), RoomMachine.TRUTH to emptyList())
        val r = room(OnlineGame.BLUFF_TRIVIA, Round(1, Phase.VOTE, "tv-0001", deadline = t0.plusSeconds(30), options = opts, order = listOf("o2", "T", "o1")))
            .copy(answers = mapOf("u0" to Submission(1, "Udaipur", t0), "u1" to Submission(1, "Jodhpur", t0), "u3" to Submission(1, "jodhpur", t0)))
        show(r)
        shot("bluff-vote")
    }

    @Test fun `truth or dare in the hot seat`() {
        val r = room(OnlineGame.TRUTH_OR_DARE, Round(1, Phase.VOTE, "td-0001", "td-0163", target = "u1", deadline = t0.plusSeconds(30)))
            .copy(votes = mapOf("u1" to Submission(1, "dare", t0)))
        show(r, me = "u0")
        shot("truth-or-dare-perform")
    }

    @Test fun `who's most likely reveal`() {
        val votes = mapOf("u0" to "u3", "u1" to "u3", "u2" to "u1", "u3" to "u3").mapValues { Submission(1, it.value, t0) }
        val base = room(OnlineGame.MOST_LIKELY, Round(1, Phase.VOTE, "ml-0001")).copy(votes = votes)
        val r = base.copy(round = base.round.copy(phase = Phase.REVEAL), scores = RoomMachine.points(base), last = RoomMachine.points(base))
        show(r)
        shot("most-likely-reveal")
    }

    @Test fun `bluff trivia reveal`() {
        val opts = mapOf("o1" to listOf("u0"), "o2" to listOf("u1"), RoomMachine.TRUTH to emptyList())
        val base = room(OnlineGame.BLUFF_TRIVIA, Round(1, Phase.VOTE, "tv-0001", options = opts, order = listOf("o2", "T", "o1")))
            .copy(answers = mapOf("u0" to Submission(1, "Udaipur", t0), "u1" to Submission(1, "Jodhpur", t0)),
                votes = mapOf("u0" to "T", "u1" to "o1", "u2" to "o2", "u3" to "T").mapValues { Submission(1, it.value, t0) })
        val pts = RoomMachine.points(base)
        show(base.copy(round = base.round.copy(phase = Phase.REVEAL), scores = pts, last = pts))
        shot("bluff-reveal")
    }

    @Test fun `final scores`() {
        val r = room(OnlineGame.MOST_LIKELY, Round(5, Phase.FINAL)).copy(scores = mapOf("u0" to 3, "u1" to 5, "u2" to 1, "u3" to 4))
        show(r, me = "u0")
        shot("final")
    }
}

@Config(qualifiers = "en-w360dp-h740dp-port") class EnglishOnlineScreensTest : OnlineScreensBase("en")
@Config(qualifiers = "ta-w360dp-h740dp-port") class TamilOnlineScreensTest : OnlineScreensBase("ta")
@Config(qualifiers = "es-w360dp-h740dp-port") class SpanishOnlineScreensTest : OnlineScreensBase("es")
