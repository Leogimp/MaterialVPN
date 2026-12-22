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
import com.materialvpn.core.tunnel.engine.TunnelVpnService
import com.materialvpn.testing.FakeConfigRepository
import com.materialvpn.testing.FakeSettingsRepository
import com.materialvpn.testing.FakeTunnelController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationConnectRequestorTest {
    private val testLink = "vless://00000000-0000-0000-0000-000000000000@example.com:443#Node"

    private val notificationAction = TunnelVpnService.ACTION_NOTIFICATION_CONNECT

    @Test
    fun theNotificationActionStartsTheSelectedProfile() =
        runTest {
            val controller = FakeTunnelController()
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)

            createRequestor(controller, repository).handle(notificationAction)

            assertEquals(1, controller.startCalls.size)
        }

    @Test
    fun unrelatedIntentsDoNothing() =
        runTest {
            val controller = FakeTunnelController()
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)

            createRequestor(controller, repository).handle("com.other.app.OPEN")

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun anActiveSessionIsLeftAlone() =
        runTest {
            val controller = FakeTunnelController()
            controller.publishState(TunnelState.CONNECTED)
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)

            createRequestor(controller, repository).handle(notificationAction)

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun anErrorStateIsResetBeforeTheRetry() =
        runTest {
            val controller = FakeTunnelController()
            controller.publishState(TunnelState.ERROR)
            val repository = FakeConfigRepository()
            repository.addManualLink(testLink)

            createRequestor(controller, repository).handle(notificationAction)

            assertEquals(1, controller.resetCalls)
            assertEquals(1, controller.startCalls.size)
        }

    @Test
    fun aFlaggedProfileIsNotAutoConnected() =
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

            createRequestor(controller, repository).handle(notificationAction)

            assertEquals(0, controller.startCalls.size)
        }

    @Test
    fun aGrantResumesThePendingConnect() =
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

            createRequestor(controller, repository, flow).handle(notificationAction)

            assertEquals(2, controller.startCalls.size)
        }

    private fun TestScope.createRequestor(
        controller: FakeTunnelController,
        repository: FakeConfigRepository,
        consentFlow: VpnConsentFlow? = null,
    ): NotificationConnectRequestor =
        NotificationConnectRequestor(
            tunnelController = controller,
            configRepository = repository,
            settingsRepository = FakeSettingsRepository(),
            consentFlow = consentFlow,
            consentIntentProvider = { Intent("android.net.VpnService") },
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
}
