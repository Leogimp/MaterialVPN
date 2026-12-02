package com.materialvpn.core.domain.usecase

import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelFailure
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.util.findProfile
import com.materialvpn.core.domain.util.selectedProfile

sealed interface TunnelActionResult {
    data object Started : TunnelActionResult

    data object Stopped : TunnelActionResult

    data object NeedsVpnConsent : TunnelActionResult

    data object NoProfileSelected : TunnelActionResult

    data class Failed(val error: TunnelFailure) : TunnelActionResult
}

class TunnelSessionUseCase(
    private val controller: TunnelController,
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun connect(profileId: ProfileId): TunnelStartResult {
        val library = (configRepository.state.value as? ConfigDataState.Ready)?.library
            ?: return TunnelStartResult.Failed(TunnelFailure.NO_PROFILE)
        val storedProfile = library.findProfile(profileId)
            ?: return TunnelStartResult.Failed(TunnelFailure.NO_PROFILE)
        val settings =
            (settingsRepository.state.value as? SettingsDataState.Ready)?.settings
                ?: return TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS)
        if (!SettingsValidator.validate(settings)) {
            return TunnelStartResult.Failed(TunnelFailure.INVALID_SETTINGS)
        }
        if (controller.state.value == TunnelState.ERROR || controller.state.value == TunnelState.REVOKED) {
            return TunnelStartResult.Failed(TunnelFailure.UNKNOWN)
        }
        return controller.start(storedProfile.profile, settings)
    }

    suspend fun disconnect() {
        controller.stop()
    }

    suspend fun toggle(): TunnelActionResult =
        when (controller.state.value) {
            TunnelState.CONNECTING,
            TunnelState.CONNECTED,
            TunnelState.RECONNECTING,
            -> {
                controller.stop()
                TunnelActionResult.Stopped
            }

            TunnelState.STOPPING -> TunnelActionResult.Stopped

            TunnelState.ERROR,
            TunnelState.REVOKED,
            -> TunnelActionResult.Failed(TunnelFailure.UNKNOWN)

            TunnelState.DISCONNECTED,
            TunnelState.PREPARING,
            -> connectSelectedProfile()
        }

    private suspend fun connectSelectedProfile(): TunnelActionResult {
        val library = (configRepository.state.value as? ConfigDataState.Ready)?.library
            ?: return TunnelActionResult.NoProfileSelected
        val selectedProfile = library.selectedProfile() ?: return TunnelActionResult.NoProfileSelected
        return when (val result = connect(selectedProfile.id)) {
            TunnelStartResult.Started -> TunnelActionResult.Started
            TunnelStartResult.NeedsVpnConsent -> TunnelActionResult.NeedsVpnConsent
            is TunnelStartResult.Failed -> TunnelActionResult.Failed(result.error)
        }
    }
}
