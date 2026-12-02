package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlin.random.Random

/**
 * Simulated [TunnelStatsSource]. Observes the controller's session flow and
 * emits one sample per second while a session exists:
 *
 * - `IDLE` with a null session and zero counters whenever no session exists.
 * - An initial `AVAILABLE` zero sample as soon as a session appears.
 * - Cumulative, monotonic counters for that session from [DemoTrafficGenerator],
 *   with a fresh generator (and therefore zeroed counters) per session.
 * - `IDLE` again when the session clears.
 *
 * The demo always has data to offer, so it never emits `UNAVAILABLE`; that
 * status is reserved for a real engine source. Every sample is marked
 * [TunnelStatsSourceKind.SIMULATED]. Timer work stops as soon as the session
 * becomes null or the collector is cancelled.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DemoTunnelStatsSource(
    private val clock: ElapsedTimeClock,
    private val random: Random = Random.Default,
    private val intervalMillis: Long = SAMPLE_INTERVAL_MILLIS,
) : TunnelStatsSource {
    override fun observe(session: StateFlow<TunnelSession?>): Flow<TunnelStatsSnapshot> =
        session.transformLatest { current ->
            if (current == null) {
                emit(idle())
            } else {
                val generator = DemoTrafficGenerator(random, clock)
                emit(
                    TunnelStatsSnapshot(
                        sessionId = current.sessionId,
                        status = TunnelStatsStatus.AVAILABLE,
                        sampledAtElapsedRealtime = clock.elapsedRealtime(),
                        source = TunnelStatsSourceKind.SIMULATED,
                    ),
                )
                while (true) {
                    delay(intervalMillis)
                    val sample = generator.sample()
                    emit(
                        TunnelStatsSnapshot(
                            sessionId = current.sessionId,
                            status = TunnelStatsStatus.AVAILABLE,
                            downloadedBytes = sample.downloadedBytes,
                            uploadedBytes = sample.uploadedBytes,
                            sampledAtElapsedRealtime = clock.elapsedRealtime(),
                            source = TunnelStatsSourceKind.SIMULATED,
                        ),
                    )
                }
            }
        }

    private fun idle(): TunnelStatsSnapshot =
        TunnelStatsSnapshot(
            sessionId = null,
            status = TunnelStatsStatus.IDLE,
            source = TunnelStatsSourceKind.SIMULATED,
        )

    private companion object {
        const val SAMPLE_INTERVAL_MILLIS = 1_000L
    }
}
