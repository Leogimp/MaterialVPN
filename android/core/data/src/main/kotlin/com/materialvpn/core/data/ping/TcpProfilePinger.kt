package com.materialvpn.core.data.ping

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.PingMeasurement
import com.materialvpn.core.domain.repository.PingOutcome
import com.materialvpn.core.domain.repository.ProfilePinger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * TCP handshake pinger.
 *
 * - Connects with a two-second timeout on [Dispatchers.IO]; no socket or DNS
 *   work ever runs on the caller's thread.
 * - Sends no application data; the socket is closed right after the
 *   handshake. A successful handshake proves reachability only, never that
 *   the proxy works.
 * - TIMEOUT on connect timeout, UNREACHABLE on connection failure, and
 *   cancellation propagates when the coroutine is cancelled while blocked
 *   (the caller decides how to record it, e.g. CANCELLED in the use case).
 */
class TcpProfilePinger(
    private val connectTimeoutMillis: Int = CONNECT_TIMEOUT_MILLIS,
) : ProfilePinger {
    override suspend fun measure(profile: VlessProfile): PingMeasurement {
        val host = profile.host
        val port = profile.port
        if (host.isBlank() || port !in MIN_PORT..MAX_PORT) {
            return PingMeasurement(latencyMs = null, outcome = PingOutcome.UNREACHABLE)
        }
        return withContext(Dispatchers.IO) {
            val startedAtNanos = System.nanoTime()
            try {
                runInterruptible {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(host, port), connectTimeoutMillis)
                    }
                }
                PingMeasurement(
                    latencyMs = elapsedMs(startedAtNanos),
                    outcome = PingOutcome.SUCCESS,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                // A cancellation interrupting the blocked connect surfaces as an
                // IOException; convert it back into coroutine cancellation.
                currentCoroutineContext().ensureActive()
                PingMeasurement(
                    latencyMs = null,
                    outcome =
                        when (failure) {
                            is SocketTimeoutException -> PingOutcome.TIMEOUT
                            else -> PingOutcome.UNREACHABLE
                        },
                )
            }
        }
    }

    private fun elapsedMs(startedAtNanos: Long): Int =
        TimeUnit.NANOSECONDS
            .toMillis(System.nanoTime() - startedAtNanos)
            .toInt()
            .coerceAtLeast(0)

    companion object {
        const val CONNECT_TIMEOUT_MILLIS = 2_000
        private const val MIN_PORT = 1
        private const val MAX_PORT = 65_535
    }
}
