package com.materialvpn.core.domain.tunnel

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.coroutines.flow.StateFlow

enum class TunnelMode {
    DEMO,
    REAL,
}

data class TunnelSession(
    val sessionId: String,
    val profileId: ProfileId,
    val startedAtElapsedRealtime: Long,
)

enum class TunnelFailure {
    NO_PROFILE,
    INVALID_SETTINGS,
    CANCELLED,
    ENGINE_FAILURE,
    UNKNOWN,
}

sealed interface TunnelStartResult {
    data object Started : TunnelStartResult

    data object NeedsVpnConsent : TunnelStartResult

    data class Failed(val error: TunnelFailure) : TunnelStartResult
}

interface TunnelController {
    val mode: TunnelMode

    val state: StateFlow<TunnelState>

    val session: StateFlow<TunnelSession?>

    suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult

    suspend fun stop()

    fun reset()
}

interface ElapsedTimeClock {
    fun elapsedRealtime(): Long
}
