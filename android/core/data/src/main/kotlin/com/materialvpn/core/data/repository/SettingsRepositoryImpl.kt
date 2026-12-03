package com.materialvpn.core.data.repository

import com.materialvpn.core.data.persistence.AppDataSnapshot
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.persistence.SnapshotLoadResult
import com.materialvpn.core.data.persistence.SnapshotWriteResult
import com.materialvpn.core.data.persistence.buildSnapshot
import com.materialvpn.core.data.persistence.toLibrary
import com.materialvpn.core.data.persistence.toSettings
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.SettingsValidator
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.repository.SettingsSaveResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Settings repository sharing the encrypted snapshot and the same serialized
 * mutation path as [ConfigRepositoryImpl], so profile and settings writes
 * cannot lose each other's updates.
 */
class SettingsRepositoryImpl(
    private val store: AppDataStore,
    scope: CoroutineScope,
) : SettingsRepository {
    private val _state = MutableStateFlow<SettingsDataState>(SettingsDataState.Loading)
    override val state: StateFlow<SettingsDataState> = _state.asStateFlow()

    init {
        scope.launch { initialize() }
    }

    override suspend fun save(settings: AppSettings): SettingsSaveResult {
        if (!SettingsValidator.validate(settings)) {
            // The repository accepts only valid settings; nothing is persisted.
            return SettingsSaveResult.Failure(DataFailure.IO_ERROR)
        }
        // A blank incoming fingerprint never wipes the published one; when
        // nothing was published yet, seed a fresh one so it is never wiped
        // by a later partial save either.
        val current = _state.value
        val effectiveSettings =
            if (settings.telemetryFingerprint.isBlank()) {
                val published = (current as? SettingsDataState.Ready)?.settings?.telemetryFingerprint.orEmpty()
                settings.copy(
                    telemetryFingerprint =
                        published.ifBlank {
                            java.util.UUID
                                .randomUUID()
                                .toString()
                        },
                )
            } else {
                settings
            }
        return store.withMutationLock {
            val current =
                when (val loaded = store.load()) {
                    is SnapshotLoadResult.Empty -> AppDataSnapshot()
                    is SnapshotLoadResult.Data -> loaded.snapshot
                    is SnapshotLoadResult.Failure ->
                        return@withMutationLock SettingsSaveResult.Failure(loaded.error.toDataFailure())
                }

            val updated =
                buildSnapshot(
                    library = current.toLibrary(),
                    settings = effectiveSettings,
                )
            when (store.write(updated)) {
                is SnapshotWriteResult.Persisted -> {
                    _state.value = SettingsDataState.Ready(effectiveSettings)
                    SettingsSaveResult.Saved
                }
                is SnapshotWriteResult.Failure -> SettingsSaveResult.Failure(DataFailure.IO_ERROR)
            }
        }
    }

    private suspend fun initialize() {
        // AppSettings self-generates the anonymous fingerprint when the stored
        // snapshot does not carry one, so a fresh install gets one for free.
        when (val loaded = store.load()) {
            is SnapshotLoadResult.Empty -> _state.value = SettingsDataState.Ready(AppSettings())
            is SnapshotLoadResult.Data -> _state.value = SettingsDataState.Ready(loaded.snapshot.toSettings())
            is SnapshotLoadResult.Failure ->
                _state.value = SettingsDataState.Failed(loaded.error.toDataFailure())
        }
    }
}
