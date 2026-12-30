package com.chaosparty.app.features.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.chaosparty.app.R
import com.chaosparty.app.core.locale.AppLocale
import com.chaosparty.app.domain.model.AgeTier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.chaosparty.app.BuildConfig
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.prefs.AppSettings
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.prefs.ThemeMode
import com.chaosparty.app.data.repository.AchievementRepository
import com.chaosparty.app.data.repository.PartyRepository
import com.chaosparty.app.features.profile.MenuRow
import com.chaosparty.app.navigation.CustomContentRoute
import com.chaosparty.app.navigation.PremiumRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val achievements: AchievementRepository,
    private val parties: PartyRepository,
) : ViewModel() {
    val state = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    fun run(block: suspend SettingsRepository.() -> Unit) = viewModelScope.launch { settings.block() }
    fun resetStats() = viewModelScope.launch { settings.resetStats(); achievements.reset(); parties.clearHistory() }
}

/** Sensitive categories users can switch off. */
val SensitiveCategories = listOf(
    "relationship" to R.string.cat_relationship, "personal" to R.string.cat_personal, "embarrassing" to R.string.cat_embarrassing,
    "singing" to R.string.cat_singing, "dancing" to R.string.cat_dancing, "social" to R.string.cat_social,
)


@Composable
fun SettingsScreen(nav: NavHostController, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(AppLocale.saved(context)) }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    fun pickLanguage(code: String) {
        if (code == language) return
        language = code
        AppLocale.save(context, code)
        // Android 13+ applies the per-app language itself and recreates the activity.
        if (android.os.Build.VERSION.SDK_INT < 33) (context as? Activity)?.recreate()
    }

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.settings), onBack = { nav.popBackStack() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Group(stringResource(R.string.sound_feel)) {
                    ToggleRow(stringResource(R.string.sound_effects), null, s.soundEffects, { v -> vm.run { setSound(v) } }, "🔊")
                    ToggleRow(stringResource(R.string.music), null, s.music, { v -> vm.run { setMusic(v) } }, "🎵")
                    ToggleRow(stringResource(R.string.haptics), stringResource(R.string.haptics_body), s.haptics, { v -> vm.run { setHaptics(v) } }, "📳")
                }
                Group(stringResource(R.string.appearance)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { t ->
                            val label = stringResource(when (t) { ThemeMode.DARK -> R.string.theme_dark; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.SYSTEM -> R.string.theme_system })
                            ChaosChip(label, s.theme == t, { vm.run { setTheme(t) } })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChaosChip(stringResource(R.string.language_system), language == AppLocale.SYSTEM, { pickLanguage(AppLocale.SYSTEM) })
                        AppLocale.languages.forEach { l -> ChaosChip(l.nativeName, language == l.tag, { pickLanguage(l.tag) }) }
                    }
                    Text(stringResource(R.string.language_note), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                }
                Group(stringResource(R.string.party_defaults)) {
                    StepperRow(stringResource(R.string.default_players), s.defaultPlayerCount, 2..20, { v -> vm.run { setDefaultPlayers(v) } })
                    val secs = stringResource(R.string.seconds_short)
                    StepperRow(stringResource(R.string.privacy_countdown), s.privacyCountdown, 0..5, { v -> vm.run { setPrivacyCountdown(v) } },
                        subtitle = stringResource(R.string.privacy_countdown_body), format = { secs.format(it) })
                }
                Group(stringResource(R.string.content_prefs)) {
                    Text(stringResource(R.string.age_tier), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                    AgeTierPicker(s.ageTier) { t -> vm.run { setAgeTier(t) } }
                    Text(stringResource(R.string.include_categories), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.padding(top = 8.dp))
                    SensitiveCategories.forEach { (id, label) ->
                        ToggleRow(stringResource(label), null, id !in s.disabledCategories, { vm.run { toggleCategory(id) } })
                    }
                    MenuRow(Icons.Rounded.EditNote, stringResource(R.string.my_questions)) { nav.navigate(CustomContentRoute) }
                }
                Group(stringResource(R.string.premium)) { MenuRow(Icons.Rounded.WorkspacePremium, stringResource(R.string.premium_name)) { nav.navigate(PremiumRoute) } }
                Group(stringResource(R.string.data)) {
                    MenuRow(Icons.Rounded.RestartAlt, stringResource(R.string.reset_stats)) { confirmReset = true }
                }
                Group(stringResource(R.string.about)) {
                    MenuRow(Icons.Rounded.PrivacyTip, stringResource(R.string.privacy_policy)) { open(BuildConfig.PRIVACY_POLICY_URL) }
                    MenuRow(Icons.Rounded.Description, stringResource(R.string.terms)) { open(BuildConfig.TERMS_URL) }
                    MenuRow(Icons.Rounded.Info, stringResource(R.string.about_app)) { showAbout = true }
                    MenuRow(Icons.Rounded.Tag, stringResource(R.string.app_version), trailing = BuildConfig.VERSION_NAME) { }
                }
            }
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, containerColor = Chaos.colors.surface,
        title = { Text(stringResource(R.string.reset_title)) },
        text = { Text(stringResource(R.string.reset_body)) },
        confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetStats() }) { Text(stringResource(R.string.reset_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (showAbout) AlertDialog(
        onDismissRequest = { showAbout = false }, containerColor = Chaos.colors.surface,
        title = { Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}") },
        text = { Text(stringResource(R.string.about_body)) },
        confirmButton = { TextButton(onClick = { showAbout = false }) { Text(stringResource(R.string.nice)) } },
    )
}

/** Kids / Teens / Adults selector with a one-line explanation of the selected tier. */
@Composable
fun AgeTierPicker(selected: AgeTier, onPick: (AgeTier) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AgeTier.entries.forEach { t -> ChaosChip(t.label(), selected == t, { onPick(t) }) }
    }
    Text(selected.description(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, color = Palette.Pink, modifier = Modifier.padding(top = 8.dp))
    ChaosCard(Modifier.fillMaxWidth(), content = content)
}
