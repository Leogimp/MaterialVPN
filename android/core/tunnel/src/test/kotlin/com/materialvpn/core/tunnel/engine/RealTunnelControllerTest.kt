package com.materialvpn.core.tunnel.engine

import android.content.Intent
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.tunnel.demo.FakeClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** State-machine discipline of the real controller, without Android framework. */
@OptIn(ExperimentalCoroutinesApi::class)
class RealTunnelControllerTest {
    private val launchedActions = mutableListOf<String>()
    private var consentIntent: Intent? = null
    private val controllerScopes = mutableListOf<CoroutineScope>()

    /**
     * The service-event collector runs eagerly on an unconfined test
     * dispatcher, so published events are applied synchronously. Production
     * injects a real background scope instead.
     */
    private fun createController(
        hasEngine: Boolean = true,
        startupTimeoutMillis: Long = 75_000,
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(),
    ): RealTunnelController {
        val scope = CoroutineScope(dispatcher)
        controllerScopes += scope
        return RealTunnelController(
            clock = FakeClock(),
            scope = scope,
            sessionIdGenerator = { SESSION_ID },
            permissionGate = { consentIntent },
            serviceLauncher = { action -> launchedActions.add(action) },
            hasEngine = hasEngine,
            stopTimeoutMillis = 100,
            startupTimeoutMillis = startupTimeoutMillis,
        )
    }

    @After
    fun cancelControllers() {
        controllerScopes.forEach(CoroutineScope::cancel)
        controllerScopes.clear()
    }

    @Before
    fun resetCoordinator() {
        TunnelServiceCoordinator.pendingRequest = null
        TunnelServiceCoordinator.clearRequest()
        TunnelServiceCoordinator.clearClashClient()
        TunnelServiceCoordinator.clearEvents()
    }

    @Test
    fun startWithInvalidSettingsFailsWithoutTouchingTheTunnel() =
        runTest {
            val controller = createController()
            val result = controller.start(profile(), AppSettings(mtu = 0))
            assertTrue(result is TunnelStartResult.Failed)
            assertEquals(TunnelFailure.INVALID_SETTINGS, (result as TunnelStartResult.Failed).error)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertTrue(launchedActions.isEmpty())
        }

    @Test
    fun startWithoutTheEngineFailsWithEngineFailureAndErrorState() =
        runTest {
            val controller = createController(hasEngine = false)
            val result = controller.start(profile(), AppSettings())
            assertTrue(result is TunnelStartResult.Failed)
            assertEquals(TunnelFailure.ENGINE_FAILURE, (result as TunnelStartResult.Failed).error)
            assertEquals(TunnelState.ERROR, controller.state.value)
            assertTrue(launchedActions.isEmpty())
            controller.reset()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
        }

    @Test
    fun startLaunchesTheServiceAndParksTheRequest() =
        runTest {
            val controller = createController()
            val result = controller.start(profile(), AppSettings(mtu = 1280, tunStack = TunStack.GVISOR))
            assertEquals(TunnelStartResult.Started, result)
            assertEquals(TunnelState.PREPARING, controller.state.value)
            assertEquals(listOf(TunnelVpnService.ACTION_CONNECT), launchedActions)
            val request = TunnelServiceCoordinator.pendingRequest
            assertNotNull(request)
            assertEquals(1280, request?.settings?.mtu)
            assertEquals(TunStack.GVISOR, request?.settings?.tunStack)
            assertEquals(64, request?.clashApiSecret?.length)
        }

    @Test
    fun startupTimeoutEndsPreparationAndRequestsDisconnect() =
        runTest {
            val controller =
                createController(
                    startupTimeoutMillis = 100,
                    dispatcher = UnconfinedTestDispatcher(testScheduler),
                )

            controller.start(profile(), AppSettings())
            assertEquals(TunnelState.PREPARING, controller.state.value)

            advanceTimeBy(101)
            runCurrent()

            assertEquals(TunnelState.ERROR, controller.state.value)
            assertNull(TunnelServiceCoordinator.pendingRequest)
            assertTrue(launchedActions.contains(TunnelVpnService.ACTION_DISCONNECT))
        }

    @Test
    fun serviceStoppedDuringStartupEndsPreparationWithError() =
        runTest {
            val controller = createController()

            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)

            assertEquals(TunnelState.ERROR, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun identicalFailureOnRetryIsNotSuppressed() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("engine failed to start"))
            assertEquals(TunnelState.ERROR, controller.state.value)

            controller.reset()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("engine failed to start"))

            assertEquals(TunnelState.ERROR, controller.state.value)
        }

    @Test
    fun serviceConnectedEventPublishesTheSessionAndConnectedState() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            val session = controller.session.value
            assertNotNull(session)
            assertEquals(SESSION_ID, session?.sessionId)
        }

    @Test
    fun startWhileConsentIsRequiredRevertsToDisconnectedAndStoresTheIntent() =
        runTest {
            consentIntent = Intent()
            val controller = createController()
            val result = controller.start(profile(), AppSettings())
            assertEquals(TunnelStartResult.NeedsVpnConsent, result)
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
            assertNotNull(controller.consumeConsentIntent())
            assertNull(controller.consumeConsentIntent())
            assertTrue(launchedActions.isEmpty())
        }

    @Test
    fun stopAfterAConnectedSessionClearsTheSession() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            launch {
                controller.stop()
            }
            // The stop blocks until the service confirms; the eager event
            // collector applies Stopped as soon as it is published.
            runCurrent()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
            advanceUntilIdle()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
            assertTrue(launchedActions.contains(TunnelVpnService.ACTION_DISCONNECT))
        }

    @Test
    fun stopWithoutASessionIsANoOp() =
        runTest {
            val controller = createController()
            controller.stop()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertTrue(launchedActions.isEmpty())
        }

    @Test
    fun startIsIdempotentWhileTheTunnelIsActive() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            val result = controller.start(profile(), AppSettings())
            assertEquals(TunnelStartResult.Started, result)
            assertEquals(listOf(TunnelVpnService.ACTION_CONNECT), launchedActions)
        }

    @Test
    fun startFromErrorFailsUntilReset() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("test"))
            assertEquals(TunnelState.ERROR, controller.state.value)
            assertTrue(controller.start(profile(), AppSettings()) is TunnelStartResult.Failed)
            controller.reset()
            val result = controller.start(profile(), AppSettings())
            assertEquals(TunnelStartResult.Started, result)
        }

    @Test
    fun serviceFailedEventMapsToErrorBeforeConnectedAndReconnectingAfter() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("test"))
            advanceUntilIdle()
            assertEquals(TunnelState.ERROR, controller.state.value)

            // From ERROR the machine requires a reset; then exercise the
            // connected -> connection-lost path.
            controller.reset()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("test"))
            advanceUntilIdle()
            assertEquals(TunnelState.RECONNECTING, controller.state.value)
        }

    @Test
    fun serviceRevokedEventMapsToRevokedState() =
        runTest {
            val controller = createController()
            controller.start(profile(), AppSettings())
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Revoked)
            advanceUntilIdle()
            assertEquals(TunnelState.REVOKED, controller.state.value)
            assertNull(controller.session.value)
            controller.reset()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
        }

    @Test
    fun externallyInitiatedSessionIsAdopted() =
        runTest {
            parkRequest()
            val controller = createController()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            val session = controller.session.value
            assertNotNull(session)
            assertEquals(SESSION_ID, session?.sessionId)
            assertEquals(ProfileId(PROFILE_NAME), session?.profileId)
        }

    @Test
    fun connectedEventWithoutARetainedRequestIsIgnoredWhileIdle() =
        runTest {
            val controller = createController()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun externalStopWhileConnectedIsAdoptedIntoDisconnected() =
        runTest {
            // The notification's Disconnect action stops the service directly:
            // no controller.stop() ran, so the controller is still CONNECTED
            // when the Stopped event lands. The UI must follow.
            parkRequest()
            val controller = createController()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            assertEquals(TunnelState.CONNECTED, controller.state.value)

            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
            advanceUntilIdle()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
        }

    @Test
    fun adoptedSessionStopsThroughTheNormalPath() =
        runTest {
            parkRequest()
            val controller = createController()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
            advanceUntilIdle()
            assertEquals(TunnelState.CONNECTED, controller.state.value)
            launch {
                controller.stop()
            }
            runCurrent()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
            advanceUntilIdle()
            assertEquals(TunnelState.DISCONNECTED, controller.state.value)
            assertNull(controller.session.value)
            assertNull(TunnelServiceCoordinator.lastRequest)
            assertTrue(launchedActions.contains(TunnelVpnService.ACTION_DISCONNECT))
        }

    private fun parkRequest() {
        TunnelServiceCoordinator.pendingRequest =
            TunnelServiceCoordinator.StartRequest(
                sessionId = SESSION_ID,
                profile = profile(),
                settings = AppSettings(),
                clashApiEndpoint = "127.0.0.1:19090",
                clashApiSecret = "secret",
            )
        TunnelServiceCoordinator.consumeRequest()
    }

    private fun profile(): VlessProfile = VlessProfile(name = PROFILE_NAME, host = "vpn.example.com", port = 443)

    private companion object {
        const val SESSION_ID = "session-1"
        const val PROFILE_NAME = "Test profile"
    }
}
