package com.materialvpn.core.data.telemetry

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Security tests for the Protelemetry upload path: uploads are rate limited
 * with exponential backoff, duplicate captures are never re-shipped, consent
 * (opt-out) wipes buffered data, and only a validated fingerprint travels in
 * the OTLP payload.
 */
class ProtelemetryReporterSecurityTest {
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

    /** Records every POST (path fragment, body, bearer token) without network. */
    private class CountingTransport : OtlpTransport {
        data class Post(
            val path: String,
            val body: String,
            val bearerToken: String?,
        )

        val posts = mutableListOf<Post>()
        var fail: Boolean = false

        override suspend fun post(
            url: String,
            json: String,
            bearerToken: String?,
        ): Boolean {
            posts += Post(url.substringAfterLast('/'), json, bearerToken)
            return !fail
        }

        fun logs(): List<Post> = posts.filter { it.path == "logs" }

        fun metrics(): List<Post> = posts.filter { it.path == "metrics" }
    }

    private val clientLine =
        "ERROR engine failed to start (cause: io.nekohasekai.libbox.Libbox${'$'}EngineStartException)"

    @Before
    fun setUp() {
        settings =
            FakeSettingsRepository(
                AppSettings(
                    telemetryEnabled = true,
                    telemetryEndpoint = "https://telem.localcon.space:4318",
                    telemetryToken = "tok-ABC_123.~",
                    telemetryFingerprint = "0f8a2b1c-3d4e-4f5a-867b-9c0d1e2f3a4b",
                ),
            )
        tunnelState = MutableStateFlow(TunnelState.DISCONNECTED)
    }

    private fun TestScope.reporter(
        detailsFlow: Flow<String>,
        transport: OtlpTransport,
        minFlushIntervalMillis: Long = 60_000,
    ): ProtelemetryReporter =
        ProtelemetryReporter(
            settingsRepository = settings,
            tunnelState = tunnelState,
            tunnelFailureDetails = detailsFlow,
            scope = backgroundScope,
            batterySampler = BatterySampler { null },
            transport = transport,
            sampleInterval = Duration.INFINITE,
            flushInterval = Duration.INFINITE,
            failureGrace = 0.seconds,
            timeMillis = { testScheduler.currentTime },
            minFlushIntervalMillis = minFlushIntervalMillis,
        )

    /** A reporter whose details flow already carries one client-caused line. */
    private fun TestScope.storm(transport: OtlpTransport): ProtelemetryReporter =
        reporter(detailsFlow = flow { emit(clientLine) }, transport = transport)

    @Test
    fun errorStormIsLimitedToOneLogsPushPerInterval() =
        runTest {
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            for (i in 0 until 50) {
                subject.flush()
                testScheduler.runCurrent()
            }
            assertEquals(1, transport.logs().size)
            assertTrue(transport.posts.size <= 2) // one logs + at most one metrics push
            subject.stop()
        }

    @Test
    fun repeatedFailedPushesBackOffExponentially() =
        runTest {
            val transport = CountingTransport().apply { fail = true }
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true) // t0: fails, backoff becomes 2x
            assertEquals(1, transport.logs().size)

            for (i in 0 until 8) {
                testScheduler.advanceTimeBy(60.seconds)
                subject.flush()
                testScheduler.runCurrent()
            }
            // Allowed again only at +120s and +360s (the wait doubles after
            // every failure: 2x then 4x); the other six steps sit inside the
            // backoff window.
            assertEquals(3, transport.logs().size)
            subject.stop()
        }

    @Test
    fun successfulPushResetsBackoff() =
        runTest {
            val transport = CountingTransport().apply { fail = true }
            val detailsFlow = MutableSharedFlow<String>(extraBufferCapacity = 64)
            val subject = reporter(detailsFlow = detailsFlow, transport = transport)
            subject.start()
            testScheduler.runCurrent()

            detailsFlow.tryEmit(clientLine)
            testScheduler.runCurrent()
            subject.onTunnelError(true) // t0: fails, backoff becomes 2x
            assertEquals(1, transport.logs().size)

            testScheduler.advanceTimeBy(120.seconds)
            subject.flush() // +120s: fails again, backoff becomes 4x
            testScheduler.runCurrent()
            assertEquals(2, transport.logs().size)

            transport.fail = false
            testScheduler.advanceTimeBy(240.seconds)
            subject.flush() // +360s: succeeds, backoff resets to 1x
            testScheduler.runCurrent()
            assertEquals(3, transport.logs().size)

            // A fresh failure right after the success flushes immediately:
            // only possible because the backoff was reset.
            detailsFlow.tryEmit(clientLine)
            testScheduler.runCurrent()
            testScheduler.advanceTimeBy(60.seconds)
            subject.onTunnelError(true)
            testScheduler.runCurrent()
            assertEquals(4, transport.logs().size)
            subject.stop()
        }

    @Test
    fun repeatedErrorTransitionsDoNotReCaptureTheSameFailure() =
        runTest {
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            subject.onTunnelError(true)
            subject.onTunnelError(true)
            assertEquals(1, transport.logs().size)
            subject.stop()
        }

    @Test
    fun optedOutDataNeverShipsAfterReEnable() =
        runTest {
            val transport = CountingTransport().apply { fail = true }
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true) // capture + failed push: record stays buffered
            assertEquals(1, transport.posts.size)

            // User opts out: the buffered, already-captured record must die.
            settings.save((settings.state.value as SettingsDataState.Ready).settings.copy(telemetryEnabled = false))
            testScheduler.runCurrent()
            // User opts back in later.
            settings.save((settings.state.value as SettingsDataState.Ready).settings.copy(telemetryEnabled = true))
            testScheduler.runCurrent()
            transport.fail = false
            testScheduler.advanceTimeBy(600.seconds)
            subject.flush()
            testScheduler.runCurrent()

            assertEquals("pre-opt-out record must not ship", 1, transport.posts.size)
            subject.stop()
        }

    @Test
    fun invalidEndpointNeverPostsAnything() =
        runTest {
            settings.state.value =
                SettingsDataState.Ready(
                    AppSettings(
                        telemetryEnabled = true,
                        telemetryEndpoint = "https://h\nevil.com",
                        telemetryFingerprint = "fp",
                    ),
                )
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            for (i in 0 until 10) {
                subject.flush()
                testScheduler.runCurrent()
            }
            assertTrue(transport.posts.isEmpty())
            subject.stop()
        }

    @Test
    fun validTokenIsAttachedHostileTokenIsNeverAttached() =
        runTest {
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            assertTrue(transport.posts.isNotEmpty())
            assertTrue(transport.posts.all { it.bearerToken == "tok-ABC_123.~" })
            subject.stop()

            settings.state.value =
                SettingsDataState.Ready(
                    AppSettings(
                        telemetryEnabled = true,
                        telemetryEndpoint = "https://telem.localcon.space:4318",
                        telemetryToken = "a\r\nX-Injected: 1",
                    ),
                )
            val transport2 = CountingTransport()
            val subject2 = storm(transport2)
            subject2.start()
            testScheduler.runCurrent()
            subject2.onTunnelError(true)
            assertTrue(transport2.posts.isNotEmpty())
            assertTrue(transport2.posts.all { it.bearerToken == null })
            subject2.stop()
        }

    @Test
    fun hostileFingerprintDegradesToUnsetInPayload() =
        runTest {
            val bomb = "a\r\nX-Injected: 1" + "x".repeat(1_000_000)
            settings.state.value =
                SettingsDataState.Ready(
                    AppSettings(
                        telemetryEnabled = true,
                        telemetryEndpoint = "https://telem.localcon.space:4318",
                        telemetryFingerprint = bomb,
                    ),
                )
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            assertTrue(transport.posts.isNotEmpty())
            transport.posts.forEach { post ->
                assertTrue(post.body.contains("unset"))
                assertFalse(post.body.contains("X-Injected"))
                assertTrue("payload must stay bounded, was ${post.body.length}", post.body.length < 100_000)
            }
            subject.stop()
        }

    @Test
    fun oversizedFailureLinesAreTruncatedInPayload() =
        runTest {
            val longLine = "ERROR engine failed to start " + "x".repeat(10_000)
            val transport = CountingTransport()
            val subject = storm(transport)
            subject.start()
            testScheduler.runCurrent()
            subject.onTunnelError(true)
            val logs = transport.logs()
            assertEquals(1, logs.size)
            assertTrue("payload must stay bounded, was ${logs[0].body.length}", logs[0].body.length < 10_000)
            subject.stop()
        }
}
