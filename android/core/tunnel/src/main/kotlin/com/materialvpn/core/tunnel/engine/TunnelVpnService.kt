package com.materialvpn.core.tunnel.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.materialvpn.core.domain.config.SingBoxConfigBuilder
import com.materialvpn.core.tunnel.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The real tunnel front line. Ports the Windows core controller to Android:
 *
 * - builds the sing-box config with the exact same shape (tun inbound,
 *   proxy/direct outbounds, anti-loop route rules, Clash API listener);
 * - runs the sing-box engine in-process through [LibboxEngine] (the Android
 *   equivalent of the spawned `sing-box.exe` process) instead of Wintun, the
 *   tun interface is established here and its fd is handed to the engine;
 * - probes the Clash API for readiness (20×500 ms, like Windows) before
 *   publishing `Connected` to [RealTunnelController];
 * - rebinds the engine after default-network changes via [TunnelNetworkMonitor];
 * - tears the engine down on stop, engine-requested stop, or revocation.
 *
 * Secrets travel only through [TunnelServiceCoordinator] memory and the
 * engine; nothing is logged.
 */
class TunnelVpnService : VpnService() {
    private var executor: ExecutorService? = null
    private var engine: LibboxEngine? = null
    private var tunDescriptor: ParcelFileDescriptor? = null
    private var networkMonitor: TunnelNetworkMonitor? = null

    override fun onCreate() {
        super.onCreate()
        executor = Executors.newSingleThreadExecutor()
        createNotificationChannel()
        networkMonitor = TunnelNetworkMonitor().also { it.start(this) }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_CONNECT -> executor?.execute(::connect)
            ACTION_DISCONNECT -> executor?.execute(::disconnect)
            else -> stopSelf()
        }
        // Not sticky: a killed tunnel must come back as DISCONNECTED, not
        // silently reconnect with stale credentials.
        return START_NOT_STICKY
    }

    private fun connect() {
        val request =
            TunnelServiceCoordinator.consumeRequest() ?: run {
                stopSelf()
                return
            }
        enterForeground()

        val controller =
            LibboxEngine(
                callbacks =
                    object : LibboxEngine.Callbacks {
                        override fun onServiceStop() {
                            // Engine-initiated stop (e.g. fatal error): tear down
                            // like the Windows crash watcher would.
                            executor?.execute(::teardownAndReportStop)
                        }

                        override fun openTun(info: LibboxEngine.TunInfo): Int = establishTun(info)

                        override fun protect(fd: Int) {
                            this@TunnelVpnService.protect(fd)
                        }
                    },
            )
        engine = controller
        TunnelServiceCoordinator.registerNetworkResetHook { controller.requestNetworkReset() }
        val config =
            SingBoxConfigBuilder
                .build(
                    profile = request.profile,
                    mtu = request.settings.mtu,
                    includeIPv6 = false,
                    legacyStack = request.settings.tunStack.legacyName(),
                    clashApiEndpoint = request.clashApiEndpoint,
                    clashApiSecret = request.clashApiSecret,
                ).toString()
        return try {
            controller.start(
                configJson = config,
                basePath = filesDir.absolutePath,
                workingPath = filesDir.absolutePath,
                tempPath = cacheDir.absolutePath,
            )
        } catch (_: LibboxEngine.EngineStartException) {
            teardown()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Failed("engine failed to start"))
            stopSelf()
            return
        }
        // Windows parity: up to 20 probes, 500 ms apart, against the Clash API.
        val client = ClashApiClient(endpoint = request.clashApiEndpoint, secret = request.clashApiSecret)
        var ready = false
        repeat(READINESS_PROBES) {
            if (ready) return@repeat
            if (sleepQuietly(PROBE_INTERVAL_MILLIS)) return@repeat
            ready =
                try {
                    client.probeReady()
                } catch (_: Exception) {
                    false
                }
        }
        if (!ready) {
            teardown()
            TunnelServiceCoordinator.publish(
                TunnelServiceCoordinator.ServiceEvent.Failed("engine did not become ready"),
            )
            stopSelf()
            return
        }
        TunnelServiceCoordinator.registerClashClient(request.clashApiEndpoint, request.clashApiSecret)
        TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
    }

    /** Builds the tun interface and hands the fd to the engine. */
    private fun establishTun(info: LibboxEngine.TunInfo): Int {
        val builder =
            Builder()
                .setSession(SESSION_NAME)
                .setMtu(info.mtu)
        info.inet4Addresses.forEach { builder.addAddress(it.address, it.prefix) }
        info.inet6Addresses.forEach { builder.addAddress(it.address, it.prefix) }
        // The config requests auto_route: send everything through the tunnel.
        // IPv6 is only routed when the engine actually configured an inet6
        // address, mirroring the config builder's includeIPv6 switch.
        builder.addRoute("0.0.0.0", 0)
        if (info.inet6Addresses.isNotEmpty()) builder.addRoute("::", 0)
        info.dnsServerAddresses.forEach { builder.addDnsServer(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        val descriptor = builder.establish() ?: throw IllegalStateException("tun establishment revoked")
        tunDescriptor = descriptor
        return descriptor.fd
    }

    private fun disconnect() {
        teardown()
        TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
        stopSelf()
    }

    private fun teardownAndReportStop() {
        teardown()
        TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
        stopSelf()
    }

    private fun teardown() {
        TunnelServiceCoordinator.registerNetworkResetHook(null)
        engine?.stop()
        engine = null
        runCatching { tunDescriptor?.close() }
        tunDescriptor = null
        TunnelServiceCoordinator.clearClashClient()
    }

    /** Android revoked the VPN consent (user toggle, or another VPN took over). */
    override fun onRevoke() {
        executor?.execute {
            teardown()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Revoked)
            stopSelf()
        }
    }

    override fun onDestroy() {
        networkMonitor?.stop()
        networkMonitor = null
        executor?.shutdown()
        executor = null
        super.onDestroy()
    }

    private fun enterForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(notificationId(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(notificationId(), notification)
        }
    }

    private fun buildNotification(): Notification {
        val notification =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tunnel_notification)
                .setContentTitle(SESSION_NAME)
                .setOngoing(true)
                .build()
        return notification
    }

    private fun notificationId(): Int = NOTIFICATION_ID

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** Interruptible sleep; true when the thread was interrupted. */
    private fun sleepQuietly(millis: Long): Boolean =
        try {
            Thread.sleep(millis)
            false
        } catch (_: InterruptedException) {
            true
        }

    private fun com.materialvpn.core.domain.model.TunStack.legacyName(): String =
        when (this) {
            com.materialvpn.core.domain.model.TunStack.SYSTEM -> "system"
            com.materialvpn.core.domain.model.TunStack.GVISOR -> "gvisor"
            com.materialvpn.core.domain.model.TunStack.MIXED -> "mixed"
        }

    companion object {
        const val ACTION_CONNECT = "com.materialvpn.core.tunnel.action.CONNECT"
        const val ACTION_DISCONNECT = "com.materialvpn.core.tunnel.action.DISCONNECT"

        private const val CHANNEL_ID = "tunnel"
        private const val CHANNEL_NAME = "VPN tunnel"
        private const val NOTIFICATION_ID = 1
        private const val SESSION_NAME = "Material VPN"
        private const val READINESS_PROBES = 20
        private const val PROBE_INTERVAL_MILLIS = 500L
    }
}
