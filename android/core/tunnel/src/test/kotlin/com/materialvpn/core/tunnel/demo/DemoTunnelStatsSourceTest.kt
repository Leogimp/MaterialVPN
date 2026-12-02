package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class DemoTunnelStatsSourceTest {
    private fun source(clock: FakeClock) = DemoTunnelStatsSource(clock, Random(42))

    @Test
    fun emitsIdleWithoutSessionAndAvailableSamplesWhileConnected() =
        runTest {
            val clock = FakeClock()
            val session = MutableStateFlow<TunnelSession?>(null)
            val snapshots = mutableListOf<TunnelStatsSnapshot>()
            backgroundCollect(source(clock), session, snapshots)
            runCurrent()
            assertEquals(
                listOf(
                    TunnelStatsSnapshot(
                        sessionId = null,
                        status = TunnelStatsStatus.IDLE,
                        source = TunnelStatsSourceKind.SIMULATED,
                    ),
                ),
                snapshots,
            )

            session.value = TunnelSession("session-1", ProfileId("Demo Node"), 0)
            runCurrent()
            assertEquals(
                TunnelStatsSnapshot(
                    sessionId = "session-1",
                    status = TunnelStatsStatus.AVAILABLE,
                    sampledAtElapsedRealtime = 0,
                    source = TunnelStatsSourceKind.SIMULATED,
                ),
                snapshots[1],
            )

            tick(clock, 1_000)
            tick(clock, 1_000)
            assertEquals(4, snapshots.size)
            assertTrue(snapshots[2].downloadedBytes > 0)
            assertTrue(snapshots[2].uploadedBytes > 0)
            assertTrue(snapshots[3].downloadedBytes > snapshots[2].downloadedBytes)
            assertTrue(snapshots[3].uploadedBytes > snapshots[2].uploadedBytes)
            assertEquals("session-1", snapshots[3].sessionId)
            assertEquals(TunnelStatsStatus.AVAILABLE, snapshots[3].status)
            assertEquals(2_000L, snapshots[3].sampledAtElapsedRealtime)
            assertEquals(TunnelStatsSourceKind.SIMULATED, snapshots[3].source)
        }

    @Test
    fun emitsIdleAgainWhenSessionClearsAndTimerWorkStops() =
        runTest {
            val clock = FakeClock()
            val session =
                MutableStateFlow<TunnelSession?>(
                    TunnelSession("session-1", ProfileId("Demo Node"), 0),
                )
            val snapshots = mutableListOf<TunnelStatsSnapshot>()
            backgroundCollect(source(clock), session, snapshots)
            runCurrent()
            tick(clock, 1_000)
            assertTrue(snapshots.size >= 2)

            session.value = null
            runCurrent()
            assertEquals(
                TunnelStatsSnapshot(
                    sessionId = null,
                    status = TunnelStatsStatus.IDLE,
                    source = TunnelStatsSourceKind.SIMULATED,
                ),
                snapshots.last(),
            )
            val sizeAtClear = snapshots.size

            // The per-second timer must stop once no session exists.
            tick(clock, 5_000)
            assertEquals(sizeAtClear, snapshots.size)
        }

    @Test
    fun countersResetForEachNewSession() =
        runTest {
            val clock = FakeClock()
            val session = MutableStateFlow<TunnelSession?>(null)
            val snapshots = mutableListOf<TunnelStatsSnapshot>()
            backgroundCollect(source(clock), session, snapshots)
            session.value = TunnelSession("session-1", ProfileId("Demo Node"), 0)
            runCurrent()
            tick(clock, 1_000)
            tick(clock, 1_000)
            val lastFirstSession = snapshots.last()
            assertTrue(lastFirstSession.downloadedBytes > 0)
            assertTrue(lastFirstSession.uploadedBytes > 0)
            assertEquals("session-1", lastFirstSession.sessionId)

            session.value = null
            runCurrent()
            session.value = TunnelSession("session-2", ProfileId("Demo Node"), 0)
            runCurrent()
            val firstSecondSession = snapshots.last()
            assertEquals("session-2", firstSecondSession.sessionId)
            assertEquals(TunnelStatsStatus.AVAILABLE, firstSecondSession.status)
            assertEquals(0, firstSecondSession.downloadedBytes)
            assertEquals(0, firstSecondSession.uploadedBytes)

            // The second session grows from its own zero baseline.
            tick(clock, 1_000)
            assertTrue(snapshots.last().downloadedBytes > 0)
            assertTrue(snapshots.last().uploadedBytes > 0)
            assertEquals("session-2", snapshots.last().sessionId)
        }

    @Test
    fun collectorCancellationStopsTimerWork() =
        runTest {
            val clock = FakeClock()
            val session =
                MutableStateFlow<TunnelSession?>(
                    TunnelSession("session-1", ProfileId("Demo Node"), 0),
                )
            val snapshots = mutableListOf<TunnelStatsSnapshot>()
            val collector =
                launch {
                    source(clock).observe(session).collect { snapshots += it }
                }
            runCurrent()
            tick(clock, 1_000)
            assertEquals(2, snapshots.size)

            collector.cancel()
            tick(clock, 10_000)
            assertEquals(2, snapshots.size)
        }

    @Test
    fun demoSourceNeverReportsUnavailable() =
        runTest {
            val clock = FakeClock()
            val session = MutableStateFlow<TunnelSession?>(null)
            val snapshots = mutableListOf<TunnelStatsSnapshot>()
            backgroundCollect(source(clock), session, snapshots)
            session.value = TunnelSession("session-1", ProfileId("Demo Node"), 0)
            tick(clock, 1_000)
            tick(clock, 1_000)
            session.value = null
            runCurrent()
            session.value = TunnelSession("session-2", ProfileId("Demo Node"), 0)
            tick(clock, 1_000)

            assertTrue(snapshots.isNotEmpty())
            assertTrue(snapshots.none { it.status == TunnelStatsStatus.UNAVAILABLE })
            assertTrue(
                snapshots.all { it.status == TunnelStatsStatus.IDLE || it.status == TunnelStatsStatus.AVAILABLE },
            )
        }

    @Test
    fun fixedSeedAndClockProduceRepeatableSnapshots() {
        val first = collectTrace(seed = 42)
        val second = collectTrace(seed = 42)
        assertEquals(first, second)
        assertTrue(first.isNotEmpty())
    }

    /** Runs a whole observe cycle under a fixed seed and clock, returning every snapshot. */
    private fun collectTrace(seed: Long): List<TunnelStatsSnapshot> {
        val snapshots = mutableListOf<TunnelStatsSnapshot>()
        runTest {
            val clock = FakeClock()
            val session = MutableStateFlow<TunnelSession?>(null)
            backgroundScope.launch {
                DemoTunnelStatsSource(clock, Random(seed)).observe(session).collect { snapshots += it }
            }
            runCurrent()
            session.value = TunnelSession("session-1", ProfileId("Demo Node"), 0)
            runCurrent()
            tick(clock, 1_000)
            tick(clock, 1_000)
            tick(clock, 1_000)
            session.value = null
            runCurrent()
        }
        return snapshots.toList()
    }

    private fun TestScope.backgroundCollect(
        source: DemoTunnelStatsSource,
        session: MutableStateFlow<TunnelSession?>,
        snapshots: MutableList<TunnelStatsSnapshot>,
    ) {
        backgroundScope.launch {
            source.observe(session).collect { snapshots += it }
        }
    }

    /**
     * Steps the deterministic clock, advances virtual time, and then drains
     * tasks scheduled exactly on the new boundary, so a per-second sample
     * always lands deterministically with the clock already advanced.
     */
    private fun TestScope.tick(
        clock: FakeClock,
        millis: Long,
    ) {
        clock.advance(millis)
        advanceTimeBy(millis)
        runCurrent()
    }
}
