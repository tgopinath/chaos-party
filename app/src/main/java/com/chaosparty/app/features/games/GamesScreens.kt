package com.chaosparty.app.features.games

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.features.home.GameListRow
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryFilter(
    val query: String = "",
    val category: LibraryCategory = LibraryCategory.ALL,
    val tag: String? = null,
    val players: Int? = null,
    val maxDuration: Int? = null,
    val type: GameType? = null,
)

object LibraryFiltering {
    fun apply(games: List<GameInfo>, f: LibraryFilter, favorites: Set<GameId>): List<GameInfo> = games.filter { g ->
        (f.query.isBlank() || g.name.contains(f.query, true) || g.description.contains(f.query, true) || g.tagline.contains(f.query, true)) &&
            (f.category == LibraryCategory.ALL || (f.category == LibraryCategory.FAVORITES && g.id in favorites) || f.category in g.categories) &&
            (f.tag == null || f.tag in g.homeCategories) &&
            (f.players == null || f.players in g.minPlayers..g.maxPlayers) &&
            (f.maxDuration == null || g.durationMinutes <= f.maxDuration) &&
            (f.type == null || g.type == f.type)
    }
}

@HiltViewModel
class GamesViewModel @Inject constructor(
    private val games: GameRepository,
    private val parties: PartyRepository,
    private val launcher: PartyLauncher,
) : ViewModel() {
    val favorites = games.observeFavorites().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val activeParty = parties.observeActive().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activePlayers: StateFlow<List<Player>> = parties.observeActive().flatMapLatest { s ->
        if (s == null) flowOf(emptyList()) else parties.observeStandings(s.id).map { l -> l.map { it.player } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleFavorite(id: GameId) = viewModelScope.launch { games.setFavorite(id, id !in favorites.value) }
    fun launch(sessionId: Long, id: GameId) = launcher.launch(sessionId, id)
    fun random(sessionId: Long, go: (Launch?) -> Unit) = viewModelScope.launch { go(launcher.random(sessionId)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamesScreen(nav: NavHostController, initialCategory: String?, vm: GamesViewModel = hiltViewModel()) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val libCat = LibraryCategory.entries.firstOrNull { it.label == initialCategory }
    var filter by rememberSaveable(initialCategory, saver = filterSaver) {
        mutableStateOf(LibraryFilter(category = libCat ?: LibraryCategory.ALL, tag = if (libCat == null) initialCategory else null))
    }
    var showFilters by remember { mutableStateOf(false) }
    val list = LibraryFiltering.apply(GameCatalog.all, filter, favorites)

    ChaosBackground {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(16.dp)) {
                    Text("Game Library", style = MaterialTheme.typography.headlineLarge, color = Chaos.colors.text)
                    Text("${GameCatalog.all.size} games · 960+ prompts", style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = filter.query, onValueChange = { filter = filter.copy(query = it.take(40)) },
                            placeholder = { Text("Search games") }, singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            shape = RoundedCornerShape(50), modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.Purple, unfocusedContainerColor = Chaos.colors.surface, focusedContainerColor = Chaos.colors.surface),
                        )
                        Spacer(Modifier.width(8.dp))
                        val active = filter.players != null || filter.maxDuration != null || filter.type != null
                        RoundIconButton(if (active) "●" else "⚙", size = 52.dp, color = if (active) Palette.Pink else Palette.Purple) { showFilters = true }
                    }
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    filter.tag?.let { tag -> item { ChaosChip("$tag ✕", true, { filter = filter.copy(tag = null) }, accent = Palette.Pink) } }
                    items(LibraryCategory.entries) { c ->
                        ChaosChip(c.label, filter.category == c, { filter = filter.copy(category = c) }, emoji = if (c == LibraryCategory.FAVORITES) "❤️" else null)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (list.isEmpty()) item {
                EmptyState(
                    if (filter.category == LibraryCategory.FAVORITES) "💔" else "🔍",
                    if (filter.category == LibraryCategory.FAVORITES) "No favorites yet" else "No games match",
                    if (filter.category == LibraryCategory.FAVORITES) "Tap the heart on any game to save it here." else "Try a different search or clear the filters.",
                ) { GhostButton("Clear filters", onClick = { filter = LibraryFilter() }) }
            }
            items(list, key = { it.id }) { g ->
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    GameListRow(g, trailing = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(onClick = { vm.toggleFavorite(g.id) }) {
                                Icon(if (g.id in favorites) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite",
                                    tint = if (g.id in favorites) Palette.Pink else Chaos.colors.textSecondary)
                            }
                            RoundIconButton("▶", color = Palette.Pink) { nav.navigate(GameDetailRoute(g.id.id)) }
                        }
                    }) { nav.navigate(GameDetailRoute(g.id.id)) }
                }
            }
        }
    }

    if (showFilters) ModalBottomSheet(onDismissRequest = { showFilters = false }, containerColor = Chaos.colors.surface) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Filters", style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            Text("Number of players", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf<Int?>(null, 1, 2, 3, 4, 6, 10, 20).forEach { n ->
                    ChaosChip(n?.toString() ?: "Any", filter.players == n, { filter = filter.copy(players = n) })
                }
            }
            Text("Duration", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf<Int?>(null, 10, 15, 20).forEach { d ->
                    ChaosChip(d?.let { "≤ $it min" } ?: "Any", filter.maxDuration == d, { filter = filter.copy(maxDuration = d) })
                }
            }
            Text("Game type", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChaosChip("Any", filter.type == null, { filter = filter.copy(type = null) })
                GameType.entries.forEach { t -> ChaosChip(t.label, filter.type == t, { filter = filter.copy(type = t) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostButton("Reset", onClick = { filter = filter.copy(players = null, maxDuration = null, type = null) }, modifier = Modifier.weight(1f))
                GradientButton("SHOW ${LibraryFiltering.apply(GameCatalog.all, filter, favorites).size}", onClick = { showFilters = false }, modifier = Modifier.weight(1f))
            }
        }
    }
}

private val filterSaver = androidx.compose.runtime.saveable.Saver<MutableState<LibraryFilter>, List<Any?>>(
    save = { s -> s.value.let { listOf(it.query, it.category.name, it.tag, it.players, it.maxDuration, it.type?.name) } },
    restore = { l ->
        mutableStateOf(LibraryFilter(l[0] as String, LibraryCategory.valueOf(l[1] as String), l[2] as String?, l[3] as Int?, l[4] as Int?,
            (l[5] as String?)?.let(GameType::valueOf)))
    },
)

@Composable
fun GameDetailScreen(nav: NavHostController, vm: GamesViewModel = hiltViewModel()) {
    val entry = nav.currentBackStackEntry
    val gameId = remember { entry?.toRoute<GameDetailRoute>()?.gameId } ?: return
    val game = GameCatalog.get(gameId)
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val party by vm.activeParty.collectAsStateWithLifecycle()
    val players by vm.activePlayers.collectAsStateWithLifecycle()
    val enough = players.size >= game.minPlayers

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(game.title(), onBack = { nav.popBackStack() }) {
                IconButton(onClick = { vm.toggleFavorite(game.id) }) {
                    Icon(if (game.id in favorites) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite",
                        tint = if (game.id in favorites) Palette.Pink else Chaos.colors.text)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                GameArt(game, Modifier.fillMaxWidth().height(220.dp), emojiSize = 110)
                Spacer(Modifier.height(16.dp))
                GradientText(game.title(), MaterialTheme.typography.displaySmall)
                Text(game.localTagline(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.textSecondary)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatPill(game.playerLabel, emoji = "👥"); StatPill("${game.durationMinutes} min", emoji = "⏱"); StatPill(game.type.label, emoji = "🏷")
                }
                Spacer(Modifier.height(16.dp))
                Text(game.description, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
                Spacer(Modifier.height(20.dp))
                Text("How to play", style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text)
                Spacer(Modifier.height(8.dp))
                game.howToPlay.forEachIndexed { i, s ->
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = Palette.Pink, modifier = Modifier.width(28.dp))
                        Text(s, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                val p = party
                if (p != null && !enough) {
                    Text("Needs ${game.minPlayers}+ players — your party has ${players.size}.", style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Orange, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                    GhostButton("Add players", onClick = { nav.navigate(EditPlayersRoute(p.id)) }, modifier = Modifier.fillMaxWidth())
                } else if (p != null) {
                    GradientButton("PLAY WITH ${p.name.uppercase()}", icon = Icons.Rounded.PlayArrow, modifier = Modifier.fillMaxWidth(), onClick = {
                        val l = vm.launch(p.id, game.id); nav.navigate(PlayRoute(l.sessionId, l.gameId.id, l.playId))
                    })
                    Spacer(Modifier.height(8.dp))
                    GhostButton("Start a new party instead", onClick = { nav.navigate(PartySetupRoute(gameId = game.id.id)) }, modifier = Modifier.fillMaxWidth(), height = 48.dp)
                } else {
                    GradientButton("PLAY NOW", icon = Icons.Rounded.PlayArrow, modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(PartySetupRoute(gameId = game.id.id)) })
                }
            }
        }
    }
}

/** Pick the next game for the running party. */
@Composable
fun ChooseGameScreen(nav: NavHostController, vm: GamesViewModel = hiltViewModel()) {
    val sessionId = remember { nav.currentBackStackEntry?.toRoute<ChooseGameRoute>()?.sessionId } ?: return
    val players by vm.activePlayers.collectAsStateWithLifecycle()
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar("Pick the next game", onBack = { nav.popBackStack() })
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    ChaosCard(Modifier.fillMaxWidth(), brush = Palette.party, onClick = {
                        vm.random(sessionId) { l -> l?.let { nav.navigate(PlayRoute(it.sessionId, it.gameId.id, it.playId)) { popUpTo<ChooseGameRoute> { inclusive = true } } } }
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🎲", fontSize = 36.sp); Spacer(Modifier.width(12.dp))
                            Column { Text("Surprise us!", style = MaterialTheme.typography.titleLarge, color = Color.White)
                                Text("Let chaos pick a random game", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f)) }
                        }
                    }
                }
                items(GameCatalog.all) { g ->
                    val ok = players.size in g.minPlayers..g.maxPlayers
                    GameListRow(g, trailing = { if (!ok) Text("${g.minPlayers}+", color = Palette.Orange, style = MaterialTheme.typography.labelLarge) }) {
                        if (ok) {
                            val l = vm.launch(sessionId, g.id)
                            nav.navigate(PlayRoute(l.sessionId, l.gameId.id, l.playId)) { popUpTo<ChooseGameRoute> { inclusive = true } }
                        } else nav.navigate(EditPlayersRoute(sessionId))
                    }
                }
            }
        }
    }
}
