package com.chaosparty.app.ui

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import com.chaosparty.app.TestData
import com.chaosparty.app.core.design.ChaosTheme
import com.chaosparty.app.core.design.PassPhoneCover
import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.content.PromptI18n
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.data.repository.toPrompt
import com.chaosparty.app.domain.engine.games.MostLikelyEngine
import com.chaosparty.app.domain.engine.games.WouldYouRatherEngine
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.features.charades.CharadesContent
import com.chaosparty.app.features.party.DraftFactory
import com.chaosparty.app.features.party.PlayerListEditor
import com.chaosparty.app.features.play.MostLikelyGame
import com.chaosparty.app.features.play.WouldYouRatherGame
import com.chaosparty.app.record.saveShot
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Key screens rendered in a language at 360 dp width (the smallest common phone). Screenshots go to
 * app/build/screens/locale-<lang>-*.png; every visible text node is checked for clipped / overflowing lines.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class LocaleScreensBase(private val lang: String) {
    @get:Rule val rule = createComposeRule()
    private val root = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.exists() }

    @Before fun translations() = PromptI18n.install { p -> File(root, p).takeIf { it.exists() }?.readText() }

    private fun prompts(file: String, game: GameId, n: Int) =
        ContentSeeder.parse(Json { ignoreUnknownKeys = true }.decodeFromString<List<RawPrompt>>(File(root, "content/$file.json").readText()), game)
            .filter { it.contentRating == "kids" }.take(n).mapIndexed { i, q -> q.copy(questionId = i + 1L).toPrompt(lang) }

    private val players = listOf("Aarav", "Meenakshi", "Lucía", "Subramaniyapuram").mapIndexed { i, n -> Player(i + 1L, n) }
    private fun session(s: PartySettings) = PartySession(1, "Test", PartyType.FRIENDS, 0, null, 0, PartySession.STATUS_ACTIVE, s, null)

    /** Names use the 16-character maximum. No Text may be cut off: every text layout must fit its box (overflow would mean clipped or ellipsized text). */
    private fun assertNoClippedText(screen: String) {
        rule.onAllNodes(SemanticsMatcher("has text layout") { it.config.contains(SemanticsActions.GetTextLayoutResult) })
            .fetchSemanticsNodes().forEach { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
                // Emoji avatars/badges are decorative glyphs drawn into small fixed boxes; only real words are checked.
                results.filter { r -> r.layoutInput.text.any { it.isLetter() } }.forEach { r ->
                    // Width overflow = text cut at the side; an ellipsized last line = text cut by maxLines.
                    // (Height overflow alone is ignored: Robolectric's font metrics add a few px of line padding.)
                    // (didOverflowWidth is not used: it reports sub-pixel rounding even for short English labels.)
                    val widest = (0 until r.lineCount).maxOfOrNull { r.getLineRight(it) - r.getLineLeft(it) } ?: 0f
                    val cut = widest > r.size.width + 2f || (r.lineCount > 0 && r.isLineEllipsized(r.lineCount - 1))
                    assertFalse("$lang/$screen clipped (line $widest px > box ${r.size.width} px): ${r.layoutInput.text}", cut)
                }
            }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        assertNoClippedText(name)
        saveShot(rule.onRoot().captureToImage().asAndroidBitmap(), "locale-$lang-$name")
    }

    @Test fun `pass the phone cover`() {
        rule.setContent { ChaosTheme { PassPhoneCover(players[3], countdownSeconds = 0, onReveal = {}) } }
        shot("pass-phone")
    }

    @Test fun `player editor`() {
        rule.setContent { ChaosTheme { PlayerListEditor(DraftFactory.defaults(3), emptyMap(), {}) } }
        shot("player-editor")
    }

    @Test fun `who's most likely vote with a translated prompt`() {
        val engine = MostLikelyEngine(players, PartySettings(rounds = 1, privacyCountdown = 0), prompts("most_likely", GameId.MOST_LIKELY, 20), Random(3))
            .apply { initializeGame(); startGame() }
        rule.setContent { ChaosTheme { MostLikelyGame(engine, session(PartySettings(privacyCountdown = 0))) } }
        shot("most-likely-cover")
        rule.onAllNodes(hasClickAction()).onFirst().performClick()
        shot("most-likely-vote")
        if (lang != "en") assertNotEquals(prompts("most_likely", GameId.MOST_LIKELY, 1).first().text, "Who is most likely to sleep during a movie?")
    }

    @Test fun `would you rather with translated options`() {
        val engine = WouldYouRatherEngine(players, PartySettings(rounds = 1, privacyCountdown = 0), prompts("would_you_rather", GameId.WOULD_YOU_RATHER, 20), Random(5))
            .apply { initializeGame(); startGame() }
        rule.setContent { ChaosTheme { WouldYouRatherGame(engine, session(PartySettings(privacyCountdown = 0))) } }
        shot("would-you-rather")
    }

    @Test fun `tilt charades deck picker`() {
        rule.mainClock.autoAdvance = false
        rule.setContent { ChaosTheme { CharadesContent(AgeTier.KIDS, onBack = {}, clipBackend = null) } }
        rule.mainClock.advanceTimeBy(500)
        shot("charades-decks")
    }
}

@Config(qualifiers = "ta-w360dp-h640dp-port") class TamilScreensTest : LocaleScreensBase("ta")
@Config(qualifiers = "ml-w360dp-h640dp-port") class MalayalamScreensTest : LocaleScreensBase("ml")
@Config(qualifiers = "es-w360dp-h640dp-port") class SpanishScreensTest : LocaleScreensBase("es")
@Config(qualifiers = "en-w360dp-h640dp-port") class EnglishScreensTest : LocaleScreensBase("en")
