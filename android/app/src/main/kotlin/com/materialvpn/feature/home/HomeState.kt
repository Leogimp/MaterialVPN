package com.materialvpn.feature.home

import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelState

data class HomeUiState(
    val tunnelState: TunnelState = TunnelState.DISCONNECTED,
    val tunnelMode: TunnelMode = TunnelMode.DEMO,
    val currentProfileName: String? = null,
    val latencyMs: Int? = null,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val statsAvailable: Boolean = false,
    val message: ScreenMessage? = null,
    val configWarning: ConfigWarning? = null,
)

data class ConfigWarning(
    val message: String,
    val profile: com.materialvpn.core.domain.model.VlessProfile? = null,
)

sealed interface HomeEvent {
    data object ToggleTunnel : HomeEvent

    data object OpenConfigs : HomeEvent

    data object OpenVpnSettings : HomeEvent

    data object DismissMessage : HomeEvent

    data object ManageConfigsFromWarning : HomeEvent

    data object ConnectAnywayFromWarning : HomeEvent
}

enum class HomeScreenMessageKey {
    NO_SELECTION,
    TOGGLE_FAILED,
    CONSENT_DENIED,
    ALWAYS_ON_VPN_BLOCKED,
}

enum class ScreenMessageTone { INFO, ERROR }

data class ScreenMessage(
    val key: HomeScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)
