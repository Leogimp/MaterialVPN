package com.materialvpn

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import com.materialvpn.core.tunnel.engine.TunnelVpnService
import com.materialvpn.di.AppContainer
import com.materialvpn.di.AppGraph
import com.materialvpn.platform.NotificationConnectService

/**
 * Owns the application-scope composition root. Repositories and the demo
 * tunnel are created once per process: an active demo session survives
 * activity recreation, and process death restores persisted data with the
 * tunnel disconnected.
 */
class MaterialVpnApplication : Application() {
    lateinit var appGraph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        appGraph = AppGraph(AppContainer(this))
        // The tunnel notification's post-stop Connect action reconnects
        // through the app's connect pipeline (selected profile, consent,
        // settings) without opening the app. The tunnel service lives in the
        // same process, so this provider is always in place by the time a
        // notification is built.
        TunnelVpnService.notificationConnectIntentProvider = {
            PendingIntent.getService(
                this,
                0,
                Intent(this, NotificationConnectService::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        }
        // Quietly check GitHub for a newer release on every fresh launch
        // (gated by the "check on every launch" Settings toggle).
        appGraph.container.maybeCheckForUpdatesOnLaunch()
    }
}
