package com.chaosparty.app.features.charades

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import com.chaosparty.app.R
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.features.charades.record.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Phase { PICK, READY, PLAY, DONE }
private data class Guess(val word: String, val correct: Boolean)

/** Tilt charades: phone on your forehead, friends act or describe, nod down if you got it, tilt up to pass. */
@Composable
fun CharadesScreen(nav: NavHostController, settingsVm: com.chaosparty.app.features.settings.SettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    val appSettings by settingsVm.state.collectAsStateWithLifecycle()
    CharadesContent(appSettings.ageTier, onBack = { nav.popBackStack() })
}

/** The game itself. [clipBackend] swaps the camera for a fake in tests; null uses CameraX. */
@Composable
fun CharadesContent(
    ageTier: com.chaosparty.app.domain.model.AgeTier,
    onBack: () -> Unit,
    clipBackend: ((ClipOverlayHolder) -> ClipBackend)? = null,
) {
    val feedback = LocalFeedback.current
    // Deck text follows the language the UI is shown in.
    val uiLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val language = com.chaosparty.app.core.locale.AppLocale.codeFor(uiLanguage) ?: "en"
    val decks = remember(ageTier, language) { CharadesDecks.forTier(ageTier, language) }
    var phase by remember { mutableStateOf(Phase.PICK) }
    var deck by remember { mutableStateOf(decks.firstOrNull() ?: CharadesDecks.localized(CharadesDecks.all.first(), language)) }
    var seconds by remember { mutableIntStateOf(60) }
    var queue by remember { mutableStateOf(listOf<String>()) }
    var guesses by remember { mutableStateOf(listOf<Guess>()) }
    var flash by remember { mutableStateOf<Boolean?>(null) }
    var left by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(3) }
    val clips = rememberRoundClips(clipBackend)
    val rec by clips.recorder.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val overlayLabels = remember(context) { ClipOverlayLabels.from(context) }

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
                // Give the forced landscape a moment to settle so the clip is recorded the right way up.
                launch { delay(400); clips.recorder.roundStarted() }
                for (n in 3 downTo 1) { countdown = n; feedback.sfx(Sfx.TICK); delay(1000) }
                feedback.sfx(Sfx.GO); left = seconds; phase = Phase.PLAY
            }
            Phase.PLAY -> while (left > 0 && phase == Phase.PLAY) {
                delay(1000); left--
                if (left in 1..5) feedback.sfx(Sfx.TICK)
                if (left == 0) { feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.HEAVY); phase = Phase.DONE }
            }
            else -> clips.recorder.roundEnded()
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(650); flash = null } }

    // Mirror what's on screen into the clip overlay (read on the camera's draw thread).
    SideEffect {
        clips.overlay.value = ClipOverlay(
            deck = deck.name,
            countdown = if (phase == Phase.READY) countdown else null,
            word = queue.firstOrNull().orEmpty(),
            secondsLeft = left,
            correct = guesses.count { it.correct },
            passed = guesses.count { !it.correct },
            flash = flash,
            finished = phase == Phase.DONE,
            labels = overlayLabels,
        )
    }

    val bg by animateColorAsState(when (flash) { true -> Palette.Green; false -> Palette.Orange; null -> Color.Transparent }, label = "flash")

    ChaosBackground {
        when (phase) {
            Phase.PICK -> Column(Modifier.fillMaxSize()) {
                ChaosTopBar(stringResource(R.string.charades_title), onBack = onBack)
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text(stringResource(R.string.charades_how_to),
                            style = MaterialTheme.typography.bodyLarge, color = Chaos.colors.text)
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.charades_gestures),
                            style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(45, 60, 90).forEach { s -> ChaosChip(stringResource(R.string.seconds_short, s), seconds == s, { seconds = s }) }
                        }
                        Spacer(Modifier.height(12.dp))
                        RecordOptIn(rec, onToggle = clips::toggle, onOpenSettings = clips::openSettings)
                    }
                    items(decks, key = { it.id }) { d ->
                        ChaosCard(Modifier.fillMaxWidth(), onClick = { deck = d }, glow = if (deck.id == d.id) Palette.Pink else null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(d.emoji, fontSize = 30.sp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
                                    Text(pluralStringResource(R.plurals.charades_words, d.words.size, d.words.size), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
                                }
                                if (deck.id == d.id) Text("✓", color = Palette.Pink, fontSize = 22.sp)
                            }
                        }
                    }
                }
                GradientButton(stringResource(R.string.charades_start), onClick = {
                    queue = deck.words.shuffled(); guesses = emptyList(); phase = Phase.READY
                }, modifier = Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding())
            }

            Phase.READY -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.charades_forehead), style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                    GradientText("$countdown", MaterialTheme.typography.displayLarge)
                }
                if (rec.live) RecBadge(clips.recorder::cancel, Modifier.align(Alignment.TopStart).padding(12.dp))
            }

            Phase.PLAY -> Box(Modifier.fillMaxSize().background(bg)) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { record(false) })
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { record(true) })
                }
                Text(stringResource(R.string.charades_pass_hint), Modifier.align(Alignment.BottomStart).padding(20.dp), color = Chaos.colors.textSecondary)
                Text(stringResource(R.string.charades_got_it_hint), Modifier.align(Alignment.BottomEnd).padding(20.dp), color = Chaos.colors.textSecondary)
                if (rec.live) RecBadge(clips.recorder::cancel, Modifier.align(Alignment.TopStart).padding(12.dp))
                Text("$left", Modifier.align(Alignment.TopCenter).padding(16.dp), style = MaterialTheme.typography.headlineSmall,
                    color = if (left <= 5) Palette.Red else Chaos.colors.text)
                Text(
                    when (flash) { true -> stringResource(R.string.charades_correct); false -> stringResource(R.string.charades_pass); null -> queue.firstOrNull() ?: "" },
                    Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Black, color = Color.White, textAlign = TextAlign.Center,
                )
            }

            Phase.DONE -> Column(Modifier.fillMaxSize()) {
                ChaosTopBar(stringResource(R.string.charades_times_up), onBack = { phase = Phase.PICK })
                val score = guesses.count { it.correct }
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    GradientText(pluralStringResource(R.plurals.charades_correct_guesses, score, score), MaterialTheme.typography.headlineMedium)
                    Text("${deck.emoji} ${deck.name}", color = Chaos.colors.textSecondary)
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    item { ClipPanel(rec, clips.savedTo, onSave = clips::save, onShare = clips::share, onDelete = clips::delete, modifier = Modifier.padding(bottom = 12.dp)) }
                    items(guesses) { g ->
                        Text("${if (g.correct) "✅" else "⏭️"}  ${g.word}", style = MaterialTheme.typography.bodyLarge,
                            color = if (g.correct) Chaos.colors.text else Chaos.colors.textSecondary, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
                RecordOptIn(rec, onToggle = clips::toggle, onOpenSettings = clips::openSettings, title = stringResource(R.string.record_next_round), compact = true,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
                Row(Modifier.padding(16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GhostButton(stringResource(R.string.charades_change_deck), onClick = { phase = Phase.PICK }, modifier = Modifier.weight(1f), height = 52.dp)
                    GradientButton(stringResource(R.string.charades_next_player), onClick = {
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
    val activity = androidx.activity.compose.LocalActivity.current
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

/** Owns the round recorder for the screen: permissions, save / share / delete, and clean-up on exit. */
private class RoundClips(
    private val context: Context,
    val recorder: RoundRecorder,
    val overlay: ClipOverlayHolder,
    private val requestPermissions: () -> Unit,
    private val createDocument: (String) -> Unit,
) {
    var savedTo by mutableStateOf<String?>(null)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun toggle(on: Boolean) {
        val camera = granted(Manifest.permission.CAMERA)
        val mic = granted(Manifest.permission.RECORD_AUDIO)
        recorder.setOptIn(on, camera, mic)
        if (recorder.state.value.phase == RoundRecorder.Phase.AWAITING_PERMISSION) requestPermissions()
    }

    fun onPermissions() = recorder.onPermissionResult(granted(Manifest.permission.CAMERA), granted(Manifest.permission.RECORD_AUDIO))

    fun openSettings() {
        context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)))
    }

    fun save() {
        val clip = recorder.state.value.clip ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            savedTo = if (ClipFiles.saveToGallery(context, clip) != null) "Movies/${ClipFiles.ALBUM}" else null
            if (savedTo == null) android.widget.Toast.makeText(context, context.getString(R.string.clip_save_failed), android.widget.Toast.LENGTH_SHORT).show()
        } else createDocument(ClipFiles.displayName(clip))
    }

    fun onDocument(uri: android.net.Uri?) {
        val clip = recorder.state.value.clip ?: return
        if (uri != null && ClipFiles.copyTo(context, clip, uri)) savedTo = context.getString(R.string.clip_saved_your_files)
    }

    fun share() {
        val clip = recorder.state.value.clip ?: return
        runCatching { context.startActivity(ClipFiles.shareIntent(context, clip)) }
    }

    fun delete() { recorder.deleteClip(); savedTo = null }
}

@Composable
private fun rememberRoundClips(clipBackend: ((ClipOverlayHolder) -> ClipBackend)?): RoundClips {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    var holder: RoundClips? = null
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { holder?.onPermissions() }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ClipFiles.MIME)) { holder?.onDocument(it) }
    val clips = remember {
        val dir = CacheClipStore.dir(context)
        val store = CacheClipStore(dir).also { it.clearAll() }
        val overlay = ClipOverlayHolder()
        val backend = clipBackend?.invoke(overlay)
            ?: CameraXClipBackend(context, lifecycleOwner, overlay) { CameraXClipBackend.landscape(view.display?.rotation) }
        RoundClips(
            context, RoundRecorder(backend, store), overlay,
            requestPermissions = { permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
            createDocument = { document.launch(it) },
        )
    }
    holder = clips
    val clip = clips.recorder.state.collectAsStateWithLifecycle().value.clip
    LaunchedEffect(clip) { clips.savedTo = null }
    DisposableEffect(Unit) { onDispose { clips.recorder.release() } }
    return clips
}
