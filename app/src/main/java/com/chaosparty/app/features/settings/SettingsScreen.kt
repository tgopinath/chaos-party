package com.chaosparty.app.features.settings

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
    "relationship" to "Relationship truths", "personal" to "Personal truths", "embarrassing" to "Embarrassing truths",
    "singing" to "Singing dares", "dancing" to "Dancing dares", "social" to "Social dares",
)

@Composable
fun SettingsScreen(nav: NavHostController, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar("Settings", onBack = { nav.popBackStack() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Group("Sound & feel") {
                    ToggleRow("Sound effects", null, s.soundEffects, { v -> vm.run { setSound(v) } }, "🔊")
                    ToggleRow("Background music", null, s.music, { v -> vm.run { setMusic(v) } }, "🎵")
                    ToggleRow("Haptic feedback", "Vibration on taps and reveals", s.haptics, { v -> vm.run { setHaptics(v) } }, "📳")
                }
                Group("Appearance") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { t -> ChaosChip(t.label, s.theme == t, { vm.run { setTheme(t) } }) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Language", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ChaosChip("English", s.language == "en", { vm.run { setLanguage("en") } }) }
                    Text("Question packs are written in English. More languages can be added as downloadable packs.",
                        style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                }
                Group("Party defaults") {
                    StepperRow("Default player count", s.defaultPlayerCount, 2..20, { v -> vm.run { setDefaultPlayers(v) } })
                    StepperRow("Privacy countdown", s.privacyCountdown, 0..5, { v -> vm.run { setPrivacyCountdown(v) } }, subtitle = "Before secret content appears", format = { "${it}s" })
                }
                Group("Content preferences") {
                    ToggleRow("Teen-rated prompts", "Crushes and dating questions (still no adult content)", s.allowTeenContent, { v -> vm.run { setTeen(v) } }, "💘")
                    Text("Include categories", style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, modifier = Modifier.padding(top = 8.dp))
                    SensitiveCategories.forEach { (id, label) ->
                        ToggleRow(label, null, id !in s.disabledCategories, { vm.run { toggleCategory(id) } })
                    }
                    MenuRow(Icons.Rounded.EditNote, "My questions & dares") { nav.navigate(CustomContentRoute) }
                }
                Group("Premium") { MenuRow(Icons.Rounded.WorkspacePremium, "Chaos Party Premium") { nav.navigate(PremiumRoute) } }
                Group("Data") {
                    MenuRow(Icons.Rounded.RestartAlt, "Reset statistics") { confirmReset = true }
                }
                Group("About") {
                    MenuRow(Icons.Rounded.PrivacyTip, "Privacy policy") { open(BuildConfig.PRIVACY_POLICY_URL) }
                    MenuRow(Icons.Rounded.Description, "Terms and conditions") { open(BuildConfig.TERMS_URL) }
                    MenuRow(Icons.Rounded.Info, "About Chaos Party") { showAbout = true }
                    MenuRow(Icons.Rounded.Tag, "App version", trailing = BuildConfig.VERSION_NAME) { }
                }
            }
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, containerColor = Chaos.colors.surface,
        title = { Text("Reset statistics?") },
        text = { Text("This permanently clears your stats, achievements and past parties. A party in progress is kept. This can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetStats() }) { Text("Reset everything") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
    if (showAbout) AlertDialog(
        onDismissRequest = { showAbout = false }, containerColor = Chaos.colors.surface,
        title = { Text("Chaos Party ${BuildConfig.VERSION_NAME}") },
        text = { Text("One Phone. Unlimited Fun.\n\nParty games for friends, couples, families and coworkers. Works offline, needs no account, and keeps everything on this phone.") },
        confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Nice!") } },
    )
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, color = Palette.Pink, modifier = Modifier.padding(top = 8.dp))
    ChaosCard(Modifier.fillMaxWidth(), content = content)
}
