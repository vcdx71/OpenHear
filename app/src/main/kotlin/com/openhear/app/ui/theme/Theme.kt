package com.openhear.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.openhear.app.data.ThemeMode

object OpenHearColors {
    val Teal = Color(0xFF26D0CE)
    val TealDeep = Color(0xFF0F766E)
    val Amber = Color(0xFFF59E0B)
    val Mint = Color(0xFF34D399)
    val Coral = Color(0xFFF87171)
    val Indigo = Color(0xFF818CF8)
    val Violet = Color(0xFFA78BFA)
    val Sky = Color(0xFF38BDF8)

    val LeftEar = Color(0xFF38BDF8)
    val RightEar = Color(0xFFF59E0B)

    val ScenePalette = listOf(
        Color(0xFF26D0CE),
        Color(0xFF38BDF8),
        Color(0xFFF59E0B),
        Color(0xFF34D399),
        Color(0xFFA78BFA),
        Color(0xFFF472B6),
    )

    fun battery(percent: Int?, charging: Boolean): Color = when {
        charging -> Amber
        percent == null -> Color(0xFF64748B)
        percent <= 20 -> Coral
        percent <= 40 -> Amber
        else -> Mint
    }

    fun rssi(rssi: Int?): Color = when {
        rssi == null -> Color(0xFF64748B)
        rssi >= -62 -> Mint
        rssi >= -76 -> Teal
        rssi >= -86 -> Amber
        else -> Coral
    }
}

private val SlateDarkScheme = darkColorScheme(
    primary = Color(0xFF26D0CE),
    onPrimary = Color(0xFF042224),
    primaryContainer = Color(0xFF0E3D42),
    onPrimaryContainer = Color(0xFFB5F7F6),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF2A1900),
    secondaryContainer = Color(0xFF422C06),
    onSecondaryContainer = Color(0xFFFFE0A6),
    tertiary = Color(0xFF818CF8),
    onTertiary = Color(0xFF141842),
    tertiaryContainer = Color(0xFF242B61),
    onTertiaryContainer = Color(0xFFDDE0FF),
    background = Color(0xFF0B1117),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF0B1117),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF17222D),
    onSurfaceVariant = Color(0xFF93A4B5),
    surfaceContainerLowest = Color(0xFF070B10),
    surfaceContainerLow = Color(0xFF101820),
    surfaceContainer = Color(0xFF141E28),
    surfaceContainerHigh = Color(0xFF1B2734),
    surfaceContainerHighest = Color(0xFF223140),
    outline = Color(0xFF304254),
    outlineVariant = Color(0xFF1E2D3B),
    error = Color(0xFFF87171),
    onError = Color(0xFF3B0909),
    errorContainer = Color(0xFF521818),
    onErrorContainer = Color(0xFFFFD6D6),
)

private val OledBlackScheme = SlateDarkScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF080C10),
    surfaceContainer = Color(0xFF0D1319),
    surfaceContainerHigh = Color(0xFF141C24),
    surfaceContainerHighest = Color(0xFF1B2631),
    outlineVariant = Color(0xFF1D2935),
)

private val AcousticLightScheme = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF083935),
    secondary = Color(0xFFB45309),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF451A03),
    tertiary = Color(0xFF4338CA),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0E7FF),
    onTertiaryContainer = Color(0xFF1E1B4B),
    background = Color(0xFFF2F6F8),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF2F6F8),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEEF3F6),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val OpenHearTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

@Composable
fun OpenHearTheme(
    mode: ThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK, ThemeMode.OLED -> true
        ThemeMode.LIGHT -> false
    }
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (mode == ThemeMode.OLED) base.copy(background = Color.Black, surface = Color.Black) else base
        }
        mode == ThemeMode.OLED -> OledBlackScheme
        dark -> SlateDarkScheme
        else -> AcousticLightScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = OpenHearTypography,
        content = content,
    )
}

fun iconForKey(key: String): ImageVector = when (key) {
    "restaurant" -> Icons.Rounded.Restaurant
    "music" -> Icons.Rounded.MusicNote
    "outdoor" -> Icons.Rounded.Park
    "noise" -> Icons.Rounded.GraphicEq
    "car" -> Icons.Rounded.DirectionsCar
    "lecture" -> Icons.Rounded.School
    "tv" -> Icons.Rounded.Tv
    "phone" -> Icons.Rounded.PhoneInTalk
    "waves" -> Icons.Rounded.Waves
    "telecoil" -> Icons.Rounded.SurroundSound
    "work" -> Icons.Rounded.Work
    "home" -> Icons.Rounded.Home
    "auto" -> Icons.Rounded.AutoAwesome
    "star" -> Icons.Rounded.Star
    else -> Icons.Rounded.Hearing
}

val AvailableIconKeys = listOf(
    "all_around" to "General",
    "noise" to "Noise",
    "restaurant" to "Dining",
    "music" to "Music",
    "outdoor" to "Outdoor",
    "work" to "Office",
    "home" to "Home",
    "tv" to "TV",
    "car" to "Drive",
    "lecture" to "Meeting",
    "phone" to "Calls",
    "waves" to "Tinnitus",
    "star" to "Favorite",
)
