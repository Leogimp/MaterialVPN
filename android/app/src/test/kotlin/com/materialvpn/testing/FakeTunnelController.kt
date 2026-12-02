package com.materialvpn.testing

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

class FakeTunnelController(
    override val mode: TunnelMode = TunnelMode.DEMO,
    initialState: TunnelState = TunnelState.DISCONNECTED,
) : TunnelController {
    override val state = MutableStateFlow(initialState)
    override val session = MutableStateFlow<TunnelSession?>(null)
    var startHandler: suspend (VlessProfile, AppSettings) -> TunnelStartResult = { _, _ -> TunnelStartResult.Started }
    val startCalls = mutableListOf<Pair<VlessProfile, AppSettings>>()
    var stopCalls = 0
    var resetCalls = 0

    override suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult {
        if (!SettingsValidator.validate(settings)) return TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS)
        if (state.value == TunnelState.ERROR || state.value == TunnelState.REVOKED) {
            return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)
        }
        if (state.value == TunnelState.STOPPING) return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)
        if (state.value.isActive()) return TunnelStartResult.Started

        startCalls += profile to settings
        val result = startHandler(profile, settings)
        if (result == TunnelStartResult.Started) {
            state.value = TunnelState.CONNECTED
            session.value =
                TunnelSession(
                    sessionId = UUID.randomUUID().toString(),
                    profileId = ProfileId(profile.uuid.toString()),
                    startedAtElapsedRealtime = 0,
                )
        }
        return result
    }

    override suspend fun stop() {
        stopCalls++
        if (state.value == TunnelState.STOPPING) return
        state.value = TunnelState.DISCONNECTED
        session.value = null
    }

    override fun reset() {
        resetCalls++
        if (state.value == TunnelState.ERROR || state.value == TunnelState.REVOKED) {
            state.value = TunnelState.DISCONNECTED
            session.value = null
        }
    }

    fun publishState(value: TunnelState) {
        state.value = value
    }

    fun publishSession(value: TunnelSession?) {
        session.value = value
    }
}

private fun TunnelState.isActive(): Boolean =
    this == TunnelState.PREPARING ||
        this == TunnelState.CONNECTING ||
        this == TunnelState.CONNECTED ||
        this == TunnelState.RECONNECTING
