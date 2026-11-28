package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsCalculatorTest {
    @Test
    fun firstSampleReturnsZero() {
        val sample = snapshot(downloaded = 500, uploaded = 250, timestamp = 1_000)
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(null, sample))
    }

    @Test
    fun positiveCumulativeDeltasCalculateDecimalMbps() {
        val previous = snapshot(downloaded = 1_000, uploaded = 2_000, timestamp = 1_000)
        val current = snapshot(downloaded = 1_001_000, uploaded = 502_000, timestamp = 2_000)
        val rates = StatsCalculator.speeds(previous, current)
        assertEquals(0.008, rates.downloadMbps, 0.000_001)
        assertEquals(0.004, rates.uploadMbps, 0.000_001)
    }

    @Test
    fun eitherCounterDecreaseResetsBothRatesForThatSample() {
        val previous = snapshot(downloaded = 1_000, uploaded = 2_000, timestamp = 1_000)
        val downloadReset = snapshot(downloaded = 10, uploaded = 3_000, timestamp = 2_000)
        val uploadReset = snapshot(downloaded = 2_000, uploaded = 10, timestamp = 2_000)
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, downloadReset))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, uploadReset))
    }

    @Test
    fun sampleAfterCounterResetUsesResetCountersAsNewBaseline() {
        val previous = snapshot(downloaded = 1_000, uploaded = 2_000, timestamp = 1_000)
        val reset = snapshot(downloaded = 10, uploaded = 20, timestamp = 2_000)
        val current = snapshot(downloaded = 1_000_010, uploaded = 500_020, timestamp = 3_000)
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, reset))
        val rates = StatsCalculator.speeds(reset, current)
        assertEquals(0.008, rates.downloadMbps, 0.000_001)
        assertEquals(0.004, rates.uploadMbps, 0.000_001)
    }

    @Test
    fun changedOrMissingSessionReturnsZero() {
        val previous = snapshot(sessionId = "one", downloaded = 100, timestamp = 1_000)
        val changed = snapshot(sessionId = "two", downloaded = 1_000_000, timestamp = 2_000)
        val missingPrevious = previous.copy(sessionId = null)
        val missingCurrent = changed.copy(sessionId = null)
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, changed))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(missingPrevious, changed))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, missingCurrent))
    }

    @Test
    fun idleOrUnavailableOnEitherSampleReturnsZero() {
        val available = snapshot(downloaded = 100, timestamp = 1_000)
        val later = snapshot(downloaded = 1_000_000, timestamp = 2_000)
        for (status in listOf(TunnelStatsStatus.IDLE, TunnelStatsStatus.UNAVAILABLE)) {
            assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(available.copy(status = status), later))
            assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(available, later.copy(status = status)))
        }
    }

    @Test
    fun zeroNegativeOrInvalidTimestampsReturnZero() {
        val previous = snapshot(downloaded = 100, timestamp = 1_000)
        val later = snapshot(downloaded = 1_000_000, timestamp = 2_000)
        assertEquals(
            SpeedRates(0.0, 0.0),
            StatsCalculator.speeds(previous, later.copy(sampledAtElapsedRealtime = 1_000)),
        )
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, later.copy(sampledAtElapsedRealtime = 999)))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, later.copy(sampledAtElapsedRealtime = -1)))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous.copy(sampledAtElapsedRealtime = -1), later))
    }

    @Test
    fun negativeCountersAreInvalidAndReturnZero() {
        val previous = snapshot(downloaded = 100, timestamp = 1_000)
        val later = snapshot(downloaded = 1_000, timestamp = 2_000)
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous.copy(uploadedBytes = -1), later))
        assertEquals(SpeedRates(0.0, 0.0), StatsCalculator.speeds(previous, later.copy(downloadedBytes = -1)))
    }

    @Test
    fun longGapAndLargeCountersDoNotOverflow() {
        val previous = snapshot(downloaded = 0, uploaded = 0, timestamp = 0)
        val current = snapshot(downloaded = Long.MAX_VALUE, uploaded = Long.MAX_VALUE, timestamp = Long.MAX_VALUE)
        val expected = Long.MAX_VALUE.toDouble() * 8.0 / Long.MAX_VALUE.toDouble() / 1_000_000.0
        val rates = StatsCalculator.speeds(previous, current)
        assertEquals(expected, rates.downloadMbps, 0.0)
        assertEquals(expected, rates.uploadMbps, 0.0)
    }

    @Test
    fun engineAndSimulatedSamplesUseTheSameCounterMath() {
        val previous = snapshot(downloaded = 0, uploaded = 0, timestamp = 0, source = TunnelStatsSourceKind.ENGINE)
        val current =
            snapshot(
                downloaded = 1_000_000,
                uploaded = 500_000,
                timestamp = 1_000,
                source = TunnelStatsSourceKind.ENGINE,
            )
        val rates = StatsCalculator.speeds(previous, current)
        assertEquals(0.008, rates.downloadMbps, 0.000_001)
        assertEquals(0.004, rates.uploadMbps, 0.000_001)
    }

    private fun snapshot(
        sessionId: String? = "session",
        downloaded: Long = 0,
        uploaded: Long = 0,
        timestamp: Long = 0,
        status: TunnelStatsStatus = TunnelStatsStatus.AVAILABLE,
        source: TunnelStatsSourceKind = TunnelStatsSourceKind.SIMULATED,
    ): TunnelStatsSnapshot =
        TunnelStatsSnapshot(
            sessionId = sessionId,
            status = status,
            downloadedBytes = downloaded,
            uploadedBytes = uploaded,
            sampledAtElapsedRealtime = timestamp,
            source = source,
        )
}
