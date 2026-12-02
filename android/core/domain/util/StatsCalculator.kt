package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus

data class SpeedRates(
    val downloadMbps: Double,
    val uploadMbps: Double,
)

object StatsCalculator {
    fun speeds(
        previous: TunnelStatsSnapshot?,
        current: TunnelStatsSnapshot,
    ): SpeedRates {
        if (previous == null || !canCalculate(previous, current)) return SpeedRates(0.0, 0.0)

        val elapsedMilliseconds = current.sampledAtElapsedRealtime - previous.sampledAtElapsedRealtime
        if (elapsedMilliseconds <= 0) return SpeedRates(0.0, 0.0)

        if (current.downloadedBytes < previous.downloadedBytes || current.uploadedBytes < previous.uploadedBytes) {
            return SpeedRates(0.0, 0.0)
        }

        return SpeedRates(
            downloadMbps = megabitsPerSecond(current.downloadedBytes - previous.downloadedBytes, elapsedMilliseconds),
            uploadMbps = megabitsPerSecond(current.uploadedBytes - previous.uploadedBytes, elapsedMilliseconds),
        )
    }

    private fun canCalculate(
        previous: TunnelStatsSnapshot,
        current: TunnelStatsSnapshot,
    ): Boolean {
        val previousSessionId = previous.sessionId ?: return false
        val currentSessionId = current.sessionId ?: return false
        return previousSessionId == currentSessionId &&
            previous.status == TunnelStatsStatus.AVAILABLE &&
            current.status == TunnelStatsStatus.AVAILABLE &&
            previous.sampledAtElapsedRealtime >= 0 &&
            current.sampledAtElapsedRealtime >= 0 &&
            previous.downloadedBytes >= 0 &&
            previous.uploadedBytes >= 0 &&
            current.downloadedBytes >= 0 &&
            current.uploadedBytes >= 0
    }

    private fun megabitsPerSecond(deltaBytes: Long, deltaMilliseconds: Long): Double =
        (deltaBytes.toDouble() * 8.0 / deltaMilliseconds.toDouble() / 1_000_000.0).coerceAtLeast(0.0)
}
