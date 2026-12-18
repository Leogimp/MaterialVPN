package com.materialvpn.feature.home

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.core.domain.util.StatsCalculator
import com.materialvpn.core.domain.util.configWarning
import com.materialvpn.core.domain.util.selectedProfile
import com.materialvpn.platform.VpnConsentResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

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
    private var probeJob: Job? = null
    private var suppressNextProbe: Boolean = false

    init {
        viewModelScope.launch {
            combine(
                configRepository.state,
                tunnelController.state,
                tunnelController.session,
            ) { dataState, tunnelState, session ->
                Triple(dataState, tunnelState, session)
            }.collectLatest { (dataState, tunnelState, session) ->
                val previousTunnelState = _state.value.tunnelState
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
                if (tunnelState == TunnelState.CONNECTED && previousTunnelState != TunnelState.CONNECTED) {
                    startPostConnectProbe(selected?.profile)
                }
                if (tunnelState == TunnelState.DISCONNECTED ||
                    tunnelState == TunnelState.ERROR ||
                    tunnelState == TunnelState.REVOKED
                ) {
                    cancelProbe()
                }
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
            HomeEvent.ManageConfigsFromWarning -> {
                _state.value = _state.value.copy(configWarning = null)
                _events.tryEmit(HomeEvent.OpenConfigs)
            }
            HomeEvent.ConnectAnywayFromWarning -> connectAnywayFromWarning()
            HomeEvent.AcceptTelemetry -> acceptTelemetry()
            HomeEvent.DeclineTelemetry -> declineTelemetry()
        }
    }

    private fun cancelProbe() {
        probeJob?.cancel()
        probeJob = null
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
                cancelProbe()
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
                val warning = selected.profile.configWarning()
                if (warning != null) {
                    _state.value =
                        _state.value.copy(
                            configWarning =
                                ConfigWarning(
                                    message = warning + "\n\nConnection may not work because of the config.",
                                    profile = selected.profile,
                                ),
                        )
                    return@launch
                }
                suppressNextProbe = false
                startProfile(selected.profile, currentSettings(), currentState)
            }
        }
    }

    private fun connectAnywayFromWarning() {
        val warning = _state.value.configWarning ?: return
        val profile = warning.profile ?: return
        _state.value = _state.value.copy(configWarning = null)
        suppressNextProbe = true
        val currentState = _state.value.tunnelState
        viewModelScope.launch {
            startProfile(profile, currentSettings(), currentState)
        }
    }

    private suspend fun startProfile(
        profile: com.materialvpn.core.domain.model.VlessProfile,
        settings: AppSettings,
        currentState: TunnelState,
    ) {
        // starting from ERROR or REVOKED fails until reset: clear the
        // tunnel first so a retry actually works
        if (currentState == TunnelState.ERROR || currentState == TunnelState.REVOKED) {
            tunnelController.reset()
        }
        when (tunnelController.start(profile, settings)) {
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

    private fun startPostConnectProbe(profile: com.materialvpn.core.domain.model.VlessProfile?) {
        cancelProbe()
        if (profile == null) return
        if (tunnelController.mode != TunnelMode.REAL) return
        if (suppressNextProbe) {
            suppressNextProbe = false
            return
        }
        val profileName = profile.name.ifBlank { profile.host }
        probeJob =
            viewModelScope.launch {
                delay(2500)
                if (tunnelController.state.value != TunnelState.CONNECTED) return@launch
                val ok = probeConnectivity()
                if (ok) {
                    // The tunnel actually reaches the internet: this counts as
                    // a working connection for the data-collection prompt.
                    recordSuccessfulConnection()
                    return@launch
                }
                if (tunnelController.state.value == TunnelState.CONNECTED) {
                    tunnelController.stop()
                    _state.value =
                        _state.value.copy(
                            configWarning =
                                ConfigWarning(
                                    message =
                                        "Connection is not working because of the config.\n\n" +
                                            "The VPN tunnel started, but the config could not reach the internet.",
                                    profile = profile,
                                ),
                        )
                }
            }
    }

    // ----- one-time data-collection prompt -----

    private companion object {
        /** Working connections before the data-collection prompt is queued. */
        const val TELEMETRY_PROMPT_AFTER_CONNECTIONS = 4
    }

    /**
     * The app came back to the foreground (app start, returned from the
     * background): if four or more connections actually worked and the user
     * was never asked, pop the one-time data-collection prompt now — the user
     * is never interrupted mid-session.
     */
    fun onAppResumed() {
        val settings = currentSettings()
        if (settings.telemetryEnabled ||
            settings.telemetryPrompted ||
            settings.successfulConnections < TELEMETRY_PROMPT_AFTER_CONNECTIONS
        ) {
            return
        }
        // Mark as asked up-front so the prompt is exactly once per install,
        // even if the app is killed before answering.
        _state.value = _state.value.copy(showTelemetryPrompt = true)
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            repo.save(settings.copy(telemetryPrompted = true))
        }
    }

    /**
     * Counts a connection that actually works (the post-connect probe reached
     * the internet through the tunnel). Once four have accumulated, the next
     * time the user is back in the app the one-time data-collection prompt
     * shows up (see [onAppResumed]).
     */
    private fun recordSuccessfulConnection() {
        val repo = settingsRepository ?: return
        if (_state.value.showTelemetryPrompt) {
            // The prompt is on screen and its own bookkeeping writes settings;
            // skip counting so the writes cannot clobber each other. Once the
            // prompt has been queued the counter is no longer needed anyway.
            return
        }
        viewModelScope.launch {
            val settings = currentSettings()
            val updated = settings.copy(successfulConnections = settings.successfulConnections + 1)
            when (repo.save(updated)) {
                is SettingsSaveResult.Saved -> Unit
                is SettingsSaveResult.Failure -> return@launch
            }
        }
    }

    private fun acceptTelemetry() {
        _state.value = _state.value.copy(showTelemetryPrompt = false)
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            val settings = currentSettings()
            // Re-mark as asked in the same write in case the prompt state was
            // never persisted (e.g. the prompt was force-shown by a test).
            repo.save(settings.copy(telemetryEnabled = true, telemetryPrompted = true))
        }
    }

    private fun declineTelemetry() {
        _state.value = _state.value.copy(showTelemetryPrompt = false)
        _state.value =
            _state.value.copy(
                message =
                    ScreenMessage(HomeScreenMessageKey.TELEMETRY_DECLINED, ScreenMessageTone.INFO),
            )
    }

    private suspend fun probeConnectivity(): Boolean =
        withContext(Dispatchers.IO) {
            val urls =
                listOf(
                    "https://connectivitycheck.gstatic.com/generate_204",
                    "https://www.cloudflare.com/cdn-cgi/trace",
                    "https://www.msftconnecttest.com/connecttest.txt",
                )
            for (url in urls) {
                try {
                    val conn =
                        (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 4000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "MaterialVPN-ConnectivityCheck/1.0")
                        }
                    try {
                        val code = conn.responseCode
                        if (code in 200..499) return@withContext true
                    } finally {
                        conn.disconnect()
                    }
                } catch (_: Exception) {
                    // try next endpoint
                }
            }
            false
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
