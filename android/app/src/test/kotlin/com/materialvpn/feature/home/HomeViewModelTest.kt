package com.materialvpn.feature.home

import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelState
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
    ): HomeViewModel =
        HomeViewModel(
            configRepository = repository,
            settingsRepository = FakeSettingsRepository(),
            tunnelController = controller,
            tunnelStatsSource = FakeTunnelStatsSource(),
            clock = FakeElapsedTimeClock(),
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

    private fun testProfileLink(): String =
        "vless://11111111-2222-3333-4444-555555555555@example.com:443" +
            "?encryption=none&security=none&type=tcp#Test%20node"
}
