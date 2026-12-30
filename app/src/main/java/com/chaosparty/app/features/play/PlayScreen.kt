package com.chaosparty.app.features.play

import com.chaosparty.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.engine.BaseGameEngine
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.GameCatalog
import com.chaosparty.app.domain.model.PartySession
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.navigation.*

@Composable
fun PlayScreen(nav: NavHostController, vm: PlayViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val finished by vm.finished.collectAsStateWithLifecycle()
    var confirmLeave by remember { mutableStateOf(false) }
    var showScores by remember { mutableStateOf(false) }
    val info = GameCatalog.get(vm.gameId)

    // Backgrounding pauses the game; timers and reflex tests stop until resumed.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.pause() }
    BackHandler { confirmLeave = true }

    LaunchedEffect(finished) {
        if (finished) nav.navigate(ResultsRoute(vm.sessionId, vm.playId, vm.gameId.id)) { popUpTo<PlayRoute> { inclusive = true } }
    }

    ChaosBackground {
        when (val s = ui) {
            PlayUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Pink) }
            is PlayUi.Error -> EmptyState(
                "😵", stringResource(R.string.cant_start, info.title()),
                if (s.minPlayers > 0) pluralStringResource(s.message, s.minPlayers, info.title(), s.minPlayers) else stringResource(s.message),
                Modifier.align(Alignment.Center),
            ) {
                GradientButton(stringResource(R.string.back_to_party), onClick = { nav.goTab(PartyRoute) })
            }
            is PlayUi.PickMode -> FingerModePicker(onPick = vm::pickMode, onBack = { nav.popBackStack() })
            is PlayUi.Ready -> {
                val engineState by s.engine.state.collectAsStateWithLifecycle()
                val paused = engineState.let { s.engine.core.paused }
                Column(Modifier.fillMaxSize()) {
                    ChaosTopBar(info.title(), onBack = { confirmLeave = true }) {
                        Text("${s.engine.core.round.coerceAtLeast(1)}/${s.engine.core.totalRounds}", style = MaterialTheme.typography.labelLarge,
                            color = Chaos.colors.textSecondary)
                        IconButton(onClick = { showScores = true }) { Icon(Icons.Rounded.Leaderboard, stringResource(R.string.scores), tint = Chaos.colors.text) }
                        IconButton(onClick = { vm.pause() }) { Icon(Icons.Rounded.Pause, stringResource(R.string.pause), tint = Chaos.colors.text) }
                    }
                    s.session.marathon?.let { m ->
                        MarathonProgress(m.index, m.games.size, Modifier.padding(horizontal = 16.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        GameRouter(s.engine, s.session, nav, vm)
                    }
                }
                if (paused) PausedOverlay(onResume = vm::resume)
            }
        }
    }

    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false }, containerColor = Chaos.colors.surface,
        title = { Text(stringResource(R.string.leave_game_title, info.title())) },
        text = { Text(stringResource(R.string.leave_game_body)) },
        confirmButton = { TextButton(onClick = { confirmLeave = false; vm.endEarly() }) { Text(stringResource(R.string.end_and_results)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { confirmLeave = false; nav.goTab(PartyRoute) }) { Text(stringResource(R.string.leave)) }
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.keep_playing)) }
            }
        },
    )

    if (showScores) (ui as? PlayUi.Ready)?.let { r -> ScoresSheet(r.engine) { showScores = false } }
}

@Composable
private fun GameRouter(engine: BaseGameEngine<*>, session: PartySession, nav: NavHostController, vm: PlayViewModel) {
    when (engine) {
        is MostLikelyEngine -> MostLikelyGame(engine, session)
        is WouldYouRatherEngine -> WouldYouRatherGame(engine, session)
        is TruthOrDareEngine -> TruthOrDareGame(engine, session) { name -> nav.navigate(WheelRoute(name)) }
        is GuessPersonEngine -> GuessPersonGame(engine, session, vm::moderate)
        is FastestFingerEngine -> FastestFingerGame(engine)
        is BluffTriviaEngine -> BluffTriviaGame(engine, session)
    }
}

@Composable
fun MarathonProgress(index: Int, total: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.marathon), style = MaterialTheme.typography.labelMedium, color = Palette.Yellow)
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(total) { i ->
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50))
                    .background(when { i < index -> Palette.Green; i == index -> Palette.Pink; else -> Chaos.colors.text.copy(alpha = 0.12f) }))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text("${index + 1}/$total", style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScoresSheet(engine: BaseGameEngine<*>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Chaos.colors.surface) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(stringResource(R.string.this_game), style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text)
            Spacer(Modifier.height(12.dp))
            engine.standings().forEachIndexed { i, (p, score) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = rankColor(i + 1) ?: Chaos.colors.textSecondary, modifier = Modifier.width(28.dp))
                    PlayerAvatar(p, 36.dp); Spacer(Modifier.width(12.dp))
                    Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                    AnimatedScore(score, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

// ---------- shared game building blocks ----------

@Composable
fun PromptCard(label: String, text: String, modifier: Modifier = Modifier, emoji: String? = null, brush: androidx.compose.ui.graphics.Brush = Palette.party) {
    ChaosCard(modifier.fillMaxWidth(), brush = brush, padding = PaddingValues(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (emoji != null) { Text(emoji, fontSize = 22.sp); Spacer(Modifier.width(8.dp)) }
            Text(label.uppercase(), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
        }
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.headlineMedium, color = Color.White)
    }
}

/** Grid of large selectable player cards. */
@Composable
fun PlayerPickGrid(
    players: List<Player>,
    onPick: (Player) -> Unit,
    modifier: Modifier = Modifier,
    disabled: Set<Long> = emptySet(),
    badge: (Player) -> String? = { null },
    minSize: Dp = 104.dp,
) {
    LazyVerticalGrid(GridCells.Adaptive(minSize), modifier, contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(players, key = { it.id }) { p ->
            val off = p.id in disabled
            ChaosCard(
                Modifier.fillMaxWidth().then(if (off) Modifier.background(Color.Transparent) else Modifier),
                onClick = if (off) null else ({ onPick(p) }), padding = PaddingValues(12.dp),
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        PlayerAvatar(p, 56.dp)
                        badge(p)?.let { b ->
                            Text(b, style = MaterialTheme.typography.labelMedium, color = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(Palette.Pink).padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(p.name, style = MaterialTheme.typography.titleSmall, color = Chaos.colors.text.copy(alpha = if (off) 0.35f else 1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun BottomActions(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
private fun FingerModePicker(onPick: (FingerMode?) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ChaosTopBar(stringResource(R.string.game_fastest_finger), onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.ffui_choose), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            ChaosCard(Modifier.fillMaxWidth(), brush = Palette.sun, onClick = { onPick(null) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🌀", fontSize = 32.sp); Spacer(Modifier.width(12.dp))
                    Column { Text(stringResource(R.string.ffui_mix), style = MaterialTheme.typography.titleLarge, color = Palette.Midnight)
                        Text(stringResource(R.string.ffui_mix_body), style = MaterialTheme.typography.bodySmall, color = Palette.Midnight.copy(alpha = 0.8f)) }
                }
            }
            FingerMode.entries.forEach { m ->
                ChaosCard(Modifier.fillMaxWidth(), onClick = { onPick(m) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.emoji, fontSize = 32.sp); Spacer(Modifier.width(12.dp))
                        Column { Text(m.localLabel(), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                            Text(m.localInstructions(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary) }
                    }
                }
            }
        }
    }
}
