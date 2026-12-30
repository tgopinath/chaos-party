package com.chaosparty.app.features.party.setup

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.chaosparty.app.core.design.*
import com.chaosparty.app.core.locale.AppLocale
import com.chaosparty.app.features.settings.AgeTierPicker
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.PlayerRules
import com.chaosparty.app.features.party.DraftFactory
import com.chaosparty.app.features.party.PlayerDraftUi
import com.chaosparty.app.features.party.PlayerListEditor
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupState(
    val step: Int = 0,
    val players: List<PlayerDraftUi> = DraftFactory.defaults(4),
    val errors: Map<Int, PlayerRules.NameError> = emptyMap(),
    val type: PartyType = PartyType.FRIENDS,
    val mode: GameMode = GameMode.CHOOSE,
    val game: GameId? = null,
    val marathonLength: Int = 3,
    val settings: PartySettings = PartySettings(),
    val counting: Boolean = false,
    val launch: Launch? = null,
    val message: SetupMessage? = null,
) {
    val count get() = players.size
    val minPlayersForSelection: Int get() = when (mode) {
        GameMode.CHOOSE -> game?.let { GameCatalog.get(it).minPlayers } ?: 1
        else -> 2
    }
}

/** Validation message for the setup footer, resolved to text in the UI. */
sealed interface SetupMessage {
    data class Simple(@StringRes val res: Int) : SetupMessage
    data class Plural(@PluralsRes val res: Int, val count: Int, val other: Int) : SetupMessage
}

@StringRes fun PartyType.defaultPartyNameRes(): Int = when (this) {
    PartyType.FRIENDS -> R.string.party_name_friends
    PartyType.COUPLES -> R.string.party_name_couples
    PartyType.FAMILY -> R.string.party_name_family
    PartyType.COLLEGE -> R.string.party_name_college
    PartyType.OFFICE -> R.string.party_name_office
    PartyType.CUSTOM -> R.string.party_name_custom
}

@HiltViewModel
class PartySetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    handle: SavedStateHandle,
    private val parties: PartyRepository,
    private val launcher: PartyLauncher,
    private val settings: SettingsRepository,
    entitlements: EntitlementRepository,
) : ViewModel() {
    private val route = handle.toRoute<PartySetupRoute>()
    private val _state = MutableStateFlow(
        SetupState(
            step = route.step,
            game = GameId.fromOrNull(route.gameId),
            mode = route.mode?.let { runCatching { GameMode.valueOf(it) }.getOrNull() } ?: GameMode.CHOOSE,
        )
    )
    val state: StateFlow<SetupState> = _state
    val premium = entitlements.isPremium
    private var creating = false

    init {
        viewModelScope.launch {
            val s = settings.current()
            _state.update {
                it.copy(
                    players = DraftFactory.defaults(s.defaultPlayerCount.coerceIn(1, PlayerRules.MAX_PLAYERS)),
                    settings = it.settings.copy(
                        soundEffects = s.soundEffects, ageTier = s.ageTier,
                        disabledCategories = s.disabledCategories, privacyCountdown = s.privacyCountdown,
                    ),
                    type = interestToType(s.interests) ?: it.type,
                )
            }
        }
    }

    fun setPlayers(p: List<PlayerDraftUi>) = _state.update { it.copy(players = p, errors = emptyMap(), message = null) }
    fun setType(t: PartyType) = _state.update { it.copy(type = t) }
    fun setMode(m: GameMode) = _state.update { it.copy(mode = m, message = null) }
    fun setGame(g: GameId) = _state.update { it.copy(game = g, mode = GameMode.CHOOSE, message = null) }
    fun setMarathon(n: Int) = _state.update { it.copy(marathonLength = n) }
    fun updateSettings(f: (PartySettings) -> PartySettings) = _state.update { it.copy(settings = f(it.settings)) }
    fun back() = _state.update { it.copy(step = (it.step - 1).coerceAtLeast(0), message = null) }

    fun next() {
        val s = _state.value
        when (s.step) {
            0 -> {
                val errors = PlayerRules.validateCodes(s.players.map { it.name })
                if (errors.isNotEmpty()) { _state.update { it.copy(errors = errors) }; return }
                _state.update { it.copy(players = it.players.map { p -> p.copy(name = PlayerRules.clean(p.name)) }, step = 1) }
            }
            1 -> _state.update { it.copy(step = 2) }
            2 -> {
                if (s.mode == GameMode.CHOOSE && s.game == null) { _state.update { it.copy(message = SetupMessage.Simple(R.string.party_msg_pick_game)) }; return }
                if (s.count < s.minPlayersForSelection) {
                    _state.update { it.copy(message = SetupMessage.Plural(R.plurals.party_msg_needs_players, s.minPlayersForSelection, s.count)) }; return
                }
                if (s.mode == GameMode.MARATHON && s.marathonLength == 10 && !premium.value) {
                    _state.update { it.copy(message = SetupMessage.Simple(R.string.party_msg_marathon_premium)) }; return
                }
                _state.update { it.copy(step = 3) }
            }
            else -> start()
        }
    }

    private fun start() {
        if (creating) return
        creating = true
        val s = _state.value
        _state.update { it.copy(counting = true) }
        viewModelScope.launch {
            val plan = if (s.mode == GameMode.MARATHON) PartyLauncher.marathonPlan(s.count, s.marathonLength) else null
            val name = AppLocale.wrap(context).getString(s.type.defaultPartyNameRes()) // in-app language, not the phone's
            val id = parties.createParty(name, s.type, s.players.map { PlayerDraft(it.name, it.avatar, it.color) }, s.settings, plan)
            settings.addParty()
            val launch = when (s.mode) {
                GameMode.CHOOSE -> launcher.launch(id, s.game!!)
                GameMode.RANDOM -> launcher.random(id)
                GameMode.MARATHON -> launcher.launch(id, GameId.from(plan!!.games.first()))
            }
            _state.update { it.copy(launch = launch) }
        }
    }

    companion object {
        fun interestToType(interests: Set<String>): PartyType? = when (interests.firstOrNull()) {
            "Friends" -> PartyType.FRIENDS; "Couples" -> PartyType.COUPLES; "Family" -> PartyType.FAMILY
            "College" -> PartyType.COLLEGE; "Office Parties" -> PartyType.OFFICE; else -> null
        }
    }
}

private val stepTitles = listOf(R.string.setup_players, R.string.setup_type, R.string.setup_mode, R.string.setup_settings)

@Composable
fun PartySetupScreen(nav: NavHostController, vm: PartySetupViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val premium by vm.premium.collectAsStateWithLifecycle()
    var countdownDone by remember { mutableStateOf(false) }
    val back = { if (s.step == 0) nav.popBackStack() else vm.back() }
    BackHandler(enabled = !s.counting) { back() }

    LaunchedEffect(countdownDone, s.launch) {
        val l = s.launch
        if (countdownDone && l != null) nav.navigate(PlayRoute(l.sessionId, l.gameId.id, l.playId)) { popUpTo<PartySetupRoute> { inclusive = true } }
    }

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(stepTitles[s.step]), onBack = { back() }) {
                Text("${s.step + 1}/4", style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary, modifier = Modifier.padding(end = 16.dp))
            }
            LinearProgressIndicator(
                progress = { (s.step + 1) / 4f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(6.dp),
                color = Palette.Pink, trackColor = Chaos.colors.text.copy(alpha = 0.1f),
            )
            AnimatedContent(s.step, transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally { dir * it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -dir * it / 4 } + fadeOut())
            }, modifier = Modifier.weight(1f), label = "setup") { step ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    when (step) {
                        0 -> PlayersStep(s, vm)
                        1 -> TypeStep(s, vm)
                        2 -> ModeStep(s, vm, premium) { nav.navigate(PremiumRoute) }
                        else -> SettingsStep(s, vm)
                    }
                }
            }
            Column(Modifier.navigationBarsPadding().imePadding().padding(16.dp)) {
                s.message?.let { m ->
                    val text = when (m) {
                        is SetupMessage.Simple -> stringResource(m.res)
                        is SetupMessage.Plural -> pluralStringResource(m.res, m.count, m.count, m.other)
                    }
                    Text(text, color = Palette.Orange, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp)) }
                GradientButton(
                    stringResource(if (s.step == 3) R.string.start_party else R.string.next), onClick = vm::next, modifier = Modifier.fillMaxWidth(),
                    brush = if (s.step == 3) Palette.sun else Palette.primary,
                )
            }
        }
        if (s.counting) CountdownOverlay(onDone = { countdownDone = true })
    }
}

@Composable
private fun PlayersStep(s: SetupState, vm: PartySetupViewModel) {
    Text(stringResource(R.string.whos_playing), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
    Text(stringResource(R.string.whos_playing_body), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
    Spacer(Modifier.height(16.dp))
    PlayerListEditor(s.players, s.errors, vm::setPlayers)
}

@Composable
private fun TypeStep(s: SetupState, vm: PartySetupViewModel) {
    Text(stringResource(R.string.what_party), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
    Text(stringResource(R.string.what_party_body), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
    Spacer(Modifier.height(16.dp))
    PartyType.entries.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            row.forEach { t ->
                val on = t == s.type
                ChaosCard(Modifier.weight(1f).height(120.dp), onClick = { vm.setType(t) }, glow = if (on) Palette.Pink else null,
                    brush = if (on) Brush.linearGradient(listOf(Palette.Purple, Palette.Pink)) else null) {
                    Text(t.emoji, fontSize = 36.sp)
                    Spacer(Modifier.weight(1f))
                    Text(t.localLabel(), style = MaterialTheme.typography.titleLarge, color = if (on) Color.White else Chaos.colors.text)
                }
            }
        }
    }
}

@Composable
private fun ModeStep(s: SetupState, vm: PartySetupViewModel, premium: Boolean, onPremium: () -> Unit) {
    Text(stringResource(R.string.how_play), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
    Spacer(Modifier.height(16.dp))
    GameMode.entries.forEach { m ->
        val on = m == s.mode
        ChaosCard(Modifier.fillMaxWidth().padding(vertical = 6.dp), onClick = { vm.setMode(m) }, glow = if (on) Palette.Pink else null,
            brush = if (on) Brush.horizontalGradient(listOf(Palette.Purple.copy(alpha = 0.6f), Palette.Pink.copy(alpha = 0.4f))) else null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when (m) { GameMode.RANDOM -> "🎲"; GameMode.CHOOSE -> "🎯"; GameMode.MARATHON -> "🏁" }, fontSize = 30.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.localLabel(), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                    Text(m.localDescription(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                }
                RadioButton(selected = on, onClick = { vm.setMode(m) }, colors = RadioButtonDefaults.colors(selectedColor = Palette.Yellow))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    when (s.mode) {
        GameMode.CHOOSE -> {
            Text(stringResource(R.string.pick_a_game), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
            Spacer(Modifier.height(8.dp))
            GameCatalog.all.forEach { g ->
                val on = g.id == s.game
                val ok = s.count in g.minPlayers..g.maxPlayers
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).pressable { vm.setGame(g.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GameArt(g, Modifier.size(52.dp), emojiSize = 26)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.title(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                        Text(if (ok) g.localPlayerLabel() else stringResource(R.string.needs_players, g.minPlayers), style = MaterialTheme.typography.bodySmall,
                            color = if (ok) Chaos.colors.textSecondary else Palette.Orange)
                    }
                    RadioButton(selected = on, onClick = { vm.setGame(g.id) }, colors = RadioButtonDefaults.colors(selectedColor = Palette.Yellow))
                }
            }
        }
        GameMode.MARATHON -> {
            Text(stringResource(R.string.how_many_games), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(3, 5, 10).forEach { n ->
                    ChaosChip(if (n == 10 && !premium) "$n 🔒" else stringResource(R.string.n_games, n), s.marathonLength == n, {
                        if (n == 10 && !premium) onPremium() else vm.setMarathon(n)
                    })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.marathon_body), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        }
        GameMode.RANDOM -> Text(stringResource(R.string.random_body, s.count), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
    }
}

@Composable
private fun SettingsStep(s: SetupState, vm: PartySetupViewModel) {
    val st = s.settings
    val secs = stringResource(R.string.seconds_short)
    Text(stringResource(R.string.fine_tune), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
    Spacer(Modifier.height(8.dp))
    ChaosCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.audience), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
        Text(stringResource(R.string.audience_body), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        AgeTierPicker(st.ageTier) { t -> vm.updateSettings { it.copy(ageTier = t) } }
    }
    Spacer(Modifier.height(12.dp))
    ChaosCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.themed_decks), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
        Text(stringResource(R.string.themed_decks_body), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChaosChip(stringResource(R.string.themed_decks_none), st.packs.isEmpty(), { vm.updateSettings { it.copy(packs = emptySet()) } })
            Packs.themed.forEach { p ->
                val on = p.id in st.packs
                ChaosChip(p.localName(), on, { vm.updateSettings { it.copy(packs = if (on) it.packs - p.id else it.packs + p.id) } }, emoji = p.emoji)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    ChaosCard(Modifier.fillMaxWidth()) {
        StepperRow(stringResource(R.string.rounds), st.rounds, PartySettings.MIN_ROUNDS..PartySettings.MAX_ROUNDS, { v -> vm.updateSettings { it.copy(rounds = v) } },
            subtitle = stringResource(R.string.rounds_body))
        HorizontalDivider(color = Chaos.colors.outline)
        StepperRow(stringResource(R.string.skip_limit), st.skipLimit, 0..10, { v -> vm.updateSettings { it.copy(skipLimit = v) } }, subtitle = stringResource(R.string.skip_limit_body))
        HorizontalDivider(color = Chaos.colors.outline)
        ToggleRow(stringResource(R.string.timer), stringResource(R.string.timer_body), st.timerEnabled, { v -> vm.updateSettings { it.copy(timerEnabled = v) } }, "⏱")
        if (st.timerEnabled) StepperRow(stringResource(R.string.timer_length), st.timerSeconds, 10..120, { v -> vm.updateSettings { it.copy(timerSeconds = v) } }, format = { secs.format(it) })
        HorizontalDivider(color = Chaos.colors.outline)
        ToggleRow(stringResource(R.string.sound_effects), null, st.soundEffects, { v -> vm.updateSettings { it.copy(soundEffects = v) } }, "🔊")
        ToggleRow(stringResource(R.string.score_tracking), stringResource(R.string.score_tracking_body), st.scoreTracking, { v -> vm.updateSettings { it.copy(scoreTracking = v) } }, "🏆")
        ToggleRow(stringResource(R.string.punishment_wheel), stringResource(R.string.punishment_wheel_body), st.wheelEnabled, { v -> vm.updateSettings { it.copy(wheelEnabled = v) } }, "🎡")
    }
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.difficulty), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Difficulty.entries.forEach { d -> ChaosChip(d.localLabel(), st.difficulty == d, { vm.updateSettings { it.copy(difficulty = d) } }) }
    }
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.voting_privacy), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
    Spacer(Modifier.height(8.dp))
    VotingMode.entries.forEach { m ->
        Row(Modifier.fillMaxWidth().pressable { vm.updateSettings { it.copy(votingMode = m) } }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = st.votingMode == m, onClick = { vm.updateSettings { it.copy(votingMode = m) } }, colors = RadioButtonDefaults.colors(selectedColor = Palette.Yellow))
            Column {
                Text(m.localLabel(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                Text(m.localDescription(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
            }
        }
    }
    if (st.votingMode == VotingMode.PASS_PHONE) {
        StepperRow(stringResource(R.string.privacy_countdown), st.privacyCountdown, 0..5, { v -> vm.updateSettings { it.copy(privacyCountdown = v) } },
            subtitle = stringResource(R.string.privacy_countdown_body_setup), format = { secs.format(it) })
    }
    Spacer(Modifier.height(24.dp))
}
