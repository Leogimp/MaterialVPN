package com.materialvpn.core.domain.model

import java.util.UUID

enum class TunStack {
    SYSTEM,
    GVISOR,
    MIXED,
}

/**
 * DNS resolution strategy for the tunneled traffic.
 *
 * [AUTO] queries the local network resolver first (fastest page loads) and
 * keeps the encrypted Cloudflare resolver as the engine's bootstrap resolver.
 * Proxied connections still carry the sniffed hostname, so the proxy server
 * resolves the destination remotely and CDN/geo selection stays correct.
 * [CLOUDFLARE] resolves everything over DNS-over-TLS to 1.1.1.1 through the
 * tunnel: encrypted and hijack-proof, slightly slower first loads.
 * [CUSTOM] resolves over user-specified DNS server IP addresses, dialed
 * through the tunnel so plain-UDP DNS is never sent to the underlay.
 */
enum class DnsMode {
    AUTO,
    CLOUDFLARE,
    CUSTOM,
}

/**
 * App accent/theme color selection. [DYNAMIC] follows the system Material You
 * palette on Android 12+ and falls back to the brand purple on older devices.
 * The rest are fixed Material seed colors; [PURPLE] preserves the original
 * brand look.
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
    val tunStack: TunStack = TunStack.MIXED,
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
    /** User-selected app accent color. Default follows system dynamic color. */
    val themeColor: ThemeColor = ThemeColor.DYNAMIC,
    /**
     * Active subscription tier id ("native" / "adaptive" / "expressive"); empty
     * when no plan is active. The purchase flow on the Plans page writes it.
     */
    val activePlanId: String = "",
    /** Billing cycle of the active plan: "monthly" or "yearly". */
    val activePlanCycle: String = "",
    /** Epoch millis the active plan was purchased; drives the renewal date. */
    val activePlanSinceEpochMs: Long = 0L,
    /** DNS resolution strategy for tunneled traffic. */
    val dnsMode: DnsMode = DnsMode.AUTO,
    /**
     * Comma/space separated DNS server IP addresses; only used when
     * [dnsMode] is [DnsMode.CUSTOM]. Invalid entries are ignored, and an
     * empty list falls back to [DnsMode.AUTO] behavior in the engine config.
     */
    val customDnsServers: String = "",
    /**
     * How many connections actually worked (verified by the post-connect
     * connectivity probe). Drives the one-time "help us improve"
     * data-collection prompt shown after the fourth working connection.
     */
    val successfulConnections: Int = 0,
    /**
     * The data-collection prompt has been shown once (accepted or declined):
     * never pop it up again.
     */
    val telemetryPrompted: Boolean = false,
    /**
     * Show the tunnel status entry in the notification shade. Off removes the
     * entry entirely: no Connecting/Connected state, no post-stop Disconnected
     * entry.
     */
    val showNotification: Boolean = true,
    /**
     * Check GitHub for a newer release every time the app process starts.
     * On by default; the Settings page can turn it off. Parity with the
     * Windows client's "check on every launch" toggle.
     */
    val checkForUpdatesOnLaunch: Boolean = true,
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
