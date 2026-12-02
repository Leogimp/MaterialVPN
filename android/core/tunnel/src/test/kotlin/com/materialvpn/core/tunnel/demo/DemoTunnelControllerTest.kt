package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DemoTunnelControllerTest {
    private val profile = VlessProfile(name = "Demo Node")
    private val settings = AppSettings(mtu = 1400, tunStack = TunStack.SYSTEM)

    @Test
    fun normalStartWalksToConnectedAndStopClearsSession() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            var result: TunnelStartResult? = null
            launch { result = controller.start(profile, settings) }
            runCurrent()
            assertEquals(TunnelState.PREPARING, controller.state.value)
            assertNull(controller.session.value)
            tick(clock, 600)
            assertEquals(TunnelState.CONNECTING, controller.state.value)
            assertNull(controller.session.value)
            tick(clock, 400)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            assertEquals(TunnelStartResult.Started, result)

            val session = controller.session.value
            assertNotNull(session)
            assertEquals("session-1", session!!.sessionId)
            assertEquals(ProfileId("Demo Node"), session.profileId)
            assertEquals(1_000L, session.startedAtElapsedRealtime)

            launch { controller.stop() }
            runCurrent()
            assertEquals(TunnelState.STOPPING, controller.state.value)
            assertNotNull(controller.session.value)
            tick(clock, 150)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun startWhileActiveIsIdempotentAndKeepsSession() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            launch { controller.start(profile, settings) }
            runCurrent()
            assertEquals(TunnelState.PREPARING, controller.state.value)

            // Second tap while PREPARING must not invalidate the pending start.
            assertEquals(TunnelStartResult.Started, controller.start(profile, settings))
            tick(clock, 1_000)
            advanceUntilIdle()
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            val session = controller.session.value
            assertNotNull(session)

            // Second tap while CONNECTED must not create a second session.
            assertEquals(TunnelStartResult.Started, controller.start(profile, settings))
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            assertEquals(session, controller.session.value)
        }

    @Test
    fun stopDuringPreparingCancelsPendingStart() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            var result: TunnelStartResult? = null
            launch { result = controller.start(profile, settings) }
            runCurrent()
            assertEquals(TunnelState.PREPARING, controller.state.value)

            launch { controller.stop() }
            runCurrent()
            assertEquals(TunnelState.STOPPING, controller.state.value)
            tick(clock, 150)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)

            // The stale start must wake later and reject its own work.
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Failed(TunnelFailure.CANCELLED), result)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun stopDuringConnectingCancelsPendingStartAndAllowsRestart() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            var staleResult: TunnelStartResult? = null
            launch { staleResult = controller.start(profile, settings) }
            tick(clock, 700)
            assertEquals(TunnelState.CONNECTING, controller.state.value)
            assertNull(controller.session.value)

            launch { controller.stop() }
            tick(clock, 150)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Failed(TunnelFailure.CANCELLED), staleResult)

            var restarted: TunnelStartResult? = null
            launch { restarted = controller.start(profile, settings) }
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Started, restarted)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            assertEquals("session-1", controller.session.value!!.sessionId)
        }

    @Test
    fun duplicateStopDuringStoppingIsIdempotent() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            launch { controller.start(profile, settings) }
            runCurrent()
            launch { controller.stop() }
            runCurrent()
            assertEquals(TunnelState.STOPPING, controller.state.value)

            controller.stop()
            tick(clock, 150)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun stopAndResetAreNoOpsWhenIdle() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            launch { controller.stop() }
            advanceUntilIdle()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            controller.reset()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun rapidAlternatingTapsNeverLeakSessionOrState() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = counterIdGenerator())
            val results = mutableListOf<TunnelStartResult>()
            val connectedSessionIds = mutableListOf<String>()
            repeat(6) { index ->
                launch { results += controller.start(profile, settings) }
                runCurrent()
                if (index % 2 == 0) {
                    tick(clock, 200)
                    launch { controller.stop() }
                    tick(clock, 150)
                } else {
                    tick(clock, 1_000)
                    connectedSessionIds += controller.session.value!!.sessionId
                    launch { controller.stop() }
                    tick(clock, 150)
                }
                advanceUntilIdle()
                assertEquals(TunnelState.DISCONNECTED, controller.state.value)
                assertNull(controller.session.value)
            }
            assertTrue(
                results.all {
                    it == TunnelStartResult.Started ||
                        it == TunnelStartResult.Failed(TunnelFailure.CANCELLED)
                },
            )
            assertEquals(3, connectedSessionIds.size)
            assertEquals(connectedSessionIds.size, connectedSessionIds.distinct().size)
        }

    @Test
    fun callerCancellationDuringStartRestoresSafeState() =
        runTest {
            for (cancelAt in listOf(300L, 700L)) {
                val clock = FakeClock()
                val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
                val job = launch { controller.start(profile, settings) }
                runCurrent()
                tick(clock, cancelAt)
                job.cancel()
                advanceUntilIdle()
                assertEquals(TunnelState.DISCONNECTED, controller.state.value)
                assertNull(controller.session.value)

                // No stuck state: a fresh start still completes.
                var restarted: TunnelStartResult? = null
                launch { restarted = controller.start(profile, settings) }
                advanceUntilIdle()
                assertEquals(TunnelStartResult.Started, restarted)
                assertEquals(TunnelState.CONNECTED, controller.state.value)
            }
        }

    @Test
    fun startFromErrorFailsUntilReset() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            controller.failureHook = { TunnelFailure.ENGINE_FAILURE }
            var result: TunnelStartResult? = null
            launch { result = controller.start(profile, settings) }
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Failed(TunnelFailure.ENGINE_FAILURE), result)
            assertEquals(TunnelState.ERROR, controller.state.value)
            assertNull(controller.session.value)

            controller.failureHook = null
            assertEquals(
                TunnelStartResult.Failed(TunnelFailure.UNKNOWN),
                controller.start(profile, settings),
            )
            assertEquals(TunnelState.ERROR, controller.state.value)

            controller.reset()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            var recovered: TunnelStartResult? = null
            launch { recovered = controller.start(profile, settings) }
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Started, recovered)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
        }

    @Test
    fun startFromRevokedFailsUntilReset() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            controller.revocationHook = { }
            var result: TunnelStartResult? = null
            launch { result = controller.start(profile, settings) }
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Failed(TunnelFailure.UNKNOWN), result)
            assertEquals(TunnelState.REVOKED, controller.state.value)
            assertNull(controller.session.value)

            assertEquals(
                TunnelStartResult.Failed(TunnelFailure.UNKNOWN),
                controller.start(profile, settings),
            )
            assertEquals(TunnelState.REVOKED, controller.state.value)

            controller.reset()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            controller.revocationHook = null
            var recovered: TunnelStartResult? = null
            launch { recovered = controller.start(profile, settings) }
            advanceUntilIdle()
            assertEquals(TunnelStartResult.Started, recovered)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
        }

    @Test
    fun invalidSettingsAreRejectedWithoutStateChange() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = { "session-1" })
            assertEquals(
                TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS),
                controller.start(profile, AppSettings(mtu = 100)),
            )
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun sessionIdsChangePerConnection() =
        runTest {
            val clock = FakeClock()
            val controller = DemoTunnelController(clock, sessionIdGenerator = counterIdGenerator())
            controller.startConnected()
            assertEquals("session-1", controller.session.value!!.sessionId)
            controller.stopAndAwait()

            controller.startConnected()
            assertEquals("session-2", controller.session.value!!.sessionId)
            controller.stopAndAwait()
            assertNull(controller.session.value)
        }

    /**
     * Steps the deterministic clock, advances virtual time, and then drains
     * tasks scheduled exactly on the new boundary, so a delay ending at the
     * target always resumes deterministically with the clock already advanced.
     */
    private fun TestScope.tick(
        clock: FakeClock,
        millis: Long,
    ) {
        clock.advance(millis)
        advanceTimeBy(millis)
        runCurrent()
    }

    private fun counterIdGenerator(): () -> String {
        var next = 0
        return { "session-${++next}" }
    }

    private suspend fun DemoTunnelController.startConnected() {
        assertEquals(TunnelStartResult.Started, start(profile, settings))
        assertEquals(TunnelState.CONNECTED, state.value)
    }

    private suspend fun DemoTunnelController.stopAndAwait() {
        stop()
        assertEquals(TunnelState.DISCONNECTED, state.value)
    }
}
