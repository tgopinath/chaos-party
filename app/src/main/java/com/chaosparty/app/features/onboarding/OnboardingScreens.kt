package com.chaosparty.app.features.onboarding

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.prefs.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@Composable
fun SplashScreen(onboardingDone: Boolean?, onDone: (Boolean) -> Unit) {
    val scale = remember { Animatable(0.3f) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 250f)) }
    LaunchedEffect(Unit) { while (progress < 1f) { delay(16); progress = (progress + 0.012f).coerceAtMost(1f) } }
    LaunchedEffect(onboardingDone, progress >= 1f) {
        if (onboardingDone != null && progress >= 1f) onDone(onboardingDone)
    }
    ChaosBackground {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.scale(scale.value)) { ChaosLogo(size = 160.dp) }
            Spacer(Modifier.height(24.dp))
            GradientText(stringResource(R.string.app_name).uppercase(), MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.tagline), style = MaterialTheme.typography.titleMedium, color = Chaos.colors.textSecondary)
            Spacer(Modifier.height(40.dp))
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.width(160.dp).height(6.dp).clip(CircleShape),
                color = Palette.Pink, trackColor = Chaos.colors.text.copy(alpha = 0.1f),
            )
        }
    }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    fun finish(interests: Set<String>, then: () -> Unit) = viewModelScope.launch { settings.finishOnboarding(interests); then() }
}

/** Interest keys (stored in settings, stay English) to emoji. Shown via [interestLabel]. */
val InterestOptions = listOf("Friends" to "🎉", "Couples" to "💞", "Family" to "🏡", "College" to "🎓", "Office Parties" to "💼")

@Composable
fun interestLabel(key: String): String = when (key) {
    "Friends" -> stringResource(R.string.onb_interest_friends)
    "Couples" -> stringResource(R.string.onb_interest_couples)
    "Family" -> stringResource(R.string.onb_interest_family)
    "College" -> stringResource(R.string.onb_interest_college)
    "Office Parties" -> stringResource(R.string.onb_interest_office)
    else -> key
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var interests by rememberSaveable { mutableStateOf(setOf<String>()) }
    var showHow by remember { mutableStateOf(false) }
    val finish: () -> Unit = { vm.finish(interests, onFinish) }

    ChaosBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    repeat(3) { i ->
                        val w by animateDpAsState(if (i == step) 28.dp else 8.dp, label = "dot")
                        Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(if (i <= step) Palette.Pink else Chaos.colors.text.copy(alpha = 0.2f)))
                    }
                }
                TextButton(onClick = finish) { Text(stringResource(R.string.onb_skip), color = Chaos.colors.textSecondary, style = MaterialTheme.typography.labelLarge) }
            }
            AnimatedContent(step, transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
            }, modifier = Modifier.weight(1f), label = "onb") { s ->
                when (s) {
                    0 -> WelcomeStep(onPlay = { step = 1 }, onHow = { showHow = true })
                    1 -> InterestsStep(interests, onToggle = { interests = if (it in interests) interests - it else interests + it }, onNext = { step = 2 })
                    else -> PrivacyStep(onDone = finish)
                }
            }
        }
    }
    if (showHow) HowItWorksSheet(onDismiss = { showHow = false })
}

@Composable
private fun WelcomeStep(onPlay: () -> Unit, onHow: () -> Unit) {
    val t = rememberInfiniteTransition(label = "w")
    val bob by t.animateFloat(-8f, 8f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "bob")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Box(Modifier.offset(y = bob.dp)) { ChaosLogo(size = 180.dp) }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { listOf("🎤", "🕵️", "⚡", "🤔", "🔥").forEach { Text(it, fontSize = 28.sp) } }
        Spacer(Modifier.height(24.dp))
        GradientText(stringResource(R.string.onb_welcome_title), MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.onb_welcome_body),
            style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.weight(1f, fill = false).heightIn(min = 32.dp))
        Spacer(Modifier.height(32.dp))
        GradientButton(stringResource(R.string.onb_lets_play), onClick = onPlay, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        GhostButton(stringResource(R.string.onb_how_it_works), onClick = onHow, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InterestsStep(selected: Set<String>, onToggle: (String) -> Unit, onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.onb_interests_title), style = MaterialTheme.typography.headlineLarge, color = Chaos.colors.text)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.onb_interests_body), style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary)
        Spacer(Modifier.height(24.dp))
        InterestOptions.forEachIndexed { i, (label, emoji) ->
            val on = label in selected
            ChaosCard(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                onClick = { onToggle(label) }, glow = if (on) Palette.Pink else null,
                brush = if (on) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.Purple.copy(alpha = 0.5f), Palette.Pink.copy(alpha = 0.35f))) else null,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(emoji, fontSize = 32.sp)
                    Spacer(Modifier.width(16.dp))
                    Text(interestLabel(label), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                    Text(if (on) "✓" else "", style = MaterialTheme.typography.titleLarge, color = Palette.Yellow)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        GradientButton(stringResource(if (selected.isEmpty()) R.string.onb_skip_for_now else R.string.onb_continue), onClick = onNext, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PrivacyStep(onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(32.dp))
        Text("🔒", fontSize = 72.sp)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.onb_privacy_title), style = MaterialTheme.typography.headlineLarge, color = Chaos.colors.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        listOf(
            "📴" to stringResource(R.string.onb_privacy_offline),
            "🙅" to stringResource(R.string.onb_privacy_no_account),
            "📱" to stringResource(R.string.onb_privacy_local),
            "🛡️" to stringResource(R.string.onb_privacy_safe),
        ).forEach { (e, t) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(e, fontSize = 24.sp); Spacer(Modifier.width(16.dp))
                Text(t, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
            }
        }
        Spacer(Modifier.height(32.dp))
        GradientButton(stringResource(R.string.onb_start_chaos), onClick = onDone, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HowItWorksSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Chaos.colors.surface) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.onb_how_title), style = MaterialTheme.typography.headlineMedium, color = Chaos.colors.text)
            listOf(
                "1" to stringResource(R.string.onb_how_step1, 20),
                "2" to stringResource(R.string.onb_how_step2),
                "3" to stringResource(R.string.onb_how_step3),
                "4" to stringResource(R.string.onb_how_step4),
            ).forEach { (n, t) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Palette.primary), contentAlignment = Alignment.Center) {
                        Text(n, style = MaterialTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color.White)
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(t, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
                }
            }
            GradientButton(stringResource(R.string.onb_got_it), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}
