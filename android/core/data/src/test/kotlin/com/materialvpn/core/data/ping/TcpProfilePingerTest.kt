@file:Suppress("ktlint:standard:max-line-length")

package com.materialvpn.core.data.ping

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.PingOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

class TcpProfilePingerTest {
    private var server: ServerSocket? = null

    @After
    fun tearDown() {
        runCatching { server?.close() }
    }

    @Test
    fun openLocalServerReportsSuccessWithLatency() =
        runBlocking {
            val listening = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
            server = listening
            val acceptor =
                thread(isDaemon = true) {
                    runCatching { listening.accept().close() }
                }

            val measurement = TcpProfilePinger().measure(vlessProfile("127.0.0.1", listening.localPort))

            acceptor.join(2_000)
            assertEquals(PingOutcome.SUCCESS, measurement.outcome)
            assertTrue("latency must be non-negative", (measurement.latencyMs ?: -1) >= 0)
        }

    @Test
    fun closedLocalPortReportsUnreachableWithNullLatency() =
        runBlocking {
            val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
            val closedPort = closed.localPort
            closed.close()

            val measurement = TcpProfilePinger().measure(vlessProfile("127.0.0.1", closedPort))

            assertEquals(PingOutcome.UNREACHABLE, measurement.outcome)
            assertNull(measurement.latencyMs)
        }

    @Test
    fun endpointThatNeverConnectsReportsTimeoutWithNullLatency() =
        runBlocking {
            val endpoint = blackHoleEndpoint() ?: return@runBlocking

            val measurement =
                TcpProfilePinger(
                    connectTimeoutMillis = 300,
                ).measure(vlessProfile(endpoint.first, endpoint.second))

            assertEquals(PingOutcome.TIMEOUT, measurement.outcome)
            assertNull(measurement.latencyMs)
        }

    @Test
    fun cancellationDuringConnectSurfacesAsCancellation() =
        runBlocking {
            val endpoint = blackHoleEndpoint() ?: return@runBlocking

            val deferred =
                async {
                    TcpProfilePinger(
                        connectTimeoutMillis = 5_000,
                    ).measure(vlessProfile(endpoint.first, endpoint.second))
                }
            yield()
            delay(100)
            deferred.cancel()
            try {
                val result = deferred.await()
                error("measure must not complete normally after cancellation: $result")
            } catch (expected: CancellationException) {
                // Cancellation propagates instead of a fabricated TIMEOUT/UNREACHABLE.
            }
        }

    @Test
    fun blankHostOrInvalidPortReportsUnreachableWithoutNetwork() =
        runBlocking {
            val measurement = TcpProfilePinger().measure(vlessProfile("", 0))

            assertEquals(PingOutcome.UNREACHABLE, measurement.outcome)
            assertNull(measurement.latencyMs)
        }

    @Test
    fun socketBinderRunsBeforeNonLoopbackConnect() =
        runBlocking {
            val localAddress = InetAddress.getLocalHost().hostAddress ?: return@runBlocking
            if (localAddress.startsWith("127.")) return@runBlocking
            val listening = ServerSocket(0, 1, InetAddress.getByName(localAddress))
            server = listening
            val acceptor =
                thread(isDaemon = true) {
                    runCatching { listening.accept().close() }
                }
            val boundPorts = mutableListOf<Int>()

            val measurement =
                TcpProfilePinger(
                    socketBinder = { socket -> boundPorts.add(socket.localPort) },
                ).measure(vlessProfile(localAddress, listening.localPort))

            acceptor.join(2_000)
            assertEquals(PingOutcome.SUCCESS, measurement.outcome)
            assertEquals("binder must see the socket before connect", 1, boundPorts.size)
        }

    @Test
    fun loopbackTargetsSkipTheBinder() =
        runBlocking {
            val listening = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
            server = listening
            val acceptor =
                thread(isDaemon = true) {
                    runCatching { listening.accept().close() }
                }
            var bound = false

            val measurement =
                TcpProfilePinger(
                    socketBinder = { bound = true },
                ).measure(vlessProfile("127.0.0.1", listening.localPort))

            acceptor.join(2_000)
            assertEquals(PingOutcome.SUCCESS, measurement.outcome)
            assertTrue("loopback probe must not be pinned to a network", !bound)
        }

    /**
     * Returns a documentation-only endpoint that behaves as a connect black
     * hole in this environment, or null when the route is refused or
     * unexpectedly reachable and timeout behavior cannot be observed locally.
     */
    private fun blackHoleEndpoint(): Pair<String, Int>? =
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(BLACK_HOLE_HOST, BLACK_HOLE_PORT), PROBE_TIMEOUT_MILLIS)
            }
            null
        } catch (timeout: SocketTimeoutException) {
            BLACK_HOLE_HOST to BLACK_HOLE_PORT
        } catch (refused: ConnectException) {
            null
        }

    private fun vlessProfile(
        host: String,
        port: Int,
    ): VlessProfile =
        VlessProfile(
            host = host,
            port = port,
        )

    private companion object {
        const val BLACK_HOLE_HOST = "203.0.113.1"
        const val BLACK_HOLE_PORT = 443
        const val PROBE_TIMEOUT_MILLIS = 250
    }
}
