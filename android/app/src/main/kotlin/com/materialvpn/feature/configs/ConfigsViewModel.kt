package com.materialvpn.feature.configs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.ProfilePinger
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.usecase.PingProfilesUseCase
import com.materialvpn.core.domain.util.configWarning
import com.materialvpn.platform.VpnConsentResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class ConfigsUiState(
    val groups: List<ConfigGroup> = emptyList(),
    val selectedGroupId: ConfigGroupId? = null,
    val selectedProfileId: ProfileId? = null,
    val isRefreshing: Boolean = false,
    val isPinging: Boolean = false,
    val pingingProfileIds: Set<ProfileId> = emptySet(),
    val tunnelActive: Boolean = false,
    val message: ScreenMessage? = null,
    val pendingDeleteProfile: StoredProfile? = null,
    val pendingDeleteGroup: ConfigGroup? = null,
    val configWarning: ConfigWarning? = null,
)

data class ConfigWarning(
    val message: String,
    val profileId: ProfileId,
)

sealed interface ConfigsEvent {
    data class SelectGroup(
        val groupId: ConfigGroupId,
    ) : ConfigsEvent

    data class SelectProfile(
        val profileId: ProfileId,
    ) : ConfigsEvent

    data class Connect(
        val profileId: ProfileId,
    ) : ConfigsEvent

    data class RequestDelete(
        val profileId: ProfileId,
    ) : ConfigsEvent

    data object ConfirmDelete : ConfigsEvent

    data object CancelDelete : ConfigsEvent

    data class RequestDeleteGroup(
        val groupId: ConfigGroupId,
    ) : ConfigsEvent

    data object ConfirmDeleteGroup : ConfigsEvent

    data object CancelDeleteGroup : ConfigsEvent

    data object AddConfig : ConfigsEvent

    data object OpenVpnSettings : ConfigsEvent

    data object RefreshSubscriptions : ConfigsEvent

    data object PingSelectedGroup : ConfigsEvent

    data object DismissMessage : ConfigsEvent

    data object ManageConfigsFromWarning : ConfigsEvent

    data object ConnectAnywayFromWarning : ConfigsEvent
}

enum class ScreenMessageTone { INFO, ERROR }

data class ScreenMessage(
    val key: ScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)

enum class ScreenMessageKey {
    REFRESH_PARTIAL_FAILURE,
    REFRESH_FAILED,
    DELETE_REJECTED_TUNNEL_ACTIVE,
    DELETE_FAILED,
    PING_TIMEOUT,
    LOAD_FAILED,
    CONNECT_FAILED,
    CONSENT_DENIED,
    ALWAYS_ON_VPN_BLOCKED,
}

class ConfigsViewModel(
    private val configRepository: ConfigRepository,
    private val tunnelController: TunnelController,
    profilePinger: ProfilePinger? = null,
    private val settingsRepository: SettingsRepository? = null,
    pingProfilesUseCase: PingProfilesUseCase? = null,
    private val consentIntentProvider: (() -> android.content.Intent?)? = null,
    private val consentFlow: com.materialvpn.platform.VpnConsentFlow? = null,
) : ViewModel() {
    constructor(
        configRepository: ConfigRepository,
        tunnelController: TunnelController,
        pingProfilesUseCase: PingProfilesUseCase,
        settingsRepository: SettingsRepository? = null,
    ) : this(configRepository, tunnelController, null, settingsRepository, pingProfilesUseCase)

    private val resolvedPingUseCase: PingProfilesUseCase? =
        pingProfilesUseCase ?: profilePinger?.let { PingProfilesUseCase(it, configRepository) }

    private val _state = MutableStateFlow(ConfigsUiState())
    val state: StateFlow<ConfigsUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var pingJob: Job? = null
    private var lastRefreshStartMs: Long = 0L

    init {
        viewModelScope.launch {
            combine(
                configRepository.state,
                tunnelController.state,
            ) { dataState, tunnelState ->
                dataState to tunnelState
            }.collectLatest { (dataState, tunnelState) ->
                val tunnelActive = tunnelState.isActiveTunnel()
                when (dataState) {
                    ConfigDataState.Loading -> {
                        _state.value =
                            _state.value.copy(
                                groups = emptyList(),
                                selectedGroupId = null,
                                selectedProfileId = null,
                                tunnelActive = tunnelActive,
                            )
                    }
                    is ConfigDataState.Failed -> {
                        _state.value =
                            _state.value.copy(
                                groups = emptyList(),
                                selectedGroupId = null,
                                selectedProfileId = null,
                                tunnelActive = tunnelActive,
                                message = ScreenMessage(ScreenMessageKey.LOAD_FAILED, ScreenMessageTone.ERROR),
                            )
                    }
                    is ConfigDataState.Ready -> {
                        val library = dataState.library
                        _state.value =
                            _state.value.copy(
                                groups = library.groups,
                                selectedGroupId = library.selectedGroupId,
                                selectedProfileId = library.selectedProfileId,
                                tunnelActive = tunnelActive,
                            )
                    }
                }
            }
        }
    }

    private suspend fun connectProfile(
        profileId: ProfileId,
        skipWarning: Boolean,
    ) {
        val profile =
            _state.value.groups
                .flatMap { it.profiles }
                .firstOrNull { it.id == profileId } ?: return

        if (!skipWarning) {
            val warning = profile.profile.configWarning()
            if (warning != null) {
                _state.value =
                    _state.value.copy(
                        configWarning =
                            ConfigWarning(
                                message = warning + "\n\nConnection may not work because of the config.",
                                profileId = profileId,
                            ),
                    )
                return
            }
        }

        // Desktop parity (ConnectNodeCommand): connecting a row
        // also makes it the selected profile, so Home reflects
        // the node being connected.
        configRepository.selectProfile(profile.id)
        val settings = currentSettings()
        when (val result = tunnelController.start(profile.profile, settings)) {
            is TunnelStartResult.Started -> Unit
            TunnelStartResult.NeedsVpnConsent -> {
                // First connection: surface the system VPN
                // consent dialog; a grant retries the connect.
                val intent = consentIntentProvider?.invoke()
                if (intent == null || consentFlow == null) {
                    _state.value =
                        _state.value.copy(
                            message =
                                ScreenMessage(
                                    ScreenMessageKey.CONNECT_FAILED,
                                    ScreenMessageTone.ERROR,
                                ),
                        )
                } else {
                    consentFlow.launch(intent) { consentResult ->
                        when (consentResult) {
                            VpnConsentResult.Granted -> onEvent(ConfigsEvent.Connect(profileId))
                            VpnConsentResult.Denied ->
                                _state.value =
                                    _state.value.copy(
                                        message =
                                            ScreenMessage(
                                                ScreenMessageKey.CONSENT_DENIED,
                                                ScreenMessageTone.INFO,
                                            ),
                                    )
                            is VpnConsentResult.BlockedByAlwaysOn ->
                                _state.value =
                                    _state.value.copy(
                                        message =
                                            ScreenMessage(
                                                ScreenMessageKey.ALWAYS_ON_VPN_BLOCKED,
                                                ScreenMessageTone.ERROR,
                                                listOf(consentResult.app.label),
                                            ),
                                    )
                        }
                    }
                }
            }
            is TunnelStartResult.Failed -> {
                _state.value =
                    _state.value.copy(
                        message =
                            ScreenMessage(
                                ScreenMessageKey.CONNECT_FAILED,
                                ScreenMessageTone.ERROR,
                            ),
                    )
            }
        }
    }

    fun onEvent(event: ConfigsEvent) {
        when (event) {
            is ConfigsEvent.SelectGroup ->
                viewModelScope.launch {
                    configRepository.selectGroup(event.groupId)
                }
            is ConfigsEvent.SelectProfile ->
                viewModelScope.launch {
                    configRepository.selectProfile(event.profileId)
                }
            is ConfigsEvent.Connect ->
                viewModelScope.launch {
                    connectProfile(event.profileId, skipWarning = false)
                }
            ConfigsEvent.ManageConfigsFromWarning -> {
                _state.value = _state.value.copy(configWarning = null)
            }
            ConfigsEvent.ConnectAnywayFromWarning -> {
                val warning = _state.value.configWarning ?: return
                _state.value = _state.value.copy(configWarning = null)
                viewModelScope.launch { connectProfile(warning.profileId, skipWarning = true) }
            }
            is ConfigsEvent.RequestDelete -> {
                // Desktop parity: the row's delete button removes the profile
                // right away; the only guard is an active tunnel, reported
                // through the status message. The ConfirmDelete/CancelDelete
                // contract is kept, but no dialog is opened.
                if (_state.value.tunnelActive) {
                    _state.value =
                        _state.value.copy(
                            message =
                                ScreenMessage(
                                    ScreenMessageKey.DELETE_REJECTED_TUNNEL_ACTIVE,
                                    ScreenMessageTone.ERROR,
                                ),
                        )
                } else {
                    val profile =
                        _state.value.groups
                            .flatMap { it.profiles }
                            .firstOrNull { it.id == event.profileId }
                    if (profile != null) {
                        viewModelScope.launch {
                            val ok = configRepository.deleteProfile(profile.id)
                            if (!ok) {
                                _state.value =
                                    _state.value.copy(
                                        message =
                                            ScreenMessage(
                                                ScreenMessageKey.DELETE_FAILED,
                                                ScreenMessageTone.ERROR,
                                            ),
                                    )
                            }
                        }
                    }
                }
            }
            ConfigsEvent.ConfirmDelete ->
                viewModelScope.launch {
                    val pending = _state.value.pendingDeleteProfile
                    _state.value = _state.value.copy(pendingDeleteProfile = null)
                    if (pending != null && !_state.value.tunnelActive) {
                        val ok = configRepository.deleteProfile(pending.id)
                        if (!ok) {
                            _state.value =
                                _state.value.copy(
                                    message = ScreenMessage(ScreenMessageKey.DELETE_FAILED, ScreenMessageTone.ERROR),
                                )
                        }
                    }
                }
            ConfigsEvent.CancelDelete -> {
                _state.value = _state.value.copy(pendingDeleteProfile = null)
            }
            is ConfigsEvent.RequestDeleteGroup -> {
                val group = _state.value.groups.firstOrNull { it.id == event.groupId } ?: return
                if (_state.value.tunnelActive) {
                    _state.value =
                        _state.value.copy(
                            message =
                                ScreenMessage(
                                    ScreenMessageKey.DELETE_REJECTED_TUNNEL_ACTIVE,
                                    ScreenMessageTone.ERROR,
                                ),
                        )
                    return
                }
                if (group.profiles.isEmpty()) {
                    viewModelScope.launch {
                        val ok = configRepository.deleteGroup(group.id)
                        if (!ok) {
                            _state.value =
                                _state.value.copy(
                                    message =
                                        ScreenMessage(
                                            ScreenMessageKey.DELETE_FAILED,
                                            ScreenMessageTone.ERROR,
                                        ),
                                )
                        }
                    }
                } else {
                    _state.value = _state.value.copy(pendingDeleteGroup = group)
                }
            }
            ConfigsEvent.ConfirmDeleteGroup -> {
                val pending = _state.value.pendingDeleteGroup ?: return
                _state.value = _state.value.copy(pendingDeleteGroup = null)
                if (_state.value.tunnelActive) {
                    _state.value =
                        _state.value.copy(
                            message =
                                ScreenMessage(
                                    ScreenMessageKey.DELETE_REJECTED_TUNNEL_ACTIVE,
                                    ScreenMessageTone.ERROR,
                                ),
                        )
                    return
                }
                viewModelScope.launch {
                    val ok = configRepository.deleteGroup(pending.id)
                    if (!ok) {
                        _state.value =
                            _state.value.copy(
                                message =
                                    ScreenMessage(
                                        ScreenMessageKey.DELETE_FAILED,
                                        ScreenMessageTone.ERROR,
                                    ),
                            )
                    }
                }
            }
            ConfigsEvent.CancelDeleteGroup -> {
                _state.value = _state.value.copy(pendingDeleteGroup = null)
            }
            ConfigsEvent.AddConfig -> { /* navigation handled by route */ }
            ConfigsEvent.OpenVpnSettings -> Unit
            ConfigsEvent.DismissMessage -> {
                _state.value = _state.value.copy(message = null)
            }
            ConfigsEvent.RefreshSubscriptions -> {
                val now = System.currentTimeMillis()
                if (_state.value.isRefreshing) return
                if (now - lastRefreshStartMs < REFRESH_MIN_INTERVAL_MS) return
                lastRefreshStartMs = now
                _state.value = _state.value.copy(isRefreshing = true)
                refreshJob =
                    viewModelScope.launch {
                        try {
                            val summary = configRepository.refreshSubscriptions()
                            val msg =
                                if (summary.failed > 0) {
                                    ScreenMessage(
                                        ScreenMessageKey.REFRESH_PARTIAL_FAILURE,
                                        ScreenMessageTone.ERROR,
                                        listOf(summary.failed.toString()),
                                    )
                                } else {
                                    null
                                }
                            _state.value = _state.value.copy(isRefreshing = false, message = msg)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            _state.value = _state.value.copy(isRefreshing = false)
                            throw e
                        } catch (_: Exception) {
                            _state.value =
                                _state.value.copy(
                                    isRefreshing = false,
                                    message =
                                        ScreenMessage(
                                            ScreenMessageKey.REFRESH_FAILED,
                                            ScreenMessageTone.ERROR,
                                        ),
                                )
                        }
                    }
            }
            ConfigsEvent.PingSelectedGroup -> {
                if (_state.value.isPinging) return
                val groupId = _state.value.selectedGroupId
                val profiles =
                    _state.value.groups
                        .firstOrNull { it.id == groupId }
                        ?.profiles ?: emptyList()
                if (profiles.isEmpty() || resolvedPingUseCase == null) return
                _state.value =
                    _state.value.copy(
                        isPinging = true,
                        pingingProfileIds = profiles.map { it.id }.toSet(),
                    )
                pingJob =
                    viewModelScope.launch {
                        try {
                            resolvedPingUseCase.invoke(profiles)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            _state.value = _state.value.copy(isPinging = false, pingingProfileIds = emptySet())
                            throw e
                        } catch (_: Exception) {
                            // ignore ping failures
                        } finally {
                            _state.value = _state.value.copy(isPinging = false, pingingProfileIds = emptySet())
                        }
                    }
            }
        }
    }

    private fun currentSettings(): AppSettings {
        val ready = settingsRepository?.state?.value
        return (ready as? com.materialvpn.core.domain.repository.SettingsDataState.Ready)?.settings ?: AppSettings()
    }

    override fun onCleared() {
        super.onCleared()
        refreshJob?.cancel()
        pingJob?.cancel()
    }
}

private const val REFRESH_MIN_INTERVAL_MS = 1_500L

private fun TunnelState.isActiveTunnel(): Boolean =
    this == TunnelState.PREPARING ||
        this == TunnelState.CONNECTING ||
        this == TunnelState.CONNECTED ||
        this == TunnelState.RECONNECTING ||
        this == TunnelState.STOPPING
