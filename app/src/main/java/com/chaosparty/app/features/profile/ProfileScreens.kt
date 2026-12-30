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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.chaosparty.app.BuildConfig
import com.chaosparty.app.R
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
    val inviteText = stringResource(R.string.profile_invite_text, BuildConfig.STORE_URL)
    val inviteTitle = stringResource(R.string.profile_invite_friends)
    ChaosBackground {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(Palette.party), contentAlignment = Alignment.Center) { Text("😎", fontSize = 32.sp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.profile_party_host), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
                        Text(if (s.premium) "👑 " + stringResource(R.string.premium) else stringResource(R.string.profile_free_plan), style = MaterialTheme.typography.bodyMedium, color = if (s.premium) Palette.Yellow else Chaos.colors.textSecondary)
                    }
                    IconButton(onClick = { nav.navigate(SettingsRoute) }) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings), tint = Chaos.colors.text) }
                }
            }
            item {
                val st = s.stats
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("🎉", "${st.totalParties}", stringResource(R.string.profile_stat_parties), Modifier.weight(1f))
                        StatTile("🎮", "${st.gamesPlayed}", stringResource(R.string.profile_stat_games_played), Modifier.weight(1f))
                        StatTile("🏆", "${st.totalWins}", stringResource(R.string.profile_stat_winners), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("⚡", st.bestReactionMs?.let { stringResource(R.string.profile_ms_value, it) } ?: "—", stringResource(R.string.profile_stat_best_reaction), Modifier.weight(1f))
                        StatTile("💯", "${st.highestScore}", stringResource(R.string.profile_stat_highest_score), Modifier.weight(1f))
                        StatTile(s.favoriteGame?.let { GameCatalog.get(it).emoji } ?: "❔", s.favoriteGame?.let { GameCatalog.get(it).title() } ?: "—", stringResource(R.string.profile_stat_favorite_game), Modifier.weight(1f))
                    }
                }
            }
            item {
                SectionHeader(stringResource(R.string.profile_achievements_count, s.unlocked.size, Achievements.all.size), action = stringResource(R.string.ui_see_all)) { nav.navigate(AchievementsRoute) }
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
                    Text("👑 " + stringResource(R.string.profile_go_premium), style = MaterialTheme.typography.headlineSmall, color = Palette.Midnight)
                    Text(stringResource(R.string.profile_go_premium_body), style = MaterialTheme.typography.bodyMedium, color = Palette.Midnight.copy(alpha = 0.8f))
                }
            }
            item { MenuRow(Icons.Rounded.EditNote, stringResource(R.string.my_questions)) { nav.navigate(CustomContentRoute) } }
            item { MenuRow(Icons.Rounded.EmojiEvents, stringResource(R.string.profile_achievements)) { nav.navigate(AchievementsRoute) } }
            item { MenuRow(Icons.Rounded.Autorenew, stringResource(R.string.punishment_wheel)) { nav.navigate(WheelRoute()) } }
            item { MenuRow(Icons.Rounded.Refresh, stringResource(R.string.home_spin_bottle)) { nav.navigate(BottleRoute) } }
            item { MenuRow(Icons.Rounded.ScreenRotation, stringResource(R.string.home_tilt_charades)) { nav.navigate(CharadesRoute) } }
            item {
                MenuRow(Icons.Rounded.Share, inviteTitle) {
                    ShareCards.shareText(context, inviteText, inviteTitle)
                }
            }
            item { MenuRow(Icons.Rounded.Settings, stringResource(R.string.settings)) { nav.navigate(SettingsRoute) } }
        }
    }
}

@Composable
private fun StatTile(emoji: String, value: String, label: String, modifier: Modifier) {
    ChaosCard(modifier, padding = PaddingValues(12.dp)) {
        Text(emoji, fontSize = 22.sp)
        Text(value, style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Chaos.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
            ChaosTopBar(stringResource(R.string.profile_achievements), onBack = { nav.popBackStack() })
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
                                Text(a.localTitle(), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                Text(a.localDescription(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                                Spacer(Modifier.height(6.dp))
                                if (at != null) Text(stringResource(R.string.profile_unlocked_on, DateFormat.getDateInstance().format(Date(at))), style = MaterialTheme.typography.labelSmall, color = Palette.Yellow)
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
    var rejectedReason by remember { mutableStateOf<String?>(null) }
    val games = listOf(GameId.MOST_LIKELY, GameId.TRUTH_OR_DARE, GameId.WOULD_YOU_RATHER, GameId.GUESS_PERSON)
    val addedMessage = stringResource(R.string.profile_custom_added)
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.profile_my_questions), onBack = { nav.popBackStack() })
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    ChaosCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.profile_add_your_own), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
                        Text(if (premium) stringResource(R.string.profile_custom_unlimited) else pluralStringResource(R.plurals.profile_custom_free_count, ContentRepository.FREE_CUSTOM_LIMIT, items.size, ContentRepository.FREE_CUSTOM_LIMIT),
                            style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            games.forEach { g -> ChaosChip(GameCatalog.get(g).title(), g == game, { game = g; message = null; rejectedReason = null }, emoji = GameCatalog.get(g).emoji) }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (game == GameId.TRUTH_OR_DARE) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChaosChip(stringResource(R.string.profile_truth), tdType == "truth", { tdType = "truth" }); ChaosChip(stringResource(R.string.profile_dare), tdType == "dare", { tdType = "dare" })
                        }
                        OutlinedTextField(text, { text = it.take(160); message = null; rejectedReason = null }, Modifier.fillMaxWidth(), label = {
                            Text(stringResource(when (game) {
                                GameId.MOST_LIKELY -> R.string.profile_hint_most_likely
                                GameId.WOULD_YOU_RATHER -> R.string.profile_option_a
                                GameId.GUESS_PERSON -> R.string.profile_hint_guess_person
                                else -> if (tdType == "dare") R.string.profile_your_dare else R.string.profile_your_truth
                            }))
                        })
                        if (game == GameId.WOULD_YOU_RATHER) OutlinedTextField(alt, { alt = it.take(160) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_option_b)) })
                        (rejectedReason?.let { localModerationReason(it) } ?: message)?.let { Text(it, color = Palette.Orange, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                        Spacer(Modifier.height(10.dp))
                        GradientButton(stringResource(R.string.profile_add), height = 48.dp, enabled = text.isNotBlank() && (game != GameId.WOULD_YOU_RATHER || alt.isNotBlank()), modifier = Modifier.fillMaxWidth(), onClick = {
                            vm.add(game, text, if (game == GameId.WOULD_YOU_RATHER) alt else null, if (game == GameId.TRUTH_OR_DARE) tdType else "") { r ->
                                when (r) {
                                    AddResult.Added -> { text = ""; alt = ""; message = addedMessage; rejectedReason = null }
                                    AddResult.LimitReached -> nav.navigate(PremiumRoute)
                                    is AddResult.Rejected -> { message = null; rejectedReason = r.reason }
                                }
                            }
                        })
                    }
                }
                if (items.isEmpty()) item { EmptyState("✍️", stringResource(R.string.profile_custom_empty), stringResource(R.string.profile_custom_empty_body)) }
                items(items, key = { it.id }) { q ->
                    ChaosCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(GameId.fromOrNull(q.gameId)?.let { GameCatalog.get(it).emoji } ?: "✍️", fontSize = 22.sp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(q.content + (q.alt?.let { " / $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.text)
                                Text(GameId.fromOrNull(q.gameId)?.let { GameCatalog.get(it).title() } ?: "", style = MaterialTheme.typography.labelSmall, color = Chaos.colors.textSecondary)
                            }
                            IconButton(onClick = { vm.delete(q.id) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.profile_delete), tint = Palette.Red) }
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
    /** Starts the purchase; returns an (already localized) error message, or null on success. */
    fun buy(activity: android.app.Activity): String? = billing.launchPurchase(activity)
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
    val buyFailed = stringResource(R.string.profile_buy_failed)
    val restoring = stringResource(R.string.profile_restoring)
    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.premium_name), onBack = { nav.popBackStack() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("👑", fontSize = 80.sp)
                GradientText(stringResource(if (premium) R.string.profile_premium_active else R.string.profile_premium_title), MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center,
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.Yellow, Palette.Orange, Palette.Pink)))
                Spacer(Modifier.height(20.dp))
                listOf(
                    "👑" to stringResource(R.string.profile_perk_pack),
                    "✍️" to stringResource(R.string.profile_custom_unlimited),
                    "🎡" to stringResource(R.string.profile_perk_wheels),
                    "📊" to stringResource(R.string.profile_perk_scoreboard),
                    "🏁" to stringResource(R.string.profile_perk_marathon),
                ).forEach { (e, t) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(e, fontSize = 24.sp); Spacer(Modifier.width(14.dp))
                        Text(t, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                    }
                }
                message?.let { Text(it, color = Palette.Orange, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                if (BuildConfig.DEBUG) {
                    Spacer(Modifier.height(16.dp))
                    ToggleRow(stringResource(R.string.profile_debug_premium), stringResource(R.string.profile_debug_premium_body), debug, vm::setDebug, "🧪")
                }
            }
            Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!premium) {
                    GradientButton(price?.let { stringResource(R.string.profile_unlock_for, it) } ?: stringResource(R.string.profile_unlock_premium), brush = Palette.sun, modifier = Modifier.fillMaxWidth(),
                        enabled = status is BillingStatus.Ready, onClick = { message = if (activity == null) buyFailed else vm.buy(activity) })
                    if (status is BillingStatus.Unavailable) Text((status as BillingStatus.Unavailable).message, color = Chaos.colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = { vm.restore(); message = restoring }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.profile_restore)) }
            }
        }
    }
}
