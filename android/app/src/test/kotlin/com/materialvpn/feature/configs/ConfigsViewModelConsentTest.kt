package com.materialvpn.feature.configs

import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.platform.AlwaysOnVpnApp
import com.materialvpn.platform.VpnConsentFlow
import com.materialvpn.testing.FakeConfigRepository
import com.materialvpn.testing.FakeProfilePinger
import com.materialvpn.testing.FakeSettingsRepository
import com.materialvpn.testing.FakeTunnelController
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
class ConfigsViewModelConsentTest {
    private val testLink = "vless://00000000-0000-0000-0000-000000000000@example.com:443#Node"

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
        consentFlow: VpnConsentFlow?,
        consentIntent: (() -> android.content.Intent?)? = { android.content.Intent("android.net.VpnService") },
    ): ConfigsViewModel =
        ConfigsViewModel(
            configRepository = repository,
            tunnelController = controller,
            profilePinger = FakeProfilePinger(),
            settingsRepository = FakeSettingsRepository(),
            consentIntentProvider = consentIntent,
            consentFlow = consentFlow,
        )

    @Test
    fun connectThatNeedsConsentLaunchesTheDialogAndGrantRetriesTheSameProfile() =
        runTest {
            val controller = FakeTunnelController()
            var attempt = 0
            controller.startHandler = { _, _ ->
                attempt += 1
                if (attempt == 1) TunnelStartResult.NeedsVpnConsent else TunnelStartResult.Started
            }
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)
            val flow = VpnConsentFlow()
            flow.attachLauncher { flow.onLauncherResult(true) }
            val viewModel = createViewModel(controller, repository, flow)
            val profileId =
                viewModel.state.value.groups
                    .flatMap { it.profiles }
                    .first()
                    .id

            viewModel.onEvent(ConfigsEvent.Connect(profileId))

            assertEquals(2, controller.startCalls.size)
            assertEquals(profileId, viewModel.state.value.selectedProfileId)
            assertEquals(null, viewModel.state.value.message)
        }

    @Test
    fun deniedConsentShowsTheDeniedMessageWithoutConnecting() =
        runTest {
            val controller = FakeTunnelController()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)
            val flow = VpnConsentFlow()
            flow.attachLauncher { flow.onLauncherResult(false) }
            val viewModel = createViewModel(controller, repository, flow)
            val profileId =
                viewModel.state.value.groups
                    .flatMap { it.profiles }
                    .first()
                    .id

            viewModel.onEvent(ConfigsEvent.Connect(profileId))

            assertEquals(1, controller.startCalls.size)
            assertEquals(
                ScreenMessageKey.CONSENT_DENIED,
                viewModel.state.value.message
                    ?.key,
            )
        }

    @Test
    fun alwaysOnBlockedConsentShowsTheBlockerMessageWithoutConnecting() =
        runTest {
            val controller = FakeTunnelController()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)
            val flow =
                VpnConsentFlow(
                    alwaysOnVpnAppProvider = { AlwaysOnVpnApp("com.v2ray.ang", "v2rayNG") },
                )
            flow.attachLauncher { flow.onLauncherResult(false) }
            val viewModel = createViewModel(controller, repository, flow)
            val profileId =
                viewModel.state.value.groups
                    .flatMap { it.profiles }
                    .first()
                    .id

            viewModel.onEvent(ConfigsEvent.Connect(profileId))

            assertEquals(1, controller.startCalls.size)
            assertEquals(
                ScreenMessage(
                    ScreenMessageKey.ALWAYS_ON_VPN_BLOCKED,
                    ScreenMessageTone.ERROR,
                    listOf("v2rayNG"),
                ),
                viewModel.state.value.message,
            )
        }

    @Test
    fun connectWithoutConsentCoordinatorReportsConnectFailed() =
        runTest {
            val controller = FakeTunnelController()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)
            val viewModel = createViewModel(controller, repository, consentFlow = null, consentIntent = null)
            val profileId =
                viewModel.state.value.groups
                    .flatMap { it.profiles }
                    .first()
                    .id

            viewModel.onEvent(ConfigsEvent.Connect(profileId))

            assertEquals(
                ScreenMessageKey.CONNECT_FAILED,
                viewModel.state.value.message
                    ?.key,
            )
        }
}
