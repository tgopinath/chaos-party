package com.chaosparty.app.features.charades.record

import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.chaosparty.app.core.design.*
import com.chaosparty.app.features.charades.record.RoundRecorder.Notice

const val PRIVACY_NOTE = "Clips stay on this phone and are never uploaded."

fun Notice.message(): String = when (this) {
    Notice.PERMISSION_DENIED -> "Camera access is off, so rounds play without recording."
    Notice.NO_MIC -> "Microphone is off, so the clip will have no sound."
    Notice.NO_CAMERA -> "This phone has no front camera, so rounds can't be recorded."
    Notice.FAILED -> "The camera couldn't record that round. The game wasn't affected."
    Notice.CANCELLED -> "Recording stopped. Nothing from that round was kept."
    Notice.TOO_SHORT -> "That clip was too short to keep."
}

/** The per-round opt-in switch with its privacy note and any permission / camera notice. */
@Composable
fun RecordOptIn(
    state: RoundRecorder.State,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Record this round",
    compact: Boolean = false,
) {
    ChaosCard(modifier.fillMaxWidth(), glow = if (state.optedIn) Palette.Red else null, padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
        ToggleRow(
            title = title,
            subtitle = if (compact) null else "The front camera films your friends acting it out. The word, timer and score go on the video.",
            checked = state.optedIn || state.phase == RoundRecorder.Phase.AWAITING_PERMISSION,
            onChange = onToggle,
            emoji = "🎥",
        )
        Text("🔒 $PRIVACY_NOTE" + if (compact) "" else " Replay, save or share it when the round ends.",
            style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        val notice = state.notice
        if (notice != null && notice != Notice.CANCELLED && notice != Notice.FAILED && notice != Notice.TOO_SHORT) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(notice.message(), style = MaterialTheme.typography.bodySmall, color = Palette.Orange, modifier = Modifier.weight(1f))
                if (notice == Notice.PERMISSION_DENIED || notice == Notice.NO_MIC) {
                    TextButton(onClick = onOpenSettings) { Text("Settings", color = Palette.Cyan) }
                }
            }
        }
    }
}

/** Shown while a round is being recorded. Anyone can tap it to stop and discard the recording. */
@Composable
fun RecBadge(onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val pulse = if (LocalInspectionMode.current) 1f else rememberInfiniteTransition(label = "rec")
        .animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot").value
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onCancel)
            .semantics { contentDescription = "Recording. Tap to stop and discard" }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(12.dp).alpha(pulse).clip(CircleShape).background(Palette.Red))
        Text("REC", color = Color.White, fontWeight = FontWeight.Black, fontSize = 14.sp)
        Text("✕ Stop", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
    }
}

/** After the round: replay, save, share or delete the clip. */
@Composable
fun ClipPanel(
    state: RoundRecorder.State,
    savedTo: String?,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    player: @Composable (Clip, Modifier) -> Unit = { c, m -> ClipPlayer(c, m) },
) {
    val clip = state.clip
    when {
        clip != null -> ChaosCard(modifier.fillMaxWidth(), glow = Palette.Pink, padding = PaddingValues(12.dp)) {
            var confirmDelete by remember { mutableStateOf(false) }
            player(clip, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Text(
                "🎬 Round clip · ${ClipFiles.durationLabel(clip.durationMs)} · ${ClipFiles.sizeLabel(clip.sizeBytes)} · MP4" + if (!clip.hasAudio) " · no sound" else "",
                style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ClipAction(if (savedTo != null) Icons.Rounded.CheckCircle else Icons.Rounded.Download, if (savedTo != null) "Saved" else "Save", enabled = savedTo == null, onClick = onSave)
                ClipAction(Icons.Rounded.Share, "Share", tint = Palette.Pink, onClick = onShare)
                ClipAction(Icons.Rounded.Delete, "Delete", tint = Palette.Red, onClick = { confirmDelete = true })
            }
            Text(
                savedTo?.let { "Saved to $it. " }.orEmpty() + "🔒 Only on this phone. Unsaved clips are deleted when the next round starts.",
                style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(top = 6.dp),
            )
            if (confirmDelete) AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Delete this clip?") },
                text = { Text(if (savedTo != null) "The copy saved to $savedTo stays." else "It hasn't been saved, so it will be gone for good.") },
                confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = Palette.Red) } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
            )
        }
        state.phase == RoundRecorder.Phase.FINISHING -> ChaosCard(modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Pink, strokeWidth = 2.5.dp)
                Text("Finishing your clip…", color = Chaos.colors.text)
            }
        }
        state.notice in setOf(Notice.CANCELLED, Notice.FAILED, Notice.TOO_SHORT) ->
            Text(state.notice!!.message(), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary,
                modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp))
    }
}

@Composable
private fun ClipAction(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = Chaos.colors.text, enabled: Boolean = true) {
    Column(
        Modifier.widthIn(min = 72.dp).clip(RoundedCornerShape(16.dp)).alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = Chaos.colors.text)
    }
}

/** Plays the clip in place (16:9). Tap to play or pause; it starts on the first frame. */
@Composable
fun ClipPlayer(clip: Clip, modifier: Modifier = Modifier) {
    var playing by remember(clip) { mutableStateOf(false) }
    var view by remember { mutableStateOf<VideoView?>(null) }
    Box(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)
            .clickable(role = Role.Button) {
                val v = view ?: return@clickable
                if (v.isPlaying) { v.pause(); playing = false } else { v.start(); playing = true }
            }
            .semantics { contentDescription = if (playing) "Pause clip" else "Play clip" },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setOnPreparedListener { it.isLooping = false; seekTo(1) }
                    setOnCompletionListener { playing = false }
                    setVideoURI(Uri.fromFile(clip.file))
                }.also { view = it }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.stopPlayback() },
        )
        if (!playing) Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
    }
}
