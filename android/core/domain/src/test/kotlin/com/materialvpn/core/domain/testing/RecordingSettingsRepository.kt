package com.materialvpn.core.domain.testing

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import kotlinx.coroutines.flow.StateFlow

internal class RecordingSettingsRepository(
    override val state: StateFlow<SettingsDataState>,
) : SettingsRepository {
    val savedSettings = mutableListOf<AppSettings>()

    override suspend fun save(settings: AppSettings): SettingsSaveResult {
        savedSettings += settings
        return SettingsSaveResult.Saved
    }
}
