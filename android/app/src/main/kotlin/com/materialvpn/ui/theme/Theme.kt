package com.materialvpn.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialvpn.core.domain.model.ThemeColor

/**
 * App theme. The purple palette is the default brand baseline: the dark scheme
 * mirrors the Windows shell (Theme.xaml) so both platforms render identically.
 *
 * The app is dark-only for visual parity with the Windows frontend, so
 * `darkTheme` defaults to `true` instead of following the system setting —
 * a light system theme must never switch the app onto the light palette.
 * Pass `darkTheme = false` explicitly (previews/debug only) to opt into
 * the light palette.
 *
 * When [themeColor] is [ThemeColor.DYNAMIC] on Android 12+ the scheme is copied
 * from the system (Material You). Otherwise a fixed Material seed palette is used;
 * [ThemeColor.PURPLE] preserves the original brand look.
 */
@Composable
fun MaterialVpnTheme(
    darkTheme: Boolean = true,
    themeColor: ThemeColor = ThemeColor.DYNAMIC,
    content: @Composable () -> Unit,
) {
    val dynamic = themeColor == ThemeColor.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme =
        when {
            dynamic -> {
                val context = LocalContext.current
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> darkSchemeFor(themeColor)
            else -> lightSchemeFor(themeColor)
        }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VpnTypography,
        shapes = VpnShapes,
        content = content,
    )
}

@Composable
internal fun darkSchemeFor(themeColor: ThemeColor): ColorScheme =
    when (themeColor) {
        ThemeColor.DYNAMIC, ThemeColor.PURPLE -> DarkColors
        ThemeColor.BLUE -> darkSeed(SeedPalette.BLUE)
        ThemeColor.GREEN -> darkSeed(SeedPalette.GREEN)
        ThemeColor.RED -> darkSeed(SeedPalette.RED)
        ThemeColor.ORANGE -> darkSeed(SeedPalette.ORANGE)
    }

@Composable
internal fun lightSchemeFor(themeColor: ThemeColor): ColorScheme =
    when (themeColor) {
        ThemeColor.DYNAMIC, ThemeColor.PURPLE -> LightColors
        ThemeColor.BLUE -> lightSeed(SeedPalette.BLUE)
        ThemeColor.GREEN -> lightSeed(SeedPalette.GREEN)
        ThemeColor.RED -> lightSeed(SeedPalette.RED)
        ThemeColor.ORANGE -> lightSeed(SeedPalette.ORANGE)
    }

private data class SeedPalette(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
) {
    companion object {
        val BLUE =
            SeedPalette(
                primary = Color(0xFFB7C4FF),
                onPrimary = Color(0xFF1E2D61),
                primaryContainer = Color(0xFF354479),
                onPrimaryContainer = Color(0xFFDCE1FF),
                inversePrimary = Color(0xFF4D5C92),
                lightPrimary = Color(0xFF4D5C92),
                lightOnPrimary = Color(0xFFFFFFFF),
                lightPrimaryContainer = Color(0xFFDCE1FF),
                lightOnPrimaryContainer = Color(0xFF03174B),
            )
        val GREEN =
            SeedPalette(
                primary = Color(0xFFA8D5A2),
                onPrimary = Color(0xFF14380F),
                primaryContainer = Color(0xFF2B4F24),
                onPrimaryContainer = Color(0xFFC3F1BC),
                inversePrimary = Color(0xFF42683A),
                lightPrimary = Color(0xFF42683A),
                lightOnPrimary = Color(0xFFFFFFFF),
                lightPrimaryContainer = Color(0xFFC3F1BC),
                lightOnPrimaryContainer = Color(0xFF002204),
            )
        val RED =
            SeedPalette(
                primary = Color(0xFFFFB4AB),
                onPrimary = Color(0xFF561E19),
                primaryContainer = Color(0xFF73332D),
                onPrimaryContainer = Color(0xFFFFDAD6),
                inversePrimary = Color(0xFF904A43),
                lightPrimary = Color(0xFF904A43),
                lightOnPrimary = Color(0xFFFFFFFF),
                lightPrimaryContainer = Color(0xFFFFDAD6),
                lightOnPrimaryContainer = Color(0xFF3B0907),
            )
        val ORANGE =
            SeedPalette(
                primary = Color(0xFFFFB77F),
                onPrimary = Color(0xFF4D2600),
                primaryContainer = Color(0xFF6D3900),
                onPrimaryContainer = Color(0xFFFFDCC3),
                inversePrimary = Color(0xFF8B5000),
                lightPrimary = Color(0xFF8B5000),
                lightOnPrimary = Color(0xFFFFFFFF),
                lightPrimaryContainer = Color(0xFFFFDCC3),
                lightOnPrimaryContainer = Color(0xFF2F1500),
            )
    }
}

/** Dark scheme that keeps the brand-neutral surfaces and applies a seed accent. */
private fun darkSeed(seed: SeedPalette): ColorScheme =
    darkColorScheme(
        primary = seed.primary,
        onPrimary = seed.onPrimary,
        primaryContainer = seed.primaryContainer,
        onPrimaryContainer = seed.onPrimaryContainer,
        inversePrimary = seed.inversePrimary,
        // Keep the neutral surface/outline structure from the brand dark scheme
        // so the Windows-parity shell stays consistent across accents.
        secondary = DarkColors.secondary,
        onSecondary = DarkColors.onSecondary,
        secondaryContainer = DarkColors.secondaryContainer,
        onSecondaryContainer = DarkColors.onSecondaryContainer,
        tertiary = DarkColors.tertiary,
        onTertiary = DarkColors.onTertiary,
        tertiaryContainer = DarkColors.tertiaryContainer,
        onTertiaryContainer = DarkColors.onTertiaryContainer,
        error = DarkColors.error,
        onError = DarkColors.onError,
        errorContainer = DarkColors.errorContainer,
        onErrorContainer = DarkColors.onErrorContainer,
        background = DarkColors.background,
        onBackground = DarkColors.onBackground,
        surface = DarkColors.surface,
        onSurface = DarkColors.onSurface,
        surfaceVariant = DarkColors.surfaceVariant,
        onSurfaceVariant = DarkColors.onSurfaceVariant,
        surfaceContainerLowest = DarkColors.surfaceContainerLowest,
        surfaceContainerLow = DarkColors.surfaceContainerLow,
        surfaceContainer = DarkColors.surfaceContainer,
        surfaceContainerHigh = DarkColors.surfaceContainerHigh,
        surfaceContainerHighest = DarkColors.surfaceContainerHighest,
        surfaceDim = DarkColors.surfaceDim,
        surfaceBright = DarkColors.surfaceBright,
        outline = DarkColors.outline,
        outlineVariant = DarkColors.outlineVariant,
        inverseSurface = DarkColors.inverseSurface,
        inverseOnSurface = DarkColors.inverseOnSurface,
        scrim = DarkColors.scrim,
    )

/** Light scheme that applies a seed accent over the baseline light neutrals. */
private fun lightSeed(seed: SeedPalette): ColorScheme =
    lightColorScheme(
        primary = seed.lightPrimary,
        onPrimary = seed.lightOnPrimary,
        primaryContainer = seed.lightPrimaryContainer,
        onPrimaryContainer = seed.lightOnPrimaryContainer,
        inversePrimary = seed.primary,
        secondary = LightColors.secondary,
        onSecondary = LightColors.onSecondary,
        secondaryContainer = LightColors.secondaryContainer,
        onSecondaryContainer = LightColors.onSecondaryContainer,
        tertiary = LightColors.tertiary,
        onTertiary = LightColors.onTertiary,
        tertiaryContainer = LightColors.tertiaryContainer,
        onTertiaryContainer = LightColors.onTertiaryContainer,
        error = LightColors.error,
        onError = LightColors.onError,
        errorContainer = LightColors.errorContainer,
        onErrorContainer = LightColors.onErrorContainer,
        background = LightColors.background,
        onBackground = LightColors.onBackground,
        surface = LightColors.surface,
        onSurface = LightColors.onSurface,
        surfaceVariant = LightColors.surfaceVariant,
        onSurfaceVariant = LightColors.onSurfaceVariant,
        surfaceContainerLowest = LightColors.surfaceContainerLowest,
        surfaceContainerLow = LightColors.surfaceContainerLow,
        surfaceContainer = LightColors.surfaceContainer,
        surfaceContainerHigh = LightColors.surfaceContainerHigh,
        surfaceContainerHighest = LightColors.surfaceContainerHighest,
        surfaceDim = LightColors.surfaceDim,
        surfaceBright = LightColors.surfaceBright,
        outline = LightColors.outline,
        outlineVariant = LightColors.outlineVariant,
        inverseSurface = LightColors.inverseSurface,
        inverseOnSurface = LightColors.inverseOnSurface,
        scrim = LightColors.scrim,
    )
