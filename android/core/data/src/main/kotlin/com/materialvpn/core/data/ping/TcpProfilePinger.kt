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
 * Binds a socket to a concrete network before it connects. Production wires
 * the Android implementation that pins the probe to the underlying physical
 * network; tests pass a no-op.
 */
fun interface SocketBinder {
    fun bind(socket: Socket)
}

/**
 * TCP handshake pinger.
 *
 * - Connects with a two-second timeout on [Dispatchers.IO]; no socket or DNS
 *   work ever runs on the caller's thread.
 * - Sends no application data; the socket is closed right after the
 *   handshake. A successful handshake proves reachability only, never that
 *   the proxy works.
 * - [socketBinder] runs before connect; while the tunnel is up an unbound
 *   socket would be answered locally by the tun proxy stack, reporting a
 *   fake sub-millisecond latency for unreachable servers.
 * - TIMEOUT on connect timeout, UNREACHABLE on connection failure, and
 *   cancellation propagates when the coroutine is cancelled while blocked
 *   (the caller decides how to record it, e.g. CANCELLED in the use case).
 */
class TcpProfilePinger(
    private val connectTimeoutMillis: Int = CONNECT_TIMEOUT_MILLIS,
    private val socketBinder: SocketBinder = SocketBinder { },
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
                        // Loopback never enters the tun interface; binding it
                        // to the underlying network would only break the
                        // probe (and the host string can be checked without
                        // a DNS round trip).
                        if (!host.isLoopbackHost()) {
                            socketBinder.bind(socket)
                        }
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

/** True for the IPv4/IPv6 loopback literal forms. */
    private fun String.isLoopbackHost(): Boolean = this == "::1" || this == "[::1]" || startsWith("127.")

    companion object {
        const val CONNECT_TIMEOUT_MILLIS = 2_000
        private const val MIN_PORT = 1
        private const val MAX_PORT = 65_535
    }
}
