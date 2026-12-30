package com.chaosparty.app.features.play

import com.chaosparty.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.GROUP_SKIP_KEY
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.PartySession
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.model.VotingMode
import kotlinx.coroutines.delay

// ===================== WHO'S MOST LIKELY =====================

@Composable
fun MostLikelyGame(engine: MostLikelyEngine, session: PartySession) {
    val s by engine.state.collectAsStateWithLifecycle()
    val q = s.question?.text ?: stringResource(R.string.ml_default_question)
    when (s.core.phase) {
        GamePhase.WAITING_FOR_INPUT -> {
            if (s.votingMode == VotingMode.PASS_PHONE) {
                val voter = s.currentVoter ?: return
                if (s.handoff) {
                    PassPhoneCover(voter, session.settings.privacyCountdown, onReveal = engine::acknowledgeHandoff,
                        hint = stringResource(R.string.ml_vote_hint, s.votes.size + 1, s.core.players.size))
                } else Column(Modifier.fillMaxSize()) {
                    PromptCard(stringResource(R.string.ml_vote_secretly, voter.name), q, Modifier.padding(16.dp), emoji = "🤫")
                    PlayerPickGrid(s.core.players, onPick = { engine.submitAnswer(voter.id, it.id.toString()) }, modifier = Modifier.weight(1f))
                }
            } else GroupVote(engine, s, q)
        }
        GamePhase.REVEAL -> MostLikelyReveal(engine, s, q)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
    }
}

@Composable
private fun GroupVote(engine: MostLikelyEngine, s: MostLikelyState, q: String) {
    Column(Modifier.fillMaxSize()) {
        PromptCard(stringResource(R.string.ml_group_prompt), q, Modifier.padding(16.dp), emoji = "👉")
        Text(stringResource(R.string.ml_group_counted, s.groupTotal, s.core.players.size),
            style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.core.players, key = { it.id }) { p ->
                val n = s.groupVotes[p.id] ?: 0
                ChaosCard(Modifier.fillMaxWidth(), onClick = { engine.adjustGroupVote(p.id, +1) }, padding = PaddingValues(10.dp), glow = if (n > 0) Palette.Pink else null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlayerAvatar(p, 40.dp); Spacer(Modifier.width(12.dp))
                        Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                        RoundIconButton("−", enabled = n > 0, size = 36.dp) { engine.adjustGroupVote(p.id, -1) }
                        Text("$n", style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, modifier = Modifier.widthIn(min = 36.dp), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        BottomActions {
            GradientButton(stringResource(R.string.ml_reveal), onClick = { engine.finishGroupVote() }, enabled = s.groupTotal > 0, modifier = Modifier.fillMaxWidth())
            SkipButton(engine.skipsLeft(GROUP_SKIP_KEY)) { engine.skipTurn() }
        }
    }
}

@Composable
fun SkipButton(left: Int, label: String? = null, onSkip: () -> Unit) {
    val text = label ?: stringResource(R.string.skip_question)
    TextButton(onClick = onSkip, enabled = left > 0, modifier = Modifier.fillMaxWidth()) {
        Text(if (left > 0) stringResource(R.string.skip_left, text, left) else stringResource(R.string.no_skips_left), color = Chaos.colors.textSecondary)
    }
}

@Composable
private fun MostLikelyReveal(engine: MostLikelyEngine, s: MostLikelyState, q: String) {
    val result = s.result ?: return
    val feedback = LocalFeedback.current
    var revealed by remember(s.core.round) { mutableStateOf(false) }
    LaunchedEffect(s.core.round) { feedback.sfx(Sfx.REVEAL); delay(1300); revealed = true; feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.SUCCESS) }
    val winners = result.winners.mapNotNull(s.core::player)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(q, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                AnimatedContent(revealed, transitionSpec = { (scaleIn(initialScale = 0.3f) + fadeIn()) togetherWith fadeOut() }, label = "reveal") { show ->
                    if (!show) DrumRoll()
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) { winners.forEach { PlayerAvatar(it, 96.dp, ring = Palette.Gold) } }
                        Spacer(Modifier.height(12.dp))
                        GradientText(
                            when { winners.isEmpty() -> stringResource(R.string.ml_no_votes); winners.size == 1 -> winners[0].name; else -> stringResource(R.string.ml_tie) },
                            MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center,
                        )
                        if (winners.size > 1) Text(winners.joinToString(" & ") { it.name }, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(24.dp))
                if (revealed) VoteBars(s.core.players, result.counts, result.totalVotes)
                if (revealed && s.votingMode == VotingMode.PASS_PHONE) {
                    Spacer(Modifier.height(12.dp))
                    val readers = s.votes.filterValues { it in result.winners }.keys.mapNotNull(s.core::player)
                    if (readers.isNotEmpty()) Text(stringResource(R.string.ml_read_room, readers.joinToString { it.name }), style = MaterialTheme.typography.bodyMedium, color = Palette.Green, textAlign = TextAlign.Center)
                }
            }
            BottomActions {
                GradientButton(stringResource(if (s.core.round >= s.core.totalRounds) R.string.finish_game else R.string.next_question), onClick = engine::nextRound, enabled = revealed, modifier = Modifier.fillMaxWidth())
            }
        }
        if (revealed) Confetti(key = s.core.round, count = 60)
    }
}

@Composable
fun DrumRoll() {
    val t = rememberInfiniteTransition(label = "drum")
    val scale by t.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(220), RepeatMode.Reverse), label = "s")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🥁", fontSize = 96.sp, modifier = Modifier.scale(scale))
        Text(stringResource(R.string.ml_counting), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.textSecondary)
    }
}

@Composable
private fun VoteBars(players: List<Player>, counts: Map<Long, Int>, total: Int) {
    val sorted = players.sortedByDescending { counts[it.id] ?: 0 }.filter { (counts[it.id] ?: 0) > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sorted.forEachIndexed { i, p ->
            val n = counts[p.id] ?: 0
            val target = if (total == 0) 0f else n / total.toFloat()
            val frac = remember { Animatable(0f) }
            LaunchedEffect(target) { delay(i * 120L); frac.animateTo(target, tween(700, easing = FastOutSlowInEasing)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerAvatar(p, 32.dp); Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).height(28.dp).clip(RoundedCornerShape(50)).background(Chaos.colors.text.copy(alpha = 0.08f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac.value).clip(RoundedCornerShape(50)).background(Palette.primary))
                    Text(p.name, style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
                }
                Text(" $n", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.width(36.dp))
            }
        }
    }
}

// ===================== WOULD YOU RATHER =====================

@Composable
fun WouldYouRatherGame(engine: WouldYouRatherEngine, session: PartySession) {
    val s by engine.state.collectAsStateWithLifecycle()
    val a = s.question?.text ?: stringResource(R.string.wyr_option_a)
    val b = s.question?.alt ?: stringResource(R.string.wyr_option_b)
    when (s.core.phase) {
        GamePhase.WAITING_FOR_INPUT -> {
            val voter = s.currentVoter
            if (s.votingMode == VotingMode.PASS_PHONE && voter != null && s.handoff) {
                PassPhoneCover(voter, session.settings.privacyCountdown, onReveal = engine::acknowledgeHandoff,
                    hint = stringResource(R.string.wyr_vote_hint, s.votes.size + 1, s.core.players.size))
            } else Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(if (s.votingMode == VotingMode.PASS_PHONE) stringResource(R.string.wyr_title_named, voter?.name.orEmpty()) else stringResource(R.string.wyr_title),
                    style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
                Spacer(Modifier.height(16.dp))
                ChoiceCard("A", a, Palette.ocean, Modifier.weight(1f), count = if (s.votingMode == VotingMode.GROUP) s.groupA else null,
                    onMinus = { engine.adjustGroup("A", -1) }) {
                    if (s.votingMode == VotingMode.PASS_PHONE) voter?.let { engine.submitAnswer(it.id, "A") } else engine.adjustGroup("A", +1)
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.wyr_or), style = MaterialTheme.typography.headlineMedium, color = Palette.Yellow)
                }
                ChoiceCard("B", b, Palette.sunset, Modifier.weight(1f), count = if (s.votingMode == VotingMode.GROUP) s.groupB else null,
                    onMinus = { engine.adjustGroup("B", -1) }) {
                    if (s.votingMode == VotingMode.PASS_PHONE) voter?.let { engine.submitAnswer(it.id, "B") } else engine.adjustGroup("B", +1)
                }
                if (s.votingMode == VotingMode.GROUP) {
                    Spacer(Modifier.height(12.dp))
                    GradientButton(stringResource(R.string.wyr_show_results, s.groupA + s.groupB, s.core.players.size), onClick = { engine.finishGroupVote() },
                        enabled = s.groupA + s.groupB > 0, modifier = Modifier.fillMaxWidth())
                }
                if (s.votes.isEmpty() && s.groupA + s.groupB == 0) SkipButton(engine.skipsLeft(GROUP_SKIP_KEY)) { engine.skipTurn() }
            }
        }
        GamePhase.REVEAL -> WyrReveal(engine, s, a, b)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
    }
}

@Composable
private fun ChoiceCard(letter: String, text: String, brush: Brush, modifier: Modifier, count: Int?, onMinus: () -> Unit, onClick: () -> Unit) {
    ChaosCard(modifier.fillMaxWidth(), brush = brush, onClick = onClick, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                Text(letter, style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
            Spacer(Modifier.weight(1f))
            if (count != null) {
                RoundIconButton("−", enabled = count > 0, size = 36.dp, color = Color.White) { onMinus() }
                Text("  $count", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(text, style = MaterialTheme.typography.headlineSmall, color = Color.White)
    }
}

@Composable
private fun WyrReveal(engine: WouldYouRatherEngine, s: WouldYouRatherState, a: String, b: String) {
    val r = s.result ?: return
    val feedback = LocalFeedback.current
    LaunchedEffect(s.core.round) { feedback.sfx(Sfx.REVEAL); feedback.haptic(HapticKind.SUCCESS) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.wyr_spoken), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            Spacer(Modifier.height(16.dp))
            PercentBar(a, r.percentA, r.a, Palette.ocean, r.popular == "A")
            Spacer(Modifier.height(12.dp))
            PercentBar(b, r.percentB, r.b, Palette.sunset, r.popular == "B")
            Spacer(Modifier.height(16.dp))
            Text(
                when (r.popular) { "A" -> stringResource(R.string.wyr_most_popular, a); "B" -> stringResource(R.string.wyr_most_popular, b); else -> stringResource(R.string.wyr_split) },
                style = MaterialTheme.typography.titleLarge, color = Palette.Yellow,
            )
            if (s.votingMode == VotingMode.PASS_PHONE) {
                Spacer(Modifier.height(16.dp))
                s.core.players.forEach { p ->
                    val v = s.votes[p.id] ?: return@forEach
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlayerAvatar(p, 32.dp); Spacer(Modifier.width(8.dp))
                        Text(p.name, style = MaterialTheme.typography.titleSmall, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                        Text(v + if (r.popular == v) "  +1" else "", style = MaterialTheme.typography.titleSmall, color = if (r.popular == v) Palette.Green else Chaos.colors.textSecondary)
                    }
                }
            }
        }
        BottomActions {
            GradientButton(stringResource(if (s.core.round >= s.core.totalRounds) R.string.finish_game else R.string.next_question), onClick = engine::nextRound, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PercentBar(label: String, percent: Int, votes: Int, brush: Brush, winner: Boolean) {
    val frac = remember { Animatable(0f) }
    LaunchedEffect(percent) { frac.animateTo(percent / 100f, tween(900, easing = FastOutSlowInEasing)) }
    val shown = (frac.value * 100).toInt()
    ChaosCard(Modifier.fillMaxWidth(), glow = if (winner) Palette.Yellow else null) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(50)).background(Chaos.colors.text.copy(alpha = 0.08f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac.value).clip(RoundedCornerShape(50)).background(brush))
            Text("$shown%", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp))
            Text(pluralStringResource(R.plurals.wyr_votes, votes, votes), style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp))
        }
    }
}
