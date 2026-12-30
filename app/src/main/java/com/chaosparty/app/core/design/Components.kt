package com.chaosparty.app.core.design

import androidx.compose.animation.core.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chaosparty.app.R
import com.chaosparty.app.domain.model.GameInfo
import com.chaosparty.app.domain.model.Player

/** Press-scale micro-interaction used by every tappable surface. */
@Composable
fun Modifier.pressable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    sound: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")
    val feedback = LocalFeedback.current
    return this
        .scale(scale)
        .clickable(interaction, indication = null, enabled = enabled, role = role) {
            if (sound) feedback.click()
            onClick()
        }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    brush: Brush = Palette.primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 56.dp,
    // Light gradients (sun/yellow) need dark text for contrast.
    contentColor: Color = if (brush === Palette.sun) Palette.Midnight else Color.White,
) {
    val glow = Palette.Pink
    Box(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.4f)
            .drawBehind {
                if (enabled) drawRoundRect(
                    color = glow.copy(alpha = 0.28f), topLeft = Offset(8f, 14f),
                    size = size.copy(width = size.width - 16f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                )
            }
            .clip(RoundedCornerShape(50))
            .background(brush)
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, tint = contentColor, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = contentColor, maxLines = 3,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "1 game", "2 games". English only — prefer pluralStringResource in UI that ships translated. */
fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    color: Color = Chaos.colors.text,
    height: Dp = 56.dp,
) {
    Box(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .border(1.5.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .background(color.copy(alpha = 0.06f))
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 3,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ChaosCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    glow: Color? = null,
    brush: Brush? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val c = Chaos.colors
    Column(
        modifier
            .clip(shape)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(c.surface))
            .border(1.dp, glow?.copy(alpha = 0.6f) ?: c.outline, shape)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun PlayerAvatar(player: Player, size: Dp = 44.dp, ring: Color? = null, modifier: Modifier = Modifier) =
    AvatarBubble(player.avatar, Palette.of(player.color), size, ring, modifier)

@Composable
fun AvatarBubble(emoji: String, color: Color, size: Dp = 44.dp, ring: Color? = null, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .then(if (ring != null) Modifier.border(3.dp, ring, CircleShape).padding(4.dp) else Modifier)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(color, color.copy(alpha = 0.55f)))),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (size.value * 0.5f).sp) }
}

@Composable
fun ChaosChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    accent: Color = Palette.Purple,
) {
    val c = Chaos.colors
    val bg by animateColorAsState(if (selected) accent else c.surface, label = "chip")
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, if (selected) accent else c.outline, RoundedCornerShape(50))
            .pressable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (emoji != null) Text(emoji, fontSize = 16.sp)
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else c.text)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = Palette.Pink,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable(onClick = onAction).padding(8.dp))
        }
    }
}

@Composable
fun ChaosTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.ui_back), tint = Chaos.colors.text) }
        } else Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text, modifier = Modifier.weight(1f).padding(start = 4.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Dark gradient backdrop with soft floating color blobs. */
@Composable
fun ChaosBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Chaos.colors
    val t = rememberInfiniteTransition(label = "bg")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Box(
        modifier
            .fillMaxSize()
            .background(c.background)
            .drawBehind {
                val a = if (c.isDark) 0.22f else 0.12f
                drawCircle(Brush.radialGradient(listOf(Palette.Purple.copy(alpha = a), Color.Transparent),
                    center = Offset(size.width * (0.1f + 0.2f * drift), size.height * 0.08f), radius = size.width * 0.8f),
                    radius = size.width * 0.8f, center = Offset(size.width * (0.1f + 0.2f * drift), size.height * 0.08f))
                drawCircle(Brush.radialGradient(listOf(Palette.Pink.copy(alpha = a * 0.7f), Color.Transparent),
                    center = Offset(size.width * (0.95f - 0.2f * drift), size.height * 0.55f), radius = size.width * 0.7f),
                    radius = size.width * 0.7f, center = Offset(size.width * (0.95f - 0.2f * drift), size.height * 0.55f))
            },
        content = content,
    )
}

/** Illustrated game artwork: gradient tile, glyph, and decorative shapes. */
@Composable
fun GameArt(game: GameInfo, modifier: Modifier = Modifier, emojiSize: Int = 56) {
    val colors = game.gradient.map { Color(it) }
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(colors))
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.14f), radius = size.minDimension * 0.42f, center = Offset(size.width * 0.85f, size.height * 0.15f))
                drawCircle(Color.Black.copy(alpha = 0.10f), radius = size.minDimension * 0.30f, center = Offset(size.width * 0.1f, size.height * 0.95f))
                drawCircle(Color.White.copy(alpha = 0.5f), radius = 6f, center = Offset(size.width * 0.2f, size.height * 0.22f))
                drawCircle(Palette.Yellow.copy(alpha = 0.8f), radius = 8f, center = Offset(size.width * 0.78f, size.height * 0.8f))
            },
        contentAlignment = Alignment.Center,
    ) { Text(game.emoji, fontSize = emojiSize.sp) }
}

@Composable
fun StatPill(text: String, modifier: Modifier = Modifier, emoji: String? = null) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Chaos.colors.text.copy(alpha = 0.08f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (emoji != null) Text(emoji, fontSize = 12.sp)
        Text(text, style = MaterialTheme.typography.labelMedium, color = Chaos.colors.textSecondary)
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit, emoji: String? = null) {
    val feedback = LocalFeedback.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Switch) { feedback.click(); onChange(!checked) }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (emoji != null) { Text(emoji, fontSize = 22.sp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        }
        Switch(
            checked = checked, onCheckedChange = { feedback.click(); onChange(it) },
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Purple, checkedThumbColor = Color.White),
        )
    }
}

@Composable
fun StepperRow(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit, subtitle: String? = null, format: (Int) -> String = { it.toString() }) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Chaos.colors.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Chaos.colors.textSecondary)
        }
        RoundIconButton("−", enabled = value > range.first) { onChange(value - 1) }
        Text(format(value), style = MaterialTheme.typography.titleLarge, color = Chaos.colors.text,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 52.dp))
        RoundIconButton("+", enabled = value < range.last) { onChange(value + 1) }
    }
}

@Composable
fun RoundIconButton(label: String, enabled: Boolean = true, size: Dp = 40.dp, color: Color = Palette.Purple, onClick: () -> Unit) {
    Box(
        Modifier.size(size).alpha(if (enabled) 1f else 0.35f).clip(CircleShape).background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.5f), CircleShape).pressable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Chaos.colors.text) }
}

@Composable
fun EmptyState(emoji: String, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(emoji, fontSize = 56.sp)
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Chaos.colors.text, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Chaos.colors.textSecondary, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(8.dp)); action() }
    }
}

@Composable
fun GradientText(text: String, style: androidx.compose.ui.text.TextStyle, brush: Brush = Palette.party, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(text, style = style.copy(brush = brush), modifier = modifier, textAlign = textAlign)
}

@Composable
fun rankColor(rank: Int): Color? = when (rank) { 1 -> Palette.Gold; 2 -> Palette.Silver; 3 -> Palette.Bronze; else -> null }

/** "2–8 players", localized. Use instead of [GameInfo.playerLabel] in UI. */
@Composable
fun GameInfo.localPlayerLabel(): String = pluralStringResource(R.plurals.ui_player_range, maxPlayers, minPlayers, maxPlayers)
