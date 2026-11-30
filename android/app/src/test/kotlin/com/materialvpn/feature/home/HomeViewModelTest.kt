package com.materialvpn.feature.home

import android.content.Intent
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.platform.AlwaysOnVpnApp
import com.materialvpn.platform.VpnConsentFlow
import com.materialvpn.testing.FakeConfigRepository
import com.materialvpn.testing.FakeElapsedTimeClock
import com.materialvpn.testing.FakeSettingsRepository
import com.materialvpn.testing.FakeTunnelController
import com.materialvpn.testing.FakeTunnelStatsSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val profile =
        VlessProfile(
            host = "example.com",
            port = 443,
            name = "Test node",
        )

    @Before
    fun setupMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        controller: FakeTunnelController,
        repository: FakeConfigRepository,
        consentFlow: VpnConsentFlow? = null,
    ): HomeViewModel =
        HomeViewModel(
            configRepository = repository,
            settingsRepository = FakeSettingsRepository(),
            tunnelController = controller,
            tunnelStatsSource = FakeTunnelStatsSource(),
            clock = FakeElapsedTimeClock(),
            consentIntentProvider = { Intent("android.net.VpnService") },
            consentFlow = consentFlow,
        )

    @Test
    fun errorStateRecoversByResettingBeforeRetry() =
        runTest {
            val controller = FakeTunnelController(initialState = TunnelState.ERROR)
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val viewModel = createViewModel(controller, repository)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(1, controller.resetCalls)
            assertEquals(1, controller.startCalls.size)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
        }

    @Test
    fun revokedStateRecoversByResettingBeforeRetry() =
        runTest {
            val controller = FakeTunnelController(initialState = TunnelState.REVOKED)
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val viewModel = createViewModel(controller, repository)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(1, controller.resetCalls)
            assertEquals(1, controller.startCalls.size)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
        }

    @Test
    fun disconnectedStartDoesNotReset() =
        runTest {
            val controller = FakeTunnelController(initialState = TunnelState.DISCONNECTED)
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val viewModel = createViewModel(controller, repository)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(0, controller.resetCalls)
            assertEquals(1, controller.startCalls.size)
        }

    @Test
    fun grantedConsentRetriesTheConnect() =
        runTest {
            val controller = FakeTunnelController()
            var attempt = 0
            controller.startHandler = { _, _ ->
                attempt += 1
                if (attempt == 1) TunnelStartResult.NeedsVpnConsent else TunnelStartResult.Started
            }
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val flow = VpnConsentFlow()
            flow.attachLauncher { flow.onLauncherResult(true) }
            val viewModel = createViewModel(controller, repository, flow)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(2, controller.startCalls.size)
            assertEquals(TunnelState.CONNECTED, controller.state.value)
        }

    @Test
    fun deniedConsentShowsTheGenericMessageWithoutConnecting() =
        runTest {
            val controller = FakeTunnelController()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val flow = VpnConsentFlow()
            flow.attachLauncher { flow.onLauncherResult(false) }
            val viewModel = createViewModel(controller, repository, flow)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(1, controller.startCalls.size)
            assertEquals(
                ScreenMessage(HomeScreenMessageKey.CONSENT_DENIED, ScreenMessageTone.INFO),
                viewModel.state.value.message,
            )
        }

    @Test
    fun alwaysOnBlockedConsentShowsTheBlockerMessageWithoutConnecting() =
        runTest {
            val controller = FakeTunnelController()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val repository = FakeConfigRepository()
            repository.addManualLink(testProfileLink())
            val flow =
                VpnConsentFlow(
                    alwaysOnVpnAppProvider = { AlwaysOnVpnApp("com.v2ray.ang", "v2rayNG") },
                )
            flow.attachLauncher { flow.onLauncherResult(false) }
            val viewModel = createViewModel(controller, repository, flow)

            viewModel.onEvent(HomeEvent.ToggleTunnel)

            assertEquals(1, controller.startCalls.size)
            assertEquals(
                ScreenMessage(
                    HomeScreenMessageKey.ALWAYS_ON_VPN_BLOCKED,
                    ScreenMessageTone.ERROR,
                    listOf("v2rayNG"),
                ),
                viewModel.state.value.message,
            )
        }

    private fun testProfileLink(): String =
        "vless://11111111-2222-3333-4444-555555555555@example.com:443" +
            "?encryption=none&security=none&type=tcp#Test%20node"
}
