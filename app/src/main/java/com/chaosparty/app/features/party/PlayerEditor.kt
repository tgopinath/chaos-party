package com.chaosparty.app.features.party

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chaosparty.app.R
import androidx.compose.ui.unit.sp
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.model.AvatarColors
import com.chaosparty.app.domain.model.Avatars
import com.chaosparty.app.domain.model.SampleNames
import com.chaosparty.app.domain.rules.PlayerRules
import kotlin.random.Random

/** Editable player row in setup / roster editing. [key] is stable for list animations. */
data class PlayerDraftUi(val key: Int, val name: String, val avatar: String, val color: Long, val existingId: Long? = null)

object DraftFactory {
    fun defaults(count: Int): List<PlayerDraftUi> {
        val names = SampleNames.defaults.toMutableList()
        while (names.size < count) names += PlayerRules.randomName(names, SampleNames.random)
        return names.take(count).mapIndexed { i, n -> PlayerDraftUi(i, n, Avatars.all[i % Avatars.all.size], AvatarColors.all[i % AvatarColors.all.size]) }
    }

    fun next(existing: List<PlayerDraftUi>, name: String = ""): PlayerDraftUi {
        val key = (existing.maxOfOrNull { it.key } ?: -1) + 1
        val usedAvatars = existing.map { it.avatar }.toSet()
        val avatar = Avatars.all.firstOrNull { it !in usedAvatars } ?: Avatars.all.random()
        return PlayerDraftUi(key, name, avatar, AvatarColors.all[key % AvatarColors.all.size])
    }
}

/** Add / edit / remove / reorder players with inline validation. */
@Composable
fun PlayerListEditor(
    players: List<PlayerDraftUi>,
    errors: Map<Int, PlayerRules.NameError>,
    onChange: (List<PlayerDraftUi>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf<PlayerDraftUi?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        players.forEachIndexed { i, p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Chaos.colors.surface).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.pressable { picking = p }) { AvatarBubble(p.avatar, Palette.of(p.color), 48.dp) }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = p.name,
                    onValueChange = { v -> onChange(players.map { if (it.key == p.key) it.copy(name = v.take(PlayerRules.MAX_NAME + 4)) else it }) },
                    placeholder = { Text(stringResource(R.string.editor_player_placeholder, i + 1)) }, singleLine = true, isError = errors.containsKey(i),
                    supportingText = errors[i]?.let { e -> { Text(e.localMessage()) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.Purple, unfocusedBorderColor = Color.Transparent),
                    textStyle = MaterialTheme.typography.titleMedium,
                )
                Column {
                    IconButton(onClick = { if (i > 0) onChange(players.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.editor_move_up), tint = Chaos.colors.textSecondary)
                    }
                    IconButton(onClick = { if (i < players.lastIndex) onChange(players.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < players.lastIndex, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.editor_move_down), tint = Chaos.colors.textSecondary)
                    }
                }
                IconButton(onClick = { onChange(players.filter { it.key != p.key }) }, enabled = players.size > 1) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.editor_remove, p.name), tint = Palette.Red.copy(alpha = if (players.size > 1) 1f else 0.3f))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(stringResource(R.string.editor_add_player), icon = Icons.Rounded.PersonAdd, enabled = PlayerRules.canAddMore(players.size), modifier = Modifier.weight(1f), height = 48.dp,
                onClick = { onChange(players + DraftFactory.next(players)) })
            GhostButton(stringResource(R.string.editor_random_name), icon = Icons.Rounded.Casino, enabled = PlayerRules.canAddMore(players.size), modifier = Modifier.weight(1f), height = 48.dp,
                onClick = { onChange(players + DraftFactory.next(players, PlayerRules.randomName(players.map { it.name }, SampleNames.random, Random))) })
        }
        Text(stringResource(R.string.editor_count_hint, players.size, PlayerRules.MAX_PLAYERS), style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
    }

    picking?.let { p ->
        AvatarPickerDialog(p, onDismiss = { picking = null }) { avatar, color ->
            onChange(players.map { if (it.key == p.key) it.copy(avatar = avatar, color = color) else it }); picking = null
        }
    }
}

@Composable
fun AvatarPickerDialog(p: PlayerDraftUi, onDismiss: () -> Unit, onPick: (String, Long) -> Unit) {
    var avatar by remember { mutableStateOf(p.avatar) }
    var color by remember { mutableLongStateOf(p.color) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Chaos.colors.surface,
        title = { Text(stringResource(R.string.editor_choose_avatar)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { AvatarBubble(avatar, Palette.of(color), 80.dp) }
                Avatars.all.chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEach { a ->
                            Box(Modifier.size(44.dp).clip(CircleShape).background(if (a == avatar) Palette.Purple.copy(alpha = 0.4f) else Color.Transparent)
                                .pressable { avatar = a }, contentAlignment = Alignment.Center) { Text(a, fontSize = 24.sp) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AvatarColors.all.forEach { c ->
                        Box(Modifier.size(30.dp).clip(CircleShape).background(Palette.of(c)).pressable { color = c }, contentAlignment = Alignment.Center) {
                            if (c == color) Text("✓", color = Color.White)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(avatar, color) }) { Text(stringResource(R.string.editor_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
