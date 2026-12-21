package com.chaosparty.app.features.home

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeState(
    val activeParty: PartySession? = null,
    val playerCount: Int = 0,
    val recent: List<GameId> = emptyList(),
    val recommended: List<GameInfo> = GameCatalog.all,
    val popular: List<GameInfo> = GameCatalog.all,
    val daily: DailyChallenge? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val parties: PartyRepository,
    private val launcher: PartyLauncher,
    content: ContentRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val daily = MutableStateFlow<DailyChallenge?>(null)
    init { viewModelScope.launch { daily.value = content.dailyChallenge() } }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val activeWithCount = parties.observeActive().flatMapLatest { s ->
        if (s == null) flowOf(null to 0) else parties.observeStandings(s.id).map { s to it.size }
    }

    val state: StateFlow<HomeState> = combine(
        activeWithCount, parties.observeRecentGames(), parties.observeGameCounts(), settings.settings, daily,
    ) { (active, count), recent, counts, s, d ->
        HomeState(
            activeParty = active?.takeIf { it.name != "Solo Run" }, playerCount = count, recent = recent.take(5),
            recommended = recommend(s.interests), popular = GameCatalog.all.sortedByDescending { counts[it.id] ?: 0 }, daily = d,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())

    fun startSolo(go: (Launch) -> Unit) = viewModelScope.launch { go(launcher.startSolo()) }
    fun randomInParty(sessionId: Long, go: (Launch?) -> Unit) = viewModelScope.launch { go(launcher.random(sessionId)) }

    companion object {
        fun recommend(interests: Set<String>): List<GameInfo> {
            if (interests.isEmpty()) return GameCatalog.all
            val wanted = interests.mapNotNull {
                when (it) {
                    "Friends" -> LibraryCategory.FRIENDS; "Couples" -> LibraryCategory.COUPLES; "Family" -> LibraryCategory.FAMILY
                    "College" -> LibraryCategory.PARTY_CHALLENGES; "Office Parties" -> LibraryCategory.QUICK; else -> null
                }
            }.toSet()
            return GameCatalog.all.sortedByDescending { g -> g.categories.count { it in wanted } }
        }
    }
}

@Composable
fun HomeScreen(nav: NavHostController, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmSolo by remember { mutableStateOf(false) }
    val playLaunch: (Launch) -> Unit = { nav.navigate(PlayRoute(it.sessionId, it.gameId.id, it.playId)) }
    val startSolo: () -> Unit = { if (state.activeParty != null) confirmSolo = true else { vm.startSolo(playLaunch) } }

    ChaosBackground {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { HomeHeader(onProfile = { nav.goTab(ProfileRoute) }, onSettings = { nav.navigate(SettingsRoute) }) }
            item {
                HeroCard(
                    active = state.activeParty, players = state.playerCount,
                    onStart = { nav.navigate(PartySetupRoute()) },
                    onResume = { nav.goTab(PartyRoute) },
                    onSolo = startSolo,
                )
            }
            item {
                SectionHeader("Featured", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "See all") { nav.goTab(GamesRoute()) }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.recommended, key = { it.id }) { g -> FeaturedCard(g) { nav.navigate(GameDetailRoute(g.id.id)) } }
                }
            }
            item {
                SectionHeader("Quick Actions", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAction("👥", "Add Players", Palette.Cyan, Modifier.weight(1f)) {
                        state.activeParty?.let { nav.navigate(EditPlayersRoute(it.id)) } ?: nav.navigate(PartySetupRoute())
                    }
                    QuickAction("🎲", "Random Game", Palette.Pink, Modifier.weight(1f)) {
                        val active = state.activeParty
                        if (active != null) vm.randomInParty(active.id) { l -> l?.let(playLaunch) }
                        else nav.navigate(PartySetupRoute(mode = GameMode.RANDOM.name))
                    }
                    QuickAction("🎡", "Spin the Wheel", Palette.Yellow, Modifier.weight(1f)) { nav.navigate(WheelRoute()) }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAction("🍾", "Spin the Bottle", Palette.Green, Modifier.weight(1f)) { nav.navigate(BottleRoute) }
                    QuickAction("🤳", "Tilt Charades", Palette.Purple, Modifier.weight(1f)) { nav.navigate(CharadesRoute) }
                }
            }
            if (state.recent.isNotEmpty()) item {
                SectionHeader("Continue Playing", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.recent) { id ->
                        val g = GameCatalog.get(id)
                        MiniGameCard(g) { nav.navigate(GameDetailRoute(g.id.id)) }
                    }
                }
            }
            item {
                SectionHeader("Popular Categories", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GameCatalog.homeCategories) { c ->
                        ChaosChip(c, selected = false, emoji = categoryEmoji(c), onClick = { nav.goTab(GamesRoute(category = c)) })
                    }
                }
            }
            state.daily?.let { d ->
                item {
                    SectionHeader("Daily Party Challenge", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
                    ChaosCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), brush = Brush.linearGradient(listOf(Palette.Cyan.copy(alpha = 0.35f), Palette.Purple.copy(alpha = 0.35f)))) {
                        Text(d.title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.Cyan)
                        Spacer(Modifier.height(6.dp))
                        Text(d.text, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                        Spacer(Modifier.height(12.dp))
                        GhostButton("Share challenge", icon = Icons.Rounded.Share, height = 44.dp, onClick = {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "🎉 Chaos Party ${d.title}: ${d.text}\nPlay with your friends — One Phone. Unlimited Fun.")
                            }, "Share challenge"))
                        })
                    }
                }
            }
            item {
                SectionHeader("Most Played", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.popular.take(3).forEach { g -> GameListRow(g) { nav.navigate(GameDetailRoute(g.id.id)) } }
                }
            }
        }
    }

    if (confirmSolo) AlertDialog(
        onDismissRequest = { confirmSolo = false },
        title = { Text("End current party?") },
        text = { Text("Playing solo ends “${state.activeParty?.name}”. Scores are saved in your party history.") },
        confirmButton = { TextButton(onClick = { confirmSolo = false; vm.startSolo(playLaunch) }) { Text("Play solo") } },
        dismissButton = { TextButton(onClick = { confirmSolo = false }) { Text("Keep party") } },
        containerColor = Chaos.colors.surface,
    )
}

fun categoryEmoji(c: String) = when (c) {
    "Funny" -> "😂"; "Crazy" -> "🤪"; "Friendship" -> "🤝"; "Couples" -> "💞"; "Family" -> "🏡"
    "Office" -> "💼"; "Challenge" -> "🏆"; "Icebreakers" -> "🧊"; else -> "✨"
}

@Composable
private fun HomeHeader(onProfile: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ChaosLogo(size = 44.dp, animated = false)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            GradientText("Chaos Party", MaterialTheme.typography.titleLarge)
            Text("Ready to cause some chaos?", style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = Chaos.colors.text) }
        Box(Modifier.size(40.dp).clip(CircleShape).background(Palette.primary).pressable(onClick = onProfile), contentAlignment = Alignment.Center) {
            Text("😎", fontSize = 20.sp)
        }
    }
}

@Composable
private fun HeroCard(active: PartySession?, players: Int, onStart: () -> Unit, onResume: () -> Unit, onSolo: () -> Unit) {
    ChaosCard(
        Modifier.padding(16.dp).fillMaxWidth(), glow = Palette.Pink,
        brush = Brush.linearGradient(listOf(Color(0xFF3B1F7A), Color(0xFF7A1F5C), Color(0xFF8A4A1A))),
        padding = PaddingValues(24.dp),
    ) {
        Text("🎉 🎲 🎤", fontSize = 24.sp)
        Spacer(Modifier.height(12.dp))
        Text("LET THE CHAOS BEGIN!", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Spacer(Modifier.height(6.dp))
        Text("Gather your friends. Pick a game. Let the fun begin.", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
        Spacer(Modifier.height(20.dp))
        if (active != null) {
            GradientButton("RESUME ${active.name.uppercase()}", onClick = onResume, brush = Palette.sun, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow)
            Text("$players players · ${active.totalGames} games played", style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(top = 8.dp, start = 8.dp))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostButton("New party", onClick = onStart, color = Color.White, modifier = Modifier.weight(1f), height = 48.dp)
                GhostButton("Play solo", onClick = onSolo, color = Color.White, modifier = Modifier.weight(1f), height = 48.dp)
            }
        } else {
            GradientButton("START A PARTY", onClick = onStart, brush = Palette.sun, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.Celebration)
            Spacer(Modifier.height(12.dp))
            GhostButton("PLAY SOLO", onClick = onSolo, color = Color.White, modifier = Modifier.fillMaxWidth(), height = 48.dp)
        }
    }
}

@Composable
private fun FeaturedCard(g: GameInfo, onClick: () -> Unit) {
    ChaosCard(Modifier.width(220.dp), onClick = onClick, padding = PaddingValues(12.dp)) {
        GameArt(g, Modifier.fillMaxWidth().height(130.dp), emojiSize = 64)
        Spacer(Modifier.height(10.dp))
        Text(g.title(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(g.localTagline(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StatPill(g.playerLabel, emoji = "👥"); StatPill("${g.durationMinutes}m", emoji = "⏱") }
    }
}

@Composable
private fun MiniGameCard(g: GameInfo, onClick: () -> Unit) {
    Column(Modifier.width(96.dp).pressable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        GameArt(g, Modifier.size(96.dp), emojiSize = 40)
        Spacer(Modifier.height(6.dp))
        Text(g.title(), style = MaterialTheme.typography.labelMedium, color = Chaos.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuickAction(emoji: String, label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    ChaosCard(modifier, onClick = onClick, padding = PaddingValues(vertical = 16.dp, horizontal = 8.dp), glow = color) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) { Text(emoji, fontSize = 24.sp) }
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Chaos.colors.text, maxLines = 1)
        }
    }
}

@Composable
fun GameListRow(g: GameInfo, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    ChaosCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GameArt(g, Modifier.size(72.dp), emojiSize = 34)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.title(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                Text(g.description, style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StatPill(g.playerLabel, emoji = "👥"); StatPill("${g.durationMinutes} min", emoji = "⏱") }
            }
            trailing?.invoke()
        }
    }
}
