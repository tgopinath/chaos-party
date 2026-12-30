package com.chaosparty.app.features.bottle

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Color.Companion.White
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.chaosparty.app.R
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.repository.ContentRepository
import com.chaosparty.app.data.repository.PartyRepository
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.navigation.PartySetupRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Bottle angles: 0° points straight up, clockwise. Player i sits at i * 360 / n. */
object BottleMath {
    fun seatAngle(i: Int, n: Int) = i * 360f / n

    /** Which seat the bottle's neck points at after rotating [rotationDeg]. */
    fun pointedSeat(rotationDeg: Float, n: Int): Int {
        val a = ((rotationDeg % 360f) + 360f) % 360f
        val seg = 360f / n
        return (((a + seg / 2) / seg).toInt()) % n
    }

    /** Several full turns, then stop on [seat] with a small wobble that stays inside its slice. */
    fun targetFor(current: Float, seat: Int, n: Int, random: Random = Random.Default): Float {
        val seg = 360f / n
        val wobble = (random.nextFloat() - 0.5f) * seg * 0.6f
        val wanted = ((seatAngle(seat, n) + wobble) % 360f + 360f) % 360f
        val base = current - (current % 360f) + 360f * (4 + random.nextInt(3))
        return base + wanted
    }
}

@HiltViewModel
class BottleViewModel @Inject constructor(
    parties: PartyRepository,
    private val content: ContentRepository,
    private val settings: com.chaosparty.app.data.prefs.SettingsRepository,
    private val locale: com.chaosparty.app.core.locale.LocaleStore,
) : ViewModel() {
    val players: StateFlow<List<Player>> = parties.observeActive()
        .map { s -> s?.let { parties.players(it.id) } ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val hasParty = parties.observeActive().map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _prompt = MutableStateFlow<String?>(null)
    val prompt = _prompt.asStateFlow()

    fun pick(type: String) = viewModelScope.launch { _prompt.value = content.randomTruthOrDare(type, settings.current().ageTier, locale.contentLanguage()) }
    fun clearPrompt() { _prompt.value = null }
}

@Composable
fun BottleScreen(nav: NavHostController, vm: BottleViewModel = hiltViewModel()) {
    val players by vm.players.collectAsStateWithLifecycle()
    val hasParty by vm.hasParty.collectAsStateWithLifecycle()
    val prompt by vm.prompt.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    val rotation = remember { Animatable(0f) }
    var spinning by remember { mutableStateOf(false) }
    var landed by remember { mutableStateOf<Int?>(null) }
    var spun by remember { mutableStateOf(false) }
    var lastSeat by remember { mutableIntStateOf(-1) }
    val scope = rememberCoroutineScope()
    val seats = players.take(12)

    LaunchedEffect(rotation.value) {
        if (!spinning || seats.size < 2) return@LaunchedEffect
        val s = BottleMath.pointedSeat(rotation.value, seats.size)
        if (s != lastSeat) { lastSeat = s; feedback.sfx(Sfx.TICK) }
    }

    fun spin() {
        if (spinning) return
        spinning = true; landed = null; vm.clearPrompt()
        feedback.sfx(Sfx.SPIN); feedback.haptic(HapticKind.TAP)
        scope.launch {
            val target = if (seats.size >= 2) BottleMath.targetFor(rotation.value, Random.nextInt(seats.size), seats.size)
            else rotation.value - (rotation.value % 360f) + 360f * (4 + Random.nextInt(3)) + Random.nextFloat() * 360f
            rotation.animateTo(target, tween(durationMillis = 3800, easing = CubicBezierEasing(0.1f, 0.75f, 0.2f, 1f)))
            spinning = false; spun = true
            if (seats.size >= 2) landed = BottleMath.pointedSeat(rotation.value, seats.size)
            feedback.sfx(Sfx.REVEAL); feedback.haptic(HapticKind.SUCCESS)
        }
    }

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.bottle_title), onBack = { nav.popBackStack() })
            Column(Modifier.weight(1f).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        landed != null -> stringResource(R.string.bottle_truth_or_dare, seats[landed!!].name)
                        seats.size >= 2 -> stringResource(R.string.bottle_hint_players)
                        else -> stringResource(R.string.bottle_hint_no_players)
                    },
                    style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).weight(1f, fill = false), contentAlignment = Alignment.Center) {
                    val radius = with(LocalDensity.current) { (constraints.maxWidth / 2f).toDp() } - 30.dp
                    seats.forEachIndexed { i, p ->
                        val a = Math.toRadians((BottleMath.seatAngle(i, seats.size) - 90f).toDouble())
                        val x = radius * cos(a).toFloat(); val y = radius * sin(a).toFloat()
                        Column(Modifier.offset(x, y), horizontalAlignment = Alignment.CenterHorizontally) {
                            PlayerAvatar(p, size = 44.dp, ring = if (landed == i) Palette.Yellow else null)
                            Text(p.name, style = MaterialTheme.typography.labelMedium, color = if (landed == i) Palette.Yellow else Chaos.colors.text, maxLines = 1)
                        }
                    }
                    Bottle(Modifier.fillMaxSize(0.55f).rotate(rotation.value))
                }
                Spacer(Modifier.height(12.dp))
                prompt?.let {
                    ChaosCard(Modifier.fillMaxWidth()) {
                        Text(it, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (spun && !spinning) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        GhostButton(stringResource(R.string.bottle_truth), onClick = { vm.pick("truth") }, modifier = Modifier.weight(1f), height = 48.dp)
                        GhostButton(stringResource(R.string.bottle_dare), onClick = { vm.pick("dare") }, modifier = Modifier.weight(1f), height = 48.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                GradientButton(
                    stringResource(if (spinning) R.string.wheel_spinning else if (spun) R.string.wheel_spin_again else R.string.wheel_spin), onClick = ::spin,
                    enabled = !spinning, brush = Palette.sun, modifier = Modifier.fillMaxWidth())
                if (!hasParty) {
                    TextButton(onClick = { nav.navigate(PartySetupRoute()) }) { Text(stringResource(R.string.bottle_add_players), textAlign = TextAlign.Center) }
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Bottle(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val cx = center.x
        val bodyW = w * 0.26f; val bodyH = w * 0.48f
        val neckW = w * 0.09f; val neckH = w * 0.28f
        val glass = Brush.horizontalGradient(listOf(Color(0xFF1F7A4D), Color(0xFF3DDC97), Color(0xFF1F7A4D)), startX = cx - bodyW / 2, endX = cx + bodyW / 2)
        // neck points up at 0°
        val bodyTop = center.y - bodyH * 0.1f
        drawRoundRect(glass, Offset(cx - bodyW / 2, bodyTop), Size(bodyW, bodyH), CornerRadius(bodyW * 0.35f))
        drawRoundRect(glass, Offset(cx - neckW / 2, bodyTop - neckH + bodyW * 0.2f), Size(neckW, neckH), CornerRadius(neckW * 0.4f))
        drawRoundRect(Palette.Yellow, Offset(cx - neckW * 0.65f, bodyTop - neckH + bodyW * 0.15f), Size(neckW * 1.3f, neckW * 0.6f), CornerRadius(neckW * 0.2f))
        drawRoundRect(White.copy(alpha = 0.25f), Offset(cx - bodyW * 0.3f, bodyTop + bodyH * 0.12f), Size(bodyW * 0.12f, bodyH * 0.6f), CornerRadius(bodyW * 0.06f))
    }
}
