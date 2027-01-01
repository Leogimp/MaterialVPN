package com.materialvpn.di

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.materialvpn.BuildConfig
import com.materialvpn.core.data.di.DataModule
import com.materialvpn.core.data.persistence.AppDataStore
import com.materialvpn.core.data.ping.TcpProfilePinger
import com.materialvpn.core.data.ping.UnderlyingNetworkSocketBinder
import com.materialvpn.core.data.remote.OkHttpSubscriptionRemoteDataSource
import com.materialvpn.core.data.remote.SubscriptionRemoteDataSource
import com.materialvpn.core.data.telemetry.ProtelemetryReporter
import com.materialvpn.core.data.update.GitHubUpdateChecker
import com.materialvpn.core.data.update.UpdateCheckResult
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.ProfilePinger
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.ElapsedTimeClock
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.tunnel.TunnelStatsSource
import com.materialvpn.core.domain.usecase.ImportConfigUseCase
import com.materialvpn.core.tunnel.engine.EngineStatsSource
import com.materialvpn.core.tunnel.engine.RealTunnelController
import com.materialvpn.core.tunnel.engine.TunnelServiceCoordinator
import com.materialvpn.core.tunnel.engine.TunnelVpnService
import com.materialvpn.platform.AlwaysOnVpnAppReader
import com.materialvpn.platform.AndroidConfigImportSource
import com.materialvpn.platform.ConfigImportSource
import com.materialvpn.platform.VpnConsentFlow
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Monotonic clock shared by the tunnel engine and the statistics screens. */
object SystemElapsedClock : ElapsedTimeClock {
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}

/**
 * Manual composition root for application-scope collaborators. Repositories,
 * the pinger, and the tunnel controller live for the whole process so an
 * active session survives activity recreation, while process death simply
 * restores persisted data and leaves the tunnel disconnected.
 */
class AppContainer(
    private val context: Context,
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

    // Probes bind to the underlying network so latency stays real while the
    // tunnel routes every other app socket through sing-box.
    val profilePinger: ProfilePinger =
        TcpProfilePinger(socketBinder = UnderlyingNetworkSocketBinder(context))

    val tunnelController: TunnelController =
        RealTunnelController(
            clock = SystemElapsedClock,
            scope = applicationScope,
            permissionGate = RealTunnelController.ContextVpnPermissionGate(context),
            serviceLauncher = RealTunnelController.ContextServiceLauncher(context),
        )

    /** Typed view of the real controller for the consent-intent handoff. */
    val realTunnelController: RealTunnelController? = tunnelController as? RealTunnelController

    val tunnelStatsSource: TunnelStatsSource =
        EngineStatsSource(
            clock = SystemElapsedClock,
            clientProvider = { TunnelServiceCoordinator.activeClashClient },
        )

    val importConfigUseCase: ImportConfigUseCase = ImportConfigUseCase(configRepository)

    val configImportSource: ConfigImportSource = AndroidConfigImportSource.fromContext(context)

    private val alwaysOnVpnAppReader = AlwaysOnVpnAppReader.fromContext(context)

    /** Shared system VPN consent dialog coordinator for every connect path. */
    val vpnConsentFlow = VpnConsentFlow(alwaysOnVpnAppProvider = alwaysOnVpnAppReader::read)

    /** Pending `materialvpn://add-sub` link from the subscription page (or any app). */
    val deepLinkState = DeepLinkState()

    /** GitHub release checker; shared by the launch hook and the Settings screen. */
    val updateChecker: GitHubUpdateChecker = GitHubUpdateChecker()

    /** Latest update-check outcome, or null before the first check. */
    val updateState: MutableStateFlow<UpdateCheckResult?> = MutableStateFlow(null)

    /**
     * Opt-in beta telemetry ("Protelemetry"). Failure details come from the
     * controller's lastFailure StateFlow (never the shared events channel,
     * which is single-consumer and owned by the controller). Details are
     * prefixed with a severity marker so they pass the shared client-caused
     * filter; the exception class name (never a secret) is appended.
     */
    private val appVersion: String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()

    val protelemetryReporter: ProtelemetryReporter =
        DataModule.protelemetryReporter(
            context = context,
            settingsRepository = settingsRepository,
            tunnelState = tunnelController.state,
            tunnelFailureDetails =
                realTunnelController
                    ?.lastFailure
                    ?.filterNotNull()
                    ?.map { failure ->
                        "ERROR ${failure.detail}${failure.cause?.let { " (cause: $it)" }}"
                    }
                    ?: kotlinx.coroutines.flow.flowOf(),
            applicationScope = applicationScope,
            // Injected at build time so the collector token never lives in source.
            bearerTokenFallback = BuildConfig.TELEMETRY_BEARER_TOKEN,
            clientVersion = appVersion,
        )

    init {
        protelemetryReporter.start()
    }

    /**
     * Checks GitHub for a newer release and shares the outcome through
     * [updateState] so the Settings screen reflects it. Also used by the
     * manual "Check for updates" button.
     */
    suspend fun checkForUpdates(): UpdateCheckResult {
        updateState.value = UpdateCheckResult.Checking
        val result = updateChecker.check(appVersion)
        updateState.value = result
        return result
    }

    /**
     * Fresh-launch hook (called once from Application.onCreate): when the
     * "check on every launch" setting is on, quietly checks GitHub for a newer
     * release. Never blocks startup — the outcome lands in [updateState]
     * whenever the network answers, and a failure stays silent.
     */
    fun maybeCheckForUpdatesOnLaunch() {
        applicationScope.launch {
            // The encrypted snapshot load finishes shortly after process
            // start; wait for it (bounded, so a broken load simply skips the
            // check) and honor the toggle.
            val ready =
                withTimeoutOrNull(SNAPSHOT_LOAD_TIMEOUT_MILLIS) {
                    settingsRepository.state.filterIsInstance<SettingsDataState.Ready>().first()
                } ?: return@launch
            if (!ready.settings.checkForUpdatesOnLaunch) return@launch
            checkForUpdates()
        }
    }

    /**
     * Applies a live "Show notification" change to a running tunnel: off
     * removes the shade entry at once (and keeps it off for the session), on
     * brings it back. Without a running session nothing is dispatched — the
     * preference is read from the start request at the next connect.
     */
    fun applyNotificationPreference(show: Boolean) {
        val sessionLive =
            tunnelController.state.value in
                setOf(
                    TunnelState.PREPARING,
                    TunnelState.CONNECTING,
                    TunnelState.RECONNECTING,
                    TunnelState.CONNECTED,
                )
        if (!sessionLive) return
        val intent =
            Intent(context, TunnelVpnService::class.java)
                .setAction(
                    if (show) TunnelVpnService.ACTION_NOTIFICATIONS_ON else TunnelVpnService.ACTION_NOTIFICATIONS_OFF,
                )
        runCatching { context.startService(intent) }
    }

    private companion object {
        /** Bounded wait for the snapshot load before the launch update check. */
        const val SNAPSHOT_LOAD_TIMEOUT_MILLIS = 15_000L
    }
}
