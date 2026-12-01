package com.materialvpn.core.tunnel.engine

import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.core.tunnel.demo.FakeClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Contract checks for the real-engine statistics source. */
@OptIn(ExperimentalCoroutinesApi::class)
class EngineStatsSourceTest {
    private val clock = FakeClock()
    private val sessionFlow = MutableStateFlow<TunnelSession?>(null)

    @Test
    fun idleWithoutSession() =
        runTest {
            val source =
                EngineStatsSource(
                    clock,
                    clientProvider = { null },
                    ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                )
            val snapshot =
                source
                    .observe(sessionFlow)
                    .take(1)
                    .toList()
                    .single()
            assertEquals(TunnelStatsStatus.IDLE, snapshot.status)
            assertNull(snapshot.sessionId)
            assertEquals(TunnelStatsSourceKind.ENGINE, snapshot.source)
        }

    @Test
    fun emitsZeroSampleThenCountersThenUnavailableThenIdle() =
        runTest {
            var reader: TrafficReader? = null
            val source =
                EngineStatsSource(
                    clock,
                    clientProvider = { reader },
                    intervalMillis = 1_000,
                    ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                )
            val job =
                launch {
                    source.observe(sessionFlow).take(5).toList(samples)
                }
            runCurrent()

            sessionFlow.value = session
            runCurrent()
            assertEquals(TunnelStatsStatus.AVAILABLE, samples[1].status)
            assertEquals(0L, samples[1].downloadedBytes)

            reader = TrafficReader { ClashApiClient.TrafficCounters(1_000, 2_000) }
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(TunnelStatsStatus.AVAILABLE, samples[2].status)
            assertEquals(1_000L, samples[2].downloadedBytes)
            assertEquals(2_000L, samples[2].uploadedBytes)

            reader = null
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(TunnelStatsStatus.UNAVAILABLE, samples[3].status)

            sessionFlow.value = null
            runCurrent()
            assertEquals(TunnelStatsStatus.IDLE, samples[4].status)
            assertNull(samples[4].sessionId)

            job.join()
        }

    @Test
    fun unavailableIsEmittedWhenTheReaderIsMissing() =
        runTest {
            val source =
                EngineStatsSource(
                    clock,
                    clientProvider = { null },
                    intervalMillis = 1_000,
                    ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                )
            val job =
                launch {
                    source.observe(sessionFlow).take(3).toList(samples)
                }
            runCurrent()
            sessionFlow.value = session
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()
            job.join()
            // The collector started before the session existed, so the first
            // sample is the idle one.
            assertEquals(TunnelStatsStatus.IDLE, samples[0].status)
            assertEquals(TunnelStatsStatus.AVAILABLE, samples[1].status)
            assertEquals(TunnelStatsStatus.UNAVAILABLE, samples[2].status)
        }

    private val samples = mutableListOf<TunnelStatsSnapshot>()

    private val session = TunnelSession(SESSION_ID, ProfileId("p"), 0L)

    private companion object {
        const val SESSION_ID = "session-1"
    }
}
