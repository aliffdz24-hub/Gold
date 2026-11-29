package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class BullionPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val gold: Color,
    val goldDark: Color,
    val goldContainer: Color,
    val onGold: Color,
    val emerald: Color,
    val emeraldContainer: Color,
    val crimson: Color,
    val crimsonContainer: Color,
    val amber: Color,
    val amberContainer: Color,
    val cyan: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val gridLine: Color
)

val DarkBullionPalette = BullionPalette(
    isDark = true,
    bg = ObsidianBg,
    surface = ObsidianSurface,
    surfaceHigh = ObsidianSurfaceHigh,
    border = ObsidianBorder,
    gold = BullionGold,
    goldDark = BullionGoldDark,
    goldContainer = BullionGoldContainer,
    onGold = OnBullionGold,
    emerald = BullionEmerald,
    emeraldContainer = BullionEmeraldContainer,
    crimson = BullionCrimson,
    crimsonContainer = BullionCrimsonContainer,
    amber = BullionAmber,
    amberContainer = BullionAmberContainer,
    cyan = BullionCyan,
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    gridLine = Color(0xFF222B3A)
)

val LightBullionPalette = BullionPalette(
    isDark = false,
    bg = DayBg,
    surface = DaySurface,
    surfaceHigh = DaySurfaceHigh,
    border = DayBorder,
    gold = DayGold,
    goldDark = DayGoldDark,
    goldContainer = DayGoldContainer,
    onGold = OnDayGold,
    emerald = DayEmerald,
    emeraldContainer = DayEmeraldContainer,
    crimson = DayCrimson,
    crimsonContainer = DayCrimsonContainer,
    amber = DayAmber,
    amberContainer = DayAmberContainer,
    cyan = DayCyan,
    textPrimary = DayTextPrimary,
    textSecondary = DayTextSecondary,
    gridLine = Color(0xFFE1DCCB)
)

val LocalBullionPalette = staticCompositionLocalOf { DarkBullionPalette }

object BullionTheme {
    val colors: BullionPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalBullionPalette.current
}

private val BullionDarkColorScheme = darkColorScheme(
    primary = BullionGold,
    onPrimary = OnBullionGold,
    primaryContainer = BullionGoldContainer,
    onPrimaryContainer = BullionGold,
    secondary = BullionEmerald,
    onSecondary = ObsidianBg,
    secondaryContainer = BullionEmeraldContainer,
    onSecondaryContainer = BullionEmerald,
    tertiary = BullionCyan,
    onTertiary = ObsidianBg,
    error = BullionCrimson,
    onError = TextPrimary,
    errorContainer = BullionCrimsonContainer,
    onErrorContainer = BullionCrimson,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1E2533)
)

private val BullionLightColorScheme = lightColorScheme(
    primary = DayGold,
    onPrimary = OnDayGold,
    primaryContainer = DayGoldContainer,
    onPrimaryContainer = DayGoldDark,
    secondary = DayEmerald,
    onSecondary = Color.White,
    secondaryContainer = DayEmeraldContainer,
    onSecondaryContainer = DayEmerald,
    tertiary = DayCyan,
    onTertiary = Color.White,
    error = DayCrimson,
    onError = Color.White,
    errorContainer = DayCrimsonContainer,
    onErrorContainer = DayCrimson,
    background = DayBg,
    onBackground = DayTextPrimary,
    surface = DaySurface,
    onSurface = DayTextPrimary,
    surfaceVariant = DaySurfaceHigh,
    onSurfaceVariant = DayTextSecondary,
    outline = DayBorder,
    outlineVariant = Color(0xFFE7E2D2)
)

val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun GoldScalpTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkBullionPalette else LightBullionPalette
    val colorScheme = if (darkTheme) BullionDarkColorScheme else BullionLightColorScheme

    CompositionLocalProvider(LocalBullionPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
