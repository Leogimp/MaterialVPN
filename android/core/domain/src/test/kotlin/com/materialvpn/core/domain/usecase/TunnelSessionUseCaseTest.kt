package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.testing.RecordingConfigRepository
import com.materialvpn.core.domain.testing.RecordingSettingsRepository
import com.materialvpn.core.domain.testing.RecordingTunnelController
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelSessionUseCaseTest {
    private val profile = VlessProfile(name = "Selected")
    private val storedProfile = StoredProfile(ProfileId("profile"), ConfigGroupId("manual"), profile)
    private val settings = AppSettings(mtu = 1400, tunStack = TunStack.GVISOR)

    @Test
    fun connectResolvesStoredProfileAndCurrentSettings() {
        runBlocking {
            val controller = RecordingTunnelController()
            val result = useCase(controller).connect(storedProfile.id)
            assertEquals(TunnelStartResult.Started, result)
            assertEquals(listOf(profile to settings), controller.starts)
        }
    }

    @Test
    fun connectWithUnknownProfileDoesNotStart() {
        runBlocking {
            val controller = RecordingTunnelController()
            val result = useCase(controller).connect(ProfileId("missing"))
            assertEquals(TunnelStartResult.Failed(TunnelFailure.NO_PROFILE), result)
            assertTrue(controller.starts.isEmpty())
        }
    }

    @Test
    fun connectRejectsInvalidOrUnavailableSettings() {
        runBlocking {
            val invalidController = RecordingTunnelController()
            val invalid = useCase(invalidController, settingsState = readySettings(AppSettings(mtu = 127)))
            assertEquals(TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS), invalid.connect(storedProfile.id))
            assertTrue(invalidController.starts.isEmpty())

            for (state in listOf(SettingsDataState.Loading, SettingsDataState.Failed(DataFailure.IO_ERROR))) {
                val controller = RecordingTunnelController()
                val result = useCase(controller, settingsState = state).connect(storedProfile.id)
                assertEquals(TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS), result)
                assertTrue(controller.starts.isEmpty())
            }
        }
    }

    @Test
    fun toggleWithoutValidSelectionReturnsNoProfileSelected() {
        runBlocking {
            val libraries =
                listOf(
                    ConfigLibrary(),
                    library().copy(selectedProfileId = null),
                    library().copy(selectedGroupId = ConfigGroupId("missing")),
                    library().copy(selectedGroupId = ConfigGroupId("sub")),
                )
            for (library in libraries) {
                val controller = RecordingTunnelController()
                val result = useCase(controller, configState = ConfigDataState.Ready(library)).toggle()
                assertEquals(TunnelActionResult.NoProfileSelected, result)
                assertTrue(controller.starts.isEmpty())
            }
            for (state in listOf(ConfigDataState.Loading, ConfigDataState.Failed(DataFailure.CORRUPT_DATA))) {
                val controller = RecordingTunnelController()
                assertEquals(TunnelActionResult.NoProfileSelected, useCase(controller, configState = state).toggle())
                assertTrue(controller.starts.isEmpty())
            }
        }
    }

    @Test
    fun toggleDisconnectsFromActiveStates() {
        runBlocking {
            for (state in listOf(TunnelState.CONNECTING, TunnelState.CONNECTED, TunnelState.RECONNECTING)) {
                val controller = RecordingTunnelController(state)
                assertEquals(TunnelActionResult.Stopped, useCase(controller).toggle())
                assertEquals(1, controller.stopCalls)
                assertTrue(controller.starts.isEmpty())
            }
        }
    }

    @Test
    fun toggleWhileStoppingIgnoresDuplicateStop() {
        runBlocking {
            val controller = RecordingTunnelController(TunnelState.STOPPING)
            assertEquals(TunnelActionResult.Stopped, useCase(controller).toggle())
            assertEquals(0, controller.stopCalls)
        }
    }

    @Test
    fun errorAndRevokedRequireResetBeforeAnotherStart() {
        runBlocking {
            for (state in listOf(TunnelState.ERROR, TunnelState.REVOKED)) {
                val controller = RecordingTunnelController(state)
                val useCase = useCase(controller)
                assertEquals(TunnelActionResult.Failed(TunnelFailure.UNKNOWN), useCase.toggle())
                assertEquals(TunnelStartResult.Failed(TunnelFailure.UNKNOWN), useCase.connect(storedProfile.id))
                assertEquals(0, controller.resetCalls)
                assertTrue(controller.starts.isEmpty())
            }
        }
    }

    @Test
    fun toggleFromDisconnectedStartsSelectedProfile() {
        runBlocking {
            val controller = RecordingTunnelController()
            assertEquals(TunnelActionResult.Started, useCase(controller).toggle())
            assertEquals(listOf(profile to settings), controller.starts)
        }
    }

    @Test
    fun controllerFailuresAndConsentArePreserved() {
        runBlocking {
            val consentController =
                RecordingTunnelController().apply { startResult = TunnelStartResult.NeedsVpnConsent }
            assertEquals(TunnelActionResult.NeedsVpnConsent, useCase(consentController).toggle())

            val failedController =
                RecordingTunnelController().apply {
                    startResult = TunnelStartResult.Failed(TunnelFailure.ENGINE_FAILURE)
                }
            assertEquals(TunnelActionResult.Failed(TunnelFailure.ENGINE_FAILURE), useCase(failedController).toggle())
        }
    }

    @Test
    fun disconnectAlwaysDelegatesToController() {
        runBlocking {
            val controller = RecordingTunnelController()
            useCase(controller).disconnect()
            assertEquals(1, controller.stopCalls)
        }
    }

    private fun useCase(
        controller: RecordingTunnelController,
        configState: ConfigDataState = ConfigDataState.Ready(library()),
        settingsState: SettingsDataState = readySettings(settings),
    ): TunnelSessionUseCase =
        TunnelSessionUseCase(
            controller,
            RecordingConfigRepository(MutableStateFlow(configState)),
            RecordingSettingsRepository(MutableStateFlow(settingsState)),
        )

    private fun readySettings(value: AppSettings) = SettingsDataState.Ready(value)

    private fun library(): ConfigLibrary =
        ConfigLibrary(
            groups =
                listOf(
                    ConfigGroup(
                        id = storedProfile.groupId,
                        name = "Manual",
                        type = ConfigGroupType.MANUAL,
                        profiles = listOf(storedProfile),
                    ),
                    ConfigGroup(
                        id = ConfigGroupId("sub"),
                        name = "Subscription",
                        type = ConfigGroupType.SUBSCRIPTION,
                        url = "https://example.invalid/sub",
                    ),
                ),
            selectedGroupId = storedProfile.groupId,
            selectedProfileId = storedProfile.id,
        )
}
