package com.materialvpn.testing

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeSettingsRepository(
    initialSettings: AppSettings = AppSettings(),
) : SettingsRepository {
    private val mutableState = MutableStateFlow<SettingsDataState>(SettingsDataState.Ready(initialSettings))
    override val state: StateFlow<SettingsDataState> = mutableState
    var saveResult: SettingsSaveResult = SettingsSaveResult.Saved
    val saveCalls = mutableListOf<AppSettings>()

    override suspend fun save(settings: AppSettings): SettingsSaveResult {
        require(SettingsValidator.validate(settings)) { "Settings must be validated before persistence" }
        saveCalls += settings
        if (saveResult == SettingsSaveResult.Saved) {
            mutableState.value = SettingsDataState.Ready(settings)
        }
        return saveResult
    }

    fun publish(state: SettingsDataState) {
        mutableState.value = state
    }

    fun fail(error: DataFailure) {
        publish(SettingsDataState.Failed(error))
    }
}
