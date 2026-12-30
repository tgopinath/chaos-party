package com.chaosparty.app.features.results

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.core.util.ShareCard
import com.chaosparty.app.core.util.ShareCards
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.engine.Ranking
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.FunAward
import com.chaosparty.app.features.party.Scoreboard
import com.chaosparty.app.features.play.MarathonProgress
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ResultsState(
    val session: PartySession? = null,
    val players: List<Player> = emptyList(),
    val gamePoints: Map<Long, Int> = emptyMap(),
    val standings: List<PlayerStanding> = emptyList(),
)

@HiltViewModel
class ResultsViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val parties: PartyRepository,
    private val launcher: PartyLauncher,
    private val settings: SettingsRepository,
    private val achievements: AchievementRepository,
) : ViewModel() {
    val route = handle.toRoute<ResultsRoute>()
    val game = GameCatalog.get(route.gameId)
    private val points = MutableStateFlow<Map<Long, Int>>(emptyMap())
    private var busy = false

    init { viewModelScope.launch { points.value = parties.pointsForPlay(route.playId) } }

    val state: StateFlow<ResultsState> = combine(parties.observeSession(route.sessionId), parties.observeStandings(route.sessionId), points) { s, st, p ->
        ResultsState(s, st.map { it.player }, p, st)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ResultsState())

    /** Runs [action] once, ignoring repeat taps while it is in flight. */
    private fun afterBreak(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch { action(); busy = false }
    }

    fun nextMarathon(go: (Any) -> Unit) = afterBreak {
        val plan = state.value.session?.marathon ?: return@afterBreak
        val next = parties.advanceMarathon(route.sessionId, plan.index) ?: return@afterBreak
        if (next.isFinished) {
            settings.addMarathon(); achievements.check()
            parties.endParty(route.sessionId)
            go(ChampionRoute(route.sessionId))
        } else {
            val l = launcher.launch(route.sessionId, GameId.from(next.current!!))
            go(PlayRoute(l.sessionId, l.gameId.id, l.playId))
        }
    }

    fun playAgain(go: (Any) -> Unit) = afterBreak {
        val l = launcher.launch(route.sessionId, game.id); go(PlayRoute(l.sessionId, l.gameId.id, l.playId))
    }

    fun random(go: (Any) -> Unit) = afterBreak {
        launcher.random(route.sessionId, avoid = game.id)?.let { go(PlayRoute(it.sessionId, it.gameId.id, it.playId)) }
    }

    fun choose(go: (Any) -> Unit) = afterBreak { go(ChooseGameRoute(route.sessionId)) }

    fun endParty(go: (Any) -> Unit) = afterBreak {
        parties.endParty(route.sessionId); go(ChampionRoute(route.sessionId))
    }
}

@Composable
fun ResultsScreen(nav: NavHostController, vm: ResultsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    val go: (Any) -> Unit = { r -> nav.navigate(r) { popUpTo<ResultsRoute> { inclusive = true } } }
    LaunchedEffect(Unit) { feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.SUCCESS) }
    BackHandler { nav.goTab(PartyRoute) }

    val ranked = s.players.sortedByDescending { s.gamePoints[it.id] ?: 0 }
    val winners = Ranking.winners(s.gamePoints).mapNotNull { id -> s.players.firstOrNull { it.id == id } }
    val marathon = s.session?.marathon

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.results_title, vm.game.title()), onBack = { nav.goTab(PartyRoute) })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                marathon?.let { MarathonProgress(it.index + 1, it.games.size) }
                Text(vm.game.emoji, fontSize = 64.sp)
                Text(stringResource(if (winners.size > 1) R.string.results_tie else R.string.results_game_winner), style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary)
                if (winners.isEmpty()) GradientText(stringResource(R.string.results_everyone_winner), MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) { winners.forEach { PlayerAvatar(it, 88.dp, ring = Palette.Gold) } }
                    GradientText(joinNames(winners.map { it.name }), MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(16.dp))
                ChaosCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.this_game), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                    val ranks = Ranking.ranks(s.players.associate { it.id to (s.gamePoints[it.id] ?: 0) })
                    ranked.forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val r = ranks[p.id] ?: 0
                            Text("#$r", color = rankColor(r) ?: Chaos.colors.textSecondary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(40.dp))
                            PlayerAvatar(p, 32.dp); Spacer(Modifier.width(10.dp))
                            Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                            Text("+${s.gamePoints[p.id] ?: 0}", style = MaterialTheme.typography.titleLarge, color = Palette.Green)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.results_party_leaderboard), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Scoreboard(s.standings)
            }
            Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (marathon != null) {
                    val last = marathon.index + 1 >= marathon.games.size
                    GradientButton(if (last) stringResource(R.string.results_crown_champion) else stringResource(R.string.results_next_game, GameCatalog.get(marathon.games[marathon.index + 1]).title()),
                        onClick = { vm.nextMarathon(go) }, brush = Palette.sun, modifier = Modifier.fillMaxWidth())
                } else {
                    GradientButton(stringResource(R.string.results_play_again), icon = Icons.Rounded.Replay, onClick = { vm.playAgain(go) }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton(stringResource(R.string.results_random), icon = Icons.Rounded.Casino, onClick = { vm.random(go) }, modifier = Modifier.weight(1f), height = 48.dp)
                        GhostButton(stringResource(R.string.results_choose), icon = Icons.Rounded.GridView, onClick = { vm.choose(go) }, modifier = Modifier.weight(1f), height = 48.dp)
                    }
                }
                TextButton(onClick = { vm.endParty(go) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.results_end_party), color = Chaos.colors.textSecondary, textAlign = TextAlign.Center) }
            }
        }
    }
}

// ===================== CHAOS CHAMPION =====================

data class ChampionState(val session: PartySession? = null, val standings: List<PlayerStanding> = emptyList(), val awards: List<FunAward> = emptyList())

@HiltViewModel
class ChampionViewModel @Inject constructor(handle: SavedStateHandle, private val parties: PartyRepository) : ViewModel() {
    private val id = handle.toRoute<ChampionRoute>().sessionId
    private val awards = MutableStateFlow<List<FunAward>>(emptyList())
    init { viewModelScope.launch { parties.endParty(id); awards.value = parties.awards(id) } }
    val state = combine(parties.observeSession(id), parties.observeStandings(id), awards) { s, st, a -> ChampionState(s, st, a) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChampionState())
}

@Composable
fun ChampionScreen(nav: NavHostController, vm: ChampionViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    LaunchedEffect(Unit) { feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.HEAVY) }
    val top = s.standings.filter { it.rank == 1 && it.totalScore > 0 }
    val champ = top.firstOrNull()
    BackHandler { nav.goTab(HomeRoute) }

    Box(Modifier.fillMaxSize()) {
        ChaosBackground {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(16.dp))
                    Text("👑", fontSize = 72.sp)
                    GradientText(stringResource(R.string.results_champion_title), MaterialTheme.typography.displayMedium, brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.Yellow, Palette.Orange, Palette.Pink)), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    if (champ != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) { top.forEach { PlayerAvatar(it.player, 120.dp, ring = Palette.Gold) } }
                        Spacer(Modifier.height(8.dp))
                        Text(joinNames(top.map { it.player.name }), style = MaterialTheme.typography.displaySmall, color = Chaos.colors.text, textAlign = TextAlign.Center)
                        AnimatedScore(champ.totalScore, style = MaterialTheme.typography.headlineLarge, color = Palette.Yellow)
                        Text(stringResource(R.string.results_points_wins, pluralStringResource(R.plurals.results_game_wins, champ.wins, champ.wins)), style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary)
                    } else Text(stringResource(R.string.results_no_points), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Podium(s.standings)
                    if (s.awards.isNotEmpty()) {
                        Spacer(Modifier.height(24.dp))
                        Text(stringResource(R.string.results_party_awards), style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        s.awards.forEach { a ->
                            val p = s.standings.firstOrNull { it.player.id == a.playerId }?.player ?: return@forEach
                            val awardTitle = a.localTitle()
                            val awardDetail = a.localDetail()
                            val awardShare = stringResource(R.string.results_award_share, p.name, awardTitle, a.emoji)
                            val shareTitle = stringResource(R.string.share_result)
                            val tagline = stringResource(R.string.tagline)
                            ChaosCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = {
                                ShareCards.share(context, ShareCard(awardTitle.uppercase(), p.name, a.emoji, awardDetail, listOf(s.session?.name ?: ""), tagline),
                                    awardShare, shareTitle)
                            }, padding = PaddingValues(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(a.emoji, fontSize = 32.sp); Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(awardTitle, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                        Text(stringResource(R.string.results_award_line, p.name, awardDetail), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                                    }
                                    Icon(Icons.Rounded.Share, stringResource(R.string.results_share_award), tint = Chaos.colors.textSecondary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Scoreboard(s.standings)
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val topNames = joinNames(top.map { it.player.name })
                    val names = topNames.ifBlank { stringResource(R.string.results_everyone) }
                    val res = androidx.compose.ui.platform.LocalResources.current
                    val shareHeadline = stringResource(if (top.size > 1) R.string.results_co_champions else R.string.results_chaos_champion)
                    val score = champ?.totalScore ?: 0
                    val shareSubtitle = pluralStringResource(R.plurals.results_points, score, score)
                    val shareMessage = if (champ == null) stringResource(R.string.results_share_message_all) else stringResource(R.string.results_share_message, names)
                    val shareTitle = stringResource(R.string.share_result)
                    val tagline = stringResource(R.string.tagline)
                    GradientButton(stringResource(R.string.results_share_result), icon = Icons.Rounded.Share, brush = Palette.sun, modifier = Modifier.fillMaxWidth(), onClick = {
                        val lines = s.standings.take(5).map {
                            res.getString(R.string.results_share_line, it.rank, it.player.name, res.getQuantityString(R.plurals.results_pts, it.totalScore, it.totalScore))
                        }
                        ShareCards.share(context,
                            ShareCard(shareHeadline, names, champ?.player?.avatar ?: "🎉", shareSubtitle, lines, tagline),
                            shareMessage, shareTitle)
                    })
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton(stringResource(R.string.home_new_party), onClick = { nav.navigate(PartySetupRoute()) { popUpTo(HomeRoute) } }, modifier = Modifier.weight(1f), height = 48.dp)
                        GhostButton(stringResource(R.string.tab_home), onClick = { nav.goTab(HomeRoute) }, modifier = Modifier.weight(1f), height = 48.dp)
                    }
                }
            }
        }
        Confetti(count = 140, durationMs = 4500)
    }
}

@Composable
private fun Podium(standings: List<PlayerStanding>) {
    val top = standings.take(3)
    if (top.size < 2) return
    val order = listOfNotNull(top.getOrNull(1), top.getOrNull(0), top.getOrNull(2))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        order.forEach { st ->
            val h = when (st.rank) { 1 -> 140.dp; 2 -> 104.dp; else -> 80.dp }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                PlayerAvatar(st.player, 52.dp)
                Text(st.player.name, style = MaterialTheme.typography.titleSmall, color = Chaos.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(rankColor(st.rank) ?: Palette.Purple),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${st.rank}", style = MaterialTheme.typography.headlineLarge, color = Palette.Midnight)
                        Text("${st.totalScore}", style = MaterialTheme.typography.titleMedium, color = Palette.Midnight)
                    }
                }
            }
        }
    }
}

/** "Ana & Ben" — the joiner is localized. */
@Composable
private fun joinNames(names: List<String>): String {
    val sep = stringResource(R.string.results_name_separator)
    return names.joinToString(sep)
}
