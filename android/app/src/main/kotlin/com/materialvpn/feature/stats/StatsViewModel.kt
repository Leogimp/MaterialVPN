package com.materialvpn.feature.stats

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelSession
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.core.domain.util.StatsCalculator
import com.materialvpn.core.domain.util.findProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class StatsUiState(
    val sessionDurationSeconds: Long = 0,
    val downloadedBytes: Long = 0,
    val uploadedBytes: Long = 0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val currentProfileName: String? = null,
    val latencyMs: Int? = null,
    val libraryProfileCount: Int = 0,
    val statsStatus: TunnelStatsStatus = TunnelStatsStatus.IDLE,
    val statsSource: TunnelStatsSourceKind = TunnelStatsSourceKind.SIMULATED,
    val message: ScreenMessage? = null,
)

sealed interface StatsEvent {
    data object DismissMessage : StatsEvent
}

enum class ScreenMessageTone { INFO, ERROR }

data class ScreenMessage(
    val key: StatsScreenMessageKey,
    val tone: ScreenMessageTone,
    val args: List<String> = emptyList(),
)

enum class StatsScreenMessageKey {
    NONE,
}

class StatsViewModel(
    private val tunnelController: TunnelController,
    private val statsSource: TunnelStatsSource,
    private val configRepository: ConfigRepository? = null,
    private val elapsedTimeClock: ElapsedTimeClock? = null,
) : ViewModel() {
    constructor(
        tunnelController: TunnelController,
        statsSource: TunnelStatsSource,
    ) : this(tunnelController, statsSource, null, null)

    constructor(
        tunnelController: TunnelController,
        statsSource: TunnelStatsSource,
        configRepository: ConfigRepository,
    ) : this(tunnelController, statsSource, configRepository, null)

    constructor(
        tunnelController: TunnelController,
        statsSource: TunnelStatsSource,
        elapsedTimeClock: ElapsedTimeClock,
    ) : this(tunnelController, statsSource, null, elapsedTimeClock)

    private val clock: ElapsedTimeClock = elapsedTimeClock ?: SystemElapsedClock

    private val _state = MutableStateFlow(StatsUiState())
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    private var previousSnapshot: com.materialvpn.core.domain.tunnel.TunnelStatsSnapshot? = null
    private var tickerJob: Job? = null
    private var statsJob: Job? = null
    private val statsWindowActive = MutableStateFlow(false)

    init {
        configRepository?.let { repo ->
            viewModelScope.launch {
                repo.state.collect { dataState ->
                    when (dataState) {
                        is ConfigDataState.Ready -> {
                            val library = dataState.library
                            val count = library.groups.sumOf { it.profiles.size }
                            _state.value = _state.value.copy(libraryProfileCount = count)
                            refreshProfileInfo(tunnelController.session.value)
                        }
                        else -> Unit
                    }
                }
            }
        }

        viewModelScope.launch {
            tunnelController.session.collect { session ->
                if (session == null) {
                    previousSnapshot = null
                    _state.value =
                        _state.value.copy(
                            sessionDurationSeconds = 0,
                            downloadedBytes = 0,
                            uploadedBytes = 0,
                            downloadMbps = 0.0,
                            uploadMbps = 0.0,
                            statsStatus = TunnelStatsStatus.IDLE,
                            currentProfileName = null,
                            latencyMs = null,
                        )
                } else {
                    refreshProfileInfo(session)
                }
            }
        }

        statsJob =
            viewModelScope.launch {
                statsWindowActive.collectLatest { active ->
                    if (active) {
                        statsSource.observe(tunnelController.session).collect { snapshot ->
                            val rates = StatsCalculator.speeds(previousSnapshot, snapshot)
                            previousSnapshot = snapshot
                            val reset = snapshot.sessionId == null || snapshot.status == TunnelStatsStatus.IDLE
                            _state.value =
                                _state.value.copy(
                                    downloadedBytes = if (reset) 0L else snapshot.downloadedBytes,
                                    uploadedBytes = if (reset) 0L else snapshot.uploadedBytes,
                                    downloadMbps = if (reset) 0.0 else rates.downloadMbps,
                                    uploadMbps = if (reset) 0.0 else rates.uploadMbps,
                                    statsStatus = snapshot.status,
                                    statsSource = snapshot.source,
                                )
                            refreshProfileInfo(tunnelController.session.value)
                            updateDuration()
                        }
                    } else {
                        previousSnapshot = null
                    }
                }
            }

        tickerJob =
            viewModelScope.launch {
                statsWindowActive.collectLatest { active ->
                    if (active) {
                        while (isActive) {
                            updateDuration()
                            delay(1000)
                        }
                    }
                }
            }
    }

    fun onEvent(event: StatsEvent) {
        when (event) {
            StatsEvent.DismissMessage -> _state.value = _state.value.copy(message = null)
        }
    }

    /** Stats polling only runs while the hosting window is resumed. */
    fun setStatsWindowActive(active: Boolean) {
        statsWindowActive.value = active
    }

    private fun updateDuration() {
        val session = tunnelController.session.value
        val seconds =
            if (session == null) {
                0L
            } else {
                ((clock.elapsedRealtime() - session.startedAtElapsedRealtime) / 1000L).coerceAtLeast(0L)
            }
        _state.value = _state.value.copy(sessionDurationSeconds = seconds)
    }

    private fun refreshProfileInfo(session: TunnelSession?) {
        if (session == null) {
            _state.value = _state.value.copy(currentProfileName = null, latencyMs = null)
            return
        }
        val library = (configRepository?.state?.value as? ConfigDataState.Ready)?.library
        val stored = library?.findProfile(session.profileId)
        _state.value =
            _state.value.copy(
                currentProfileName = stored?.profile?.name,
                latencyMs = stored?.latencyMs,
            )
    }

    override fun onCleared() {
        super.onCleared()
        tickerJob?.cancel()
        statsJob?.cancel()
    }
}

private object SystemElapsedClock : ElapsedTimeClock {
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}
