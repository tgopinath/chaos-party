package com.chaosparty.app.features.party

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.PlayerRules
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class PartyTabState(
    val loading: Boolean = true,
    val session: PartySession? = null,
    val standings: List<PlayerStanding> = emptyList(),
    val history: List<RoundGroup> = emptyList(),
    val past: List<PartySession> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PartyViewModel @Inject constructor(
    private val parties: PartyRepository,
    private val launcher: PartyLauncher,
    entitlements: EntitlementRepository,
) : ViewModel() {
    val premium = entitlements.isPremium
    val state: StateFlow<PartyTabState> = parties.observeActive().flatMapLatest { s ->
        if (s == null) parties.observePast().map { PartyTabState(false, null, past = it) }
        else combine(parties.observeStandings(s.id), parties.observeHistory(s.id)) { st, h -> PartyTabState(false, s, st, h) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PartyTabState())

    fun random(go: (Launch) -> Unit) = viewModelScope.launch { state.value.session?.let { launcher.random(it.id)?.let(go) } }
    fun continueMarathon(): Launch? {
        val s = state.value.session ?: return null
        val game = s.marathon?.current ?: return null
        return launcher.launch(s.id, GameId.from(game))
    }
    fun resetScores() = viewModelScope.launch { state.value.session?.let { parties.resetScores(it.id) } }
}

@Composable
fun PartyScreen(nav: NavHostController, vm: PartyViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val premium by vm.premium.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }
    val play: (Launch) -> Unit = { nav.navigate(PlayRoute(it.sessionId, it.gameId.id, it.playId)) }

    ChaosBackground {
        val session = s.session
        if (s.loading) return@ChaosBackground
        if (session == null) {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(stringResource(R.string.tab_party), style = MaterialTheme.typography.headlineLarge, color = Chaos.colors.text)
                    EmptyState("🎈", stringResource(R.string.party_empty_title), stringResource(R.string.party_empty_body)) {
                        GradientButton(stringResource(R.string.party_start_cta), icon = Icons.Rounded.Celebration, onClick = { nav.navigate(PartySetupRoute()) })
                    }
                }
                if (s.past.isNotEmpty()) item { SectionHeader(stringResource(R.string.party_past)) }
                items(s.past, key = { it.id }) { p ->
                    ChaosCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(ChampionRoute(p.id)) }, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.type.emoji, fontSize = 28.sp); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                Text(pluralStringResource(R.plurals.party_past_meta, p.totalGames, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(p.startedAt)), p.totalGames),
                                    style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                            }
                            Text("👑", fontSize = 20.sp)
                        }
                    }
                }
            }
            return@ChaosBackground
        }

        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${session.type.emoji} ${session.name}", style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
                        Text(stringResource(R.string.party_meta_pair, pluralStringResource(R.plurals.party_players_count, s.standings.size, s.standings.size),
                            pluralStringResource(R.plurals.party_games_played, session.totalGames, session.totalGames)), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
                    }
                    IconButton(onClick = { nav.navigate(EditPlayersRoute(session.id)) }) { Icon(Icons.Rounded.GroupAdd, stringResource(R.string.party_edit_players), tint = Chaos.colors.text) }
                }
            }
            item {
                val marathon = session.marathon
                if (marathon != null && !marathon.isFinished) {
                    GradientButton(stringResource(R.string.party_continue_marathon, marathon.index + 1, marathon.games.size), icon = Icons.Rounded.Flag, brush = Palette.sun,
                        modifier = Modifier.fillMaxWidth(), onClick = { vm.continueMarathon()?.let(play) })
                } else {
                    GradientButton(stringResource(R.string.party_play_next), icon = Icons.Rounded.PlayArrow, modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(ChooseGameRoute(session.id)) })
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton(stringResource(R.string.party_random), icon = Icons.Rounded.Casino, onClick = { vm.random(play) }, modifier = Modifier.weight(1f), height = 48.dp)
                    GhostButton(stringResource(R.string.party_wheel), icon = Icons.Rounded.Autorenew, onClick = { nav.navigate(WheelRoute()) }, modifier = Modifier.weight(1f), height = 48.dp)
                }
            }
            item { SectionHeader(stringResource(R.string.party_scoreboard)) }
            item { Scoreboard(s.standings) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton(stringResource(R.string.party_reset_scores), onClick = { confirm = "reset" }, modifier = Modifier.weight(1f), height = 44.dp)
                    GhostButton(stringResource(R.string.party_end), onClick = { confirm = "end" }, color = Palette.Pink, modifier = Modifier.weight(1f), height = 44.dp)
                }
            }
            if (s.history.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.party_round_by_round)) }
                val visible = if (premium) s.history else s.history.take(1)
                items(visible, key = { it.playId }) { g -> HistoryCard(g, s.standings.map { it.player }) }
                if (!premium && s.history.size > 1) item {
                    ChaosCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(PremiumRoute) }, glow = Palette.Yellow) {
                        Text(pluralStringResource(R.plurals.party_history_locked, s.history.size, s.history.size),
                            style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.text)
                    }
                }
            }
        }
    }

    when (confirm) {
        "reset" -> AlertDialog(onDismissRequest = { confirm = null }, containerColor = Chaos.colors.surface,
            title = { Text(stringResource(R.string.party_reset_title)) }, text = { Text(stringResource(R.string.party_reset_body)) },
            confirmButton = { TextButton(onClick = { confirm = null; vm.resetScores() }) { Text(stringResource(R.string.party_reset_confirm)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } })
        "end" -> AlertDialog(onDismissRequest = { confirm = null }, containerColor = Chaos.colors.surface,
            title = { Text(stringResource(R.string.party_end_title)) }, text = { Text(stringResource(R.string.party_end_body)) },
            confirmButton = { TextButton(onClick = { confirm = null; s.session?.let { nav.navigate(ChampionRoute(it.id)) } }) { Text(stringResource(R.string.party_crown)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.keep_playing)) } })
    }
}

/** Ranked scoreboard with animated position changes and gold/silver/bronze highlights. */
@Composable
fun Scoreboard(standings: List<PlayerStanding>, modifier: Modifier = Modifier) {
    val rowH = 68.dp
    val gap = 8.dp
    Box(modifier.fillMaxWidth().height((rowH + gap) * standings.size)) {
        // Render in a stable order (by player id) so rows animate to their new slots.
        standings.sortedBy { it.player.id }.forEach { st ->
            val index = standings.indexOf(st)
            val y by animateDpAsState((rowH + gap) * index, spring(dampingRatio = 0.7f, stiffness = 300f), label = "rank-${st.player.id}")
            val medal = rankColor(st.rank)
            Row(
                Modifier.offset(y = y).fillMaxWidth().height(rowH).clip(RoundedCornerShape(20.dp))
                    .background(medal?.copy(alpha = 0.16f) ?: Chaos.colors.surface)
                    .border(1.dp, medal ?: Chaos.colors.outline, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(when (st.rank) { 1 -> "🥇"; 2 -> "🥈"; 3 -> "🥉"; else -> "#${st.rank}" },
                    fontSize = if (st.rank <= 3) 24.sp else 16.sp, color = Chaos.colors.textSecondary, modifier = Modifier.width(40.dp))
                PlayerAvatar(st.player, 40.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(st.player.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, maxLines = 1)
                    Text(stringResource(R.string.party_meta_pair, pluralStringResource(R.plurals.party_games_count, st.gamesPlayed, st.gamesPlayed),
                        pluralStringResource(R.plurals.party_wins_count, st.wins, st.wins)), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                }
                AnimatedScore(st.totalScore, style = MaterialTheme.typography.headlineSmall, color = medal ?: Chaos.colors.text)
            }
        }
    }
}

@Composable
private fun HistoryCard(g: RoundGroup, players: List<Player>) {
    val game = GameId.fromOrNull(g.gameId)?.let(GameCatalog::get) ?: return
    ChaosCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(game.emoji, fontSize = 22.sp); Spacer(Modifier.width(8.dp))
            Text(game.title(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
        }
        Spacer(Modifier.height(6.dp))
        g.rounds.forEach { r ->
            val scorers = r.points.filterValues { it > 0 }.mapNotNull { (id, p) -> players.firstOrNull { it.id == id }?.let { "${it.name} +$p" } }
            Text("${r.roundNumber}. ${r.summary}", style = MaterialTheme.typography.bodySmall, color = Chaos.colors.text, maxLines = 2)
            if (scorers.isNotEmpty()) Text(scorers.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = Palette.Green)
            Spacer(Modifier.height(4.dp))
        }
    }
}

// ===================== EDIT PLAYERS =====================

@HiltViewModel
class EditPlayersViewModel @Inject constructor(handle: SavedStateHandle, private val parties: PartyRepository) : ViewModel() {
    val sessionId = handle.toRoute<EditPlayersRoute>().sessionId
    val drafts = MutableStateFlow<List<PlayerDraftUi>?>(null)
    val errors = MutableStateFlow<Map<Int, PlayerRules.NameError>>(emptyMap())
    init {
        viewModelScope.launch {
            drafts.value = parties.players(sessionId).mapIndexed { i, p -> PlayerDraftUi(i, p.name, p.avatar, p.color, p.id) }
        }
    }
    fun set(l: List<PlayerDraftUi>) { drafts.value = l; errors.value = emptyMap() }
    fun save(done: () -> Unit) {
        val l = drafts.value ?: return
        val e = PlayerRules.validateCodes(l.map { it.name })
        if (e.isNotEmpty()) { errors.value = e; return }
        viewModelScope.launch {
            parties.updateRoster(sessionId, l.map { PlayerDraft(PlayerRules.clean(it.name), it.avatar, it.color, it.existingId) })
            done()
        }
    }
}

@Composable
fun EditPlayersScreen(nav: NavHostController, vm: EditPlayersViewModel = hiltViewModel()) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.party_players_title), onBack = { nav.popBackStack() })
            drafts?.let { d ->
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(stringResource(R.string.party_remove_note), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                    Spacer(Modifier.height(12.dp))
                    PlayerListEditor(d, errors, vm::set)
                }
                Box(Modifier.navigationBarsPadding().imePadding().padding(16.dp)) {
                    GradientButton(stringResource(R.string.party_save_players), onClick = { vm.save { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
