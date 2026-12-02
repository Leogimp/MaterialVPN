package com.materialvpn.core.tunnel.engine

import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Real-engine [TunnelStatsSource] ported from the Windows monitor loop: while a
 * session exists it polls the sing-box Clash API once per second and emits the
 * cumulative `downloadTotal` / `uploadTotal` counters with
 * [TunnelStatsSourceKind.ENGINE]. Speeds are derived downstream by
 * `StatsCalculator`, exactly like the Windows delta math.
 *
 * Unlike the demo source this one can emit `UNAVAILABLE` (probe failing,
 * engine restarting) so the UI can show "no data" instead of fake zeros.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EngineStatsSource(
    private val clock: ElapsedTimeClock,
    private val clientProvider: () -> TrafficReader?,
    private val intervalMillis: Long = SAMPLE_INTERVAL_MILLIS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TunnelStatsSource {
    override fun observe(session: StateFlow<TunnelSession?>): Flow<TunnelStatsSnapshot> =
        session.transformLatest { current ->
            if (current == null) {
                emit(idle())
                return@transformLatest
            }
            emit(
                TunnelStatsSnapshot(
                    sessionId = current.sessionId,
                    status = TunnelStatsStatus.AVAILABLE,
                    sampledAtElapsedRealtime = clock.elapsedRealtime(),
                    source = TunnelStatsSourceKind.ENGINE,
                ),
            )
            while (true) {
                delay(intervalMillis)
                val client =
                    clientProvider() ?: run {
                        emit(unavailable(current.sessionId))
                        continue
                    }
                // Collectors include main-thread view models, so the blocking
                // HTTP read must always run off the main dispatcher. A failed
                // or slow poll means missing data, which is distinct from zero
                // traffic.
                val counters =
                    try {
                        withContext(ioDispatcher) { client.traffic() }
                    } catch (_: IOException) {
                        emit(unavailable(current.sessionId))
                        continue
                    } catch (_: SecurityException) {
                        emit(unavailable(current.sessionId))
                        continue
                    }
                emit(
                    TunnelStatsSnapshot(
                        sessionId = current.sessionId,
                        status = TunnelStatsStatus.AVAILABLE,
                        downloadedBytes = counters.downloadedBytes,
                        uploadedBytes = counters.uploadedBytes,
                        sampledAtElapsedRealtime = clock.elapsedRealtime(),
                        source = TunnelStatsSourceKind.ENGINE,
                    ),
                )
            }
        }

    private fun idle(): TunnelStatsSnapshot =
        TunnelStatsSnapshot(
            sessionId = null,
            status = TunnelStatsStatus.IDLE,
            source = TunnelStatsSourceKind.ENGINE,
        )

    private fun unavailable(sessionId: String): TunnelStatsSnapshot =
        TunnelStatsSnapshot(
            sessionId = sessionId,
            status = TunnelStatsStatus.UNAVAILABLE,
            sampledAtElapsedRealtime = clock.elapsedRealtime(),
            source = TunnelStatsSourceKind.ENGINE,
        )

    private companion object {
        const val SAMPLE_INTERVAL_MILLIS = 1_000L
    }
}
