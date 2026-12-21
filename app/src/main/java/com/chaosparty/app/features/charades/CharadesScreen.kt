package com.chaosparty.app.features.charades

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import kotlinx.coroutines.delay

private enum class Phase { PICK, READY, PLAY, DONE }
private data class Guess(val word: String, val correct: Boolean)

/** Tilt charades: phone on your forehead, friends act or describe, nod down if you got it, tilt up to pass. */
@Composable
fun CharadesScreen(nav: NavHostController, settingsVm: com.chaosparty.app.features.settings.SettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    val feedback = LocalFeedback.current
    val appSettings by settingsVm.state.collectAsStateWithLifecycle()
    val decks = CharadesDecks.forTier(appSettings.ageTier)
    var phase by remember { mutableStateOf(Phase.PICK) }
    var deck by remember { mutableStateOf(CharadesDecks.all.first()) }
    var seconds by remember { mutableIntStateOf(60) }
    var queue by remember { mutableStateOf(listOf<String>()) }
    var guesses by remember { mutableStateOf(listOf<Guess>()) }
    var flash by remember { mutableStateOf<Boolean?>(null) }
    var left by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(3) }

    fun record(correct: Boolean) {
        if (phase != Phase.PLAY || queue.isEmpty() || flash != null) return
        guesses = guesses + Guess(queue.first(), correct)
        queue = queue.drop(1)
        flash = correct
        feedback.sfx(if (correct) Sfx.CORRECT else Sfx.WRONG)
        feedback.haptic(if (correct) HapticKind.SUCCESS else HapticKind.TAP)
        if (queue.isEmpty()) phase = Phase.DONE
    }

    LandscapeAndAwake(active = phase == Phase.READY || phase == Phase.PLAY)
    TiltSensor(active = phase == Phase.PLAY) { g -> record(g == TiltDetector.Gesture.CORRECT) }
    BackHandler(enabled = phase == Phase.READY || phase == Phase.PLAY) { phase = Phase.DONE }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.READY -> {
                for (n in 3 downTo 1) { countdown = n; feedback.sfx(Sfx.TICK); delay(1000) }
                feedback.sfx(Sfx.GO); left = seconds; phase = Phase.PLAY
            }
            Phase.PLAY -> while (left > 0 && phase == Phase.PLAY) {
                delay(1000); left--
                if (left in 1..5) feedback.sfx(Sfx.TICK)
                if (left == 0) { feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.HEAVY); phase = Phase.DONE }
            }
            else -> Unit
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(650); flash = null } }

    val bg by animateColorAsState(when (flash) { true -> Palette.Green; false -> Palette.Orange; null -> Color.Transparent }, label = "flash")

    ChaosBackground {
        when (phase) {
            Phase.PICK -> Column(Modifier.fillMaxSize()) {
                ChaosTopBar("Tilt Charades", onBack = { nav.popBackStack() })
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text("Hold the phone on your forehead, screen facing your friends. They act or describe the word without saying it.",
                            style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
                        Spacer(Modifier.height(6.dp))
                        Text("Nod down when you get it ✅ · Tilt up to pass ⏭️ · Or tap the sides of the screen.",
                            style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(45, 60, 90).forEach { s -> ChaosChip("${s}s", seconds == s, { seconds = s }) }
                        }
                    }
                    items(decks, key = { it.id }) { d ->
                        ChaosCard(Modifier.fillMaxWidth(), onClick = { deck = d }, glow = if (deck.id == d.id) Palette.Pink else null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(d.emoji, fontSize = 30.sp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                    Text(plural(d.words.size, "word"), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                                }
                                if (deck.id == d.id) Text("✓", color = Palette.Pink, fontSize = 22.sp)
                            }
                        }
                    }
                }
                GradientButton("START", onClick = {
                    queue = deck.words.shuffled(); guesses = emptyList(); phase = Phase.READY
                }, modifier = Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding())
            }

            Phase.READY -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Put it on your forehead", style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text)
                    GradientText("$countdown", MaterialTheme.typography.displayLarge)
                }
            }

            Phase.PLAY -> Box(Modifier.fillMaxSize().background(bg)) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { record(false) })
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { record(true) })
                }
                Text("⏭️ Pass", Modifier.align(Alignment.BottomStart).padding(20.dp), color = Chaos.colors.textSecondary)
                Text("Got it ✅", Modifier.align(Alignment.BottomEnd).padding(20.dp), color = Chaos.colors.textSecondary)
                Text("$left", Modifier.align(Alignment.TopCenter).padding(16.dp), style = MaterialTheme.typography.headlineSmall,
                    color = if (left <= 5) Palette.Red else Chaos.colors.text)
                Text(
                    when (flash) { true -> "Correct!"; false -> "Pass"; null -> queue.firstOrNull() ?: "" },
                    Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Black, color = Color.White, textAlign = TextAlign.Center,
                )
            }

            Phase.DONE -> Column(Modifier.fillMaxSize()) {
                ChaosTopBar("Time's up!", onBack = { phase = Phase.PICK })
                val score = guesses.count { it.correct }
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    GradientText(plural(score, "correct guess", "correct guesses"), MaterialTheme.typography.headlineMedium)
                    Text("${deck.emoji} ${deck.name}", color = Chaos.colors.textSecondary)
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(guesses) { g ->
                        Text("${if (g.correct) "✅" else "⏭️"}  ${g.word}", style = MaterialTheme.typography.bodyLarge,
                            color = if (g.correct) Chaos.colors.text else Chaos.colors.textSecondary, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
                Row(Modifier.padding(16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GhostButton("Change deck", onClick = { phase = Phase.PICK }, modifier = Modifier.weight(1f), height = 52.dp)
                    GradientButton("NEXT PLAYER", onClick = {
                        queue = deck.words.shuffled(); guesses = emptyList(); phase = Phase.READY
                    }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Landscape and screen-on while a round is live; restores the previous orientation afterwards. */
@Composable
private fun LandscapeAndAwake(active: Boolean) {
    val activity = LocalContext.current as? Activity
    val view = LocalView.current
    DisposableEffect(active) {
        val before = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (active) { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; view.keepScreenOn = true }
        onDispose { if (active) { activity?.requestedOrientation = before; view.keepScreenOn = false } }
    }
}

@Composable
private fun TiltSensor(active: Boolean, onGesture: (TiltDetector.Gesture) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onGesture)
    DisposableEffect(active) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val detector = TiltDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { detector.onGravity(e.values[2])?.let { latest(it) } }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        if (active && sensor != null) sm?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(listener) }
    }
}
