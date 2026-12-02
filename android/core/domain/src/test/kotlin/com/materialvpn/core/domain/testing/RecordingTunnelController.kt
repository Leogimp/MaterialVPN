package com.materialvpn.core.domain.testing

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.flow.MutableStateFlow

internal class RecordingTunnelController(
    initialState: TunnelState = TunnelState.DISCONNECTED,
    override val mode: TunnelMode = TunnelMode.DEMO,
) : TunnelController {
    override val state = MutableStateFlow(initialState)
    override val session = MutableStateFlow<TunnelSession?>(null)
    var startResult: TunnelStartResult = TunnelStartResult.Started
    val starts = mutableListOf<Pair<VlessProfile, AppSettings>>()
    var stopCalls = 0
    var resetCalls = 0

    override suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult {
        starts += profile to settings
        return startResult
    }

    override suspend fun stop() {
        stopCalls++
    }

    override fun reset() {
        resetCalls++
    }
}
