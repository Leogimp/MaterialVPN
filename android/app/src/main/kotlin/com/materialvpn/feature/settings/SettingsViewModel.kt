package com.materialvpn.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.SettingsValidator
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
                val result = settingsRepository.save(AppSettings(mtu = mtu, tunStack = _state.value.selectedStack))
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
    }
}

private fun isValidMtu(text: String): Boolean {
    val value = text.toIntOrNull() ?: return false
    return value in SettingsValidator.MIN_MTU..SettingsValidator.MAX_MTU
}

/** The MTU field accepts at most five digits, like the Windows entry box. */
private const val MTU_INPUT_MAX_LENGTH = 5
