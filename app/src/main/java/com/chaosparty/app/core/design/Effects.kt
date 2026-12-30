package com.chaosparty.app.core.design

import com.chaosparty.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.domain.model.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class Particle(val x: Float, val vx: Float, val vy: Float, val size: Float, val color: Color, val spin: Float, val delay: Float)

/** Lightweight confetti burst drawn on a single Canvas. */
@Composable
fun Confetti(modifier: Modifier = Modifier, count: Int = 90, durationMs: Int = 3200, key: Any = Unit) {
    val colors = listOf(Palette.Purple, Palette.Pink, Palette.Orange, Palette.Yellow, Palette.Cyan, Palette.Green)
    val particles = remember(key) {
        List(count) {
            Particle(Random.nextFloat(), Random.nextFloat() * 0.4f - 0.2f, Random.nextFloat() * 0.6f + 0.5f,
                Random.nextFloat() * 10f + 8f, colors.random(), Random.nextFloat() * 720f - 360f, Random.nextFloat() * 0.35f)
        }
    }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs, easing = LinearEasing)) }
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        if (p >= 1f) return@Canvas
        particles.forEach { pt ->
            val t = ((p - pt.delay) / (1f - pt.delay)).coerceIn(0f, 1f)
            if (t <= 0f) return@forEach
            val x = (pt.x + pt.vx * t) * size.width
            val y = -20f + (pt.vy * t + 0.9f * t * t) * size.height
            rotate(pt.spin * t, Offset(x, y)) {
                drawRect(pt.color.copy(alpha = 1f - t * 0.6f), Offset(x, y), Size(pt.size, pt.size * 0.55f))
            }
        }
    }
}

/** "3… 2… 1… LET'S GO!" with sound and haptics. */
@Composable
fun CountdownOverlay(onDone: () -> Unit, steps: List<String> = listOf("3", "2", "1", stringResource(R.string.ui_lets_go))) {
    val feedback = LocalFeedback.current
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        for (i in steps.indices) {
            index = i
            val last = i == steps.lastIndex
            feedback.sfx(if (last) Sfx.GO else Sfx.TICK)
            feedback.haptic(if (last) HapticKind.HEAVY else HapticKind.TAP)
            delay(if (last) 900 else 800)
        }
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Palette.Midnight.copy(alpha = 0.94f)), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = index,
            transitionSpec = { (scaleIn(initialScale = 2.2f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut()) },
            label = "countdown",
        ) { i ->
            GradientText(
                steps[i],
                style = if (steps[i].length > 2) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayLarge.copy(fontSize = 140.sp, lineHeight = 140.sp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Privacy cover shown between players. The next player's content stays hidden until they
 * confirm they hold the phone, then a short countdown runs.
 */
@Composable
fun PassPhoneCover(
    player: Player,
    countdownSeconds: Int,
    onReveal: () -> Unit,
    message: String? = null,
    hint: String? = null,
) {
    val messageText = message ?: stringResource(R.string.pass_phone_to)
    val hintText = hint ?: stringResource(R.string.no_peeking)
    val feedback = LocalFeedback.current
    var counting by remember(player.id) { mutableStateOf(false) }
    var remaining by remember(player.id) { mutableIntStateOf(countdownSeconds) }
    LaunchedEffect(counting) {
        if (!counting) return@LaunchedEffect
        while (remaining > 0 && isActive) { feedback.sfx(Sfx.TICK); delay(1000); remaining-- }
        feedback.haptic(HapticKind.TAP)
        onReveal()
    }
    val t = rememberInfiniteTransition(label = "handoff")
    val swing by t.animateFloat(-12f, 12f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "swing")
    val pulse by t.animateFloat(1f, 1.08f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")

    ChaosBackground {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("📱", fontSize = 72.sp, modifier = Modifier.rotate(swing))
            Spacer(Modifier.height(24.dp))
            Text(messageText.uppercase(), style = MaterialTheme.typography.labelLarge, color = Chaos.colors.textSecondary)
            Spacer(Modifier.height(12.dp))
            PlayerAvatar(player, size = 96.dp, ring = Palette.Pink, modifier = Modifier.scale(pulse))
            Spacer(Modifier.height(12.dp))
            GradientText(player.name, MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(hintText, style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(40.dp))
            if (counting && remaining > 0) {
                Text("$remaining", style = MaterialTheme.typography.displayLarge.copy(fontSize = 96.sp), color = Palette.Yellow)
            } else {
                GradientButton(stringResource(R.string.show_me, player.name.uppercase()), onClick = {
                    if (countdownSeconds <= 0) onReveal() else counting = true
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun AnimatedScore(value: Int, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.headlineMedium, color: Color = Chaos.colors.text) {
    val animated by animateIntAsState(value, tween(700, easing = FastOutSlowInEasing), label = "score")
    Text("$animated", modifier = modifier, style = style, color = color)
}

/** Shrinking timer bar; calls [onTimeout] once. Pauses while [paused]. */
@Composable
fun TimerBar(totalSeconds: Int, key: Any, paused: Boolean, onTimeout: () -> Unit, modifier: Modifier = Modifier) {
    var remainingMs by remember(key) { mutableLongStateOf(totalSeconds * 1000L) }
    val feedback = LocalFeedback.current
    LaunchedEffect(key, paused) {
        if (paused) return@LaunchedEffect
        while (remainingMs > 0 && isActive) {
            delay(100); remainingMs -= 100
            if (remainingMs in 1..5000 && remainingMs % 1000 == 0L) feedback.sfx(Sfx.TICK)
        }
        if (remainingMs <= 0) onTimeout()
    }
    val frac = remainingMs / (totalSeconds * 1000f)
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Text("⏱ " + stringResource(R.string.seconds_short, ((remainingMs + 999) / 1000).toInt()), style = MaterialTheme.typography.labelMedium,
                color = if (frac < 0.25f) Palette.Red else Chaos.colors.textSecondary)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { frac.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
            color = if (frac < 0.25f) Palette.Red else Palette.Cyan, trackColor = Chaos.colors.text.copy(alpha = 0.1f),
        )
    }
}

/** Brand mark drawn in Compose with orbiting shapes (used on splash + headers). */
@Composable
fun ChaosLogo(size: androidx.compose.ui.unit.Dp = 120.dp, animated: Boolean = true) {
    val t = rememberInfiniteTransition(label = "logo")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "angle")
    val wobble by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "wobble")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            val c = center
            val shapes = listOf(Palette.Cyan, Palette.Yellow, Palette.Pink, Palette.Orange)
            shapes.forEachIndexed { i, color ->
                val a = Math.toRadians(((if (animated) angle else 0f) + i * 90f).toDouble())
                val p = Offset(c.x + cos(a).toFloat() * r * 0.88f, c.y + sin(a).toFloat() * r * 0.88f)
                drawCircle(color, radius = r * 0.09f, center = p)
            }
            // burst
            val path = androidx.compose.ui.graphics.Path()
            val spikes = 8
            for (k in 0 until spikes * 2) {
                val rr = if (k % 2 == 0) r * 0.72f else r * 0.46f
                val a = Math.toRadians((k * 180.0 / spikes) - 90 + (if (animated) wobble else 0f))
                val pt = Offset(c.x + cos(a).toFloat() * rr, c.y + sin(a).toFloat() * rr)
                if (k == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()
            drawPath(path, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Palette.Purple, Palette.Pink, Palette.Orange), Offset(0f, 0f), Offset(this.size.width, this.size.height)))
            drawCircle(Palette.Midnight, radius = r * 0.32f, center = c)
            drawCircle(Palette.Yellow, radius = r * 0.05f, center = Offset(c.x - r * 0.12f, c.y - r * 0.06f))
            drawCircle(Palette.Yellow, radius = r * 0.05f, center = Offset(c.x + r * 0.12f, c.y - r * 0.06f))
            drawArc(Palette.Cyan, 20f, 140f, false, topLeft = Offset(c.x - r * 0.15f, c.y - r * 0.08f), size = Size(r * 0.3f, r * 0.22f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.05f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}

@Composable
fun PausedOverlay(onResume: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Midnight.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("⏸️", fontSize = 64.sp)
            Text(stringResource(R.string.ui_game_paused), style = MaterialTheme.typography.headlineLarge, color = Color.White)
            Text(stringResource(R.string.ui_progress_saved), style = MaterialTheme.typography.bodyLarge, color = Palette.Secondary)
            GradientButton(stringResource(R.string.ui_resume), onClick = onResume, modifier = Modifier.width(220.dp))
        }
    }
}
