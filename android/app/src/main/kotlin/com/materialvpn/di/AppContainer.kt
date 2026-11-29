package com.materialvpn.di

import android.content.Context
import android.os.SystemClock
import com.materialvpn.core.data.di.DataModule
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.ping.TcpProfilePinger
import com.materialvpn.core.data.remote.OkHttpSubscriptionRemoteDataSource
import com.materialvpn.core.data.remote.SubscriptionRemoteDataSource
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.ProfilePinger
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.usecase.ImportConfigUseCase
import com.materialvpn.core.tunnel.demo.DemoTunnelController
import com.materialvpn.core.tunnel.demo.DemoTunnelStatsSource
import com.materialvpn.platform.AndroidConfigImportSource
import com.materialvpn.platform.ConfigImportSource
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Monotonic clock shared by the demo tunnel and the statistics screens. */
object SystemElapsedClock : ElapsedTimeClock {
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}

/**
 * Manual composition root for application-scope collaborators. Repositories,
 * the pinger, and the demo tunnel live for the whole process so an active demo
 * session survives activity recreation, while process death simply restores
 * persisted data and leaves the tunnel disconnected.
 */
class AppContainer(
    context: Context,
) {
    val applicationScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("MaterialVpnAppScope"))

    private val snapshotStore: AppDataStore = DataModule.snapshotStore(context, applicationScope)

    private val subscriptionRemoteDataSource: SubscriptionRemoteDataSource =
        OkHttpSubscriptionRemoteDataSource()

    val configRepository: ConfigRepository =
        DataModule.configRepository(snapshotStore, subscriptionRemoteDataSource, applicationScope)

    val settingsRepository: SettingsRepository =
        DataModule.settingsRepository(snapshotStore, applicationScope)

    val profilePinger: ProfilePinger = TcpProfilePinger()

    val tunnelController: TunnelController = DemoTunnelController(clock = SystemElapsedClock)

    val tunnelStatsSource: TunnelStatsSource = DemoTunnelStatsSource(clock = SystemElapsedClock)

    val importConfigUseCase: ImportConfigUseCase = ImportConfigUseCase(configRepository)

    val configImportSource: ConfigImportSource = AndroidConfigImportSource.fromContext(context)
}
