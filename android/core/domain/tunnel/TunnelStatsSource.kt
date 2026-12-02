package com.materialvpn.core.domain.tunnel

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class TunnelStatsStatus {
    IDLE,
    AVAILABLE,
    UNAVAILABLE,
}

enum class TunnelStatsSourceKind {
    SIMULATED,
    ENGINE,
}

data class TunnelStatsSnapshot(
    val sessionId: String?,
    val status: TunnelStatsStatus,
    val downloadedBytes: Long = 0,
    val uploadedBytes: Long = 0,
    val sampledAtElapsedRealtime: Long = 0,
    val source: TunnelStatsSourceKind = TunnelStatsSourceKind.SIMULATED,
)

interface TunnelStatsSource {
    fun observe(session: StateFlow<TunnelSession?>): Flow<TunnelStatsSnapshot>
}
