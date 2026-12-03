package com.materialvpn.core.data.telemetry

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies the reporter end to end over a real HTTP transport: only
 * client-caused redacted failure lines reach `/v1/logs`, battery readings
 * reach `/v1/metrics`, disabled telemetry sends nothing, and failed pushes
 * stay buffered.
 */
class ProtelemetryReporterTest {
    private lateinit var server: MockWebServer
    private lateinit var settings: FakeSettingsRepository
    private lateinit var tunnelState: MutableStateFlow<TunnelState>

    private class FakeSettingsRepository(
        initial: AppSettings,
    ) : SettingsRepository {
        override val state = MutableStateFlow<SettingsDataState>(SettingsDataState.Ready(initial))
        val saves = mutableListOf<AppSettings>()

        override suspend fun save(settings: AppSettings): SettingsSaveResult {
            saves += settings
            state.value = SettingsDataState.Ready(settings)
            return SettingsSaveResult.Saved
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        settings =
            FakeSettingsRepository(
                AppSettings(
                    telemetryEnabled = true,
                    telemetryEndpoint = server.url("/otel").toString().trimEnd('/'),
                    telemetryToken = "test-token",
                    telemetryFingerprint = "fp-test-123",
                ),
            )
        tunnelState = MutableStateFlow(TunnelState.DISCONNECTED)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun TestScope.reporter(
        details: List<String> = emptyList(),
        sample: BatteryReading? = null,
        sampleInterval: Duration = Duration.INFINITE,
        transport: OtlpTransport = OtlpHttpTransport(),
        minFlushIntervalMillis: Long = 1_000,
    ): ProtelemetryReporter =
        ProtelemetryReporter(
            settingsRepository = settings,
            tunnelState = tunnelState,
            tunnelFailureDetails = if (details.isNotEmpty()) flow { details.forEach { emit(it) } } else flowOf(),
            scope = backgroundScope,
            batterySampler = BatterySampler { sample },
            transport = transport,
            // Deterministic: sampling/pushing only happens when the test
            // advances virtual time or calls flush() explicitly.
            sampleInterval = sampleInterval,
            flushInterval = Duration.INFINITE,
            failureGrace = 0.seconds,
            timeMillis = { testScheduler.currentTime },
            minFlushIntervalMillis = minFlushIntervalMillis,
        )

    @Test
    fun failureCaptureSendsOnlyClientCausedRedactedLines() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(200))
            val engineException = "Libbox${'$'}EngineStartException"
            val subject =
                reporter(
                    details =
                        listOf(
                            "ERROR engine failed to start (cause: io.nekohasekai.libbox.$engineException)",
                            "ERROR outbound: dial tcp vpn.example.com:443: i/o timeout",
                        ),
                )
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)

            val logs = server.takeRequest()
            assertEquals("/otel/v1/logs", logs.path)
            val body = logs.body.readUtf8()
            assertTrue(body.contains("engine failed to start"))
            assertTrue(body.contains("EngineStartException"))
            // The remote-caused dial line and the server host must not travel.
            assertFalse(body.contains("dial tcp"))
            assertFalse(body.contains("vpn.example.com"))
            subject.stop()
        }

    @Test
    fun emptyFailureSnapshotSendsNothing() =
        runTest {
            val subject = reporter(transport = OtlpTransport { _, _, _ -> true })
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            assertTrue(server.requestCount == 0)
            subject.stop()
        }

    @Test
    fun disabledTelemetrySendsNothing() =
        runTest {
            settings.save(AppSettings(telemetryEnabled = false))
            val subject =
                reporter(
                    details = listOf("ERROR engine failed to start"),
                    transport = OtlpTransport { _, _, _ -> true },
                )
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            assertTrue(server.requestCount == 0)
            subject.stop()
        }

    @Test
    fun batterySamplesReachMetricsEndpoint() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(200))
            val subject =
                reporter(
                    sample = BatteryReading(levelPercent = 87, acOnline = true),
                    sampleInterval = 1.seconds,
                )
            subject.start()
            testScheduler.runCurrent()
            // One virtual sample interval: the battery loop records one reading.
            testScheduler.advanceTimeBy(1.seconds)
            testScheduler.runCurrent()
            subject.flush()

            val metrics = server.takeRequest()
            assertEquals("/otel/v1/metrics", metrics.path)
            val body = metrics.body.readUtf8()
            assertTrue(body.contains("device.battery.level"))
            assertTrue(body.contains("\"asInt\":\"87\""))
            assertTrue(body.contains("\"stringValue\":\"ac\""))
            subject.stop()
        }

    @Test
    fun failedPushStaysBuffered() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(500))
            val subject = reporter(details = listOf("ERROR engine failed to start"))
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            assertEquals(1, server.requestCount)

            // Outlast the post-failure backoff window (2x the 1s test interval).
            server.enqueue(MockResponse().setResponseCode(200))
            testScheduler.advanceTimeBy(2_001)
            subject.flush()
            val retry = server.takeRequest()
            assertEquals("/otel/v1/logs", retry.path)
            assertTrue(retry.body.readUtf8().contains("engine failed to start"))
            subject.stop()
        }

    @Test
    fun endpointNormalizationKeepsSubPathsAndRejectsBadSchemes() {
        assertEquals("http://h:4318/otel", normalizeOtlpEndpoint("http://h:4318/otel/"))
        assertEquals("HTTPS://h/otel", normalizeOtlpEndpoint("HTTPS://h/otel"))
        assertEquals("https://otel.example.dev", normalizeOtlpEndpoint(" https://otel.example.dev "))
        assertNull(normalizeOtlpEndpoint("ftp://h"))
        assertNull(normalizeOtlpEndpoint(null))
        assertNull(normalizeOtlpEndpoint(""))
        assertNull(normalizeOtlpEndpoint("https://user@h"))
        assertNull(normalizeOtlpEndpoint("https://h?q=1"))
        assertNull(normalizeOtlpEndpoint("not a url"))
    }
}
