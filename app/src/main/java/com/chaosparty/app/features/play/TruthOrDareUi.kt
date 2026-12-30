package com.chaosparty.app.features.play

import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.TruthOrDareEngine
import com.chaosparty.app.domain.engine.games.TruthOrDareState
import com.chaosparty.app.domain.model.PartySession
import kotlinx.coroutines.delay

@Composable
fun TruthOrDareGame(engine: TruthOrDareEngine, session: PartySession, onSpinWheel: (String) -> Unit) {
    val s by engine.state.collectAsStateWithLifecycle()
    val player = engine.getCurrentPlayer() ?: return
    val feedback = LocalFeedback.current
    when (s.core.phase) {
        GamePhase.READY -> NextPlayerSpin(s, player.name, key = "${s.core.round}-${s.core.turn}") {
            GradientButton(stringResource(R.string.tod_ready), onClick = engine::beginTurn, modifier = Modifier.fillMaxWidth())
        }
        GamePhase.WAITING_FOR_INPUT -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerAvatar(player, 48.dp); Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.tod_choose, player.name), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            }
            Spacer(Modifier.height(16.dp))
            BigChoice(stringResource(R.string.tod_truth), "🗣️", pluralStringResource(R.plurals.tod_points, 1, 1), Palette.ocean, Modifier.weight(1f)) { engine.choose(TruthOrDareEngine.TRUTH) }
            Spacer(Modifier.height(12.dp))
            BigChoice(stringResource(R.string.tod_dare), "😈", pluralStringResource(R.plurals.tod_points, 2, 2), Palette.sunset, Modifier.weight(1f)) { engine.choose(TruthOrDareEngine.DARE) }
            Spacer(Modifier.navigationBarsPadding())
        }
        GamePhase.PLAYING -> {
            if (!s.revealed) PassPhoneCover(player, session.settings.privacyCountdown, onReveal = engine::revealPrompt,
                message = stringResource(R.string.tod_only_player),
                hint = stringResource(if (s.choice == TruthOrDareEngine.DARE) R.string.tod_dare_coming else R.string.tod_truth_coming))
            else ChallengeView(engine, s, session, player.name)
        }
        GamePhase.ROUND_COMPLETED -> {
            val done = s.lastOutcome == "done"
            LaunchedEffect(s.core.turn, s.core.round) {
                feedback.sfx(if (done) Sfx.CORRECT else Sfx.WRONG); feedback.haptic(if (done) HapticKind.SUCCESS else HapticKind.ERROR)
            }
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(if (done) "🎉" else "🙈", fontSize = 96.sp)
                    GradientText(if (done) stringResource(R.string.tod_points_for, if (s.choice == TruthOrDareEngine.DARE) 2 else 1, player.name) else stringResource(R.string.tod_skipped, player.name),
                        MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(32.dp))
                    if (!done && session.settings.wheelEnabled) {
                        GradientButton(stringResource(R.string.tod_spin_wheel), onClick = { onSpinWheel(player.name) }, brush = Palette.sun, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                    }
                    val lastTurn = s.turnIndex + 1 >= s.order.size && s.core.round >= s.core.totalRounds
                    GradientButton(stringResource(if (lastTurn) R.string.finish_game else R.string.tod_next_player), onClick = engine::nextRound, modifier = Modifier.fillMaxWidth())
                }
                if (done) Confetti(key = "${s.core.round}-${s.core.turn}", count = 50)
            }
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
    }
}

/** Slot-machine style name shuffle that lands on the selected player. */
@Composable
fun NextPlayerSpin(s: TruthOrDareState, finalName: String, key: Any, action: @Composable () -> Unit) {
    val names = s.core.players.map { it.name }
    var shown by remember(key) { mutableStateOf(names.random()) }
    var landed by remember(key) { mutableStateOf(false) }
    val feedback = LocalFeedback.current
    LaunchedEffect(key) {
        var d = 50L
        repeat(14) { shown = names.random(); feedback.sfx(Sfx.SPIN); delay(d); d += 15 }
        shown = finalName; landed = true; feedback.sfx(Sfx.GO); feedback.haptic(HapticKind.HEAVY)
    }
    val player = s.core.players.firstOrNull { it.name == shown }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.tod_round_turn, s.core.round, s.turnIndex + 1, s.order.size), style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(24.dp))
        player?.let { PlayerAvatar(it, 120.dp, ring = if (landed) Palette.Yellow else null) }
        Spacer(Modifier.height(16.dp))
        GradientText(shown, MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(if (landed) R.string.tod_you_are_up else R.string.tod_choosing), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(40.dp))
        AnimatedVisibility(landed, enter = fadeIn() + slideInVertically { it }) { Box(Modifier.fillMaxWidth()) { action() } }
    }
}

@Composable
private fun BigChoice(title: String, emoji: String, sub: String, brush: androidx.compose.ui.graphics.Brush, modifier: Modifier, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = title)
    val tilt by t.animateFloat(-3f, 3f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "tilt")
    ChaosCard(modifier.fillMaxWidth(), brush = brush, onClick = onClick, padding = PaddingValues(24.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(emoji, fontSize = 64.sp, modifier = Modifier.graphicsLayerRotation(tilt))
                Text(title, style = MaterialTheme.typography.displayMedium, color = Color.White)
                Text(sub, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f))
            }
        }
    }
}

private fun Modifier.graphicsLayerRotation(deg: Float) = this.then(Modifier.graphicsLayer { rotationZ = deg })

@Composable
private fun ChallengeView(engine: TruthOrDareEngine, s: TruthOrDareState, session: PartySession, name: String) {
    val prompt = s.prompt ?: return
    val context = LocalContext.current
    val isDare = s.choice == TruthOrDareEngine.DARE
    val pid = s.currentPlayerId ?: return
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            PromptCard(stringResource(if (isDare) R.string.tod_dare_label else R.string.tod_truth_label, name, categoryLabel(prompt.category)), prompt.text,
                emoji = if (isDare) "😈" else "🗣️", brush = if (isDare) Palette.sunset else Palette.ocean)
            Spacer(Modifier.height(16.dp))
            if (session.settings.timerEnabled) {
                TimerBar(session.settings.timerSeconds, key = "${s.core.round}-${s.core.turn}", paused = s.core.paused, onTimeout = {})
                Spacer(Modifier.height(16.dp))
            }
            val shareText = stringResource(if (isDare) R.string.tod_share_dare else R.string.tod_share_truth, prompt.text)
            val shareTitle = stringResource(R.string.tod_share_chooser)
            TextButton(onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }, shareTitle))
            }) { Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tod_share_button)) }
        }
        BottomActions {
            GradientButton(stringResource(R.string.tod_done), onClick = { engine.submitAnswer(pid, "done") }, modifier = Modifier.fillMaxWidth(), brush = Palette.primary)
            SkipButton(engine.skipsLeft(pid), label = stringResource(R.string.tod_skip)) { engine.skipTurn() }
        }
    }
}
