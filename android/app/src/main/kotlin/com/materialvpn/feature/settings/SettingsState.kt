package com.materialvpn.feature.settings

import com.materialvpn.core.data.update.UpdateCheckResult
import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.model.ThemeColor
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.tunnel.TunnelMode

data class SettingsUiState(
    val mtuText: String = "",
    val selectedStack: TunStack = TunStack.SYSTEM,
    val selectedDnsMode: DnsMode = DnsMode.AUTO,
    val customDnsText: String = "",
    val mtuError: Boolean = false,
    val isSaving: Boolean = false,
    val appVersion: String = "",
    val dataDirectory: String = "",
    val tunnelMode: TunnelMode = TunnelMode.DEMO,
    val telemetryEnabled: Boolean = false,
    val showNotification: Boolean = true,
    val checkForUpdatesOnLaunch: Boolean = true,
    /** Latest GitHub update-check outcome; null = never checked. */
    val updateCheck: UpdateCheckResult? = null,
    val selectedThemeColor: ThemeColor = ThemeColor.DYNAMIC,
    val message: ScreenMessage? = null,
)

sealed interface SettingsEvent {
    data class MtuChanged(
        val value: String,
    ) : SettingsEvent

    data class StackChanged(
        val stack: TunStack,
    ) : SettingsEvent

    data class DnsModeChanged(
        val mode: DnsMode,
    ) : SettingsEvent

    data class CustomDnsChanged(
        val value: String,
    ) : SettingsEvent

    /** Opt-in beta feedback ("Protelemetry"); saved immediately. */
    data class TelemetryToggled(
        val enabled: Boolean,
    ) : SettingsEvent

    /**
     * Tunnel notification visibility; saved immediately and applied to a
     * running session through [onNotificationPreferenceChanged].
     */
    data class ShowNotificationToggled(
        val enabled: Boolean,
    ) : SettingsEvent

    /**
     * Update check on every fresh launch; saved immediately like the other
     * immediate-save toggles. The manual button works regardless of it.
     */
    data class CheckOnLaunchToggled(
        val enabled: Boolean,
    ) : SettingsEvent

    /** Manual "Check for updates" click; runs even when the launch toggle is off. */
    data object CheckForUpdatesClicked : SettingsEvent

    /** Accent color selection; saved immediately like the telemetry toggle. */
    data class ThemeColorSelected(
        val color: ThemeColor,
    ) : SettingsEvent

    data object Save : SettingsEvent

    data object DismissMessage : SettingsEvent
}

enum class ScreenMessageTone { INFO, ERROR }

data class ScreenMessage(
    val key: ScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)

enum class ScreenMessageKey {
    SAVED,
    SAVE_FAILED,
    LOAD_FAILED,
}
