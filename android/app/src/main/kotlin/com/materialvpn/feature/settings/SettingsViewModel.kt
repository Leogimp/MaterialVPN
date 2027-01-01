package com.materialvpn.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.data.update.UpdateCheckResult
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.model.ThemeColor
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import com.materialvpn.core.domain.tunnel.TunnelMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val tunnelMode: TunnelMode,
    val appVersion: String,
    val dataDirectory: String,
    /** Live dispatch of the notification preference to a running tunnel. */
    private val onNotificationPreferenceChanged: (Boolean) -> Unit = {},
    /** Shared launch/manual update-check outcome from the app container. */
    private val updateState: StateFlow<UpdateCheckResult?>? = null,
    /** Runs a manual update check (also publishes into the shared update state). */
    private val checkForUpdates: (suspend () -> UpdateCheckResult)? = null,
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            SettingsUiState(
                appVersion = appVersion,
                dataDirectory = dataDirectory,
                tunnelMode = tunnelMode,
            ),
        )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var saveJob: Job? = null
    private var toggleJob: Job? = null
    private var themeJob: Job? = null
    private var notificationJob: Job? = null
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
                                // Like the stack, the mode refreshes from the
                                // repository; the server list is seeded once so
                                // an edit in progress is not lost.
                                selectedDnsMode = settings.dnsMode,
                                customDnsText = if (hasLoaded) current.customDnsText else settings.customDnsServers,
                                telemetryEnabled = settings.telemetryEnabled,
                                showNotification = settings.showNotification,
                                checkForUpdatesOnLaunch = settings.checkForUpdatesOnLaunch,
                                selectedThemeColor = settings.themeColor,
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
        // Mirror the shared launch/manual update-check outcome into the UI
        // state, so a result that arrives while this screen is open is shown.
        updateState?.let { shared ->
            viewModelScope.launch {
                shared.collect { result -> _state.update { it.copy(updateCheck = result) } }
            }
        }
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.MtuChanged -> onMtuChanged(event.value)
            is SettingsEvent.StackChanged -> _state.update { it.copy(selectedStack = event.stack) }
            is SettingsEvent.DnsModeChanged -> _state.update { it.copy(selectedDnsMode = event.mode) }
            is SettingsEvent.CustomDnsChanged -> _state.update { it.copy(customDnsText = event.value) }
            is SettingsEvent.TelemetryToggled -> onTelemetryToggled(event.enabled)
            is SettingsEvent.ShowNotificationToggled -> onShowNotificationToggled(event.enabled)
            is SettingsEvent.CheckOnLaunchToggled -> onCheckOnLaunchToggled(event.enabled)
            SettingsEvent.CheckForUpdatesClicked -> checkForUpdatesNow()
            is SettingsEvent.ThemeColorSelected -> onThemeColorSelected(event.color)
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
                if (result is SettingsSaveResult.Failure) {
                    _state.update {
                        it.copy(
                            // Revert the optimistic toggle when the save failed.
                            telemetryEnabled = !enabled,
                            message = ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR),
                        )
                    }
                }
            }
    }

    /**
     * Update check on every fresh launch: saved immediately on top of the
     * repository's current settings, mirroring the other immediate-save
     * toggles. The manual "Check for updates" button stays available no
     * matter what this is set to.
     */
    private var updateToggleJob: Job? = null

    private var updateCheckJob: Job? = null

    private fun onCheckOnLaunchToggled(enabled: Boolean) {
        if (_state.value.checkForUpdatesOnLaunch == enabled) return
        _state.update { it.copy(checkForUpdatesOnLaunch = enabled) }
        updateToggleJob?.cancel()
        updateToggleJob =
            viewModelScope.launch {
                val current = settingsRepository.state.value
                val result =
                    if (current is SettingsDataState.Ready) {
                        settingsRepository.save(current.settings.copy(checkForUpdatesOnLaunch = enabled))
                    } else {
                        SettingsSaveResult.Failure(DataFailure.IO_ERROR)
                    }
                if (result is SettingsSaveResult.Failure) {
                    _state.update {
                        it.copy(
                            // Revert the optimistic toggle when the save failed.
                            checkForUpdatesOnLaunch = !enabled,
                            message = ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR),
                        )
                    }
                }
            }
    }

    /**
     * Manual "Check for updates": runs the shared check even when the launch
     * toggle is off, and reports checking/up to date/available/unreachable in
     * the Updates card.
     */
    private fun checkForUpdatesNow() {
        if (_state.value.updateCheck is UpdateCheckResult.Checking) return
        if (checkForUpdates == null) return
        updateCheckJob?.cancel()
        updateCheckJob =
            viewModelScope.launch {
                _state.update { it.copy(updateCheck = UpdateCheckResult.Checking) }
                val result = checkForUpdates?.invoke() ?: UpdateCheckResult.Unreachable
                _state.update { it.copy(updateCheck = result) }
            }
    }

    /**
     * Tunnel notification visibility: saved immediately like the telemetry
     * toggle, on top of the repository's current settings. Once persisted the
     * preference is applied live, so flipping it while a session runs
     * removes/restores the shade entry without waiting for the next connect.
     */
    private fun onShowNotificationToggled(enabled: Boolean) {
        if (_state.value.showNotification == enabled) return
        _state.update { it.copy(showNotification = enabled) }
        notificationJob?.cancel()
        notificationJob =
            viewModelScope.launch {
                val current = settingsRepository.state.value
                val result =
                    if (current is SettingsDataState.Ready) {
                        settingsRepository.save(current.settings.copy(showNotification = enabled))
                    } else {
                        SettingsSaveResult.Failure(DataFailure.IO_ERROR)
                    }
                when (result) {
                    SettingsSaveResult.Saved -> onNotificationPreferenceChanged(enabled)
                    is SettingsSaveResult.Failure ->
                        _state.update {
                            it.copy(
                                // Revert the optimistic toggle when the save failed.
                                showNotification = !enabled,
                                message = ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR),
                            )
                        }
                }
            }
    }

    /**
     * Accent color: saved immediately so the theme reacts app-wide without
     * requiring the MTU Save button. Persists on top of the repository's
     * current settings to avoid clobbering an unsaved MTU edit.
     */
    private fun onThemeColorSelected(color: ThemeColor) {
        val previous = _state.value.selectedThemeColor
        if (previous == color) return
        _state.update { it.copy(selectedThemeColor = color) }
        themeJob?.cancel()
        themeJob =
            viewModelScope.launch {
                val current = settingsRepository.state.value
                val result =
                    if (current is SettingsDataState.Ready) {
                        settingsRepository.save(current.settings.copy(themeColor = color))
                    } else {
                        SettingsSaveResult.Failure(DataFailure.IO_ERROR)
                    }
                if (result is SettingsSaveResult.Failure) {
                    _state.update {
                        it.copy(
                            selectedThemeColor = previous,
                            message = ScreenMessage(ScreenMessageKey.SAVE_FAILED, ScreenMessageTone.ERROR),
                        )
                    }
                }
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
                val dnsMode = _state.value.selectedDnsMode
                val customDnsServers = _state.value.customDnsText
                val result =
                    if (repositoryState is SettingsDataState.Ready) {
                        settingsRepository.save(
                            repositoryState.settings.copy(
                                mtu = mtu,
                                tunStack = _state.value.selectedStack,
                                dnsMode = dnsMode,
                                customDnsServers = customDnsServers,
                            ),
                        )
                    } else {
                        // Nothing loaded yet: first ever save, defaults are safe.
                        settingsRepository.save(
                            AppSettings(
                                mtu = mtu,
                                tunStack = _state.value.selectedStack,
                                dnsMode = dnsMode,
                                customDnsServers = customDnsServers,
                                themeColor = _state.value.selectedThemeColor,
                            ),
                        )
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
        themeJob?.cancel()
        notificationJob?.cancel()
    }
}

private fun isValidMtu(text: String): Boolean {
    val value = text.toIntOrNull() ?: return false
    return value in SettingsValidator.MIN_MTU..SettingsValidator.MAX_MTU
}

/** The MTU field accepts at most five digits, like the Windows entry box. */
private const val MTU_INPUT_MAX_LENGTH = 5
