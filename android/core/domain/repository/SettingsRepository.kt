package com.materialvpn.core.domain.repository

import com.materialvpn.core.domain.model.AppSettings
import kotlinx.coroutines.flow.StateFlow

sealed interface SettingsDataState {
    data object Loading : SettingsDataState

    data class Ready(val settings: AppSettings) : SettingsDataState

    data class Failed(val error: DataFailure) : SettingsDataState
}

sealed interface SettingsSaveResult {
    data object Saved : SettingsSaveResult

    data class Failure(val error: DataFailure) : SettingsSaveResult
}

interface SettingsRepository {
    val state: StateFlow<SettingsDataState>

    suspend fun save(settings: AppSettings): SettingsSaveResult
}
