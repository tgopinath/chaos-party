package com.chaosparty.app.features.profile

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.chaosparty.app.BuildConfig
import com.chaosparty.app.core.design.*
import com.chaosparty.app.core.util.ShareCards
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.Achievements
import com.chaosparty.app.domain.rules.Stats
import com.chaosparty.app.monetization.BillingManager
import com.chaosparty.app.monetization.BillingStatus
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.navigation.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class ProfileState(
    val stats: Stats = Stats(),
    val unlocked: Map<String, Long> = emptyMap(),
    val favoriteGame: GameId? = null,
    val premium: Boolean = false,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    settings: SettingsRepository,
    achievements: AchievementRepository,
    parties: PartyRepository,
    entitlements: EntitlementRepository,
) : ViewModel() {
    val state = combine(settings.stats, achievements.observeUnlocked(), parties.observeGameCounts(), entitlements.isPremium) { st, un, counts, p ->
        ProfileState(st, un, counts.maxByOrNull { it.value }?.key, p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfileState())
}

@Composable
fun ProfileScreen(nav: NavHostController, vm: ProfileViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ChaosBackground {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(Palette.party), contentAlignment = Alignment.Center) { Text("😎", fontSize = 32.sp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Party Host", style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
                        Text(if (s.premium) "👑 Premium" else "Free plan", style = MaterialTheme.typography.bodyMedium, color = if (s.premium) Palette.Yellow else Chaos.colors.textSecondary)
                    }
                    IconButton(onClick = { nav.navigate(SettingsRoute) }) { Icon(Icons.Rounded.Settings, "Settings", tint = Chaos.colors.text) }
                }
            }
            item {
                val st = s.stats
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("🎉", "${st.totalParties}", "Parties", Modifier.weight(1f))
                        StatTile("🎮", "${st.gamesPlayed}", "Games played", Modifier.weight(1f))
                        StatTile("🏆", "${st.totalWins}", "Winners crowned", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("⚡", st.bestReactionMs?.let { "${it}ms" } ?: "—", "Best reaction", Modifier.weight(1f))
                        StatTile("💯", "${st.highestScore}", "Highest score", Modifier.weight(1f))
                        StatTile(s.favoriteGame?.let { GameCatalog.get(it).emoji } ?: "❔", s.favoriteGame?.let { GameCatalog.get(it).name.substringBefore(" ") } ?: "—", "Favorite game", Modifier.weight(1f))
                    }
                }
            }
            item {
                SectionHeader("Achievements · ${s.unlocked.size}/${Achievements.all.size}", action = "See all") { nav.navigate(AchievementsRoute) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Achievements.all.take(5).forEach { a ->
                        val on = a.id in s.unlocked
                        Box(Modifier.size(56.dp).clip(CircleShape).background(if (on) Palette.primary else androidx.compose.ui.graphics.SolidColor(Chaos.colors.surface)).alpha(if (on) 1f else 0.5f),
                            contentAlignment = Alignment.Center) { Text(if (on) a.icon else "🔒", fontSize = 26.sp) }
                    }
                }
            }
            if (!s.premium) item {
                ChaosCard(Modifier.fillMaxWidth(), brush = Palette.sun, onClick = { nav.navigate(PremiumRoute) }) {
                    Text("👑 Go Premium", style = MaterialTheme.typography.headlineSmall, color = Palette.Midnight)
                    Text("Ultimate Party Pack, premium wheels, 10-game marathons.", style = MaterialTheme.typography.bodyMedium, color = Palette.Midnight.copy(alpha = 0.8f))
                }
            }
            item { MenuRow(Icons.Rounded.EditNote, "My questions & dares") { nav.navigate(CustomContentRoute) } }
            item { MenuRow(Icons.Rounded.EmojiEvents, "Achievements") { nav.navigate(AchievementsRoute) } }
            item { MenuRow(Icons.Rounded.Autorenew, "Punishment wheel") { nav.navigate(WheelRoute()) } }
            item { MenuRow(Icons.Rounded.Refresh, "Spin the bottle") { nav.navigate(BottleRoute) } }
            item { MenuRow(Icons.Rounded.ScreenRotation, "Tilt charades") { nav.navigate(CharadesRoute) } }
            item {
                MenuRow(Icons.Rounded.Share, "Invite friends") {
                    ShareCards.shareText(context, "🎉 Let's play Chaos Party — party games on one phone! ${BuildConfig.STORE_URL}", "Invite friends")
                }
            }
            item { MenuRow(Icons.Rounded.Settings, "Settings") { nav.navigate(SettingsRoute) } }
        }
    }
}

@Composable
private fun StatTile(emoji: String, value: String, label: String, modifier: Modifier) {
    ChaosCard(modifier, padding = PaddingValues(12.dp)) {
        Text(emoji, fontSize = 22.sp)
        Text(value, style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Chaos.colors.textSecondary, maxLines = 1)
    }
}

@Composable
fun MenuRow(icon: ImageVector, label: String, trailing: String? = null, onClick: () -> Unit) {
    ChaosCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Palette.Pink); Spacer(Modifier.width(16.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.weight(1f))
            if (trailing != null) Text(trailing, style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
            Icon(Icons.Rounded.ChevronRight, null, tint = Chaos.colors.textSecondary)
        }
    }
}

// ===================== ACHIEVEMENTS =====================

@Composable
fun AchievementsScreen(nav: NavHostController, vm: ProfileViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar("Achievements", onBack = { nav.popBackStack() })
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(Achievements.all, key = { it.id }) { a ->
                    val at = s.unlocked[a.id]
                    val (v, goal) = a.progress(s.stats)
                    ChaosCard(Modifier.fillMaxWidth(), glow = if (at != null) Palette.Yellow else null, padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(if (at != null) Palette.sun else androidx.compose.ui.graphics.SolidColor(Chaos.colors.surfaceHigh)),
                                contentAlignment = Alignment.Center) { Text(if (at != null) a.icon else "🔒", fontSize = 26.sp) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.title, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                Text(a.description, style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                                Spacer(Modifier.height(6.dp))
                                if (at != null) Text("Unlocked ${DateFormat.getDateInstance().format(Date(at))}", style = MaterialTheme.typography.labelSmall, color = Palette.Yellow)
                                else LinearProgressIndicator(progress = { (v.toFloat() / goal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = Palette.Pink, trackColor = Chaos.colors.text.copy(alpha = 0.1f))
                            }
                            if (at == null) Text(" ${v.coerceAtMost(goal)}/$goal", style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

// ===================== CUSTOM CONTENT =====================

@HiltViewModel
class CustomContentViewModel @Inject constructor(
    private val content: ContentRepository,
    private val entitlements: EntitlementRepository,
    private val settings: com.chaosparty.app.data.prefs.SettingsRepository,
) : ViewModel() {
    val custom = content.observeCustom().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val premium = entitlements.isPremium
    fun add(game: GameId, text: String, alt: String?, type: String, done: (AddResult) -> Unit) = viewModelScope.launch {
        done(content.addCustom(game, text, alt, type, entitlements.isPremium.value, settings.current().ageTier))
    }
    fun delete(id: Long) = viewModelScope.launch { content.deleteCustom(id) }
}

@Composable
fun CustomContentScreen(nav: NavHostController, vm: CustomContentViewModel = hiltViewModel()) {
    val items by vm.custom.collectAsStateWithLifecycle()
    val premium by vm.premium.collectAsStateWithLifecycle()
    var game by remember { mutableStateOf(GameId.MOST_LIKELY) }
    var tdType by remember { mutableStateOf("truth") }
    var text by remember { mutableStateOf("") }
    var alt by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val games = listOf(GameId.MOST_LIKELY, GameId.TRUTH_OR_DARE, GameId.WOULD_YOU_RATHER, GameId.GUESS_PERSON)
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar("My questions", onBack = { nav.popBackStack() })
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    ChaosCard(Modifier.fillMaxWidth()) {
                        Text("Add your own", style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                        Text(if (premium) "Unlimited custom questions" else "${items.size}/${ContentRepository.FREE_CUSTOM_LIMIT} free custom questions",
                            style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            games.forEach { g -> ChaosChip(GameCatalog.get(g).name, g == game, { game = g; message = null }, emoji = GameCatalog.get(g).emoji) }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (game == GameId.TRUTH_OR_DARE) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChaosChip("Truth", tdType == "truth", { tdType = "truth" }); ChaosChip("Dare", tdType == "dare", { tdType = "dare" })
                        }
                        OutlinedTextField(text, { text = it.take(160); message = null }, Modifier.fillMaxWidth(), label = {
                            Text(when (game) { GameId.MOST_LIKELY -> "Who is most likely to…"; GameId.WOULD_YOU_RATHER -> "Option A"; GameId.GUESS_PERSON -> "This person…"; else -> "Your ${tdType}" })
                        })
                        if (game == GameId.WOULD_YOU_RATHER) OutlinedTextField(alt, { alt = it.take(160) }, Modifier.fillMaxWidth(), label = { Text("Option B") })
                        message?.let { Text(it, color = Palette.Orange, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                        Spacer(Modifier.height(10.dp))
                        GradientButton("ADD", height = 48.dp, enabled = text.isNotBlank() && (game != GameId.WOULD_YOU_RATHER || alt.isNotBlank()), modifier = Modifier.fillMaxWidth(), onClick = {
                            vm.add(game, text, if (game == GameId.WOULD_YOU_RATHER) alt else null, if (game == GameId.TRUTH_OR_DARE) tdType else "") { r ->
                                when (r) {
                                    AddResult.Added -> { text = ""; alt = ""; message = "Added! It'll show up in your next game." }
                                    AddResult.LimitReached -> nav.navigate(PremiumRoute)
                                    is AddResult.Rejected -> message = r.reason
                                }
                            }
                        })
                    }
                }
                if (items.isEmpty()) item { EmptyState("✍️", "No custom questions yet", "Inside jokes welcome — keep them kind.") }
                items(items, key = { it.id }) { q ->
                    ChaosCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(GameId.fromOrNull(q.gameId)?.let { GameCatalog.get(it).emoji } ?: "✍️", fontSize = 22.sp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(q.content + (q.alt?.let { " / $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.text)
                                Text(GameId.fromOrNull(q.gameId)?.let { GameCatalog.get(it).name } ?: "", style = MaterialTheme.typography.labelSmall, color = Chaos.colors.textSecondary)
                            }
                            IconButton(onClick = { vm.delete(q.id) }) { Icon(Icons.Rounded.Delete, "Delete", tint = Palette.Red) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollCompat() = this.then(Modifier.horizontalScroll(rememberScrollState()))

// ===================== PREMIUM =====================

@HiltViewModel
class PremiumViewModel @Inject constructor(private val billing: BillingManager, private val entitlements: EntitlementRepository) : ViewModel() {
    val premium = entitlements.isPremium
    val price = billing.price
    val status = billing.status
    val debugPremium = entitlements.debugPremium
    init { billing.connect() }
    fun buy(activity: android.app.Activity?): String? = activity?.let { billing.launchPurchase(it) } ?: "Couldn't open Google Play."
    fun restore() = billing.refresh()
    fun setDebug(on: Boolean) = entitlements.setDebugPremium(on)
}

@Composable
fun PremiumScreen(nav: NavHostController, vm: PremiumViewModel = hiltViewModel()) {
    val premium by vm.premium.collectAsStateWithLifecycle()
    val price by vm.price.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val debug by vm.debugPremium.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var message by remember { mutableStateOf<String?>(null) }
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar("Chaos Party Premium", onBack = { nav.popBackStack() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("👑", fontSize = 80.sp)
                GradientText(if (premium) "You're Premium!" else "Unlock the full chaos", MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center,
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.Yellow, Palette.Orange, Palette.Pink)))
                Spacer(Modifier.height(20.dp))
                listOf(
                    "👑" to "Ultimate Party Pack — the best prompts in every game",
                    "✍️" to "Unlimited custom questions",
                    "🎡" to "Gold Rush & Galaxy wheel themes",
                    "📊" to "Advanced scoreboard with full round history",
                    "🏁" to "Exclusive 10-game Marathon mode",
                ).forEach { (e, t) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(e, fontSize = 24.sp); Spacer(Modifier.width(14.dp))
                        Text(t, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                    }
                }
                message?.let { Text(it, color = Palette.Orange, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                if (BuildConfig.DEBUG) {
                    Spacer(Modifier.height(16.dp))
                    ToggleRow("Debug: force Premium", "Debug builds only — for testing gating", debug, vm::setDebug, "🧪")
                }
            }
            Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!premium) {
                    GradientButton(price?.let { "UNLOCK FOR $it" } ?: "UNLOCK PREMIUM", brush = Palette.sun, modifier = Modifier.fillMaxWidth(),
                        enabled = status is BillingStatus.Ready, onClick = { message = vm.buy(activity) })
                    if (status is BillingStatus.Unavailable) Text((status as BillingStatus.Unavailable).message, color = Chaos.colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = { vm.restore(); message = "Checking Google Play for your purchases…" }, modifier = Modifier.fillMaxWidth()) { Text("Restore purchases") }
            }
        }
    }
}
