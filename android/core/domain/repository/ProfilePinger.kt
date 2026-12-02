package com.materialvpn.core.domain.repository

import com.materialvpn.core.domain.model.VlessProfile

enum class PingOutcome {
    SUCCESS,
    TIMEOUT,
    UNREACHABLE,
    CANCELLED,
}

data class PingMeasurement(
    val latencyMs: Int?,
    val outcome: PingOutcome,
)

interface ProfilePinger {
    suspend fun measure(profile: VlessProfile): PingMeasurement
}
