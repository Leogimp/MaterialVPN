package com.materialvpn.core.data.repository

import com.materialvpn.core.data.persistence.AesGcmSnapshotCipher
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.persistence.FakeSnapshotDataStore
import com.materialvpn.core.data.persistence.InMemoryKeyProvider
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.repository.DataFailure
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsSaveResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryImplTest {
    private class Harness(
        val dataStore: FakeSnapshotDataStore,
        val store: AppDataStore,
        val configRepository: ConfigRepositoryImpl,
        val settingsRepository: SettingsRepositoryImpl,
    )

    private fun runWithHarness(block: suspend Harness.(TestScope) -> Unit) =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val dataStore = FakeSnapshotDataStore()
            val store = AppDataStore(dataStore, AesGcmSnapshotCipher(InMemoryKeyProvider()), testDispatcher)
            val source = RecordingSource()
            val configRepository =
                ConfigRepositoryImpl(
                    store = store,
                    subscriptionDataSource = source,
                    scope = backgroundScope,
                    idGenerator = { "id-1" },
                    clock = { 0L },
                    retryDelayMs = 1,
                )
            val settingsRepository = SettingsRepositoryImpl(store, backgroundScope)
            advanceUntilIdle()
            Harness(dataStore, store, configRepository, settingsRepository).block(this)
        }

    private class RecordingSource : com.materialvpn.core.data.remote.SubscriptionRemoteDataSource {
        override suspend fun fetch(url: String) =
            com.materialvpn.core.data.remote.SubscriptionFetchResult.Failure(
                com.materialvpn.core.domain.repository.SubscriptionRefreshError.NETWORK,
            )
    }

    @Test
    fun emptyStorePublishesDefaultSettings() =
        runWithHarness { _ ->
            val state = settingsRepository.state.first { it is SettingsDataState.Ready } as SettingsDataState.Ready
            assertEquals(
                SettingsDataState.Ready(AppSettings().copy(telemetryFingerprint = state.settings.telemetryFingerprint)),
                state,
            )
        }

    @Test
    fun savePersistsSettingsAndReloadsInNewInstance() =
        runWithHarness { scope ->
            assertEquals(
                SettingsSaveResult.Saved,
                settingsRepository.save(AppSettings(mtu = 1420, tunStack = TunStack.MIXED)),
            )
            val savedState = settingsRepository.state.first() as SettingsDataState.Ready
            assertEquals(
                SettingsDataState.Ready(
                    AppSettings(mtu = 1420, tunStack = TunStack.MIXED)
                        .copy(telemetryFingerprint = savedState.settings.telemetryFingerprint),
                ),
                savedState,
            )

            val reloaded = SettingsRepositoryImpl(store, scope)
            scope.advanceUntilIdle()
            val reloadedState = settingsRepository.state.first() as SettingsDataState.Ready
            assertEquals(
                SettingsDataState.Ready(
                    AppSettings(mtu = 1420, tunStack = TunStack.MIXED)
                        .copy(telemetryFingerprint = reloadedState.settings.telemetryFingerprint),
                ),
                reloaded.state.first { it !is SettingsDataState.Loading },
            )
        }

    @Test
    fun invalidSettingsAreRejectedWithoutWrite() =
        runWithHarness { _ ->
            val result = settingsRepository.save(AppSettings(mtu = 10, tunStack = TunStack.SYSTEM))
            assertEquals(SettingsSaveResult.Failure(DataFailure.IO_ERROR), result)
            assertEquals(0, dataStore.writtenEnvelopes.size)
        }

    @Test
    fun settingsSavePreservesConfigLibrary() =
        runWithHarness { _ ->
            configRepository.addManualLink(
                "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443?security=tls&type=tcp#One",
            )
            val libraryBefore = configState()

            assertEquals(
                SettingsSaveResult.Saved,
                settingsRepository.save(AppSettings(mtu = 1500, tunStack = TunStack.GVISOR)),
            )

            val libraryAfter = configState()
            assertEquals(libraryBefore, libraryAfter)
            val saved = settingsRepository.state.first() as SettingsDataState.Ready
            assertEquals(
                SettingsDataState.Ready(
                    AppSettings(mtu = 1500, tunStack = TunStack.GVISOR)
                        .copy(telemetryFingerprint = saved.settings.telemetryFingerprint),
                ),
                saved,
            )
        }

    @Test
    fun failedWriteLeavesPublishedSettingsIntact() =
        runWithHarness { _ ->
            settingsRepository.save(AppSettings(mtu = 1420))
            dataStore.failWrites = true

            val result = settingsRepository.save(AppSettings(mtu = 1800))
            assertEquals(SettingsSaveResult.Failure(DataFailure.IO_ERROR), result)
            val published = settingsRepository.state.first() as SettingsDataState.Ready
            assertEquals(
                SettingsDataState.Ready(
                    AppSettings(mtu = 1420).copy(telemetryFingerprint = published.settings.telemetryFingerprint),
                ),
                published,
            )
        }

    @Test
    fun corruptStoreFailsClosed() =
        runWithHarness { scope ->
            settingsRepository.save(AppSettings(mtu = 1420))
            val stored = dataStore.storedBytes
            stored[stored.size - 1] = (stored[stored.size - 1].toInt() xor 1).toByte()
            dataStore.storedBytes = stored

            val reloaded = SettingsRepositoryImpl(store, scope)
            scope.advanceUntilIdle()
            val state = reloaded.state.first { it !is SettingsDataState.Loading }
            assertTrue(state is SettingsDataState.Failed)
            assertEquals(DataFailure.CORRUPT_DATA, (state as SettingsDataState.Failed).error)
        }

    private suspend fun Harness.configState() =
        (
            configRepository.state.first { it is com.materialvpn.core.domain.repository.ConfigDataState.Ready }
                as com.materialvpn.core.domain.repository.ConfigDataState.Ready
        ).library
}
