package com.materialvpn.feature.home

import android.content.Intent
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
)

sealed interface HomeEvent {
    data object ToggleTunnel : HomeEvent

    data object OpenConfigs : HomeEvent

    data object DismissMessage : HomeEvent

    /** One-shot: open the system VPN consent dialog with this intent. */
    data class RequestVpnConsent(
        val intent: Intent,
    ) : HomeEvent
}

enum class HomeScreenMessageKey {
    NO_SELECTION,
    TOGGLE_FAILED,
    CONSENT_DENIED,
}

enum class ScreenMessageTone { INFO, ERROR }

data class ScreenMessage(
    val key: HomeScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)
