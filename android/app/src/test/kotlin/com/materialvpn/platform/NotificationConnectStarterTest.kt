package com.materialvpn.platform

import android.content.Intent
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.testing.FakeConfigRepository
import com.materialvpn.testing.FakeSettingsRepository
import com.materialvpn.testing.FakeTunnelController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationConnectStarterTest {
    private val testLink = "vless://00000000-0000-0000-0000-000000000000@example.com:443#Node"

    @Test
    fun theNotificationActionStartsTheSelectedProfile() =
        runTest {
            val (controller, repository) = readySetup()

            createStarter(controller, repository).connect()

            assertEquals(1, controller.startCalls.size)
        }

    @Test
    fun anActiveSessionIsLeftAlone() =
        runTest {
            val (controller, repository) = readySetup()
            controller.publishState(TunnelState.CONNECTED)

            createStarter(controller, repository).connect()

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun aStoppingSessionIsLeftAlone() =
        runTest {
            val (controller, repository) = readySetup()
            controller.publishState(TunnelState.STOPPING)

            createStarter(controller, repository).connect()

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun anErrorStateIsResetBeforeTheRetry() =
        runTest {
            val (controller, repository) = readySetup()
            controller.publishState(TunnelState.ERROR)

            createStarter(controller, repository).connect()

            assertEquals(1, controller.resetCalls)
            assertEquals(1, controller.startCalls.size)
        }

    @Test
    fun withoutAnySelectedProfileNothingStarts() =
        runTest {
            val controller = FakeTunnelController()
            val repository = FakeConfigRepository()

            createStarter(controller, repository).connect()

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun aFlaggedProfileOpensTheAppWithoutStarting() =
        runTest {
            val controller = FakeTunnelController()
            val repository = FakeConfigRepository()
            val groupId = ConfigGroupId("group-1")
            repository.reset(
                ConfigLibrary(
                    groups =
                        listOf(
                            ConfigGroup(
                                id = groupId,
                                name = "Manual",
                                type = ConfigGroupType.MANUAL,
                                profiles =
                                    listOf(
                                        StoredProfile(
                                            id = ProfileId("profile-1"),
                                            groupId = groupId,
                                            // blank host: flagged with a config warning
                                            profile = VlessProfile(name = "Bad", host = "", port = 443),
                                        ),
                                    ),
                            ),
                        ),
                    selectedGroupId = groupId,
                    selectedProfileId = ProfileId("profile-1"),
                ),
            )
            var appOpened = 0

            createStarter(controller, repository).connect(openApp = { appOpened += 1 })

            assertEquals(0, controller.startCalls.size)
            assertEquals(1, appOpened)
        }

    @Test
    fun missingConsentSurfacesTheSystemDialogWithoutOpeningTheApp() =
        runTest {
            val (controller, repository) = readySetup()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            val launched = mutableListOf<Intent>()

            createStarter(controller, repository).connect(
                consentDialogLauncher = { intent -> launched += intent },
            )

            assertEquals(1, controller.startCalls.size)
            assertEquals(1, launched.size)
        }

    @Test
    fun consentWithoutADialogLauncherFallsBackToTheApp() =
        runTest {
            val (controller, repository) = readySetup()
            controller.startHandler = { _, _ -> TunnelStartResult.NeedsVpnConsent }
            var appOpened = 0

            createStarter(controller, repository).connect(openApp = { appOpened += 1 })

            assertEquals(1, controller.startCalls.size)
            assertEquals(1, appOpened)
        }

    private fun readySetup(): Pair<FakeTunnelController, FakeConfigRepository> {
        val controller = FakeTunnelController()
        val repository = FakeConfigRepository()
        repository.addManualLink(testLink)
        return controller to repository
    }

    private fun TestScope.createStarter(
        controller: FakeTunnelController,
        repository: FakeConfigRepository,
    ): NotificationConnectStarter =
        NotificationConnectStarter(
            tunnelController = controller,
            configRepository = repository,
            settingsRepository = FakeSettingsRepository(),
            consentIntentProvider = { Intent("android.net.VpnService") },
        )
}
