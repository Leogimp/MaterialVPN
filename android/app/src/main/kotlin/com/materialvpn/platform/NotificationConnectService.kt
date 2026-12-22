package com.materialvpn.platform

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.materialvpn.MaterialVpnApplication
import com.materialvpn.core.tunnel.engine.TunnelVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * One-shot connect handler behind the tunnel notification's post-stop
 * Connect action (the PendingIntent comes from
 * [TunnelVpnService.notificationConnectIntentProvider]). The service cannot
 * reconnect on its own — the start request, and with it the session secrets,
 * is wiped on teardown — so the tap starts this app-module service, which
 * completes the connect through the application-scope tunnel controller
 * without opening the app.
 *
 * Runs as a plain (non-foreground) service: the notification tap grants the
 * temporary background-start window, and no shade entry of its own is
 * wanted. Started sticky-free and stops itself as soon as the connect
 * attempt has been handed to the controller.
 */
class NotificationConnectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val container = (application as MaterialVpnApplication).appGraph.container
        val starter =
            NotificationConnectStarter(
                tunnelController = container.tunnelController,
                configRepository = container.configRepository,
                settingsRepository = container.settingsRepository,
                consentIntentProvider = { container.realTunnelController?.consumeConsentIntent() },
            )
        scope.launch {
            starter.connect(
                consentDialogLauncher = ::launchConsentDialog,
                openApp = ::openApp,
            )
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /**
     * The system consent dialog over the shade. Only reachable through the
     * temporary allowlist a notification tap grants; otherwise the app
     * fallback takes over.
     */
    private fun launchConsentDialog(intent: Intent) {
        runCatching {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { openApp() }
    }

    private fun openApp() {
        runCatching {
            packageManager.getLaunchIntentForPackage(packageName)?.let { open ->
                startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
