package com.materialvpn.core.data.telemetry

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * On-device end-to-end for the Protelemetry export path: the reporter POSTs
 * real OTLP/HTTP JSON over the loopback network of the running device to a
 * local server socket, and the server observes the filtered, redacted body.
 */
class ProtelemetryReporterInstrumentedTest {
    private lateinit var server: ServerSocket
    private val captured = StringBuilder()
    private val requestDone = CountDownLatch(1)
    private var serverThread: Thread? = null

    private class FakeSettingsRepository(
        initial: AppSettings,
    ) : SettingsRepository {
        override val state = MutableStateFlow<SettingsDataState>(SettingsDataState.Ready(initial))

        override suspend fun save(settings: AppSettings): SettingsSaveResult {
            state.value = SettingsDataState.Ready(settings)
            return SettingsSaveResult.Saved
        }
    }

    @Before
    fun setUp() {
        server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        serverThread =
            Thread {
                // Never let a server-side exception crash the instrumentation
                // process; failures surface as await-timeout assertion errors.
                runCatching {
                    while (server.isClosed.not()) {
                        val socket = server.accept() ?: break
                        serve(socket)
                        if (requestDone.count == 0L) break
                    }
                }
            }
        serverThread?.start()
    }

    private fun serve(socket: java.net.Socket) {
        socket.use { s ->
            BufferedReader(InputStreamReader(s.getInputStream())).use { reader ->
                val request = StringBuilder()
                var line: String?
                var bodyLength = 0
                while (reader.readLine().also { line = it } != null) {
                    request.appendLine(line)
                    if (line!!.startsWith("Content-Length:")) {
                        bodyLength = line!!.substringAfter("Content-Length:").trim().toInt()
                    }
                    if (line!!.isEmpty()) break
                }
                if (bodyLength > 0) {
                    val body = CharArray(bodyLength)
                    var read = 0
                    while (read < bodyLength) {
                        val n = reader.read(body, read, bodyLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    request.append(body, 0, read)
                }
                synchronized(captured) { captured.append(request) }
                s.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray())
                    flush()
                }
            }
        }
        requestDone.countDown()
    }

    @After
    fun tearDown() {
        server.close()
        serverThread?.join(5_000)
    }

    @Test
    fun reporterPostsFilteredOtlpLogsOverDeviceLoopback() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val settings =
                FakeSettingsRepository(
                    AppSettings(
                        telemetryEnabled = true,
                        telemetryEndpoint = "http://127.0.0.1:${server.localPort}",
                    ),
                )
            val reporter =
                ProtelemetryReporter(
                    settingsRepository = settings,
                    tunnelState = MutableStateFlow(TunnelState.DISCONNECTED),
                    tunnelFailureDetails =
                        flow {
                            emit(
                                "ERROR engine failed to start (cause: com.materialvpn.core.tunnel.engine.LibboxEngine${'$'}EngineStartException)",
                            )
                            emit("ERROR outbound: dial tcp vpn.example.com:443: i/o timeout")
                        },
                    scope = scope,
                    batterySampler = BatterySampler { null },
                    transport = OtlpHttpTransport(),
                    failureGrace = 0.seconds,
                )
            reporter.start()
            Thread.sleep(500) // let the settings/details collectors observe state
            reporter.onTunnelError(true)

            assertTrue("no request arrived on the device loopback", requestDone.await(15, TimeUnit.SECONDS))
            scope.cancel()
            val request = synchronized(captured) { captured.toString() }

            assertTrue(request.startsWith("POST /v1/logs"))
            assertTrue(request.contains("engine failed to start"))
            assertTrue(request.contains("EngineStartException"))
            // The remote-caused dial line and server host must never travel.
            assertFalse(request.contains("dial tcp"))
            assertFalse(request.contains("vpn.example.com"))
            // OTLP JSON shape sanity.
            assertTrue(request.contains("resourceLogs"))
            assertTrue(request.contains("\"severityNumber\":17"))
        }

    @Test
    fun disabledTelemetryPostsNothingOverLoopback() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val settings =
                FakeSettingsRepository(
                    AppSettings(telemetryEnabled = false, telemetryEndpoint = "http://127.0.0.1:${server.localPort}"),
                )
            val reporter =
                ProtelemetryReporter(
                    settingsRepository = settings,
                    tunnelState = MutableStateFlow(TunnelState.DISCONNECTED),
                    tunnelFailureDetails = flow { emit("ERROR engine failed to start") },
                    scope = scope,
                    transport = OtlpHttpTransport(),
                    failureGrace = 0.seconds,
                )
            reporter.start()
            Thread.sleep(500)
            reporter.onTunnelError(true)
            Thread.sleep(500)
            assertEquals(1, requestDone.count)
            synchronized(captured) { assertEquals("", captured.toString()) }
            scope.cancel()
        }
}
