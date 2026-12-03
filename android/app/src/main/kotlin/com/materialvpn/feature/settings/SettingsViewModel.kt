package com.materialvpn.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.telemetry.ProtelemetryInputValidator
import com.materialvpn.core.domain.tunnel.TunnelMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val tunnelMode: TunnelMode,
    private val engineAvailable: Boolean = true,
    val appVersion: String,
    val dataDirectory: String,
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            SettingsUiState(
                appVersion = appVersion,
                dataDirectory = dataDirectory,
                tunnelMode = tunnelMode,
                engineAvailable = engineAvailable,
            ),
        )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var saveJob: Job? = null
    private var toggleJob: Job? = null
    private var endpointSaveJob: Job? = null
    private var hasLoaded = false

    init {
        viewModelScope.launch {
            settingsRepository.state.collect { dataState ->
                when (dataState) {
                    SettingsDataState.Loading -> Unit
                    is SettingsDataState.Ready -> {
                        val settings = dataState.settings
                        // The first load seeds the form; later emissions only
                        // refresh the stack so an edit in progress is not lost.
                        _state.update { current ->
                            current.copy(
                                mtuText = if (hasLoaded) current.mtuText else settings.mtu.toString(),
                                selectedStack = settings.tunStack,
                                telemetryEnabled = settings.telemetryEnabled,
                                // Like the MTU field: seeded once, so a collector
                                // URL being typed is never clobbered by a
                                // later repository emission.
                                telemetryEndpoint =
                                    if (hasLoaded) current.telemetryEndpoint else settings.telemetryEndpoint,
                            )
                        }
                        hasLoaded = true
                    }
                    is SettingsDataState.Failed ->
                        _state.update { current ->
                            current.copy(message = ScreenMessage(ScreenMessageKey.LOAD_FAILED, ScreenMessageTone.ERROR))
                        }
                }
            }
        }
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.MtuChanged -> onMtuChanged(event.value)
            is SettingsEvent.StackChanged -> _state.update { it.copy(selectedStack = event.stack) }
            is SettingsEvent.TelemetryToggled -> onTelemetryToggled(event.enabled)
            is SettingsEvent.TelemetryEndpointChanged -> onTelemetryEndpointChanged(event.value)
            SettingsEvent.Save -> save()
            SettingsEvent.DismissMessage -> _state.update { it.copy(message = null) }
        }
    }

    private fun onMtuChanged(value: String) {
        // The field accepts at most five digits, matching the Windows entry box.
        val text = value.take(MTU_INPUT_MAX_LENGTH)
        _state.update { current ->
            current.copy(mtuText = text, mtuError = !isValidMtu(text))
        }
    }

    /**
     * Opt-in beta feedback ("Protelemetry"): saves immediately. The repository's
     * current settings are persisted with only the toggle flipped, so an unsaved
     * MTU edit in progress is never clobbered — matching the Windows client,
     * which also persists the toggle outside the Save button.
     */
    private fun onTelemetryToggled(enabled: Boolean) {
        if (_state.value.telemetryEnabled == enabled) return
        _state.update { it.copy(telemetryEnabled = enabled) }
        toggleJob?.cancel()
        toggleJob =
            viewModelScope.launch {
                val current = settingsRepository.state.value
                val result =
                    if (current is SettingsDataState.Ready) {
                        settingsRepository.save(current.settings.copy(telemetryEnabled = enabled))
                    } else {
                        SettingsSaveResult.Failure(DataFailure.IO_ERROR)
                    }
                _state.update { state ->
                    state.copy(
                        message =
                            when (result) {
                                SettingsSaveResult.Saved ->
                                    ScreenMessage(
                                        key =
                                            if (enabled) {
                                                ScreenMessageKey.FEEDBACK_ENABLED
                                            } else {
                                                ScreenMessageKey.FEEDBACK_DISABLED
                                            },
                                        tone = ScreenMessageTone.INFO,
                                    )
                                is SettingsSaveResult.Failure ->
                                    ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR)
                            },
                        // Revert the optimistic toggle when the save failed.
                        telemetryEnabled =
                            if (result is SettingsSaveResult.Failure) !enabled else state.telemetryEnabled,
                    )
                }
            }
    }

    /**
     * Self-hosted OTLP collector URL; debounced-save while typing so a paste
     * does not rewrite the encrypted snapshot on every keystroke. The value
     * is validated again at export time; an invalid URL simply never sends.
     */
    private fun onTelemetryEndpointChanged(value: String) {
        // Strict format gate: an endpoint that does not validate is never
        // persisted, so nothing unvalidated can reach the HTTP layer.
        val valid = ProtelemetryInputValidator.validEndpoint(value)
        _state.update { it.copy(telemetryEndpoint = value, telemetryEndpointError = !valid) }
        endpointSaveJob?.cancel()
        if (!valid) return
        endpointSaveJob =
            viewModelScope.launch {
                delay(ENDPOINT_SAVE_DEBOUNCE)
                if (ProtelemetryInputValidator.validEndpoint(_state.value.telemetryEndpoint)) {
                    persistTelemetry { settings -> settings.copy(telemetryEndpoint = value.trim()) }
                }
            }
    }

    /** Persists only a telemetry-related change on the repository's current settings. */
    private suspend fun persistTelemetry(transform: (AppSettings) -> AppSettings) {
        val current = settingsRepository.state.value
        val result =
            if (current is SettingsDataState.Ready) {
                settingsRepository.save(transform(current.settings))
            } else {
                SettingsSaveResult.Failure(DataFailure.IO_ERROR)
            }
        _state.update { state ->
            state.copy(
                message =
                    when (result) {
                        SettingsSaveResult.Saved -> state.message
                        is SettingsSaveResult.Failure ->
                            ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR)
                    },
            )
        }
    }

    private fun save() {
        val current = _state.value
        if (current.isSaving) return
        // Windows parity: a blank or out-of-range value never blocks the save,
        // it falls back to the default MTU; the field shows what was stored.
        val mtu =
            current.mtuText
                .toIntOrNull()
                ?.takeIf { it in SettingsValidator.MIN_MTU..SettingsValidator.MAX_MTU }
                ?: SettingsValidator.DEFAULT_MTU
        saveJob?.cancel()
        saveJob =
            viewModelScope.launch {
                _state.update {
                    it.copy(
                        isSaving = true,
                        message = null,
                        mtuText = mtu.toString(),
                        mtuError = false,
                    )
                }
                // Persist on top of the repository's CURRENT settings: a
                // fresh AppSettings here would silently wipe the telemetry
                // configuration (endpoint, token, consent toggle) and rotate
                // the attribution fingerprint while the UI still displays
                // the user's values.
                val repositoryState = settingsRepository.state.value
                val result =
                    if (repositoryState is SettingsDataState.Ready) {
                        settingsRepository.save(
                            repositoryState.settings.copy(mtu = mtu, tunStack = _state.value.selectedStack),
                        )
                    } else {
                        // Nothing loaded yet: first ever save, defaults are safe.
                        settingsRepository.save(AppSettings(mtu = mtu, tunStack = _state.value.selectedStack))
                    }
                _state.update { saved ->
                    saved.copy(
                        isSaving = false,
                        message =
                            when (result) {
                                SettingsSaveResult.Saved ->
                                    ScreenMessage(ScreenMessageKey.SAVED, ScreenMessageTone.INFO)
                                is SettingsSaveResult.Failure ->
                                    ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR)
                            },
                    )
                }
            }
    }

    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
        toggleJob?.cancel()
        endpointSaveJob?.cancel()
    }
}

private fun isValidMtu(text: String): Boolean {
    val value = text.toIntOrNull() ?: return false
    return value in SettingsValidator.MIN_MTU..SettingsValidator.MAX_MTU
}

/** The MTU field accepts at most five digits, like the Windows entry box. */
private const val MTU_INPUT_MAX_LENGTH = 5

/** Debounce for persisting the collector URL while the user is typing. */
private const val ENDPOINT_SAVE_DEBOUNCE = 500L
