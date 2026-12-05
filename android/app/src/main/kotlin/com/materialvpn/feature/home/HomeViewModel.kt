package com.materialvpn.feature.home

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.core.domain.util.StatsCalculator
import com.materialvpn.core.domain.util.selectedProfile
import com.materialvpn.platform.VpnConsentResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class HomeViewModel(
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val tunnelController: TunnelController,
    private val tunnelStatsSource: TunnelStatsSource,
    private val clock: ElapsedTimeClock? = null,
    private val consentIntentProvider: (() -> Intent?)? = null,
    private val consentFlow: com.materialvpn.platform.VpnConsentFlow? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState(tunnelMode = tunnelController.mode))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    val uiState: StateFlow<HomeUiState> = state

    private val _events = MutableSharedFlow<HomeEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<HomeEvent> = _events.asSharedFlow()

    private var statsJob: Job? = null
    private var previousSnapshot: TunnelStatsSnapshot? = null
    private val statsWindowActive = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            combine(
                configRepository.state,
                tunnelController.state,
                tunnelController.session,
            ) { dataState, tunnelState, session ->
                Triple(dataState, tunnelState, session)
            }.collectLatest { (dataState, tunnelState, session) ->
                val selected = (dataState as? ConfigDataState.Ready)?.library?.selectedProfile()
                val profileName = selected?.profile?.name ?: selected?.profile?.host
                val latency = selected?.latencyMs
                _state.value =
                    _state.value.copy(
                        tunnelState = tunnelState,
                        tunnelMode = tunnelController.mode,
                        currentProfileName = profileName,
                        latencyMs = latency,
                        // a stale "connection failed" toast is outdated once a
                        // retry actually establishes the tunnel
                        message =
                            if (tunnelState == TunnelState.CONNECTED &&
                                _state.value.message?.key == HomeScreenMessageKey.TOGGLE_FAILED
                            ) {
                                null
                            } else {
                                _state.value.message
                            },
                    )
                observeStats(session)
            }
        }
    }

    private fun observeStats(session: TunnelSession?) {
        statsJob?.cancel()
        previousSnapshot = null
        if (session == null) {
            _state.value =
                _state.value.copy(
                    downloadMbps = 0.0,
                    uploadMbps = 0.0,
                    statsAvailable = false,
                )
            return
        }
        statsJob =
            viewModelScope.launch {
                statsWindowActive.collectLatest { active ->
                    if (active) {
                        previousSnapshot = null
                        tunnelStatsSource.observe(tunnelController.session).collectLatest { snapshot ->
                            if (snapshot.sessionId != session.sessionId &&
                                snapshot.sessionId != null
                            ) {
                                return@collectLatest
                            }
                            val available = snapshot.status == TunnelStatsStatus.AVAILABLE
                            val rates =
                                if (available) {
                                    StatsCalculator.speeds(previousSnapshot, snapshot)
                                } else {
                                    null
                                }
                            previousSnapshot = if (available) snapshot else null
                            _state.value =
                                _state.value.copy(
                                    downloadMbps = rates?.downloadMbps ?: 0.0,
                                    uploadMbps = rates?.uploadMbps ?: 0.0,
                                    statsAvailable = available,
                                )
                        }
                    }
                }
            }
    }

    /** Stats polling only runs while the hosting window is resumed. */
    fun setStatsWindowActive(active: Boolean) {
        statsWindowActive.value = active
    }

    fun onEvent(event: HomeEvent) {
        when (event) {
            HomeEvent.ToggleTunnel -> toggleTunnel()
            HomeEvent.OpenConfigs -> _events.tryEmit(HomeEvent.OpenConfigs)
            HomeEvent.OpenVpnSettings -> _events.tryEmit(HomeEvent.OpenVpnSettings)
            HomeEvent.DismissMessage -> _state.value = _state.value.copy(message = null)
        }
    }

    private fun toggleTunnel() {
        val currentState = _state.value.tunnelState
        if (currentState == TunnelState.STOPPING) return
        viewModelScope.launch {
            if (currentState == TunnelState.CONNECTED ||
                currentState == TunnelState.CONNECTING ||
                currentState == TunnelState.PREPARING ||
                currentState == TunnelState.RECONNECTING
            ) {
                tunnelController.stop()
            } else {
                val dataState = configRepository.state.value
                val library = (dataState as? ConfigDataState.Ready)?.library
                val selected = library?.selectedProfile()
                if (selected == null) {
                    _state.value =
                        _state.value.copy(
                            message = ScreenMessage(HomeScreenMessageKey.NO_SELECTION, ScreenMessageTone.INFO),
                        )
                    _events.tryEmit(HomeEvent.OpenConfigs)
                    return@launch
                }
                val settings = currentSettings()
                // starting from ERROR or REVOKED fails until reset: clear the
                // tunnel first so a retry actually works
                if (currentState == TunnelState.ERROR || currentState == TunnelState.REVOKED) {
                    tunnelController.reset()
                }
                when (val result = tunnelController.start(selected.profile, settings)) {
                    is TunnelStartResult.Started -> Unit
                    TunnelStartResult.NeedsVpnConsent -> {
                        val intent = consentIntentProvider?.invoke()
                        if (intent == null || consentFlow == null) {
                            _state.value =
                                _state.value.copy(
                                    message =
                                        ScreenMessage(
                                            HomeScreenMessageKey.TOGGLE_FAILED,
                                            ScreenMessageTone.ERROR,
                                        ),
                                )
                        } else {
                            consentFlow.launch(intent, ::onVpnConsentResult)
                        }
                    }
                    is TunnelStartResult.Failed -> {
                        _state.value =
                            _state.value.copy(
                                message = ScreenMessage(HomeScreenMessageKey.TOGGLE_FAILED, ScreenMessageTone.ERROR),
                            )
                    }
                }
            }
        }
    }

    /** The user accepted the system VPN dialog; restart the pending connect. */
    fun onVpnConsentResult(result: VpnConsentResult) {
        when (result) {
            VpnConsentResult.Granted -> toggleTunnel()
            VpnConsentResult.Denied ->
                _state.value =
                    _state.value.copy(
                        message = ScreenMessage(HomeScreenMessageKey.CONSENT_DENIED, ScreenMessageTone.INFO),
                    )
            is VpnConsentResult.BlockedByAlwaysOn ->
                _state.value =
                    _state.value.copy(
                        message =
                            ScreenMessage(
                                HomeScreenMessageKey.ALWAYS_ON_VPN_BLOCKED,
                                ScreenMessageTone.ERROR,
                                listOf(result.app.label),
                            ),
                    )
        }
    }

    private fun currentSettings(): AppSettings {
        val ready = settingsRepository?.state?.value
        return (ready as? com.materialvpn.core.domain.repository.SettingsDataState.Ready)?.settings ?: AppSettings()
    }

    override fun onCleared() {
        super.onCleared()
        statsJob?.cancel()
    }
}
