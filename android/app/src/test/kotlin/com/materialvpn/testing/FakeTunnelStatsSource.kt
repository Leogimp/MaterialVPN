package com.materialvpn.testing

import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeTunnelStatsSource : TunnelStatsSource {
    private val snapshots =
        MutableStateFlow(TunnelStatsSnapshot(sessionId = null, status = TunnelStatsStatus.IDLE))

    override fun observe(session: StateFlow<TunnelSession?>): Flow<TunnelStatsSnapshot> = snapshots

    suspend fun emit(snapshot: TunnelStatsSnapshot) {
        snapshots.value = snapshot
    }

    suspend fun emitIdle() {
        emit(TunnelStatsSnapshot(sessionId = null, status = TunnelStatsStatus.IDLE))
    }
}
