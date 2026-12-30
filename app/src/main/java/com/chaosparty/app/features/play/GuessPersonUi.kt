package com.chaosparty.app.features.play

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chaosparty.app.R
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.GROUP_SKIP_KEY
import com.chaosparty.app.domain.engine.games.GuessPersonEngine
import com.chaosparty.app.domain.engine.games.GuessPersonState
import com.chaosparty.app.domain.engine.games.GuessStage
import com.chaosparty.app.domain.model.PartySession
import com.chaosparty.app.domain.model.VotingMode
import com.chaosparty.app.domain.rules.ContentModerator
import kotlinx.coroutines.delay

@Composable
fun GuessPersonGame(engine: GuessPersonEngine, session: PartySession, moderate: (String) -> ContentModerator.Result.Rejected?) {
    val s by engine.state.collectAsStateWithLifecycle()
    when (s.stage) {
        GuessStage.HANDOFF_SECRET -> {
            val picker = s.currentPicker ?: return
            PassPhoneCover(picker, session.settings.privacyCountdown, onReveal = engine::acknowledgeHandoff,
                hint = stringResource(R.string.gp_private_turn, s.pickerIndex + 1, s.core.players.size))
        }
        GuessStage.PICK_CLUES -> if (s.isSecretTurn) SecretPicker(engine, s, moderate) else DecoyPicker(engine, s)
        GuessStage.HANDOFF_GROUP -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("🕵️", fontSize = 96.sp)
            GradientText(stringResource(R.string.gp_gather), MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(pluralStringResource(R.plurals.gp_gather_body, s.chosenClues.size, s.chosenClues.size),
                style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            GradientButton(stringResource(R.string.gp_reveal_first), onClick = engine::acknowledgeHandoff, modifier = Modifier.fillMaxWidth())
        }
        GuessStage.CLUES -> CluesView(engine, s, session)
        GuessStage.GUESS_HANDOFF -> {
            val g = engine.getCurrentPlayer() ?: return
            PassPhoneCover(g, session.settings.privacyCountdown, onReveal = engine::acknowledgeHandoff, hint = stringResource(R.string.gp_guess_secret))
        }
        GuessStage.GUESSING -> {
            val g = engine.getCurrentPlayer() ?: return
            Column(Modifier.fillMaxSize()) {
                ClueList(s, Modifier.padding(16.dp))
                Text(if (s.votingMode == VotingMode.PASS_PHONE) stringResource(R.string.gp_who_is_it, g.name) else stringResource(R.string.gp_who_guess, g.name),
                    style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, modifier = Modifier.padding(horizontal = 16.dp))
                PlayerPickGrid(s.core.players.filter { it.id != g.id }, onPick = { engine.submitAnswer(g.id, it.id.toString()) }, modifier = Modifier.weight(1f))
            }
        }
        GuessStage.REVEAL -> GuessReveal(engine, s)
    }
}

@Composable
private fun SecretPicker(engine: GuessPersonEngine, s: GuessPersonState, moderate: (String) -> ContentModerator.Result.Rejected?) {
    var custom by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<ContentModerator.Result.Rejected?>(null) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            PromptCard(stringResource(R.string.gp_secret_title), pluralStringResource(R.plurals.gp_secret_body, s.cluesNeeded, s.cluesNeeded), emoji = "🤫")
            Spacer(Modifier.height(16.dp))
            s.clueOptions.forEach { c ->
                val on = c.text in s.chosenClues
                ChaosChip(c.text, on, { engine.toggleClue(c.text) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), accent = Palette.Pink)
            }
            s.chosenClues.filter { ch -> s.clueOptions.none { it.text == ch } }.forEach { c ->
                ChaosChip("✍️ $c", true, { engine.toggleClue(c) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), accent = Palette.Pink)
            }
            TextButton(onClick = engine::shuffleClueOptions) { Text(stringResource(R.string.gp_shuffle)) }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.gp_write_own), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(custom, { custom = it.take(120); error = null }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.gp_placeholder)) },
                    isError = error != null, supportingText = error?.let { e -> { Text(e.localReason()) } }, singleLine = true)
                Spacer(Modifier.width(8.dp))
                RoundIconButton("+", enabled = custom.isNotBlank() && s.chosenClues.size < s.cluesNeeded) {
                    val e = moderate(custom)
                    if (e != null) error = e else if (engine.addCustomClue(custom)) custom = ""
                }
            }
        }
        BottomActions {
            GradientButton(stringResource(R.string.gp_lock_in, s.chosenClues.size, s.cluesNeeded), onClick = { engine.confirmClues() },
                enabled = s.chosenClues.size == s.cluesNeeded, modifier = Modifier.fillMaxWidth())
            SkipButton(engine.skipsLeft(GROUP_SKIP_KEY), label = stringResource(R.string.gp_skip_secret)) { engine.skipTurn() }
        }
    }
}

/** Non-secret players pick clues too, purely as cover; nothing is stored. */
@Composable
private fun DecoyPicker(engine: GuessPersonEngine, s: GuessPersonState) {
    var picks by remember(s.pickerIndex) { mutableStateOf(setOf<String>()) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            PromptCard(stringResource(R.string.gp_decoy_title), pluralStringResource(R.plurals.gp_decoy_body, s.cluesNeeded, s.cluesNeeded), emoji = "😇", brush = Palette.ocean)
            Spacer(Modifier.height(16.dp))
            s.clueOptions.forEach { c ->
                val on = c.text in picks
                ChaosChip(c.text, on, {
                    picks = if (on) picks - c.text else if (picks.size < s.cluesNeeded) picks + c.text else picks
                }, Modifier.fillMaxWidth().padding(vertical = 4.dp), accent = Palette.Cyan)
            }
        }
        BottomActions {
            GradientButton(stringResource(R.string.gp_done, picks.size, s.cluesNeeded), onClick = { engine.confirmClues() }, enabled = picks.size == s.cluesNeeded, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ClueList(s: GuessPersonState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.chosenClues.take(s.revealedCount).forEachIndexed { i, c ->
            ChaosCard(Modifier.fillMaxWidth(), brush = if (i == s.revealedCount - 1) Palette.party else null, padding = PaddingValues(14.dp)) {
                Text(stringResource(R.string.gp_clue_n, i + 1), style = MaterialTheme.typography.labelMedium, color = if (i == s.revealedCount - 1) Color.White else Palette.Pink)
                Text(c, style = MaterialTheme.typography.titleLarge, color = if (i == s.revealedCount - 1) Color.White else Chaos.colors.text)
            }
        }
    }
}

@Composable
private fun CluesView(engine: GuessPersonEngine, s: GuessPersonState, session: PartySession) {
    val feedback = LocalFeedback.current
    LaunchedEffect(s.revealedCount) { feedback.sfx(Sfx.REVEAL) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.gp_who), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            Spacer(Modifier.height(12.dp))
            ClueList(s)
            if (session.settings.timerEnabled) {
                Spacer(Modifier.height(16.dp))
                TimerBar(session.settings.timerSeconds, key = "clues-${s.core.round}", paused = s.core.paused, onTimeout = { engine.startGuessing() })
            }
        }
        BottomActions {
            if (s.revealedCount < s.chosenClues.size) GradientButton(stringResource(R.string.gp_next_clue, s.revealedCount, s.chosenClues.size), onClick = { engine.revealNextClue() }, modifier = Modifier.fillMaxWidth())
            GhostButton(stringResource(R.string.gp_start_guessing), onClick = { engine.startGuessing() }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun GuessReveal(engine: GuessPersonEngine, s: GuessPersonState) {
    val secret = s.core.player(s.secretId) ?: return
    val feedback = LocalFeedback.current
    var shown by remember(s.core.round) { mutableStateOf(false) }
    LaunchedEffect(s.core.round) { delay(1200); shown = true; feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.SUCCESS) }
    val correct = s.correctGuessers
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedContent(shown, transitionSpec = { (scaleIn(initialScale = 0.2f) + fadeIn()) togetherWith fadeOut() }, label = "secret") { on ->
                    if (!on) DrumRoll() else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.gp_it_was), style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary)
                        PlayerAvatar(secret, 120.dp, ring = Palette.Gold)
                        GradientText(secret.name, MaterialTheme.typography.displayMedium)
                    }
                }
                if (shown) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        when { correct.isEmpty() -> stringResource(R.string.gp_nobody); correct.size == s.guessers.size -> stringResource(R.string.gp_everyone); else -> stringResource(R.string.gp_some, correct.size, s.guessers.size) },
                        style = MaterialTheme.typography.titleLarge, color = Palette.Yellow, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    s.guessers.forEach { gid ->
                        val g = s.core.player(gid) ?: return@forEach
                        val target = s.core.player(s.guesses[gid])
                        val ok = gid in correct
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlayerAvatar(g, 32.dp); Spacer(Modifier.width(8.dp))
                            Text("${g.name} → ${target?.name ?: "?"}", style = MaterialTheme.typography.titleSmall, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                            Text(if (ok) "✓ +${GuessPersonEngine.CORRECT_POINTS}" else "✗", color = if (ok) Palette.Green else Palette.Red, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    val secretPts = s.core.log.lastOrNull()?.points?.get(secret.id) ?: 0
                    Text(stringResource(R.string.gp_earns, secret.name, secretPts), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary, modifier = Modifier.padding(top = 8.dp))
                }
            }
            BottomActions {
                GradientButton(stringResource(if (s.core.round >= s.core.totalRounds) R.string.finish_game else R.string.play_next_round), onClick = engine::nextRound, enabled = shown, modifier = Modifier.fillMaxWidth())
            }
        }
        if (shown) Confetti(key = s.core.round, count = 60)
    }
}
