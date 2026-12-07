package dev.opencode.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode {
    SYSTEM, DARK, LIGHT
}

fun themeModeFrom(value: String?): ThemeMode = when (value?.lowercase()) {
    "dark" -> ThemeMode.DARK
    "light" -> ThemeMode.LIGHT
    else -> ThemeMode.SYSTEM
}

private val DarkColors = darkColorScheme(
    primary = DarkOcColors.primary,
    onPrimary = DarkOcColors.bg,
    primaryContainer = DarkOcColors.primaryDim,
    onPrimaryContainer = DarkOcColors.textPrimary,
    secondary = DarkOcColors.textSecondary,
    onSecondary = DarkOcColors.bg,
    secondaryContainer = DarkOcColors.accentSoft,
    onSecondaryContainer = DarkOcColors.link,
    tertiaryContainer = DarkOcColors.accentSoft,
    onTertiaryContainer = DarkOcColors.link,
    tertiary = DarkOcColors.purple,
    onTertiary = DarkOcColors.bg,
    background = DarkOcColors.bg,
    onBackground = DarkOcColors.textPrimary,
    surface = DarkOcColors.surface,
    onSurface = DarkOcColors.textPrimary,
    surfaceVariant = DarkOcColors.surfaceVariant,
    onSurfaceVariant = DarkOcColors.textSecondary,
    surfaceContainerLowest = DarkOcColors.bg,
    surfaceContainerLow = DarkOcColors.surface,
    surfaceContainer = DarkOcColors.surface,
    surfaceContainerHigh = DarkOcColors.surfaceVariant,
    surfaceContainerHighest = DarkOcColors.surfaceVariant,
    surfaceDim = DarkOcColors.bg,
    surfaceBright = DarkOcColors.surfaceVariant,
    inverseSurface = DarkOcColors.textPrimary,
    inverseOnSurface = DarkOcColors.bg,
    error = DarkOcColors.red,
    onError = DarkOcColors.bg,
    errorContainer = DarkOcColors.errorBg,
    onErrorContainer = DarkOcColors.errorText,
    outline = DarkOcColors.border,
    outlineVariant = DarkOcColors.border,
    scrim = androidx.compose.ui.graphics.Color.Black,
    surfaceTint = DarkOcColors.primary,
)

private val LightColors = lightColorScheme(
    primary = LightOcColors.primary,
    onPrimary = LightOcColors.bg,
    primaryContainer = LightOcColors.primaryDim,
    onPrimaryContainer = LightOcColors.textPrimary,
    secondary = LightOcColors.textSecondary,
    onSecondary = LightOcColors.bg,
    secondaryContainer = LightOcColors.accentSoft,
    onSecondaryContainer = LightOcColors.primary,
    tertiaryContainer = LightOcColors.accentSoft,
    onTertiaryContainer = LightOcColors.primary,
    tertiary = LightOcColors.purple,
    onTertiary = LightOcColors.bg,
    background = LightOcColors.bg,
    onBackground = LightOcColors.textPrimary,
    surface = LightOcColors.bg,
    onSurface = LightOcColors.textPrimary,
    surfaceVariant = LightOcColors.surfaceVariant,
    onSurfaceVariant = LightOcColors.textSecondary,
    surfaceContainerLowest = LightOcColors.bg,
    surfaceContainerLow = LightOcColors.surface,
    surfaceContainer = LightOcColors.surface,
    surfaceContainerHigh = LightOcColors.surfaceVariant,
    surfaceContainerHighest = LightOcColors.surfaceVariant,
    surfaceDim = LightOcColors.surfaceVariant,
    surfaceBright = LightOcColors.bg,
    inverseSurface = LightOcColors.textPrimary,
    inverseOnSurface = LightOcColors.bg,
    error = LightOcColors.red,
    onError = LightOcColors.bg,
    errorContainer = LightOcColors.errorBg,
    onErrorContainer = LightOcColors.errorText,
    outline = LightOcColors.border,
    outlineVariant = LightOcColors.border,
    scrim = androidx.compose.ui.graphics.Color.Black,
    surfaceTint = LightOcColors.primary,
)

// Slightly tighter, consistent type scale (024). Every role carries a line height so dynamic type
// at 2.0× does not clip labels.
private val Base = Typography()
val AppTypography = Typography(
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp, lineHeight = 28.sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    labelMedium = Base.labelMedium.copy(letterSpacing = 0.2.sp, lineHeight = 16.sp),
    labelSmall = Base.labelSmall.copy(lineHeight = 16.sp),
    bodyMedium = Base.bodyMedium.copy(lineHeight = 21.sp),
    bodySmall = Base.bodySmall.copy(lineHeight = 17.sp),
)

@Composable
fun OpenCodeTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    reducedMotion: Boolean = rememberSystemReducedMotion(),
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val ocColors = if (dark) DarkOcColors else LightOcColors
    // Status / navigation bar icons follow the app's theme (not the system's): dark icons on the
    // light theme, light icons on the dark one — otherwise the clock disappears in light mode.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(
        LocalOcColors provides ocColors,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
