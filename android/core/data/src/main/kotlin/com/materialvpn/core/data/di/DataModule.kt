package com.materialvpn.core.data.di

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import com.materialvpn.core.data.persistence.AesGcmSnapshotCipher
import com.materialvpn.core.data.persistence.AndroidKeyStoreKeyProvider
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.persistence.EncryptedAppDataSerializer
import com.materialvpn.core.data.remote.SubscriptionRemoteDataSource
import com.materialvpn.core.data.repository.ConfigRepositoryImpl
import com.materialvpn.core.data.repository.SettingsRepositoryImpl
import com.materialvpn.core.data.telemetry.AndroidBatterySampler
import com.materialvpn.core.data.telemetry.OtlpHttpTransport
import com.materialvpn.core.data.telemetry.ProtelemetryReporter
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.TunnelState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

/**
 * Manual composition helpers for `:core:data`. The application composition
 * root owns the application scope and passes it in; a corrupted-file handler
 * that deletes data is intentionally absent so failed ciphertext is preserved.
 */
object DataModule {
    const val SNAPSHOT_FILE_NAME = "datastore/material_vpn_snapshot"

    fun snapshotStore(
        context: Context,
        applicationScope: CoroutineScope,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        fileName: String = SNAPSHOT_FILE_NAME,
    ): AppDataStore {
        val dataStore =
            DataStoreFactory.create(
                serializer = EncryptedAppDataSerializer,
                scope = applicationScope,
                produceFile = { File(context.filesDir, fileName) },
            )
        return AppDataStore(
            dataStore = dataStore,
            cipher = AesGcmSnapshotCipher(AndroidKeyStoreKeyProvider()),
            ioDispatcher = ioDispatcher,
        )
    }

    fun configRepository(
        store: AppDataStore,
        subscriptionDataSource: SubscriptionRemoteDataSource,
        applicationScope: CoroutineScope,
    ): ConfigRepository =
        ConfigRepositoryImpl(
            store = store,
            subscriptionDataSource = subscriptionDataSource,
            scope = applicationScope,
        )

    fun settingsRepository(
        store: AppDataStore,
        applicationScope: CoroutineScope,
    ): SettingsRepository = SettingsRepositoryImpl(store = store, scope = applicationScope)

    /**
     * Opt-in beta telemetry ("Protelemetry"). Battery sampler and OTLP
     * transport are platform-specific; the reporter itself is testable.
     */
    fun protelemetryReporter(
        context: Context,
        settingsRepository: SettingsRepository,
        tunnelState: StateFlow<TunnelState>,
        tunnelFailureDetails: Flow<String>,
        applicationScope: CoroutineScope,
        bearerTokenFallback: String = "",
        clientVersion: String = "",
    ): ProtelemetryReporter =
        ProtelemetryReporter(
            settingsRepository = settingsRepository,
            tunnelState = tunnelState,
            tunnelFailureDetails = tunnelFailureDetails,
            scope = applicationScope,
            batterySampler = AndroidBatterySampler(context),
            transport = OtlpHttpTransport(),
            failureGrace = 250.milliseconds,
            bearerTokenFallback = bearerTokenFallback,
            clientVersion = clientVersion,
        )
}
