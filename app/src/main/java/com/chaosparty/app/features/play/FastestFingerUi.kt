package com.chaosparty.app.features.play

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.GamePhase
import com.chaosparty.app.domain.engine.Ranking
import com.chaosparty.app.domain.engine.games.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

val FingerColors = listOf("PURPLE" to Palette.Purple, "PINK" to Palette.Pink, "ORANGE" to Palette.Orange, "YELLOW" to Palette.Yellow, "CYAN" to Palette.Cyan)

fun formatFinger(mode: FingerMode, value: Long, challenge: FingerChallenge? = null): String = when (mode) {
    FingerMode.TAP_RACE -> "$value taps"
    FingerMode.MEMORY -> "${FastestFingerEngine.memoryCorrect(value)} tiles"
    else -> "$value ms"
}

private fun nowMs() = System.nanoTime() / 1_000_000

/** Fires on finger-down (not release) for accurate reaction timing. */
private fun Modifier.onPress(key: Any, action: () -> Unit) = pointerInput(key) {
    awaitEachGesture { awaitFirstDown(); action() }
}

@Composable
fun FastestFingerGame(engine: FastestFingerEngine) {
    val s by engine.state.collectAsStateWithLifecycle()
    // Leaving mid-attempt (backgrounding) voids it so timing stays fair.
    LaunchedEffect(s.core.paused) { if (s.core.paused) engine.restartTurn() }
    val player = s.currentPlayer
    when (s.core.phase) {
        GamePhase.READY -> if (player != null) Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(s.mode.emoji, fontSize = 72.sp)
            Text(s.mode.label.uppercase(), style = MaterialTheme.typography.labelLarge, color = Palette.Yellow)
            Spacer(Modifier.height(16.dp))
            PlayerAvatar(player, 96.dp, ring = Palette.Pink)
            GradientText("${player.name}'s turn", MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(s.mode.instructions, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            GradientButton("I'M READY — GO!", onClick = { engine.startTurn() }, brush = Palette.sun, modifier = Modifier.fillMaxWidth())
            if (s.core.players.size > 1) TextButton(onClick = { engine.skipTurn() }, enabled = engine.skipsLeft(player.id) > 0) {
                Text("Sit this one out (${engine.skipsLeft(player.id)} skips left)", color = Chaos.colors.textSecondary)
            }
        }
        GamePhase.PLAYING -> {
            val ch = s.challenge ?: return
            val pid = player?.id ?: return
            val submit: (Long?) -> Unit = { v -> engine.submitAnswer(pid, v?.toString() ?: "fail") }
            key(pid, s.core.round) {
                when (ch.mode) {
                    FingerMode.REACTION -> ReactionTest(ch, submit)
                    FingerMode.TAP_RACE -> TapRace(ch, submit)
                    FingerMode.NUMBER -> NumberChallenge(ch, submit)
                    FingerMode.COLOR -> ColorReaction(ch, submit)
                    FingerMode.MEMORY -> MemoryTap(ch, submit)
                }
            }
        }
        GamePhase.REVEAL -> FingerResults(engine, s)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
    }
}

@Composable
private fun ReactionTest(ch: FingerChallenge, submit: (Long?) -> Unit) {
    val later = rememberDelayedSubmit(submit)
    val feedback = LocalFeedback.current
    var go by remember { mutableStateOf(false) }
    var goAt by remember { mutableLongStateOf(0L) }
    var result by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(ch.delayMs)
        if (!done) { go = true; withFrameNanos { goAt = it / 1_000_000 }; feedback.haptic(HapticKind.HEAVY) }
    }
    val bg by animateColorAsState(when { result != null && !go -> Palette.Red; go -> Palette.Green; else -> Color(0xFF3A2A6A) }, label = "rt")
    Box(
        Modifier.fillMaxSize().padding(16.dp).clip(RoundedCornerShape(32.dp)).background(bg).onPress(Unit) {
            if (done) return@onPress
            done = true
            if (!go) { result = "Too early! False start 🚫"; feedback.sfx(Sfx.WRONG); feedback.haptic(HapticKind.ERROR); later(null) }
            else {
                val ms = (nowMs() - goAt).coerceAtLeast(1)
                result = "$ms ms"; feedback.sfx(Sfx.CORRECT); later(ms)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(result ?: if (go) "TAP NOW!" else "WAIT…", style = MaterialTheme.typography.displayLarge, color = Color.White, textAlign = TextAlign.Center)
            if (result == null && !go) Text("Tap the moment it turns green", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
        }
    }
}

/** Shows the result for a beat, then submits exactly once. */
@Composable
private fun rememberDelayedSubmit(submit: (Long?) -> Unit): (Long?) -> Unit {
    var value by remember { mutableStateOf<Long?>(null) }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { delay(900); submit(value) } }
    return remember { { v: Long? -> if (!armed) { value = v; armed = true } } }
}

@Composable
private fun TapRace(ch: FingerChallenge, submit: (Long?) -> Unit) {
    val later = rememberDelayedSubmit(submit)
    val feedback = LocalFeedback.current
    var taps by remember { mutableIntStateOf(0) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var left by remember { mutableLongStateOf(ch.durationMs) }
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(startedAt) {
        if (startedAt == 0L) return@LaunchedEffect
        while (isActive && left > 0) { delay(50); left = (ch.durationMs - (nowMs() - startedAt)).coerceAtLeast(0) }
        finished = true; feedback.sfx(Sfx.GO); later(taps.toLong())
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(if (startedAt == 0L) "Tap the pad to start the clock" else "%.1fs".format(left / 1000f), style = MaterialTheme.typography.headlineMedium,
            color = if (left < 3000 && startedAt != 0L) Palette.Red else Chaos.colors.text, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(32.dp)).background(Palette.sun).onPress(Unit) {
                if (finished) return@onPress
                if (startedAt == 0L) startedAt = nowMs()
                taps++; feedback.haptic(HapticKind.TAP)
            },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$taps", style = MaterialTheme.typography.displayLarge.copy(fontSize = 120.sp), color = Color.White)
                Text(if (finished) "TIME!" else "TAP TAP TAP!", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            }
        }
    }
}

@Composable
private fun NumberChallenge(ch: FingerChallenge, submit: (Long?) -> Unit) {
    val later = rememberDelayedSubmit(submit)
    val feedback = LocalFeedback.current
    var idx by remember { mutableIntStateOf(0) }
    var penalty by remember { mutableLongStateOf(0L) }
    var wrong by remember { mutableStateOf<Int?>(null) }
    val start = remember { nowMs() }
    var finished by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("FIND", style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary)
        Text(if (finished) "✓" else "${ch.targets.getOrNull(idx)}", style = MaterialTheme.typography.displayLarge, color = Palette.Yellow)
        Text("${idx}/${ch.targets.size} found · penalty ${penalty / 1000}s", style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(16.dp))
        ch.grid.chunked(ch.gridSize).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    val isWrong = wrong == n
                    Box(
                        Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (isWrong) Palette.Red else Chaos.colors.surfaceHigh)
                            .onPress(n) {
                                if (finished) return@onPress
                                if (n == ch.targets[idx]) {
                                    feedback.sfx(Sfx.CLICK); feedback.haptic(HapticKind.TAP); idx++; wrong = null
                                    if (idx >= ch.targets.size) { finished = true; feedback.sfx(Sfx.CORRECT); later(nowMs() - start + penalty) }
                                } else { penalty += 1000; wrong = n; feedback.sfx(Sfx.WRONG); feedback.haptic(HapticKind.ERROR) }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text("$n", style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text) }
                }
            }
        }
    }
}

@Composable
private fun ColorReaction(ch: FingerChallenge, submit: (Long?) -> Unit) {
    val later = rememberDelayedSubmit(submit)
    val feedback = LocalFeedback.current
    var index by remember { mutableIntStateOf(-1) }
    var shownAt by remember { mutableLongStateOf(0L) }
    var hitThis by remember { mutableStateOf(false) }
    var total by remember { mutableLongStateOf(0L) }
    var hits by remember { mutableIntStateOf(0) }
    var mistakes by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val targetCount = ch.colorSequence.count { it == ch.targetColor }
    LaunchedEffect(Unit) {
        delay(1200)
        for (i in ch.colorSequence.indices) {
            index = i; hitThis = false; shownAt = nowMs()
            delay(ch.intervalMs)
        }
        finished = true
        val misses = targetCount - hits
        later(total + misses * 1000L + mistakes * 500L)
    }
    val (name, target) = FingerColors[ch.targetColor]
    val current = ch.colorSequence.getOrNull(index)
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tap only on", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.textSecondary)
        Text(name, style = MaterialTheme.typography.displayMedium, color = target)
        Text("Hits $hits/$targetCount · mistakes $mistakes", style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(32.dp))
                .background(current?.let { FingerColors[it].second } ?: Chaos.colors.surfaceHigh)
                .onPress(Unit) {
                    if (finished || current == null) return@onPress
                    if (current == ch.targetColor && !hitThis) {
                        hitThis = true; hits++; total += nowMs() - shownAt; feedback.sfx(Sfx.CORRECT); feedback.haptic(HapticKind.TAP)
                    } else { mistakes++; feedback.sfx(Sfx.WRONG); feedback.haptic(HapticKind.ERROR) }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(when { finished -> "DONE"; current == null -> "Get ready…"; hitThis -> "✓"; else -> "" },
                style = MaterialTheme.typography.displayMedium, color = Color.White)
        }
    }
}

@Composable
private fun MemoryTap(ch: FingerChallenge, submit: (Long?) -> Unit) {
    val later = rememberDelayedSubmit(submit)
    val feedback = LocalFeedback.current
    var lit by remember { mutableStateOf<Int?>(null) }
    var showing by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(0) }
    var inputStart by remember { mutableLongStateOf(0L) }
    var finished by remember { mutableStateOf(false) }
    var wrongTile by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        delay(800)
        for (t in ch.memorySequence) { lit = t; feedback.sfx(Sfx.TICK); delay(550); lit = null; delay(180) }
        showing = false; inputStart = nowMs()
    }
    fun end(correct: Int) { finished = true; later(FastestFingerEngine.memoryScore(correct, nowMs() - inputStart)) }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (showing) "Watch closely 👀" else if (finished) "Score: $progress/${ch.memorySequence.size}" else "Your turn! $progress/${ch.memorySequence.size}",
            style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().aspectRatio(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(ch.gridSize) { r ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(ch.gridSize) { c ->
                        val tile = r * ch.gridSize + c
                        val color by animateColorAsState(when { lit == tile -> Palette.Yellow; wrongTile == tile -> Palette.Red; else -> Chaos.colors.surfaceHigh }, label = "tile")
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(color).onPress(tile) {
                            if (showing || finished) return@onPress
                            if (ch.memorySequence[progress] == tile) {
                                progress++; feedback.sfx(Sfx.CLICK); feedback.haptic(HapticKind.TAP)
                                if (progress == ch.memorySequence.size) { feedback.sfx(Sfx.CORRECT); end(progress) }
                            } else { wrongTile = tile; feedback.sfx(Sfx.WRONG); feedback.haptic(HapticKind.ERROR); end(progress) }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun FingerResults(engine: FastestFingerEngine, s: FastestFingerState) {
    val feedback = LocalFeedback.current
    LaunchedEffect(s.core.round) { feedback.sfx(Sfx.WIN) }
    val ranked = s.core.players.sortedWith(compareByDescending<com.chaosparty.app.domain.model.Player> { s.roundPoints[it.id] ?: 0 }
        .thenBy { if (it.id in s.failed) 1 else 0 })
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("${s.mode.emoji} ${s.mode.label} results", style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            Spacer(Modifier.height(16.dp))
            val ranks = Ranking.ranks(s.roundPoints)
            ranked.forEach { p ->
                val v = s.results[p.id]
                val rank = ranks[p.id] ?: 0
                ChaosCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), glow = if (v != null) rankColor(rank) else null, padding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (v == null) "—" else "#$rank", style = MaterialTheme.typography.titleLarge, color = rankColor(rank) ?: Chaos.colors.textSecondary, modifier = Modifier.width(48.dp))
                        PlayerAvatar(p, 40.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                            Text(if (v == null) "Didn't finish" else formatFinger(s.mode, v), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
                        }
                        Text("+${s.roundPoints[p.id] ?: 0}", style = MaterialTheme.typography.titleLarge, color = Palette.Green)
                    }
                }
            }
            s.bestReactionMs?.let {
                Spacer(Modifier.height(12.dp))
                Text("⚡ Best reaction this game: $it ms", style = MaterialTheme.typography.titleMedium, color = Palette.Yellow)
            }
        }
        BottomActions {
            GradientButton(if (s.core.round >= s.core.totalRounds) "FINISH GAME" else "NEXT ROUND", onClick = engine::nextRound, modifier = Modifier.fillMaxWidth())
        }
    }
}
