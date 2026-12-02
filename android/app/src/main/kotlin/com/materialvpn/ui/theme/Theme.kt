package com.materialvpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * App theme. The static purple palette is the visual baseline: the dark scheme
 * mirrors the Windows shell (Theme.xaml) so both platforms render identically.
 *
 * The app is dark-only for visual parity with the Windows frontend, so
 * `darkTheme` defaults to `true` instead of following the system setting —
 * a light system theme must never switch the app onto the light palette.
 * Pass `darkTheme = false` explicitly (previews/debug only) to opt into
 * `LightColors`.
 *
 * Material You dynamic color is intentionally disabled — the `dynamicColor`
 * parameter is kept for source compatibility with existing callers but is
 * ignored, so `DarkColors`/`LightColors` always apply.
 */
@Composable
fun MaterialVpnTheme(
    darkTheme: Boolean = true,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VpnTypography,
        shapes = VpnShapes,
        content = content,
    )
}
