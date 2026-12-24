package com.openhear.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.openhear.app.data.SurfaceStyle
import com.openhear.app.data.ThemeMode
import com.openhear.app.data.ThemePalette

val LocalSurfaceStyle = staticCompositionLocalOf { SurfaceStyle.TONAL }
val LocalBottomBarInset = compositionLocalOf { 0.dp }

object OpenHearColors {
    // Calibrated status LEDs (restrained saturation)
    val Mint = Color(0xFF34C77B)
    val Teal = Color(0xFF4FB3BF)
    val Amber = Color(0xFFE59A3C)
    val Coral = Color(0xFFE05D5D)
    val Violet = Color(0xFF9B87D8)

    // Standard audiology side conventions: Left = Blue, Right = Red
    val LeftEar = Color(0xFF4B9CE2)
    val RightEar = Color(0xFFDF6B57)

    val ScenePalette = listOf(
        Color(0xFF5B9BF8),
        Color(0xFF34C77B),
        Color(0xFFE0985C),
        Color(0xFFDF6B57),
        Color(0xFF9B87D8),
        Color(0xFF4FB3BF),
    )

    fun battery(percent: Int?, charging: Boolean): Color = when {
        charging -> Amber
        percent == null -> Color(0xFF7B8290)
        percent <= 20 -> Coral
        percent <= 40 -> Amber
        else -> Mint
    }

    fun rssi(rssi: Int?): Color = when {
        rssi == null -> Color(0xFF7B8290)
        rssi >= -62 -> Mint
        rssi >= -76 -> Teal
        rssi >= -86 -> Amber
        else -> Coral
    }

    /** Primary + secondary swatch preview colors for the Appearance theme picker. */
    fun swatchFor(palette: ThemePalette, dark: Boolean): Pair<Color, Color> = when (palette) {
        ThemePalette.GRAPHITE -> if (dark) Color(0xFFE4E7EC) to Color(0xFF2B2F37) else Color(0xFF1F232B) to Color(0xFFD5D8DF)
        ThemePalette.OCEAN -> if (dark) Color(0xFF6BA6FF) to Color(0xFF1A3152) else Color(0xFF1D56B8) to Color(0xFFD4E4FC)
        ThemePalette.SAGE -> if (dark) Color(0xFF74C6A3) to Color(0xFF19352A) else Color(0xFF236B4E) to Color(0xFFD4EDE2)
        ThemePalette.COPPER -> if (dark) Color(0xFFE59E63) to Color(0xFF3B2616) else Color(0xFF9A501A) to Color(0xFFF3DEC9)
        ThemePalette.CRIMSON -> if (dark) Color(0xFFE87C85) to Color(0xFF3D1C22) else Color(0xFFA42838) to Color(0xFFF6D7DC)
        ThemePalette.SLATE -> if (dark) Color(0xFF91ACE0) to Color(0xFF202C42) else Color(0xFF395387) to Color(0xFFDCE4F5)
    }
}

private data class AccentTokens(
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val darkSecondary: Color,
    val darkSecondaryContainer: Color,
    val darkOnSecondaryContainer: Color,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val lightSecondary: Color,
    val lightSecondaryContainer: Color,
    val lightOnSecondaryContainer: Color,
)

private fun tokensFor(palette: ThemePalette): AccentTokens = when (palette) {
    ThemePalette.GRAPHITE -> AccentTokens(
        darkPrimary = Color(0xFFE4E7EC),
        darkOnPrimary = Color(0xFF111317),
        darkPrimaryContainer = Color(0xFF2A2E36),
        darkOnPrimaryContainer = Color(0xFFF2F4F7),
        darkSecondary = Color(0xFFA5ABB7),
        darkSecondaryContainer = Color(0xFF23262D),
        darkOnSecondaryContainer = Color(0xFFDDE1E8),
        lightPrimary = Color(0xFF1C1F26),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFE6E8ED),
        lightOnPrimaryContainer = Color(0xFF14161B),
        lightSecondary = Color(0xFF545B68),
        lightSecondaryContainer = Color(0xFFECEEEB),
        lightOnSecondaryContainer = Color(0xFF232730),
    )
    ThemePalette.OCEAN -> AccentTokens(
        darkPrimary = Color(0xFF6BA6FF),
        darkOnPrimary = Color(0xFF061E42),
        darkPrimaryContainer = Color(0xFF182C4A),
        darkOnPrimaryContainer = Color(0xFFD6E6FF),
        darkSecondary = Color(0xFF94B5DE),
        darkSecondaryContainer = Color(0xFF1C2736),
        darkOnSecondaryContainer = Color(0xFFD8E4F3),
        lightPrimary = Color(0xFF1D56B8),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFDBE8FD),
        lightOnPrimaryContainer = Color(0xFF0A2454),
        lightSecondary = Color(0xFF476285),
        lightSecondaryContainer = Color(0xFFE6EEF7),
        lightOnSecondaryContainer = Color(0xFF192B42),
    )
    ThemePalette.SAGE -> AccentTokens(
        darkPrimary = Color(0xFF74C6A3),
        darkOnPrimary = Color(0xFF08281B),
        darkPrimaryContainer = Color(0xFF19352A),
        darkOnPrimaryContainer = Color(0xFFCFF3E3),
        darkSecondary = Color(0xFF9ABBA9),
        darkSecondaryContainer = Color(0xFF1E2D26),
        darkOnSecondaryContainer = Color(0xFFD9EAE1),
        lightPrimary = Color(0xFF236B4E),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFD8EFE5),
        lightOnPrimaryContainer = Color(0xFF0B3021),
        lightSecondary = Color(0xFF4A6B5C),
        lightSecondaryContainer = Color(0xFFE5F0EB),
        lightOnSecondaryContainer = Color(0xFF193026),
    )
    ThemePalette.COPPER -> AccentTokens(
        darkPrimary = Color(0xFFE59E63),
        darkOnPrimary = Color(0xFF2B1505),
        darkPrimaryContainer = Color(0xFF3B2616),
        darkOnPrimaryContainer = Color(0xFFFBE2CD),
        darkSecondary = Color(0xFFC9A68B),
        darkSecondaryContainer = Color(0xFF2D231C),
        darkOnSecondaryContainer = Color(0xFFEDE0D5),
        lightPrimary = Color(0xFF9A501A),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFF6E2D1),
        lightOnPrimaryContainer = Color(0xFF3B1C06),
        lightSecondary = Color(0xFF755844),
        lightSecondaryContainer = Color(0xFFF2E8E0),
        lightOnSecondaryContainer = Color(0xFF2E1E14),
    )
    ThemePalette.CRIMSON -> AccentTokens(
        darkPrimary = Color(0xFFE87C85),
        darkOnPrimary = Color(0xFF300B11),
        darkPrimaryContainer = Color(0xFF3D1C22),
        darkOnPrimaryContainer = Color(0xFFFCD9DC),
        darkSecondary = Color(0xFFC99CA1),
        darkSecondaryContainer = Color(0xFF2E2023),
        darkOnSecondaryContainer = Color(0xFFEDDCDF),
        lightPrimary = Color(0xFFA42838),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFF8DCE0),
        lightOnPrimaryContainer = Color(0xFF400B13),
        lightSecondary = Color(0xFF7A5359),
        lightSecondaryContainer = Color(0xFFF3E6E8),
        lightOnSecondaryContainer = Color(0xFF331B1E),
    )
    ThemePalette.SLATE -> AccentTokens(
        darkPrimary = Color(0xFF91ACE0),
        darkOnPrimary = Color(0xFF0E1D38),
        darkPrimaryContainer = Color(0xFF202C42),
        darkOnPrimaryContainer = Color(0xFFDCE6FA),
        darkSecondary = Color(0xFFA3AEC4),
        darkSecondaryContainer = Color(0xFF212630),
        darkOnSecondaryContainer = Color(0xFFDDE2EC),
        lightPrimary = Color(0xFF395387),
        lightOnPrimary = Color(0xFFFFFFFF),
        lightPrimaryContainer = Color(0xFFDEE6F5),
        lightOnPrimaryContainer = Color(0xFF142442),
        lightSecondary = Color(0xFF556178),
        lightSecondaryContainer = Color(0xFFE8ECF2),
        lightOnSecondaryContainer = Color(0xFF1F2736),
    )
}

private fun buildDarkScheme(palette: ThemePalette, oled: Boolean): ColorScheme {
    val t = tokensFor(palette)
    return darkColorScheme(
        primary = t.darkPrimary,
        onPrimary = t.darkOnPrimary,
        primaryContainer = t.darkPrimaryContainer,
        onPrimaryContainer = t.darkOnPrimaryContainer,
        secondary = t.darkSecondary,
        onSecondary = Color(0xFF14161A),
        secondaryContainer = t.darkSecondaryContainer,
        onSecondaryContainer = t.darkOnSecondaryContainer,
        tertiary = OpenHearColors.Amber,
        onTertiary = Color(0xFF261700),
        tertiaryContainer = Color(0xFF36250B),
        onTertiaryContainer = Color(0xFFFDE3BA),
        background = if (oled) Color(0xFF000000) else Color(0xFF0F1012),
        onBackground = Color(0xFFF0F1F4),
        surface = if (oled) Color(0xFF000000) else Color(0xFF0F1012),
        onSurface = Color(0xFFF0F1F4),
        surfaceVariant = if (oled) Color(0xFF14161A) else Color(0xFF1E2126),
        onSurfaceVariant = Color(0xFF8E94A0),
        surfaceContainerLowest = if (oled) Color(0xFF000000) else Color(0xFF0A0B0D),
        surfaceContainerLow = if (oled) Color(0xFF0A0B0D) else Color(0xFF141619),
        surfaceContainer = if (oled) Color(0xFF111316) else Color(0xFF1A1C20),
        surfaceContainerHigh = if (oled) Color(0xFF191C21) else Color(0xFF22252B),
        surfaceContainerHighest = if (oled) Color(0xFF22262D) else Color(0xFF2B2F37),
        outline = Color(0xFF3B404B),
        outlineVariant = if (oled) Color(0xFF1E2229) else Color(0xFF262A32),
        error = OpenHearColors.Coral,
        onError = Color(0xFF380909),
        errorContainer = Color(0xFF471A1A),
        onErrorContainer = Color(0xFFFFD8D8),
    )
}

private fun buildLightScheme(palette: ThemePalette): ColorScheme {
    val t = tokensFor(palette)
    return lightColorScheme(
        primary = t.lightPrimary,
        onPrimary = t.lightOnPrimary,
        primaryContainer = t.lightPrimaryContainer,
        onPrimaryContainer = t.lightOnPrimaryContainer,
        secondary = t.lightSecondary,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = t.lightSecondaryContainer,
        onSecondaryContainer = t.lightOnSecondaryContainer,
        tertiary = Color(0xFF9A5A16),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFF8E6CE),
        onTertiaryContainer = Color(0xFF3A1F04),
        background = Color(0xFFF5F5F2),
        onBackground = Color(0xFF14161A),
        surface = Color(0xFFF5F5F2),
        onSurface = Color(0xFF14161A),
        surfaceVariant = Color(0xFFE6E6E1),
        onSurfaceVariant = Color(0xFF5E6470),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAF9F7),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFEEEEEC),
        surfaceContainerHighest = Color(0xFFE3E3DF),
        outline = Color(0xFF9FA5B0),
        outlineVariant = Color(0xFFE2E2DD),
        error = Color(0xFFC83737),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFCE0E0),
        onErrorContainer = Color(0xFF691212),
    )
}

private val OpenHearTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp, fontFeatureSettings = "tnum"),
)

@Composable
fun OpenHearTheme(
    mode: ThemeMode,
    palette: ThemePalette = ThemePalette.GRAPHITE,
    surfaceStyle: SurfaceStyle = SurfaceStyle.TONAL,
    dynamicColor: Boolean = false,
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
            if (mode == ThemeMode.OLED) {
                base.copy(
                    background = Color.Black,
                    surface = Color.Black,
                    surfaceContainerLowest = Color.Black,
                    surfaceContainerLow = Color(0xFF0A0B0D),
                    surfaceContainer = Color(0xFF111316),
                )
            } else base
        }
        dark -> buildDarkScheme(palette, oled = mode == ThemeMode.OLED)
        else -> buildLightScheme(palette)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !dark
            insets.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalSurfaceStyle provides surfaceStyle) {
        MaterialTheme(
            colorScheme = scheme,
            typography = OpenHearTypography,
            content = content,
        )
    }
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
    "auto" -> Icons.Rounded.Tune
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
    "waves" to "Waves",
    "star" to "Favorite",
)
