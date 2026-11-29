package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.prefs.ThemePreference

@Immutable
data class CockpitSemanticColors(
    val safe: Color,
    val caution: Color,
    val danger: Color,
    val telemetry: Color,
    val gaugeTrack: Color,
    val isDark: Boolean
)

val LocalCockpitColors = staticCompositionLocalOf {
    CockpitSemanticColors(
        safe = EmeraldSafe,
        caution = SignalAmber,
        danger = AlertCrimson,
        telemetry = ElectricCyan,
        gaugeTrack = BezelOutline,
        isDark = true
    )
}

private val CockpitDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = CockpitObsidian,
    primaryContainer = Color(0xFF003642),
    onPrimaryContainer = Color(0xFF9AF0FF),
    secondary = EmeraldSafe,
    onSecondary = CockpitObsidian,
    secondaryContainer = Color(0xFF0A3824),
    onSecondaryContainer = Color(0xFF8CFFBF),
    tertiary = SignalAmber,
    onTertiary = CockpitObsidian,
    tertiaryContainer = Color(0xFF3E2B00),
    onTertiaryContainer = Color(0xFFFFDF8E),
    error = AlertCrimson,
    onError = Color.White,
    errorContainer = Color(0xFF4C0D19),
    onErrorContainer = Color(0xFFFFB3BD),
    background = CockpitObsidian,
    onBackground = TextPrimaryDark,
    surface = InstrumentSlate,
    onSurface = TextPrimaryDark,
    surfaceVariant = BezelSurface,
    onSurfaceVariant = TextSecondaryDark,
    outline = BezelOutline,
    outlineVariant = Color(0xFF1E293B)
)

private val CockpitLightColorScheme = lightColorScheme(
    primary = CobaltCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD0F0FF),
    onPrimaryContainer = Color(0xFF00344F),
    secondary = EmeraldDay,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = AmberDay,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = CrimsonDay,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337),
    background = TarmacLight,
    onBackground = TextPrimaryLight,
    surface = CardWhite,
    onSurface = TextPrimaryLight,
    surfaceVariant = CardMutedLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = OutlineLight,
    outlineVariant = Color(0xFFE2E8F0)
)

private val CockpitShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CopilotoTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> systemDark
    }

    val colorScheme = if (useDark) CockpitDarkColorScheme else CockpitLightColorScheme
    val semanticColors = if (useDark) {
        CockpitSemanticColors(
            safe = EmeraldSafe,
            caution = SignalAmber,
            danger = AlertCrimson,
            telemetry = ElectricCyan,
            gaugeTrack = BezelOutline,
            isDark = true
        )
    } else {
        CockpitSemanticColors(
            safe = EmeraldDay,
            caution = AmberDay,
            danger = CrimsonDay,
            telemetry = CobaltCyan,
            gaugeTrack = OutlineLight,
            isDark = false
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalCockpitColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CopilotoTypography,
            shapes = CockpitShapes,
            content = content
        )
    }
}
