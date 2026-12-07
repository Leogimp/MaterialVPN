package com.materialvpn.core.domain.model

import java.util.UUID

enum class TunStack {
    SYSTEM,
    GVISOR,
    MIXED,
}

/**
 * App accent/theme color selection. [DYNAMIC] follows the system Material You
 * palette on Android 12+ and falls back to the brand purple on older devices.
 * The rest are fixed Material seed colors; [PURPLE] is the default and preserves
 * the original brand look.
 */
enum class ThemeColor {
    DYNAMIC,
    PURPLE,
    BLUE,
    GREEN,
    RED,
    ORANGE,
}

data class AppSettings(
    val mtu: Int = 1400,
    val tunStack: TunStack = TunStack.SYSTEM,
    /** Opt-in beta feedback ("Protelemetry"); off by default. */
    val telemetryEnabled: Boolean = false,
    /** Self-hosted OpenTelemetry collector (OTLP/HTTP) base URL. */
    val telemetryEndpoint: String = DEFAULT_TELEMETRY_ENDPOINT,
    /**
     * Bearer token for the collector. Empty by default; the release build
     * injects it (BuildConfig) so the secret never lives in source control.
     */
    val telemetryToken: String = "",
    /**
     * Anonymous install fingerprint: a random UUID generated once per install
     * (at construction when not loaded from storage) and sent as an OTLP
     * resource attribute so the backend can attribute feedback to a client
     * without collecting any device identifier.
     */
    val telemetryFingerprint: String = UUID.randomUUID().toString(),
    /** User-selected app accent color. Default keeps the original purple brand. */
    val themeColor: ThemeColor = ThemeColor.PURPLE,
) {
    companion object {
        const val DEFAULT_TELEMETRY_ENDPOINT = "https://telem.localcon.space"
    }
}

object SettingsValidator {
    const val MIN_MTU = 128
    const val MAX_MTU = 10_000
    const val DEFAULT_MTU = 1400

    fun validate(settings: AppSettings): Boolean = settings.mtu in MIN_MTU..MAX_MTU
}
