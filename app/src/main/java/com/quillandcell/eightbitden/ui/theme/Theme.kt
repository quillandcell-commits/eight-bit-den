package com.quillandcell.eightbitden.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// 8-Bit Den brand: glossy console black + a warm arcade red (matches the launcher icon), with
// the Den family's cream text. Same structure as the sibling apps' themes, different accent.
private val ArcadeRed = Color(0xFFFF6B5E)
private val Charcoal = Color(0xFF2B2B33)
private val Night = Color(0xFF121218)
private val Cream = Color(0xFFFFF4E0)

private val DarkColors = darkColorScheme(
    primary = ArcadeRed,
    onPrimary = Color(0xFF2A0705),
    secondary = Color(0xFF9FB7FF),   // a cool blue second accent (the 8-bit era's cool blue)
    background = Night,
    surface = Color(0xFF1A1A22),
    surfaceVariant = Charcoal,
    onBackground = Cream,
    onSurface = Cream,
    // Cards, tiles, menus, sheets and dialogs: warm charcoal steps instead of Material's greys.
    surfaceContainerLowest = Color(0xFF0E0E13),
    surfaceContainerLow = Color(0xFF17171E),
    surfaceContainer = Color(0xFF1E1D26),
    surfaceContainerHigh = Color(0xFF26252F),
    surfaceContainerHighest = Color(0xFF2F2D39),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFB3261E),
    secondary = Color(0xFF3D5AA8),
    background = Color(0xFFFFF8F6),
    surface = Color(0xFFFFF8F6),
)

@Composable
fun DenTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // brand colors by default; Material You can be a setting later
    content: @Composable () -> Unit,
) {
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
