package com.chaosparty.app.core.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Palette {
    val Midnight = Color(0xFF100D1C)
    val Surface = Color(0xFF1C1730)
    val SurfaceHigh = Color(0xFF282142)
    val Purple = Color(0xFF8B5CF6)
    val Pink = Color(0xFFFF4FA3)
    val Orange = Color(0xFFFF9F43)
    val Yellow = Color(0xFFFFD166)
    val Cyan = Color(0xFF35D6E8)
    val Green = Color(0xFF4ADE80)
    val Red = Color(0xFFF87171)
    val White = Color.White
    val Secondary = Color(0xFFA8A1B8)
    val Gold = Color(0xFFFFC83D)
    val Silver = Color(0xFFCBD5E1)
    val Bronze = Color(0xFFE09155)

    val party = Brush.linearGradient(listOf(Purple, Pink, Orange))
    val primary = Brush.horizontalGradient(listOf(Purple, Pink))
    val sunset = Brush.horizontalGradient(listOf(Pink, Orange))
    val ocean = Brush.horizontalGradient(listOf(Cyan, Purple))
    val sun = Brush.horizontalGradient(listOf(Yellow, Orange))

    fun of(argb: Long) = Color(argb)
    fun gradient(colors: List<Long>) = Brush.linearGradient(colors.map { Color(it) })
}

@Immutable
data class ChaosColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textSecondary: Color,
    val outline: Color,
    val isDark: Boolean,
)

val DarkChaos = ChaosColors(Palette.Midnight, Palette.Surface, Palette.SurfaceHigh, Color.White, Palette.Secondary, Color(0x22FFFFFF), true)
val LightChaos = ChaosColors(Color(0xFFF6F3FF), Color.White, Color(0xFFEDE7FF), Color(0xFF1A1530), Color(0xFF6B6480), Color(0x1F1A1530), false)

val LocalChaosColors = staticCompositionLocalOf { DarkChaos }

object Chaos {
    val colors: ChaosColors @Composable get() = LocalChaosColors.current
}

/** 8-point spacing scale. */
object Space {
    val xs = androidx.compose.ui.unit.Dp(4f)
    val s = androidx.compose.ui.unit.Dp(8f)
    val m = androidx.compose.ui.unit.Dp(16f)
    val l = androidx.compose.ui.unit.Dp(24f)
    val xl = androidx.compose.ui.unit.Dp(32f)
    val xxl = androidx.compose.ui.unit.Dp(48f)
}

@Composable
fun ChaosTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val colors = if (dark) DarkChaos else LightChaos
    val scheme = if (dark) darkColorScheme(
        primary = Palette.Purple, secondary = Palette.Pink, tertiary = Palette.Cyan,
        background = colors.background, surface = colors.surface, surfaceVariant = colors.surfaceHigh,
        onPrimary = Color.White, onBackground = colors.text, onSurface = colors.text, onSurfaceVariant = colors.textSecondary,
        outline = colors.outline, error = Palette.Red,
    ) else lightColorScheme(
        primary = Palette.Purple, secondary = Palette.Pink, tertiary = Palette.Cyan,
        background = colors.background, surface = colors.surface, surfaceVariant = colors.surfaceHigh,
        onPrimary = Color.White, onBackground = colors.text, onSurface = colors.text, onSurfaceVariant = colors.textSecondary,
        outline = colors.outline, error = Palette.Red,
    )
    CompositionLocalProvider(LocalChaosColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = ChaosTypography, content = content)
    }
}
