package com.chaosparty.app.features.play

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chaosparty.app.R
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.GROUP_SKIP_KEY
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.PartySession

@Composable
fun BluffTriviaGame(engine: BluffTriviaEngine, session: PartySession) {
    val s by engine.state.collectAsStateWithLifecycle()
    val question = s.question?.text.orEmpty()
    when (s.core.phase) {
        GamePhase.WAITING_FOR_INPUT -> {
            val player = s.currentPlayer ?: return
            val total = s.order.size
            if (s.handoff) {
                PassPhoneCover(
                    player, session.settings.privacyCountdown, onReveal = engine::acknowledgeHandoff,
                    hint = if (s.step == BluffStep.WRITE) stringResource(R.string.bluff_write_hint, s.index + 1, total)
                    else stringResource(R.string.bluff_vote_hint, s.index + 1, total),
                )
            } else if (s.step == BluffStep.WRITE) {
                WriteFake(engine, s, question)
            } else {
                VoteAnswer(engine, s, question)
            }
        }
        GamePhase.REVEAL -> BluffReveal(engine, s, question)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
    }
}

@Composable
private fun WriteFake(engine: BluffTriviaEngine, s: BluffState, question: String) {
    val player = s.currentPlayer ?: return
    var text by remember(s.core.round, player.id) { mutableStateOf("") }
    var error by remember(s.core.round, player.id) { mutableStateOf<FakeCheck?>(null) }
    val feedback = LocalFeedback.current
    fun submit() {
        val result = engine.submitFake(player.id, text)
        if (result == FakeCheck.OK) feedback.haptic(HapticKind.TAP) else { error = result; feedback.haptic(HapticKind.ERROR) }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            PromptCard(stringResource(R.string.bluff_question), question, emoji = "🎭")
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.bluff_write_title, player.name), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
            Text(stringResource(R.string.bluff_write_body), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(BluffRules.MAX_FAKE_LENGTH); error = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.bluff_fake_label)) },
                isError = error != null,
                supportingText = error?.let { e -> { Text(fakeError(e), color = Palette.Orange) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.bluff_rules, BluffRules.TRUTH_POINTS, BluffRules.FOOL_POINTS),
                style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        }
        BottomActions(Modifier.imePadding()) {
            GradientButton(stringResource(R.string.bluff_submit), onClick = { submit() }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth())
            if (s.fakes.isEmpty()) SkipButton(engine.skipsLeft(GROUP_SKIP_KEY)) { engine.skipTurn() }
        }
    }
}

@Composable
private fun fakeError(e: FakeCheck): String = when (e) {
    FakeCheck.BLANK -> stringResource(R.string.bluff_err_blank)
    FakeCheck.TOO_LONG -> stringResource(R.string.bluff_err_long, BluffRules.MAX_FAKE_LENGTH)
    FakeCheck.MATCHES_TRUTH -> stringResource(R.string.bluff_err_truth)
    FakeCheck.BLOCKED -> stringResource(R.string.bluff_err_blocked)
    FakeCheck.OK -> ""
}

@Composable
private fun VoteAnswer(engine: BluffTriviaEngine, s: BluffState, question: String) {
    val player = s.currentPlayer ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PromptCard(stringResource(R.string.bluff_vote_title, player.name), question, emoji = "🤔")
        s.options.forEach { o ->
            val mine = player.id in o.authors
            ChaosCard(
                Modifier.fillMaxWidth(),
                onClick = if (mine) null else ({ engine.submitAnswer(player.id, o.id.toString()) }),
                padding = PaddingValues(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.text, style = MaterialTheme.typography.titleLarge,
                        color = Chaos.colors.text.copy(alpha = if (mine) 0.4f else 1f), modifier = Modifier.weight(1f))
                    if (mine) Text(stringResource(R.string.bluff_yours), style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun BluffReveal(engine: BluffTriviaEngine, s: BluffState, question: String) {
    val feedback = LocalFeedback.current
    LaunchedEffect(s.core.round) { feedback.sfx(Sfx.REVEAL); feedback.haptic(HapticKind.SUCCESS) }
    val tally = BluffRules.tally(s.votes)
    val points = s.core.log.lastOrNull { it.round == s.core.round }?.points.orEmpty()
    fun names(ids: Collection<Long>) = ids.mapNotNull { s.core.player(it)?.name }.joinToString(", ")
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(question, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.textSecondary)
            val ordered = s.options.sortedWith(compareByDescending<BluffOption> { it.isTruth }.thenByDescending { tally[it.id] ?: 0 })
            ordered.forEach { o ->
                val voters = s.votes.filterValues { it == o.id }.keys
                ChaosCard(Modifier.fillMaxWidth(), brush = if (o.isTruth) Palette.sun else null, glow = if (o.isTruth) Palette.Yellow else null) {
                    if (o.isTruth) Text(stringResource(R.string.bluff_truth_was).uppercase(), style = MaterialTheme.typography.labelLarge, color = Palette.Midnight)
                    Text(o.text, style = MaterialTheme.typography.headlineSmall, color = if (o.isTruth) Palette.Midnight else Chaos.colors.text)
                    if (!o.isTruth) Text(stringResource(R.string.bluff_written_by, names(o.authors)), style = MaterialTheme.typography.bodySmall, color = Palette.Pink)
                    Text(
                        if (voters.isEmpty()) stringResource(R.string.bluff_nobody) else stringResource(R.string.bluff_picked_by, names(voters)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (o.isTruth) Palette.Midnight.copy(alpha = 0.8f) else Chaos.colors.textSecondary,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.bluff_round_points), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            s.core.players.sortedByDescending { points[it.id] ?: 0 }.forEach { p ->
                val n = points[p.id] ?: 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlayerAvatar(p, 32.dp); Spacer(Modifier.width(8.dp))
                    Text(p.name, style = MaterialTheme.typography.titleSmall, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                    Text("+$n", style = MaterialTheme.typography.titleMedium, color = if (n > 0) Palette.Green else Chaos.colors.textSecondary)
                }
            }
        }
        BottomActions {
            GradientButton(
                stringResource(if (s.core.round >= s.core.totalRounds) R.string.finish_game else R.string.next_question),
                onClick = engine::nextRound, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (points.values.any { it > 0 }) Confetti(key = s.core.round, count = 40)
}
