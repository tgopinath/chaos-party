package com.chaosparty.app.features.charades.record

import android.net.Uri
import android.widget.VideoView
import androidx.annotation.StringRes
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.chaosparty.app.R
import com.chaosparty.app.core.design.*
import com.chaosparty.app.features.charades.record.RoundRecorder.Notice

@StringRes
fun Notice.messageRes(): Int = when (this) {
    Notice.PERMISSION_DENIED -> R.string.record_notice_permission_denied
    Notice.NO_MIC -> R.string.record_notice_no_mic
    Notice.NO_CAMERA -> R.string.record_notice_no_camera
    Notice.FAILED -> R.string.record_notice_failed
    Notice.CANCELLED -> R.string.record_notice_cancelled
    Notice.TOO_SHORT -> R.string.record_notice_too_short
}

@Composable
fun Notice.message(): String = stringResource(messageRes())

/** The per-round opt-in switch with its privacy note and any permission / camera notice. */
@Composable
fun RecordOptIn(
    state: RoundRecorder.State,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.record_this_round),
    compact: Boolean = false,
) {
    ChaosCard(modifier.fillMaxWidth(), glow = if (state.optedIn) Palette.Red else null, padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
        ToggleRow(
            title = title,
            subtitle = if (compact) null else stringResource(R.string.record_subtitle),
            checked = state.optedIn || state.phase == RoundRecorder.Phase.AWAITING_PERMISSION,
            onChange = onToggle,
            emoji = "🎥",
        )
        Text(stringResource(if (compact) R.string.record_privacy_compact else R.string.record_privacy_full),
            style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        val notice = state.notice
        if (notice != null && notice != Notice.CANCELLED && notice != Notice.FAILED && notice != Notice.TOO_SHORT) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(notice.message(), style = MaterialTheme.typography.bodySmall, color = Palette.Orange, modifier = Modifier.weight(1f))
                if (notice == Notice.PERMISSION_DENIED || notice == Notice.NO_MIC) {
                    TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.settings), color = Palette.Cyan) }
                }
            }
        }
    }
}

/** Shown while a round is being recorded. Anyone can tap it to stop and discard the recording. */
@Composable
fun RecBadge(onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val badgeDescription = stringResource(R.string.record_badge_description)
    val pulse = if (LocalInspectionMode.current) 1f else rememberInfiniteTransition(label = "rec")
        .animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot").value
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onCancel)
            .semantics { contentDescription = badgeDescription }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(12.dp).alpha(pulse).clip(CircleShape).background(Palette.Red))
        Text(stringResource(R.string.record_rec), color = Color.White, fontWeight = FontWeight.Black, fontSize = 14.sp)
        Text(stringResource(R.string.record_stop), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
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
    val context = LocalContext.current
    when {
        clip != null -> ChaosCard(modifier.fillMaxWidth(), glow = Palette.Pink, padding = PaddingValues(12.dp)) {
            var confirmDelete by remember { mutableStateOf(false) }
            player(clip, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(if (clip.hasAudio) R.string.clip_info else R.string.clip_info_no_sound,
                    ClipFiles.durationLabel(clip.durationMs), ClipFiles.sizeLabel(context, clip.sizeBytes)),
                style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ClipAction(if (savedTo != null) Icons.Rounded.CheckCircle else Icons.Rounded.Download, stringResource(if (savedTo != null) R.string.clip_saved else R.string.clip_save), enabled = savedTo == null, onClick = onSave)
                ClipAction(Icons.Rounded.Share, stringResource(R.string.clip_share), tint = Palette.Pink, onClick = onShare)
                ClipAction(Icons.Rounded.Delete, stringResource(R.string.clip_delete), tint = Palette.Red, onClick = { confirmDelete = true })
            }
            Text(
                savedTo?.let { stringResource(R.string.clip_saved_to_note, it) } ?: stringResource(R.string.clip_only_on_phone),
                style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary, modifier = Modifier.padding(top = 6.dp),
            )
            if (confirmDelete) AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(stringResource(R.string.clip_delete_title)) },
                text = { Text(savedTo?.let { stringResource(R.string.clip_delete_saved_body, it) } ?: stringResource(R.string.clip_delete_unsaved_body)) },
                confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.clip_delete), color = Palette.Red) } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.clip_keep)) } },
            )
        }
        state.phase == RoundRecorder.Phase.FINISHING -> ChaosCard(modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Pink, strokeWidth = 2.5.dp)
                Text(stringResource(R.string.clip_finishing), color = Chaos.colors.text)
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
        Text(label, style = MaterialTheme.typography.labelLarge, color = Chaos.colors.text, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** Plays the clip in place (16:9). Tap to play or pause; it starts on the first frame. */
@Composable
fun ClipPlayer(clip: Clip, modifier: Modifier = Modifier) {
    var playing by remember(clip) { mutableStateOf(false) }
    var view by remember { mutableStateOf<VideoView?>(null) }
    val playerDescription = stringResource(if (playing) R.string.clip_pause else R.string.clip_play)
    Box(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)
            .clickable(role = Role.Button) {
                val v = view ?: return@clickable
                if (v.isPlaying) { v.pause(); playing = false } else { v.start(); playing = true }
            }
            .semantics { contentDescription = playerDescription },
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
