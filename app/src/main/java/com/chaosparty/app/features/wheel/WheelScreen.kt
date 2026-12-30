package com.chaosparty.app.features.wheel

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.chaosparty.app.R
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.domain.rules.ContentModerator
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.navigation.PremiumRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class WheelTheme(val id: String, @StringRes val nameRes: Int, val colors: List<Color>, val premium: Boolean)

val WheelThemes = listOf(
    WheelTheme("neon", R.string.wheel_theme_neon, listOf(Palette.Purple, Palette.Pink, Palette.Orange, Palette.Cyan, Palette.Yellow), false),
    WheelTheme("candy", R.string.wheel_theme_candy, listOf(Color(0xFFFF8FAB), Color(0xFFFFC2D1), Color(0xFFA0E7E5), Color(0xFFB4F8C8), Color(0xFFFBE7C6)), false),
    WheelTheme("gold", R.string.wheel_theme_gold, listOf(Color(0xFFB8860B), Color(0xFFFFD166), Color(0xFF7C5B12), Color(0xFFE6B422)), true),
    WheelTheme("galaxy", R.string.wheel_theme_galaxy, listOf(Color(0xFF1E1B4B), Color(0xFF4C1D95), Color(0xFF0E7490), Color(0xFF831843)), true),
)

/** Why an option couldn't be added; the screen turns it into text. */
sealed interface WheelAddError {
    /** Moderator's own reason. */
    data class Rejected(val reason: String) : WheelAddError
    data object Full : WheelAddError
    data object Duplicate : WheelAddError
}

/**
 * Default options are stored in English (SettingsRepository.DEFAULT_WHEEL) and shown translated;
 * options the players typed themselves are shown as typed.
 */
@Composable
fun rememberWheelLabel(): (String) -> String {
    val translated = stringArrayResource(R.array.wheel_default_options)
    return remember(translated) {
        { option ->
            val i = SettingsRepository.DEFAULT_WHEEL.indexOf(option)
            if (i >= 0 && i < translated.size) translated[i] else option
        }
    }
}

object WheelMath {
    /** Index of the segment under the top pointer for a wheel rotated by [rotationDeg]. */
    fun landedIndex(rotationDeg: Float, count: Int): Int {
        val seg = 360f / count
        val pointer = ((270f - rotationDeg) % 360f + 360f) % 360f // pointer at 12 o'clock
        return (pointer / seg).toInt().coerceIn(0, count - 1)
    }

    /** Target rotation that lands on [index] after several full turns. */
    fun targetFor(current: Float, index: Int, count: Int, random: Random = Random.Default): Float {
        val seg = 360f / count
        val inside = seg * (0.2f + random.nextFloat() * 0.6f)
        val wantedMod = ((270f - (index * seg + inside)) % 360f + 360f) % 360f
        val base = current - (current % 360f) + 360f * (5 + random.nextInt(3))
        return base + wantedMod
    }
}

@HiltViewModel
class WheelViewModel @Inject constructor(private val settings: SettingsRepository, entitlements: EntitlementRepository) : ViewModel() {
    val options = settings.wheelOptions.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.DEFAULT_WHEEL)
    val theme = settings.settings.map { s -> WheelThemes.firstOrNull { it.id == s.wheelTheme } ?: WheelThemes[0] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, WheelThemes[0])
    val premium = entitlements.isPremium

    /** [shown] is how each option currently reads on screen (translated defaults), so duplicates are caught in any language. */
    fun add(text: String, shown: List<String> = emptyList()): WheelAddError? {
        val r = ContentModerator.check(text)
        if (r is ContentModerator.Result.Rejected) return WheelAddError.Rejected(r.reason)
        if (options.value.size >= MAX) return WheelAddError.Full
        if ((options.value + shown).any { it.equals(text.trim(), true) }) return WheelAddError.Duplicate
        viewModelScope.launch { settings.setWheelOptions(options.value + text.trim()) }
        return null
    }
    fun remove(text: String) { if (options.value.size > MIN) viewModelScope.launch { settings.setWheelOptions(options.value - text) } }
    fun reset() = viewModelScope.launch { settings.setWheelOptions(SettingsRepository.DEFAULT_WHEEL) }
    fun setTheme(t: WheelTheme) = viewModelScope.launch { settings.setWheelTheme(t.id) }

    companion object { const val MAX = 16; const val MIN = 2 }
}

@Composable
fun WheelScreen(nav: NavHostController, playerName: String?, vm: WheelViewModel = hiltViewModel()) {
    val options by vm.options.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val premium by vm.premium.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    val rotation = remember { Animatable(0f) }
    var spinning by remember { mutableStateOf(false) }
    var winner by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val label = rememberWheelLabel()
    val shown = options.map(label)

    // Tick each time a segment boundary passes the pointer.
    var lastSeg by remember { mutableIntStateOf(-1) }
    LaunchedEffect(rotation.value, options.size) {
        if (!spinning) return@LaunchedEffect
        val seg = WheelMath.landedIndex(rotation.value, options.size)
        if (seg != lastSeg) { lastSeg = seg; feedback.sfx(Sfx.SPIN) }
    }

    fun spin() {
        if (spinning || options.size < 2) return
        spinning = true; winner = null
        val target = Random.nextInt(options.size)
        scope.launch {
            rotation.animateTo(WheelMath.targetFor(rotation.value, target, options.size),
                tween(durationMillis = 4200, easing = CubicBezierEasing(0.12f, 0.8f, 0.2f, 1f)))
            winner = WheelMath.landedIndex(rotation.value, options.size)
            spinning = false
            feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.SUCCESS)
        }
    }

    ChaosBackground {
        Column(Modifier.fillMaxSize()) {
            ChaosTopBar(stringResource(R.string.wheel_title), onBack = { nav.popBackStack() }) {
                TextButton(onClick = { editing = !editing }, enabled = !spinning) {
                    Text(stringResource(if (editing) R.string.wheel_done else R.string.wheel_edit), maxLines = 1)
                }
            }
            if (editing) WheelEditor(vm, options, shown, theme, premium) { nav.navigate(PremiumRoute) }
            else Column(Modifier.weight(1f).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(playerName?.let { stringResource(R.string.wheel_player_fate, it) } ?: stringResource(R.string.wheel_spin_prompt),
                    style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().aspectRatio(1f).weight(1f, fill = false), contentAlignment = Alignment.Center) {
                    Wheel(shown, theme, winner, Modifier.fillMaxSize().rotate(rotation.value))
                    // Pointer
                    Canvas(Modifier.fillMaxSize()) {
                        val p = Path().apply { moveTo(center.x - 22f, 0f); lineTo(center.x + 22f, 0f); lineTo(center.x, 52f); close() }
                        drawPath(p, Color.White)
                        drawCircle(Palette.Midnight, radius = size.minDimension * 0.08f)
                        drawCircle(Color.White, radius = size.minDimension * 0.08f, style = Stroke(6f))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) {
                    winner?.let { GradientText("🎉 ${shown.getOrNull(it) ?: ""}", MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center) }
                }
                GradientButton(
                    stringResource(if (spinning) R.string.wheel_spinning else if (winner != null) R.string.wheel_spin_again else R.string.wheel_spin), onClick = ::spin,
                    enabled = !spinning, brush = Palette.sun, modifier = Modifier.fillMaxWidth())
                if (playerName != null && winner != null) {
                    Spacer(Modifier.height(8.dp))
                    GhostButton(stringResource(R.string.wheel_back_to_game), onClick = { nav.popBackStack() }, modifier = Modifier.fillMaxWidth(), height = 48.dp)
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Wheel(options: List<String>, theme: WheelTheme, winner: Int?, modifier: Modifier) {
    Canvas(modifier.padding(8.dp)) {
        val n = options.size
        val sweep = 360f / n
        val r = size.minDimension / 2
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true; textSize = (r * 0.075f).coerceAtLeast(22f); color = android.graphics.Color.WHITE
            typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = android.graphics.Paint.Align.RIGHT
        }
        options.forEachIndexed { i, text ->
            val start = i * sweep
            val base = theme.colors[i % theme.colors.size]
            drawArc(if (winner == i) Color.White else base, start, sweep, true, topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2))
            drawArc(Palette.Midnight.copy(alpha = 0.35f), start, sweep, true, topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2), style = Stroke(3f))
            rotate(start + sweep / 2, center) {
                val light = winner == i || base.luminance() > 0.55f
                paint.color = if (light) Palette.Midnight.toArgb() else android.graphics.Color.WHITE
                val label = if (text.length > 18) text.take(17) + "…" else text
                drawContext.canvas.nativeCanvas.drawText(label, center.x + r * 0.9f, center.y + paint.textSize / 3, paint)
            }
        }
        drawCircle(Color.White.copy(alpha = 0.9f), radius = r, style = Stroke(8f))
        // studs
        repeat(n) { i ->
            val a = Math.toRadians((i * sweep).toDouble())
            drawCircle(Palette.Yellow, radius = 6f, center = Offset(center.x + cos(a).toFloat() * (r - 4f), center.y + sin(a).toFloat() * (r - 4f)))
        }
    }
}

@Composable
private fun WheelEditor(vm: WheelViewModel, options: List<String>, shown: List<String>, theme: WheelTheme, premium: Boolean, onPremium: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<WheelAddError?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.wheel_theme), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
        Spacer(Modifier.height(8.dp))
        // Scrolls sideways so longer theme names in other languages never get squeezed.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WheelThemes.forEach { t ->
                val locked = t.premium && !premium
                val name = stringResource(t.nameRes)
                ChaosChip(if (locked) stringResource(R.string.wheel_theme_locked, name) else name, t.id == theme.id, { if (locked) onPremium() else vm.setTheme(t) })
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.wheel_options_count, options.size, WheelViewModel.MAX), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text)
        options.forEachIndexed { i, o ->
            val s = shown.getOrElse(i) { o }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wheel_option_item, s), style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.remove(o) }, enabled = options.size > WheelViewModel.MIN) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.wheel_remove_option, s), tint = Palette.Red)
                }
            }
        }
        val errorText = when (val e = error) {
            is WheelAddError.Rejected -> com.chaosparty.app.core.design.localModerationReason(e.reason)
            WheelAddError.Full -> stringResource(R.string.wheel_err_full, WheelViewModel.MAX)
            WheelAddError.Duplicate -> stringResource(R.string.wheel_err_duplicate)
            null -> null
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it.take(40); error = null }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.wheel_add_placeholder)) },
                singleLine = true, isError = error != null, supportingText = errorText?.let { e -> { Text(e) } })
            Spacer(Modifier.width(8.dp))
            RoundIconButton("+", enabled = text.isNotBlank()) { error = vm.add(text, shown); if (error == null) text = "" }
        }
        TextButton(onClick = { vm.reset() }) { Text(stringResource(R.string.wheel_reset)) }
    }
}
