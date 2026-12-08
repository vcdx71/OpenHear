package com.openhear.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

private val OpenHearWearColorScheme = ColorScheme(
    primary = Color(0xFF26D0CE),
    primaryDim = Color(0xFF149C9B),
    primaryContainer = Color(0xFF0E3D42),
    onPrimary = Color(0xFF031F21),
    onPrimaryContainer = Color(0xFFB5F7F6),
    secondary = Color(0xFFF59E0B),
    secondaryDim = Color(0xFFD97706),
    secondaryContainer = Color(0xFF422C06),
    onSecondary = Color(0xFF2A1900),
    onSecondaryContainer = Color(0xFFFFE0A6),
    tertiary = Color(0xFF38BDF8),
    tertiaryDim = Color(0xFF0EA5E9),
    tertiaryContainer = Color(0xFF0C354A),
    onTertiary = Color(0xFF031D2A),
    onTertiaryContainer = Color(0xFFC2EBFF),
    surfaceContainerLow = Color(0xFF111820),
    surfaceContainer = Color(0xFF16202A),
    surfaceContainerHigh = Color(0xFF1F2D3A),
    onSurface = Color(0xFFE6EDF3),
    onSurfaceVariant = Color(0xFF93A4B5),
    outline = Color(0xFF3A4E61),
    outlineVariant = Color(0xFF243342),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE6EDF3),
    error = Color(0xFFF87171),
    errorDim = Color(0xFFDC2626),
    errorContainer = Color(0xFF521818),
    onError = Color(0xFF3B0909),
    onErrorContainer = Color(0xFFFFD6D6),
)

@Composable
fun OpenHearWearTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = dynamicColorScheme(context) ?: OpenHearWearColorScheme
    MaterialTheme(
        colorScheme = scheme,
        content = content,
    )
}
